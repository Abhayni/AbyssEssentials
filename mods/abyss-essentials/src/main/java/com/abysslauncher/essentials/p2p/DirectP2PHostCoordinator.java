package com.abysslauncher.essentials.p2p;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Pure Java 21 host-side Direct P2P signaling & per-ticket handshake coordinator.
 *
 * Bridges incoming guest ICE candidates (from {@link RealtimeSignalingClient}) with
 * host-authenticated single-use tickets fetched over HTTPS from {@code /api/world-share/tickets},
 * derives matching directional AES-256-GCM keys via {@link PeerIdentityVerifier}, verifies
 * direct connectivity via HMAC-SHA256 ICE probes, and attaches each guest to {@link HostP2PMultiplexer}.
 *
 * Handles candidate-before-ticket and ticket-before-candidate arrival orders without races.
 */
public final class DirectP2PHostCoordinator implements AutoCloseable {
    public static final long BUFFERED_CANDIDATE_TTL_MS = 15_000L;
    private static final int MAX_BUFFERED_GUESTS = 8;

    public record PendingTicket(
            String ticketJti,
            String guestUid,
            String guestName,
            byte[] sessionKey,
            long expiresAtMs
    ) {
        public void wipe() {
            if (sessionKey != null) Arrays.fill(sessionKey, (byte) 0);
        }
    }

    private record BufferedCandidates(List<IceSessionManager.Candidate> candidates, long expiresAtMs) {}

    private final String sessionId;
    private final String hostUid;
    private final HostP2PMultiplexer mux;
    private final boolean useStun;
    private final boolean allowLoopback;
    private final int probeTimeoutMs;
    private final Map<String, PendingTicket> pendingTickets = new ConcurrentHashMap<>();
    private final Map<String, BufferedCandidates> bufferedCandidates = new ConcurrentHashMap<>();
    private final Set<String> inFlightGuests = ConcurrentHashMap.newKeySet();
    private final Map<String, java.util.concurrent.CompletableFuture<IceSessionManager.Candidate>> pendingRelayByGuest =
            new ConcurrentHashMap<>();
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final ExecutorService workers = Executors.newFixedThreadPool(HostP2PMultiplexer.MAX_GUESTS, r -> {
        Thread t = new Thread(r, "abyss-p2p-host-handshake");
        t.setDaemon(true);
        return t;
    });

    private volatile BiConsumer<String, List<IceSessionManager.Candidate>> replyCandidates;
    private volatile Consumer<PendingTicket> onTicketConsumed;
    private volatile Consumer<String> onUnknownGuestCandidate;
    private volatile Consumer<String> onStatus;
    private volatile java.util.function.Supplier<TurnCredentials> turnCredsSupplier;

    public DirectP2PHostCoordinator(String sessionId, String hostUid, HostP2PMultiplexer mux) {
        this(sessionId, hostUid, mux, true, false, 1800);
    }

    public DirectP2PHostCoordinator(
            String sessionId,
            String hostUid,
            HostP2PMultiplexer mux,
            boolean useStun,
            boolean allowLoopback,
            int probeTimeoutMs
    ) {
        if (sessionId == null || sessionId.isBlank() || hostUid == null || hostUid.isBlank() || mux == null) {
            throw new IllegalArgumentException("sessionId, hostUid, and mux are required.");
        }
        this.sessionId = sessionId.trim();
        this.hostUid = hostUid.trim();
        this.mux = mux;
        this.useStun = useStun;
        this.allowLoopback = allowLoopback;
        this.probeTimeoutMs = Math.max(250, probeTimeoutMs);
    }

    public String sessionId() { return sessionId; }
    public String hostUid() { return hostUid; }
    public boolean isClosed() { return closed.get(); }
    public int pendingTicketCount() { return pendingTickets.size(); }

    public void setReplyCandidates(BiConsumer<String, List<IceSessionManager.Candidate>> listener) {
        this.replyCandidates = listener;
    }

    public void setOnTicketConsumed(Consumer<PendingTicket> listener) {
        this.onTicketConsumed = listener;
    }

    public void setOnUnknownGuestCandidate(Consumer<String> listener) {
        this.onUnknownGuestCandidate = listener;
    }

    public void setOnStatus(Consumer<String> listener) {
        this.onStatus = listener;
    }

    public void setTurnCredsSupplier(java.util.function.Supplier<TurnCredentials> supplier) {
        this.turnCredsSupplier = supplier;
    }

