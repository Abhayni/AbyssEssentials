package com.abysslauncher.essentials.world;

import com.abysslauncher.essentials.api.PortalApi;
import com.abysslauncher.essentials.auth.PortalSession;
import com.abysslauncher.essentials.chat.ChatApi;
import com.abysslauncher.essentials.config.EssentialsConfig;
import com.abysslauncher.essentials.connection.AbyssConnectionManager;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.NetworkUtils;
import net.minecraft.world.GameMode;

/**
 * Host-side controls for local singleplayer worlds:
 * - Explicit-consent LAN opening
 * - Configurable max player limit enforcement (2..16, default 8)
 * - Temporary pause/resume of new joins
 * - Connected guest listing & 1-click kick
 * - Guest join/disconnect notifications to the host
 * - Automatic disconnect detection, AbyssConnectionManager stop & invite revocation on server stop
 */
public final class WorldHostingHelper {
    public static final int MAX_FREE_P2P_PLAYERS = com.abysslauncher.essentials.p2p.HostP2PMultiplexer.MAX_TOTAL_PLAYERS;
    private static final AbyssConnectionManager CONNECTION_MANAGER = new AbyssConnectionManager();
    private static final com.abysslauncher.essentials.p2p.HostP2PMultiplexer HOST_P2P_MUX =
            new com.abysslauncher.essentials.p2p.HostP2PMultiplexer();
    private static final com.abysslauncher.essentials.p2p.P2PConnectionManager GUEST_P2P_MANAGER =
            new com.abysslauncher.essentials.p2p.P2PConnectionManager();
    private static volatile boolean joinsPaused;
    private static volatile boolean relayOnlyMode;
    private static volatile boolean hostRecoveryRunning;
    private static volatile int configuredMaxPlayers = MAX_FREE_P2P_PLAYERS;
    private static volatile String activeHostedWorldName = "";
    private static volatile String activeHostedAddress = "";
    private static volatile String activeRelaySessionId = "";
    private static volatile int activeLanPort;
    private static final Set<String> INVITED_RECIPIENTS = Collections.synchronizedSet(new HashSet<>());
    private static final java.util.Map<String, String> P2P_GUEST_UID_BY_NAME =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static volatile com.abysslauncher.essentials.p2p.RealtimeSignalingClient activeHostSignaling;
    private static volatile com.abysslauncher.essentials.p2p.DirectP2PHostCoordinator activeHostCoordinator;
    private static volatile java.util.concurrent.ScheduledExecutorService activeHostTicketPoller;

    private WorldHostingHelper() {}

    public static AbyssConnectionManager connectionManager() { return CONNECTION_MANAGER; }
    public static com.abysslauncher.essentials.p2p.HostP2PMultiplexer hostP2pMux() { return HOST_P2P_MUX; }
    public static com.abysslauncher.essentials.p2p.P2PConnectionManager guestP2pManager() { return GUEST_P2P_MANAGER; }

    public static void stopDirectP2pHostResponder() {
        var poller = activeHostTicketPoller;
        activeHostTicketPoller = null;
        if (poller != null) poller.shutdownNow();
        var coord = activeHostCoordinator;
        activeHostCoordinator = null;
        if (coord != null) coord.close();
        var sig = activeHostSignaling;
        activeHostSignaling = null;
        if (sig != null) sig.close();
    }

