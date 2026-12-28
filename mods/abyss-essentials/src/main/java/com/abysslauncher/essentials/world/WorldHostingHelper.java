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
    private static final AbyssConnectionManager CONNECTION_MANAGER = new AbyssConnectionManager();
    private static final com.abysslauncher.essentials.connection.WorldShareStateMachine STATE_MACHINE =
            new com.abysslauncher.essentials.connection.WorldShareStateMachine();
    private static volatile boolean joinsPaused;
    private static volatile boolean relayOnlyMode;
    private static volatile boolean hostRecoveryRunning;
    private static volatile int configuredMaxPlayers = WorldInviteInbox.DEFAULT_MAX_PLAYERS;
    private static volatile String activeHostedWorldName = "";
    private static volatile String activeHostedAddress = "";
    private static volatile String activeRelaySessionId = "";
    private static volatile int activeLanPort;
    private static final Set<String> INVITED_RECIPIENTS = Collections.synchronizedSet(new HashSet<>());

    private WorldHostingHelper() {}

    public static AbyssConnectionManager connectionManager() { return CONNECTION_MANAGER; }

    public static com.abysslauncher.essentials.connection.WorldShareStateMachine stateMachine() { return STATE_MACHINE; }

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
            if (server.isHost(player.getGameProfile())) return;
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
            if (server.isHost(player.getGameProfile())) return;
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
            if (server.isHost(p.getGameProfile())) {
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

    /** Shared one-click relay join flow used by Y-key, WorldHostingScreen, and reconnects. */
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
            if (onError != null) onError.accept("Sign in through Abyss Launcher first.");
            return;
        }
        if (!STATE_MACHINE.tryBeginGuestJoin("Validating invite & connecting...")) {
            if (onError != null) onError.accept("A join attempt is already in progress.");
            return;
        }
        if (onStatus != null) onStatus.accept("Validating invite & connecting...");
        WorldHostingApi api = new WorldHostingApi(new PortalApi(optSession.get()));
        api.join(inviteId).whenComplete((data, failure) -> client.execute(() -> {
            if (failure != null) {
                STATE_MACHINE.fail("JOIN_FAILED", messageOf(failure));
                if (onError != null) onError.accept(messageOf(failure));
                return;
            }
            if (data == null || !data.isJsonObject()) {
                STATE_MACHINE.fail("INVALID_RESPONSE", "Invalid join response from portal.");
                if (onError != null) onError.accept("Invalid join response from portal.");
                return;
            }
            com.google.gson.JsonObject obj = data.getAsJsonObject();
            String hostName = jsonString(obj, "hostName", fallbackHostName);
            String sid = jsonString(obj, "sessionId", "");
            STATE_MACHINE.setSessionId(sid);
            STATE_MACHINE.transition(
                    com.abysslauncher.essentials.connection.WorldShareStateMachine.State.CONNECTING,
                    "Connecting to relay...");
            var creds = WorldHostingApi.parseRelayCredentials(obj, sid, "guestToken");
            if (creds != null) {
                Thread t = new Thread(() -> {
                    try {
                        var ep = CONNECTION_MANAGER.startGuest(creds);
                        client.execute(() -> {
                            String err = com.abysslauncher.essentials.net.ServerJoinHelper
                                    .joinRelayed(client, hostName, ep.localConnectAddress(), inviteId);
                            if (err != null) {
                                CONNECTION_MANAGER.stop();
                                STATE_MACHINE.fail("MC_CONNECT_FAILED", err);
                                if (onError != null) onError.accept(err);
                            } else {
                                STATE_MACHINE.transition(
                                        com.abysslauncher.essentials.connection.WorldShareStateMachine.State.CONNECTED,
                                        "Connected via Abyss Relay");
                            }
                        });
                    } catch (Exception ex) {
                        client.execute(() -> {
                            STATE_MACHINE.fail("RELAY_JOIN_FAILED", messageOf(ex));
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
                if (err != null) {
                    STATE_MACHINE.fail("DIRECT_JOIN_FAILED", err);
                    if (onError != null) onError.accept(err);
                } else {
                    STATE_MACHINE.transition(
                            com.abysslauncher.essentials.connection.WorldShareStateMachine.State.CONNECTED,
                            "Connected");
                }
            } else {
                STATE_MACHINE.fail("MISSING_ENDPOINT", "Server did not return relay or direct connection details.");
                if (onError != null) {
                    onError.accept("Server did not return relay or direct connection details.");
                }
            }
        }));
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
        STATE_MACHINE.cancel();
        CONNECTION_MANAGER.stop();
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
                WorldHostingApi whApi = new WorldHostingApi(api);
                whApi.revokeAll(relayId).whenComplete((r, e) -> whApi.stop(relayId));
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
            if (server.isHost(player.getGameProfile())) continue;
            list.add(new ConnectedGuest(player.getUuid(), player.getName().getString()));
        }
        return list;
    }

    public static boolean kickGuest(MinecraftClient client, UUID uuid, String reason) {
        if (client == null || !client.isIntegratedServerRunning() || client.getServer() == null || uuid == null) return false;
        IntegratedServer server = client.getServer();
        ServerPlayerEntity target = server.getPlayerManager().getPlayer(uuid);
        if (target == null || server.isHost(target.getGameProfile())) return false;
        target.networkHandler.disconnect(Text.literal(reason == null || reason.isBlank() ? "Removed from world by host." : reason));
        return true;
    }

    public static boolean kickGuestByName(MinecraftClient client, String username, String reason) {
        if (client == null || !client.isIntegratedServerRunning() || client.getServer() == null
                || username == null || username.isBlank()) return false;
        IntegratedServer server = client.getServer();
        ServerPlayerEntity target = server.getPlayerManager().getPlayer(username.trim());
        if (target == null || server.isHost(target.getGameProfile())) return false;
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