    /** Registers a host-authenticated guest ticket fetched from the backend HTTPS API. */
    public void registerTicket(String ticketJti, String guestUid, String guestName, byte[] sessionKey, long expiresAtMs) {
        if (closed.get() || ticketJti == null || ticketJti.isBlank() || guestUid == null || guestUid.isBlank()) return;
        if (guestUid.equals(hostUid)) return;
        if (sessionKey == null || sessionKey.length < PeerIdentityVerifier.MIN_KEY_BYTES) return;
        long now = System.currentTimeMillis();
        if (expiresAtMs <= now) return;

        PendingTicket next = new PendingTicket(ticketJti.trim(), guestUid.trim(),
                guestName == null || guestName.isBlank() ? "Friend" : guestName.trim(),
                sessionKey.clone(), expiresAtMs);
        PendingTicket prev = pendingTickets.put(next.guestUid(), next);
        if (prev != null) prev.wipe();

        // If the guest's candidates arrived before the ticket poll completed, start handshake immediately.
        BufferedCandidates waiting = bufferedCandidates.remove(next.guestUid());
        if (waiting != null && waiting.expiresAtMs() > now && !waiting.candidates().isEmpty()) {
            maybeStartHandshake(next.guestUid(), waiting.candidates());
        }
    }

    /** Handles a validated incoming Phoenix Broadcast message from RealtimeSignalingClient. */
    public void handleSignal(RealtimeSignalingClient.SignalMessage msg) {
        if (closed.get() || msg == null || msg.senderUid() == null || msg.senderUid().equals(hostUid)) return;
        sweepExpired();
        String guestUid = msg.senderUid().trim();
        if ("cancel".equals(msg.event())) {
            bufferedCandidates.remove(guestUid);
            PendingTicket removed = pendingTickets.remove(guestUid);
            if (removed != null) removed.wipe();
            var rf = pendingRelayByGuest.remove(guestUid);
            if (rf != null) rf.cancel(true);
            return;
        }
        if (!"ice_candidate".equals(msg.event()) || msg.payload() == null
                || !msg.payload().has("candidates") || !msg.payload().get("candidates").isJsonArray()) {
            return;
        }

        List<IceSessionManager.Candidate> remote = parseCandidates(msg.payload());
        if (remote.isEmpty()) return;

        // Always wake an in-flight TURN fallback waiting for the guest's RELAY candidate.
        for (var c : remote) {
            if (c.type() == IceSessionManager.CandidateType.RELAY) {
                var rf = pendingRelayByGuest.computeIfAbsent(guestUid, k -> new java.util.concurrent.CompletableFuture<>());
                rf.complete(c);
                break;
            }
        }
        if (inFlightGuests.contains(guestUid)) {
            return;
        }

        PendingTicket ticket = pendingTickets.get(guestUid);
        if (ticket == null || ticket.expiresAtMs() <= System.currentTimeMillis()) {
            if (ticket != null && pendingTickets.remove(guestUid, ticket)) ticket.wipe();
            if (bufferedCandidates.size() < MAX_BUFFERED_GUESTS) {
                bufferedCandidates.put(guestUid, new BufferedCandidates(remote, System.currentTimeMillis() + BUFFERED_CANDIDATE_TTL_MS));
            }
            Consumer<String> cb = onUnknownGuestCandidate;
            if (cb != null) cb.accept(guestUid);
            return;
        }
        maybeStartHandshake(guestUid, remote);
    }

    private void maybeStartHandshake(String guestUid, List<IceSessionManager.Candidate> remote) {
        if (closed.get() || !inFlightGuests.add(guestUid)) return;
        PendingTicket ticket = pendingTickets.remove(guestUid);
        if (ticket == null || ticket.expiresAtMs() <= System.currentTimeMillis()) {
            inFlightGuests.remove(guestUid);
            if (ticket != null) ticket.wipe();
            return;
        }
        workers.submit(() -> runHandshake(ticket, remote));
    }