    /**
     * Starts the host-side Direct P2P Realtime Broadcast listener & ticket poller so invited
     * friends can connect unattended over direct P2P (up to 4 guests / 5 total players).
     */
    public static void startDirectP2pHostResponder(
            PortalSession session,
            String sessionId,
            int lanPort,
            java.util.function.Consumer<String> onStatus
    ) {
        stopDirectP2pHostResponder();
        if (session == null || sessionId == null || sessionId.isBlank() || lanPort <= 0) return;
        HOST_P2P_MUX.setLocalLanPort(lanPort);
        Thread t = new Thread(() -> {
            try {
                PortalApi portalApi = new PortalApi(session);
                WorldHostingApi worldApi = new WorldHostingApi(portalApi);
                var boot = portalApi.get("/api/launcher/bootstrap").get(8, java.util.concurrent.TimeUnit.SECONDS);
                String hostUid = "";
                if (boot != null && boot.isJsonObject() && boot.getAsJsonObject().has("profile")
                        && boot.getAsJsonObject().get("profile").isJsonObject()) {
                    hostUid = jsonString(boot.getAsJsonObject().getAsJsonObject("profile"), "id", "");
                    if (hostUid.isBlank()) hostUid = jsonString(boot.getAsJsonObject().getAsJsonObject("profile"), "uid", "");
                }
                if (hostUid.isBlank()) {
                    if (onStatus != null) onStatus.accept("Direct P2P host listener skipped: profile UID unavailable.");
                    return;
                }
                final String finalHostUid = hostUid;
                var coord = new com.abysslauncher.essentials.p2p.DirectP2PHostCoordinator(sessionId, finalHostUid, HOST_P2P_MUX);
                coord.setTurnCredsSupplier(() -> fetchTurnCredsSync(worldApi, sessionId));
                final boolean useSupabaseRealtime = com.abysslauncher.essentials.p2p.SignalingClient.isSupabaseEdgePortal(session.portalUri());
                final com.abysslauncher.essentials.p2p.SignalingClient httpsSig = new com.abysslauncher.essentials.p2p.SignalingClient(portalApi);
                final com.abysslauncher.essentials.p2p.RealtimeSignalingClient rtSig = useSupabaseRealtime
                        ? new com.abysslauncher.essentials.p2p.RealtimeSignalingClient(
                                session.supabaseBaseUrl(),
                                PortalSession.DEFAULT_SUPABASE_PUBLISHABLE_KEY,
                                session.token(),
                                sessionId,
                                finalHostUid)
                        : null;
                final java.util.Map<String, String> lastGuestSigDigest = new java.util.concurrent.ConcurrentHashMap<>();

                Runnable pollTickets = () -> {
                    if (coord.isClosed() || !sessionId.equals(activeRelaySessionId)) return;
                    worldApi.listHostTickets(sessionId).whenComplete((resp, err) -> {
                        if (err != null) {
                            if (WorldHostingApi.isEndpointMissing(err) || PortalApi.isAuthFailure(err)) {
                                stopDirectP2pHostResponder();
                            }
                            return;
                        }
                        if (resp == null || !resp.isJsonObject() || !resp.getAsJsonObject().has("tickets")
                                || !resp.getAsJsonObject().get("tickets").isJsonArray()) return;
                        for (var el : resp.getAsJsonObject().getAsJsonArray("tickets")) {
                            if (!el.isJsonObject()) continue;
                            var o = el.getAsJsonObject();
                            String jti = jsonString(o, "ticketJti", "");
                            String gUid = jsonString(o, "guestUid", "");
                            String gName = jsonString(o, "guestName", "Friend");
                            String kB64 = jsonString(o, "sessionKeyB64", "");
                            String expIso = jsonString(o, "expiresAt", "");
                            if (jti.isBlank() || gUid.isBlank() || kB64.isBlank()) continue;
                            byte[] key;
                            long expMs;
                            try {
                                key = java.util.Base64.getDecoder().decode(kB64);
                                expMs = expIso.isBlank() ? System.currentTimeMillis() + 300_000L : java.time.Instant.parse(expIso).toEpochMilli();
                            } catch (RuntimeException ignored) {
                                continue;
                            }
                            mapP2pGuest(gName, gUid);
                            coord.registerTicket(jti, gUid, gName, key, expMs);
                            java.util.Arrays.fill(key, (byte) 0);
                        }
                    });
                };

                Runnable pollSignals = () -> {
                    if (useSupabaseRealtime || coord.isClosed() || !sessionId.equals(activeRelaySessionId)) return;
                    httpsSig.fetchPeerCandidates(sessionId).whenComplete((resp, err) -> {
                        if (err != null || resp == null || !resp.isJsonObject()) return;
                        var obj = resp.getAsJsonObject();
                        if (!obj.has("guestCandidates") || !obj.get("guestCandidates").isJsonObject()) return;
                        for (var entry : obj.getAsJsonObject("guestCandidates").entrySet()) {
                            String gUid = entry.getKey();
                            if (gUid == null || gUid.isBlank() || gUid.equals(finalHostUid)) continue;
                            var cands = com.abysslauncher.essentials.p2p.SignalingClient.parseCandidateArray(entry.getValue());
                            if (cands.isEmpty()) continue;
                            String digest = cands.get(0).id() + ":" + cands.size() + ":" + cands.get(0).port();
                            if (digest.equals(lastGuestSigDigest.put(gUid, digest))) continue;
                            var payload = com.abysslauncher.essentials.p2p.SignalingClient.candidatesToSignalPayload(cands);
                            coord.handleSignal(new com.abysslauncher.essentials.p2p.RealtimeSignalingClient.SignalMessage(
                                    "ice_candidate", gUid, payload));
                        }
                    });
                };

                coord.setReplyCandidates((guestUid, cands) -> {
                    if (rtSig != null && rtSig.isConnected()) {
                        rtSig.sendCandidates(cands);
                    } else if (!useSupabaseRealtime) {
                        httpsSig.publishCandidates(sessionId, "host", cands);
                    }
                });
                coord.setOnTicketConsumed(ticket -> {
                    worldApi.ackHostTicket(sessionId, ticket.ticketJti());
                    if (!useSupabaseRealtime) {
                        httpsSig.reportConnectionState(sessionId, "DIRECT_CONNECTED", "DIRECT_P2P");
                    }
                });
                coord.setOnUnknownGuestCandidate(guestUid -> pollTickets.run());
                coord.setOnStatus(onStatus);
                if (rtSig != null) {
                    rtSig.setOnMessage(coord::handleSignal);
                    rtSig.connect().get(6, java.util.concurrent.TimeUnit.SECONDS);
                }

                activeHostCoordinator = coord;
                activeHostSignaling = rtSig;
                var poller = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
                    Thread pt = new Thread(r, "abyss-p2p-ticket-poll");
                    pt.setDaemon(true);
                    return pt;
                });
                activeHostTicketPoller = poller;
                poller.scheduleAtFixedRate(pollTickets, 0, 2, java.util.concurrent.TimeUnit.SECONDS);
                if (!useSupabaseRealtime) {
                    poller.scheduleAtFixedRate(pollSignals, 500, 1500, java.util.concurrent.TimeUnit.MILLISECONDS);
                }
                if (onStatus != null) {
                    onStatus.accept(useSupabaseRealtime
                            ? "Direct P2P listener active (Realtime, 5 max) — invite friends!"
                            : "Direct P2P listener active (Portal HTTPS, 5 max) — invite friends!");
                }
            } catch (Exception ex) {
                stopDirectP2pHostResponder();
                if (onStatus != null) onStatus.accept("Direct P2P listener unavailable: " + messageOf(ex));
            }
        }, "abyss-p2p-host-start");
        t.setDaemon(true);
        t.start();
    }

    public static void mapP2pGuest(String username, String guestUid) {
        if (username != null && !username.isBlank() && guestUid != null && !guestUid.isBlank()) {
            P2P_GUEST_UID_BY_NAME.put(username.trim().toLowerCase(java.util.Locale.ROOT), guestUid.trim());
        }
    }

    public static boolean kickP2pGuest(String guestUid) {
        if (guestUid == null || guestUid.isBlank()) return false;
        P2P_GUEST_UID_BY_NAME.values().removeIf(v -> v.equals(guestUid));
        return HOST_P2P_MUX.kickGuest(guestUid);
    }

    public static boolean isRelayOnlyMode() { return relayOnlyMode; }

    public static void setRelayOnlyMode(boolean enabled) { relayOnlyMode = enabled; }

    public static void registerServerHooks() {
        configuredMaxPlayers = WorldInviteInbox.clampMaxPlayers(EssentialsConfig.get().maxWorldPlayers);

        // BUG-2 fix: Reconnecting to a relayed world fetches a fresh single-use guestToken
        // instead of dialing the dead ephemeral loopback port.
        com.abysslauncher.essentials.net.ServerJoinHelper.setRelayReconnectHandler((mc, inviteId) -> {
            joinRelayInvite(mc, inviteId,
                    com.abysslauncher.essentials.net.ServerJoinHelper.getLastFriendName(),
                    msg -> {
                        if (mc.player != null) mc.player.sendMessage(Text.literal(msg), true);
                    },
                    err -> {
                        if (mc.player != null) mc.player.sendMessage(Text.literal(err), true);
                    });
            return null;
        });

        // BUG-3 fix: Recover host relay tunnel automatically on unexpected disconnect.
        CONNECTION_MANAGER.setOnUnexpectedDisconnect(() -> {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc != null && !activeRelaySessionId.isBlank() && activeLanPort > 0) {
                attemptHostRelayRecovery(mc, activeRelaySessionId, activeLanPort, null);
            }
        });

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayerEntity player = handler.getPlayer();
            if (server.isHost(new net.minecraft.server.PlayerConfigEntry(player.getGameProfile()))) return;
            // BUG-7 fix: When hosting in Abyss Relay mode, block direct non-loopback LAN joins
            // from neighbors on public Wi-Fi (vanilla openToLan binds 0.0.0.0).
            if (relayOnlyMode && !isLoopbackSocketAddress(handler.getConnectionAddress())) {
                handler.disconnect(Text.literal("This world is in Abyss Relay mode. Join via an Abyss invite."));
                return;
            }
            if (joinsPaused) {
                handler.disconnect(Text.literal("Host has temporarily paused new joins."));
                return;
            }
            int limit = getMaxPlayers();
            if (server.getCurrentPlayerCount() > limit) {
                handler.disconnect(Text.literal("World is full (" + limit + "/" + limit + " players)."));
                return;
            }
            notifyHost(server, "Guest joined: " + player.getName().getString()
                    + " (" + server.getCurrentPlayerCount() + "/" + limit + ")");
        });

        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            ServerPlayerEntity player = handler.getPlayer();
            if (server.isHost(new net.minecraft.server.PlayerConfigEntry(player.getGameProfile()))) return;
            notifyHost(server, "Guest left: " + player.getName().getString());
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> cleanupAndRevokeActiveSession());
    }

    private static boolean isLoopbackSocketAddress(java.net.SocketAddress addr) {
        if (addr instanceof java.net.InetSocketAddress inet && inet.getAddress() != null) {
            return inet.getAddress().isLoopbackAddress();
        }
        return false;
    }

    private static void notifyHost(net.minecraft.server.MinecraftServer server, String msg) {
        if (server == null) return;
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
            if (server.isHost(new net.minecraft.server.PlayerConfigEntry(p.getGameProfile()))) {
                p.sendMessage(Text.literal("[Abyss] " + msg), true);
            }
        }
    }

    public static boolean isJoinsPaused() { return joinsPaused; }
    public static void setJoinsPaused(boolean paused) { joinsPaused = paused; }

    public static int getMaxPlayers() { return WorldInviteInbox.clampMaxPlayers(configuredMaxPlayers); }
    public static void setMaxPlayers(int maxPlayers) {
        int clamped = WorldInviteInbox.clampMaxPlayers(maxPlayers);
        configuredMaxPlayers = clamped;
        EssentialsConfig.get().maxWorldPlayers = clamped;
        EssentialsConfig.save();
    }

    public static void trackActiveInvite(String worldName, String address, String recipientUid) {
        if (worldName != null && !worldName.isBlank()) activeHostedWorldName = worldName;
        if (address != null && !address.isBlank()) activeHostedAddress = address;
        if (recipientUid != null && !recipientUid.isBlank()) INVITED_RECIPIENTS.add(recipientUid);
    }

    public static String activeRelaySessionId() {
        return activeRelaySessionId;
    }

    public static void trackActiveRelaySession(String sessionId) {
        trackActiveRelaySession(sessionId, activeLanPort);
    }

    public static void trackActiveRelaySession(String sessionId, int lanPort) {
        activeRelaySessionId = sessionId == null ? "" : sessionId;
        if (lanPort > 0) activeLanPort = lanPort;
    }

    public static int trackedRecipientCount() {
        return INVITED_RECIPIENTS.size();
    }

    /** Shared one-click P2P-first (+ optional free relay fallback) join flow used by Y-key, WorldHostingScreen, and reconnects. */
    public static void joinRelayInvite(
            MinecraftClient client,
            String inviteId,
            String fallbackHostName,
            java.util.function.Consumer<String> onStatus,
            java.util.function.Consumer<String> onError
    ) {
        if (client == null || inviteId == null || inviteId.isBlank()) {
            if (onError != null) onError.accept("Invite ID missing.");
            return;
        }
        var optSession = PortalSession.read();
        if (optSession.isEmpty()) {
            if (onError != null) onError.accept("Sign in required — press [O] or open Abyss Login.");
            return;
        }
        if (onStatus != null) onStatus.accept("Validating invite & connecting...");
        PortalSession session = optSession.get();
        WorldHostingApi api = new WorldHostingApi(new PortalApi(session));
        api.join(inviteId).whenComplete((data, failure) -> client.execute(() -> {
            if (failure != null) {
                if (onError != null) onError.accept(messageOf(failure));
                return;
            }
            if (data == null || !data.isJsonObject()) {
                if (onError != null) onError.accept("Invalid join response from portal.");
                return;
            }
            com.google.gson.JsonObject obj = data.getAsJsonObject();
            String hostName = jsonString(obj, "hostName", fallbackHostName);
            String sid = jsonString(obj, "sessionId", "");
            var relayCreds = WorldHostingApi.parseRelayCredentials(obj, sid, "guestToken");
            com.google.gson.JsonObject p2pObj = obj.has("p2p") && obj.get("p2p").isJsonObject()
                    ? obj.getAsJsonObject("p2p") : null;

            if (p2pObj != null) {
                Thread t = new Thread(() -> {
                    var result = GUEST_P2P_MANAGER.connectGuestWithFallback(
                            () -> establishDirectP2pGuest(session, p2pObj, onStatus),
                            relayCreds
                    );
                    client.execute(() -> {
                        if (result.connected()) {
                            String err = com.abysslauncher.essentials.net.ServerJoinHelper
                                    .joinRelayed(client, hostName, result.localConnectAddress(), inviteId);
                            if (err != null) {
                                GUEST_P2P_MANAGER.close();
                                if (onError != null) onError.accept(err);
                            } else if (onStatus != null) {
                                String label = result.mode() == com.abysslauncher.essentials.p2p.ConnectionDiagnostics.Mode.DIRECT_P2P
                                        ? "Connected via Direct P2P!"
                                        : (result.note() != null && result.note().contains("cloudflare_turn")
                                                ? "Connected via Cloudflare TURN Relay!"
                                                : "Connected via Relay fallback!");
                                onStatus.accept(label);
                            }
                        } else if (onError != null) {
                            onError.accept(result.note() == null || result.note().isBlank()
                                    ? com.abysslauncher.essentials.p2p.P2PConnectionManager.NO_FREE_RELAY_MESSAGE
                                    : result.note());
                        }
                    });
                }, "abyss-p2p-guest-connect");
                t.setDaemon(true);
                t.start();
                return;
            }

            if (relayCreds != null) {
                Thread t = new Thread(() -> {
                    try {
                        var ep = CONNECTION_MANAGER.startGuest(relayCreds);
                        client.execute(() -> {
                            String err = com.abysslauncher.essentials.net.ServerJoinHelper
                                    .joinRelayed(client, hostName, ep.localConnectAddress(), inviteId);
                            if (err != null) {
                                CONNECTION_MANAGER.stop();
                                if (onError != null) onError.accept(err);
                            }
                        });
                    } catch (Exception ex) {
                        client.execute(() -> {
                            if (onError != null) onError.accept("Relay join failed: " + messageOf(ex));
                        });
                    }
                }, "abyss-relay-start-guest");
                t.setDaemon(true);
                t.start();
                return;
            }
            String directAddr = jsonString(obj, "joinAddress", "");
            if (com.abysslauncher.essentials.net.ServerJoinHelper.isValidAddress(directAddr)) {
                String err = com.abysslauncher.essentials.net.ServerJoinHelper.join(client, hostName, directAddr);
                if (err != null && onError != null) onError.accept(err);
            } else if (onError != null) {
                onError.accept(com.abysslauncher.essentials.p2p.P2PConnectionManager.NO_FREE_RELAY_MESSAGE);
            }
        }));
    }

    private static com.abysslauncher.essentials.p2p.MinecraftTcpBridge establishDirectP2pGuest(
            PortalSession session,
            com.google.gson.JsonObject p2pObj,
            java.util.function.Consumer<String> onStatus
    ) throws Exception {
        String sessionId = jsonString(p2pObj, "sessionId", "");
        String ticketJti = jsonString(p2pObj, "ticketJti", "");
        String hostUid = jsonString(p2pObj, "hostUid", "");
        String guestUid = jsonString(p2pObj, "guestUid", "");
        String keyB64 = jsonString(p2pObj, "sessionKeyB64", "");
        if (sessionId.isBlank() || ticketJti.isBlank() || hostUid.isBlank() || guestUid.isBlank() || keyB64.isBlank()) {
            throw new IllegalStateException("ticket_invalid: incomplete P2P ticket");
        }
        byte[] sessionKey;
        try {
            sessionKey = java.util.Base64.getDecoder().decode(keyB64);
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("ticket_invalid: malformed P2P session key");
        }
        if (sessionKey.length < com.abysslauncher.essentials.p2p.PeerIdentityVerifier.MIN_KEY_BYTES) {
            java.util.Arrays.fill(sessionKey, (byte) 0);
            throw new IllegalStateException("ticket_invalid: short P2P session key");
        }

        java.net.DatagramSocket udp = new java.net.DatagramSocket(0);
        com.abysslauncher.essentials.p2p.TurnRelayClient turn = null;
        com.abysslauncher.essentials.p2p.RealtimeSignalingClient sig = null;
        com.abysslauncher.essentials.p2p.SignalingClient httpsSig = null;
        boolean directAttached = false;
        boolean turnAttached = false;
        com.abysslauncher.essentials.p2p.PeerIdentityVerifier.SessionKeys keys = null;
        try {
            long now = System.currentTimeMillis();
            java.util.List<com.abysslauncher.essentials.p2p.IceSessionManager.Candidate> local =
                    new java.util.ArrayList<>(com.abysslauncher.essentials.p2p.IceSessionManager.gatherHostCandidates(udp.getLocalPort(), false, now));
            var srflx = com.abysslauncher.essentials.p2p.IceSessionManager.queryAnyStunSrflx(udp, null, 1500, now);
            if (srflx != null) local.add(srflx);
            boolean symmetric = com.abysslauncher.essentials.p2p.IceSessionManager.detectSymmetricNat(udp, 1200);

            if (onStatus != null) onStatus.accept("Exchanging ICE candidates...");
            final boolean useSupabaseRealtime = com.abysslauncher.essentials.p2p.SignalingClient.isSupabaseEdgePortal(session.portalUri());
            java.util.concurrent.CompletableFuture<com.abysslauncher.essentials.p2p.IceSessionManager.Candidate> hostRelayFuture =
                    new java.util.concurrent.CompletableFuture<>();
            java.util.List<com.abysslauncher.essentials.p2p.IceSessionManager.Candidate> remote;
            if (useSupabaseRealtime) {
                java.util.concurrent.CompletableFuture<java.util.List<com.abysslauncher.essentials.p2p.IceSessionManager.Candidate>> remoteFuture =
                        new java.util.concurrent.CompletableFuture<>();
                sig = new com.abysslauncher.essentials.p2p.RealtimeSignalingClient(
                        session.supabaseBaseUrl(),
                        PortalSession.DEFAULT_SUPABASE_PUBLISHABLE_KEY,
                        session.token(),
                        sessionId,
                        guestUid
                );
                sig.setOnMessage(msg -> {
                    if ("ice_candidate".equals(msg.event()) && hostUid.equals(msg.senderUid())
                            && msg.payload().has("candidates") && msg.payload().get("candidates").isJsonArray()) {
                        var list = com.abysslauncher.essentials.p2p.SignalingClient.parseCandidateArray(msg.payload().get("candidates"));
                        for (var c : list) {
                            if (c.type() == com.abysslauncher.essentials.p2p.IceSessionManager.CandidateType.RELAY) {
                                hostRelayFuture.complete(c);
                                break;
                            }
                        }
                        if (!list.isEmpty()) remoteFuture.complete(list);
                    }
                });
                sig.connect().get(6, java.util.concurrent.TimeUnit.SECONDS);
                sig.sendCandidates(local).get(4, java.util.concurrent.TimeUnit.SECONDS);
                try {
                    remote = remoteFuture.get(7, java.util.concurrent.TimeUnit.SECONDS);
                } catch (java.util.concurrent.TimeoutException tex) {
                    throw new java.io.IOException(symmetric ? "symmetric_nat_no_candidates" : "no_candidates_from_host");
                }
            } else {
                httpsSig = new com.abysslauncher.essentials.p2p.SignalingClient(new PortalApi(session));
                httpsSig.publishCandidates(sessionId, "guest", local).get(6, java.util.concurrent.TimeUnit.SECONDS);
                remote = java.util.List.of();
                long deadline = System.currentTimeMillis() + 10_000L;
                while (System.currentTimeMillis() < deadline) {
                    var resp = httpsSig.fetchPeerCandidates(sessionId).get(5, java.util.concurrent.TimeUnit.SECONDS);
                    if (resp != null && resp.isJsonObject() && resp.getAsJsonObject().has("hostCandidates")) {
                        var list = com.abysslauncher.essentials.p2p.SignalingClient.parseCandidateArray(
                                resp.getAsJsonObject().get("hostCandidates"));
                        for (var c : list) {
                            if (c.type() == com.abysslauncher.essentials.p2p.IceSessionManager.CandidateType.RELAY) {
                                hostRelayFuture.complete(c);
                                break;
                            }
                        }
                        if (!list.isEmpty()) {
                            remote = list;
                            break;
                        }
                    }
                    Thread.sleep(750L);
                }
                if (remote.isEmpty()) {
                    throw new java.io.IOException(symmetric ? "symmetric_nat_no_candidates" : "no_candidates_from_host");
                }
            }

            java.util.List<com.abysslauncher.essentials.p2p.IceSessionManager.Candidate> remoteDirect = new java.util.ArrayList<>();
            com.abysslauncher.essentials.p2p.IceSessionManager.Candidate hostSrflxFallback = null;
            for (var rc : remote) {
                if (rc.type() == com.abysslauncher.essentials.p2p.IceSessionManager.CandidateType.RELAY) {
                    hostRelayFuture.complete(rc);
                } else {
                    remoteDirect.add(rc);
                    if (rc.type() == com.abysslauncher.essentials.p2p.IceSessionManager.CandidateType.SRFLX && hostSrflxFallback == null) {
                        hostSrflxFallback = rc;
                    }
                }
            }

            java.net.InetSocketAddress selected = null;
            var pairs = com.abysslauncher.essentials.p2p.IceSessionManager.buildPairs(local, remoteDirect, false, System.currentTimeMillis());
            if (!pairs.isEmpty()) {
                if (onStatus != null) onStatus.accept("Testing direct P2P path...");
                int checked = 0;
                for (var pair : pairs) {
                    if (checked++ >= 3) break;
                    var target = pair.remote().toSocketAddress();
                    if (com.abysslauncher.essentials.p2p.IceSessionManager.checkConnectivity(udp, target, sessionKey, sessionId, ticketJti, 1800)) {
                        selected = target;
                        break;
                    }
                }
            }

            var verifier = new com.abysslauncher.essentials.p2p.PeerIdentityVerifier(sessionKey, sessionId, ticketJti, hostUid);
            byte[] hNonce = com.abysslauncher.essentials.p2p.IceSessionManager.deriveProbeKey(sessionKey, sessionId, "host-nonce-" + ticketJti);
            byte[] gNonce = com.abysslauncher.essentials.p2p.IceSessionManager.deriveProbeKey(sessionKey, sessionId, "guest-nonce-" + ticketJti);
            keys = verifier.deriveTransportKeys(
                    java.util.Arrays.copyOf(hNonce, com.abysslauncher.essentials.p2p.PeerIdentityVerifier.NONCE_BYTES),
                    java.util.Arrays.copyOf(gNonce, com.abysslauncher.essentials.p2p.PeerIdentityVerifier.NONCE_BYTES)
            );
            verifier.wipe();
            java.util.Arrays.fill(hNonce, (byte) 0);
            java.util.Arrays.fill(gNonce, (byte) 0);

            var diag = GUEST_P2P_MANAGER.diagnostics();
            if (selected != null) {
                var transport = new com.abysslauncher.essentials.p2p.UdpReliableStreamTransport(udp, selected, keys, false, diag);
                directAttached = true;
                var bridge = new com.abysslauncher.essentials.p2p.MinecraftTcpBridge(transport, diag);
                bridge.startGuestListener(10_000);
                if (sig != null) {
                    sig.sendState("DIRECT_CONNECTED", "DIRECT_P2P");
                } else {
                    httpsSig.reportConnectionState(sessionId, "DIRECT_CONNECTED", "DIRECT_P2P");
                }
                return bridge;
            }

            // Direct P2P failed (e.g. Symmetric NAT / CGNAT) — try free Cloudflare Realtime TURN relay!
            com.abysslauncher.essentials.p2p.TurnCredentials turnCreds = null;
            if (p2pObj.has("turn") && p2pObj.get("turn").isJsonObject()) {
                turnCreds = com.abysslauncher.essentials.p2p.TurnCredentials.parseFromJson(p2pObj.getAsJsonObject("turn"));
            }
            if (turnCreds == null || !turnCreds.isValid()) {
                turnCreds = fetchTurnCredsSync(new WorldHostingApi(new PortalApi(session)), sessionId);
            }
            if (turnCreds == null || !turnCreds.isValid()) {
                throw new java.io.IOException(symmetric ? "symmetric_nat_probe_failed" : "probe_timeout");
            }

            if (onStatus != null) onStatus.accept("Direct P2P blocked — connecting via Cloudflare TURN Relay...");
            turn = new com.abysslauncher.essentials.p2p.TurnRelayClient(turnCreds, 3000);
            turn.allocate();
            var guestRelayCand = turn.relayCandidate(System.currentTimeMillis());
            if (guestRelayCand != null) {
                var withRelay = new java.util.ArrayList<>(local);
                withRelay.add(guestRelayCand);
                if (sig != null && sig.isConnected()) {
                    sig.sendCandidates(withRelay).get(4, java.util.concurrent.TimeUnit.SECONDS);
                } else if (httpsSig != null) {
                    httpsSig.publishCandidates(sessionId, "guest", withRelay).get(5, java.util.concurrent.TimeUnit.SECONDS);
                }
            }

            com.abysslauncher.essentials.p2p.IceSessionManager.Candidate hostTargetCand = null;
            if (hostRelayFuture.isDone()) {
                hostTargetCand = hostRelayFuture.getNow(null);
            } else if (sig != null) {
                try {
                    hostTargetCand = hostRelayFuture.get(8, java.util.concurrent.TimeUnit.SECONDS);
                } catch (java.util.concurrent.TimeoutException ignored) {}
            } else if (httpsSig != null) {
                long turnWaitEnd = System.currentTimeMillis() + 8_000L;
                while (System.currentTimeMillis() < turnWaitEnd) {
                    var resp = httpsSig.fetchPeerCandidates(sessionId).get(4, java.util.concurrent.TimeUnit.SECONDS);
                    if (resp != null && resp.isJsonObject() && resp.getAsJsonObject().has("hostCandidates")) {
                        for (var c : com.abysslauncher.essentials.p2p.SignalingClient.parseCandidateArray(
                                resp.getAsJsonObject().get("hostCandidates"))) {
                            if (c.type() == com.abysslauncher.essentials.p2p.IceSessionManager.CandidateType.RELAY) {
                                hostTargetCand = c;
                                break;
                            }
                        }
                        if (hostTargetCand != null) break;
                    }
                    Thread.sleep(600L);
                }
            }
            if (hostTargetCand == null) hostTargetCand = hostSrflxFallback;
            if (hostTargetCand == null) {
                throw new java.io.IOException("turn_no_host_candidate");
            }

            var hostAddr = hostTargetCand.toSocketAddress();
            turn.bindChannel(hostAddr);
            if (!com.abysslauncher.essentials.p2p.IceSessionManager.checkConnectivityOverTurn(
                    turn, hostAddr, sessionKey, sessionId, ticketJti, 5000)) {
                throw new java.io.IOException("turn_probe_timeout");
            }

            diag.setMode(com.abysslauncher.essentials.p2p.ConnectionDiagnostics.Mode.RELAY_CONNECTED);
            diag.recordRelayFallback("cloudflare_turn_relay");
            var transport = new com.abysslauncher.essentials.p2p.UdpReliableStreamTransport(turn.asPacketChannel(), keys, false, diag);
            turnAttached = true;
            var bridge = new com.abysslauncher.essentials.p2p.MinecraftTcpBridge(transport, diag);
            bridge.startGuestListener(10_000);
            if (sig != null) {
                sig.sendState("RELAY_CONNECTED", "CLOUDFLARE_TURN");
            } else if (httpsSig != null) {
                httpsSig.reportConnectionState(sessionId, "RELAY_CONNECTED", "CLOUDFLARE_TURN");
            }
            return bridge;
        } catch (Exception ex) {
            if (!directAttached && udp != null) udp.close();
            if (!turnAttached && turn != null) turn.close();
            if (!directAttached && !turnAttached && keys != null) keys.wipe();
            throw ex;
        } finally {
            if (turnAttached && udp != null) udp.close();
            java.util.Arrays.fill(sessionKey, (byte) 0);
            if (sig != null) sig.close();
        }
    }

    private static com.abysslauncher.essentials.p2p.TurnCredentials fetchTurnCredsSync(WorldHostingApi api, String sessionId) {
        if (api == null || sessionId == null || sessionId.isBlank()) return null;
        try {
            var el = api.fetchTurnCredentials(sessionId).get(6, java.util.concurrent.TimeUnit.SECONDS);
            if (el != null && el.isJsonObject()) {
                return com.abysslauncher.essentials.p2p.TurnCredentials.parseFromJson(el.getAsJsonObject());
            }
        } catch (Exception ignored) {
            // TURN unavailable/unconfigured — fall back to honest error message.
        }
        return null;
    }

    /** Refreshes the hostToken and reopens the outbound relay TLS tunnel with bounded backoff (BUG-3). */
    public static void attemptHostRelayRecovery(
            MinecraftClient client,
            String sessionId,
            int lanPort,
            java.util.function.Consumer<String> onStatus
    ) {
        if (hostRecoveryRunning || sessionId == null || sessionId.isBlank() || lanPort <= 0) return;
        var optSession = PortalSession.read();
        if (optSession.isEmpty()) return;
        hostRecoveryRunning = true;
        CONNECTION_MANAGER.session().transition(
                com.abysslauncher.essentials.connection.ConnectionSessionManager.Phase.RECONNECTING,
                "Refreshing relay tunnel..."
        );
        if (onStatus != null && client != null) client.execute(() -> onStatus.accept("Reconnecting relay tunnel..."));

        Thread t = new Thread(() -> {
            WorldHostingApi api = new WorldHostingApi(new PortalApi(optSession.get()));
            try {
                for (int attempt = 1; attempt <= 3; attempt++) {
                    if (!sessionId.equals(activeRelaySessionId)) return; // Host stopped intentionally.
                    try {
                        var resp = api.refreshHostToken(sessionId).get(12, java.util.concurrent.TimeUnit.SECONDS);
                        if (resp != null && resp.isJsonObject()) {
                            var creds = WorldHostingApi.parseRelayCredentials(resp.getAsJsonObject(), sessionId, "hostToken");
                            if (creds != null) {
                                CONNECTION_MANAGER.startHost(
                                        lanPort,
                                        creds,
                                        () -> api.heartbeat(sessionId),
                                        () -> attemptHostRelayRecovery(client, sessionId, lanPort, onStatus)
                                );
                                if (onStatus != null && client != null) {
                                    client.execute(() -> onStatus.accept("Relay tunnel restored!"));
                                }
                                return;
                            }
                        }
                    } catch (Exception ex) {
                        if (PortalApi.isAuthFailure(ex) || WorldHostingApi.isEndpointMissing(ex)) {
                            CONNECTION_MANAGER.session().fail("Relay reconnect unavailable: " + messageOf(ex));
                            if (onStatus != null && client != null) {
                                client.execute(() -> onStatus.accept("Relay reconnect failed: " + messageOf(ex)));
                            }
                            return;
                        }
                    }
                    try {
                        long backoff = CONNECTION_MANAGER.health().recordFailureAndBackoffMs();
                        Thread.sleep(Math.min(backoff, 10_000L));
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
                CONNECTION_MANAGER.session().fail("Relay reconnect exhausted after 3 attempts.");
                if (onStatus != null && client != null) {
                    client.execute(() -> onStatus.accept("Relay reconnect failed. Click Retry or Stop."));
                }
            } finally {
                hostRecoveryRunning = false;
            }
        }, "abyss-relay-host-recover");
        t.setDaemon(true);
        t.start();
    }

    /** Stops AbyssConnectionManager, wipes temp credentials, and sends best-effort revoke DMs / relay stop. */
    public static void cleanupAndRevokeActiveSession() {
        String worldName = activeHostedWorldName;
        String address = activeHostedAddress;
        String relayId = activeRelaySessionId;
        activeRelaySessionId = "";
        activeLanPort = 0;
        relayOnlyMode = false;
        hostRecoveryRunning = false;
        CONNECTION_MANAGER.stop();
        stopDirectP2pHostResponder();
        HOST_P2P_MUX.close();
        GUEST_P2P_MANAGER.close();
        P2P_GUEST_UID_BY_NAME.clear();
        List<String> recipients;
        synchronized (INVITED_RECIPIENTS) {
            recipients = new ArrayList<>(INVITED_RECIPIENTS);
            INVITED_RECIPIENTS.clear();
        }
        joinsPaused = false;
        activeHostedWorldName = "";
        activeHostedAddress = "";

        if (recipients.isEmpty() && relayId.isBlank()) return;
        PortalSession.read().ifPresent(session -> {
            PortalApi api = new PortalApi(session);
            if (!relayId.isBlank()) {
                new WorldHostingApi(api).stop(relayId);
            }
            if (!address.isBlank() && !recipients.isEmpty()) {
                ChatApi chatApi = new ChatApi(api);
                String revokeMsg = WorldInviteInbox.formatRevokeMessage(worldName, address);
                for (String uid : recipients) {
                    chatApi.send(uid, revokeMsg);
                }
            }
        });
    }

    public static LocalWorldSnapshot inspect(MinecraftClient client) {
        if (client == null || !client.isIntegratedServerRunning()) {
            return LocalWorldSnapshot.none(getMaxPlayers());
        }
        IntegratedServer server = client.getServer();
        if (server == null) {
            return LocalWorldSnapshot.none(getMaxPlayers());
        }
        String name = server.getSaveProperties().getLevelName();
        GameMode mode = server.getDefaultGameMode();
        boolean open = server.isRemote();
        int port = open ? server.getServerPort() : 0;
        int players = server.getCurrentPlayerCount();
        int maxPlayers = getMaxPlayers();
        return new LocalWorldSnapshot(true, name == null ? "World" : name, mode, open, port, players, maxPlayers, joinsPaused);
    }

    public static List<ConnectedGuest> getConnectedGuests(MinecraftClient client) {
        List<ConnectedGuest> list = new ArrayList<>();
        if (client == null || !client.isIntegratedServerRunning() || client.getServer() == null) return list;
        IntegratedServer server = client.getServer();
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            if (server.isHost(new net.minecraft.server.PlayerConfigEntry(player.getGameProfile()))) continue;
            list.add(new ConnectedGuest(player.getUuid(), player.getName().getString()));
        }
        return list;
    }

    public static boolean kickGuest(MinecraftClient client, UUID uuid, String reason) {
        if (client == null || !client.isIntegratedServerRunning() || client.getServer() == null || uuid == null) return false;
        IntegratedServer server = client.getServer();
        ServerPlayerEntity target = server.getPlayerManager().getPlayer(uuid);
        if (target == null || server.isHost(new net.minecraft.server.PlayerConfigEntry(target.getGameProfile()))) return false;
        String mappedUid = P2P_GUEST_UID_BY_NAME.remove(target.getName().getString().trim().toLowerCase(java.util.Locale.ROOT));
        if (mappedUid != null) HOST_P2P_MUX.kickGuest(mappedUid);
        target.networkHandler.disconnect(Text.literal(reason == null || reason.isBlank() ? "Removed from world by host." : reason));
        return true;
    }

    public static boolean kickGuestByName(MinecraftClient client, String username, String reason) {
        if (client == null || !client.isIntegratedServerRunning() || client.getServer() == null
                || username == null || username.isBlank()) return false;
        String mappedUid = P2P_GUEST_UID_BY_NAME.remove(username.trim().toLowerCase(java.util.Locale.ROOT));
        boolean p2pKicked = mappedUid != null && HOST_P2P_MUX.kickGuest(mappedUid);
        IntegratedServer server = client.getServer();
        ServerPlayerEntity target = server.getPlayerManager().getPlayer(username.trim());
        if (target == null || server.isHost(new net.minecraft.server.PlayerConfigEntry(target.getGameProfile()))) return p2pKicked;
        target.networkHandler.disconnect(Text.literal(reason == null || reason.isBlank() ? "Removed from world by host." : reason));
        return true;
    }

    private static String jsonString(com.google.gson.JsonObject obj, String key, String fallback) {
        try { return obj != null && obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsString().trim() : fallback; }
        catch (RuntimeException ignored) { return fallback; }
    }

    private static String messageOf(Throwable t) {
        Throwable cur = t;
        while (cur.getCause() != null) cur = cur.getCause();
        return cur.getMessage() == null ? "Connection failed." : cur.getMessage();
    }

    public static OpenResult openLocalWorld(MinecraftClient client, GameMode mode, boolean allowCheats) {
        if (client == null || !client.isIntegratedServerRunning() || client.getServer() == null) {
            return new OpenResult(false, 0, "Load a singleplayer world first.");
        }
        IntegratedServer server = client.getServer();
        if (server.isRemote()) {
            return new OpenResult(true, server.getServerPort(), null);
        }
        int port = NetworkUtils.findLocalPort();
        if (port <= 0) {
            return new OpenResult(false, 0, "Could not allocate a free local port.");
        }
        boolean ok = server.openToLan(mode == null ? server.getDefaultGameMode() : mode, allowCheats, port);
        if (!ok) {
            return new OpenResult(false, 0, "Minecraft failed to open the world to LAN.");
        }
        joinsPaused = false;
        return new OpenResult(true, port, null);
    }

    public record LocalWorldSnapshot(
            boolean inSingleplayer,
            String worldName,
            GameMode gameMode,
            boolean lanOpen,
            int lanPort,
            int playerCount,
            int maxPlayers,
            boolean joinsPaused
    ) {
        static LocalWorldSnapshot none(int maxPlayers) {
            return new LocalWorldSnapshot(false, "", GameMode.SURVIVAL, false, 0, 0, maxPlayers, false);
        }
    }

    public record ConnectedGuest(UUID uuid, String name) {}
    public record OpenResult(boolean ok, int port, String error) {}
}