    private void runHandshake(PendingTicket ticket, List<IceSessionManager.Candidate> remote) {
        DatagramSocket udp = null;
        TurnRelayClient turn = null;
        byte[] keyCopy = ticket.sessionKey().clone();
        byte[] hNonce = null;
        byte[] gNonce = null;
        PeerIdentityVerifier verifier = null;
        PeerIdentityVerifier.SessionKeys keys = null;
        boolean attached = false;
        boolean turnAttached = false;
        try {
            long now = System.currentTimeMillis();
            udp = new DatagramSocket(0, allowLoopback ? java.net.InetAddress.getLoopbackAddress() : null);
            List<IceSessionManager.Candidate> local = new ArrayList<>();
            if (allowLoopback) {
                long prio = IceSessionManager.computePriority(IceSessionManager.CandidateType.HOST, 65535, 1);
                local.add(new IceSessionManager.Candidate(
                        "h-127.0.0.1-" + udp.getLocalPort(),
                        IceSessionManager.CandidateType.HOST,
                        "127.0.0.1",
                        udp.getLocalPort(),
                        prio,
                        now + IceSessionManager.CANDIDATE_TTL_MS
                ));
            } else {
                local.addAll(IceSessionManager.gatherHostCandidates(udp.getLocalPort(), false, now));
            }
            if (useStun) {
                var srflx = IceSessionManager.queryAnyStunSrflx(udp, null, 1500, now);
                if (srflx != null) local.add(srflx);
            }

            List<IceSessionManager.Candidate> remoteDirect = new ArrayList<>();
            IceSessionManager.Candidate remoteSrflxFallback = null;
            for (var rc : remote) {
                if (rc.type() == IceSessionManager.CandidateType.RELAY) {
                    var rf = pendingRelayByGuest.computeIfAbsent(ticket.guestUid(),
                            k -> new java.util.concurrent.CompletableFuture<>());
                    rf.complete(rc);
                } else {
                    remoteDirect.add(rc);
                    if (rc.type() == IceSessionManager.CandidateType.SRFLX && remoteSrflxFallback == null) {
                        remoteSrflxFallback = rc;
                    }
                }
            }

            BiConsumer<String, List<IceSessionManager.Candidate>> reply = replyCandidates;
            if (reply != null && !local.isEmpty()) reply.accept(ticket.guestUid(), local);

            InetSocketAddress selected = null;
            if (!local.isEmpty() && !remoteDirect.isEmpty()) {
                List<IceSessionManager.CandidatePair> pairs =
                        IceSessionManager.buildPairs(local, remoteDirect, true, System.currentTimeMillis());
                int checked = 0;
                for (var pair : pairs) {
                    if (checked++ >= 3) break;
                    InetSocketAddress target = pair.remote().toSocketAddress();
                    if (IceSessionManager.checkConnectivity(udp, target, keyCopy, sessionId, ticket.ticketJti(), probeTimeoutMs)) {
                        selected = target;
                        break;
                    }
                }
            }

            verifier = new PeerIdentityVerifier(keyCopy, sessionId, ticket.ticketJti(), ticket.guestUid());
            hNonce = IceSessionManager.deriveProbeKey(keyCopy, sessionId, "host-nonce-" + ticket.ticketJti());
            gNonce = IceSessionManager.deriveProbeKey(keyCopy, sessionId, "guest-nonce-" + ticket.ticketJti());
            keys = verifier.deriveTransportKeys(
                    Arrays.copyOf(hNonce, PeerIdentityVerifier.NONCE_BYTES),
                    Arrays.copyOf(gNonce, PeerIdentityVerifier.NONCE_BYTES)
            );

            if (selected != null) {
                mux.attachGuest(ticket.guestUid(), udp, selected, keys, 10_000);
                attached = true;
                Consumer<PendingTicket> consumed = onTicketConsumed;
                if (consumed != null) consumed.accept(ticket);
                emitStatus("Guest connected via Direct P2P: " + ticket.guestName());
                return;
            }

            // Direct P2P unavailable — attempt free Cloudflare Realtime TURN fallback if configured.
            var supplier = turnCredsSupplier;
            TurnCredentials turnCreds = supplier != null ? supplier.get() : null;
            if (turnCreds == null || !turnCreds.isValid()) {
                emitStatus("Direct P2P probe timed out for " + ticket.guestName() + " (TURN not configured).");
                return;
            }

            emitStatus("Direct P2P blocked — connecting " + ticket.guestName() + " via Cloudflare TURN Relay...");
            turn = new TurnRelayClient(turnCreds, 3000);
            turn.allocate();
            IceSessionManager.Candidate hostRelayCand = turn.relayCandidate(System.currentTimeMillis());
            if (hostRelayCand != null && reply != null) {
                List<IceSessionManager.Candidate> withRelay = new ArrayList<>(local);
                withRelay.add(hostRelayCand);
                reply.accept(ticket.guestUid(), withRelay);
            }

            var rf = pendingRelayByGuest.computeIfAbsent(ticket.guestUid(),
                    k -> new java.util.concurrent.CompletableFuture<>());
            IceSessionManager.Candidate peerTargetCand = null;
            try {
                peerTargetCand = rf.get(Math.max(5000, probeTimeoutMs * 3L), java.util.concurrent.TimeUnit.MILLISECONDS);
            } catch (java.util.concurrent.TimeoutException | InterruptedException | java.util.concurrent.ExecutionException ignored) {
                if (Thread.currentThread().isInterrupted()) Thread.currentThread().interrupt();
            }
            if (peerTargetCand == null) peerTargetCand = remoteSrflxFallback;
            if (peerTargetCand == null) {
                emitStatus("TURN fallback failed for " + ticket.guestName() + ": no relay/srflx candidate.");
                return;
            }

            InetSocketAddress peerAddr = peerTargetCand.toSocketAddress();
            turn.bindChannel(peerAddr);
            int turnProbeMs = Math.max(4000, probeTimeoutMs * 2);
            if (!IceSessionManager.checkConnectivityOverTurn(turn, peerAddr, keyCopy, sessionId, ticket.ticketJti(), turnProbeMs)) {
                emitStatus("TURN relay probe timed out for " + ticket.guestName() + ".");
                return;
            }

            mux.attachGuest(ticket.guestUid(), turn.asPacketChannel(), keys, 10_000,
                    ConnectionDiagnostics.Mode.RELAY_CONNECTED);
            turnAttached = true;
            Consumer<PendingTicket> consumed = onTicketConsumed;
            if (consumed != null) consumed.accept(ticket);
            emitStatus("Guest connected via Cloudflare TURN Relay: " + ticket.guestName());
        } catch (IOException | RuntimeException ex) {
            emitStatus("P2P/TURN handshake failed for " + ticket.guestName() + ".");
        } finally {
            if (!attached && udp != null) {
                try { udp.close(); } catch (RuntimeException ignored) {}
            }
            if (!turnAttached && turn != null) {
                try { turn.close(); } catch (RuntimeException ignored) {}
            }
            if (!attached && !turnAttached && keys != null) {
                keys.wipe();
            }
            if (verifier != null) verifier.wipe();
            if (hNonce != null) Arrays.fill(hNonce, (byte) 0);
            if (gNonce != null) Arrays.fill(gNonce, (byte) 0);
            Arrays.fill(keyCopy, (byte) 0);
            ticket.wipe();
            pendingRelayByGuest.remove(ticket.guestUid());
            inFlightGuests.remove(ticket.guestUid());
        }
    }

    private void sweepExpired() {
        long now = System.currentTimeMillis();
        bufferedCandidates.entrySet().removeIf(e -> e.getValue().expiresAtMs() <= now);
        for (var entry : new ArrayList<>(pendingTickets.entrySet())) {
            if (entry.getValue().expiresAtMs() <= now && pendingTickets.remove(entry.getKey(), entry.getValue())) {
                entry.getValue().wipe();
            }
        }
    }

    private void emitStatus(String message) {
        Consumer<String> cb = onStatus;
        if (cb != null && message != null) cb.accept(message);
    }

    static List<IceSessionManager.Candidate> parseCandidates(JsonObject payload) {
        List<IceSessionManager.Candidate> out = new ArrayList<>();
        if (payload == null || !payload.has("candidates") || !payload.get("candidates").isJsonArray()) return out;
        long now = System.currentTimeMillis();
        for (JsonElement el : payload.getAsJsonArray("candidates")) {
            if (!el.isJsonObject()) continue;
            JsonObject o = el.getAsJsonObject();
            if (!o.has("port") || o.get("port").isJsonNull()) continue;
            try {
                String id = o.has("id") && !o.get("id").isJsonNull() ? o.get("id").getAsString() : "";
                String type = o.has("type") && !o.get("type").isJsonNull()
                        ? o.get("type").getAsString().toUpperCase(Locale.ROOT) : "HOST";
                String ip = o.has("ip") && !o.get("ip").isJsonNull() ? o.get("ip").getAsString() : "";
                int port = o.get("port").getAsInt();
                long prio = o.has("priority") && !o.get("priority").isJsonNull() ? o.get("priority").getAsLong() : 0L;
                long exp = o.has("expiresAtMs") && !o.get("expiresAtMs").isJsonNull()
                        ? o.get("expiresAtMs").getAsLong() : now + IceSessionManager.CANDIDATE_TTL_MS;
                out.add(new IceSessionManager.Candidate(id, IceSessionManager.CandidateType.valueOf(type), ip, port, prio, exp));
            } catch (RuntimeException ignored) {}
        }
        return IceSessionManager.sanitizeCandidates(out, now);
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        for (var entry : new ArrayList<>(pendingTickets.entrySet())) {
            if (pendingTickets.remove(entry.getKey(), entry.getValue())) {
                entry.getValue().wipe();
            }
        }
        for (var rf : pendingRelayByGuest.values()) {
            rf.cancel(true);
        }
        pendingRelayByGuest.clear();
        bufferedCandidates.clear();
        inFlightGuests.clear();
        workers.shutdownNow();
    }
}
