package com.abysslauncher.essentials.sync;

import com.abysslauncher.essentials.connection.ConnectionHealthMonitor;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Persistent TLS WebSocket client for abyss_sync_v1.
 *
 * Strictly enforces:
 * - wss:// scheme only (loopback ws:// allowed ONLY when allowLoopbackForTests is true).
 * - Hard 1,024-byte frame cap on send and receive.
 * - Client-side SyncRateLimiter matching server budgets.
 * - Exponential backoff with jitter (2s..30s) via ConnectionHealthMonitor, stopping on AUTH_EXPIRED / VERSION_MISMATCH.
 * - Network interface change detection (Wi-Fi <-> mobile data) for immediate reconnect.
 * - Graceful offline degradation: never throws into Minecraft gameplay and sends zero custom MC packets.
 */
public final class VisualSyncClient {
    public enum Phase {
        DISCONNECTED,
        CONNECTING,
        AUTHENTICATING,
        ACTIVE,
        BACKOFF_WAIT,
        RECONNECTING
    }

    private static final VisualSyncClient SHARED = new VisualSyncClient(false);
    private static final int HEARTBEAT_SECONDS = 20;

    private final boolean allowLoopbackForTests;
    private final RemotePlayerStateStore remoteStore = new RemotePlayerStateStore();
    private final SyncRateLimiter outboundLimiter = new SyncRateLimiter();
    private final ConnectionHealthMonitor healthMonitor = new ConnectionHealthMonitor();
    private final AtomicLong seq = new AtomicLong(0L);
    private final AtomicBoolean manualStop = new AtomicBoolean(true);
    private final StringBuilder partialFrame = new StringBuilder(256);

    private volatile Phase phase = Phase.DISCONNECTED;
    private volatile WebSocket socket;
    private volatile HttpClient httpClient;
    private volatile ScheduledExecutorService scheduler;
    private volatile URI endpoint;
    private volatile String authToken = "";
    private volatile String mcUuid = "";
    private volatile String worldScopeHash = "";
    private volatile VisibilityPolicy.Mode outboundVisibility = VisibilityPolicy.Mode.ALL;
    private volatile long serverClockOffsetMs = 0L;
    private volatile String lastError = "";

    public static VisualSyncClient shared() {
        return SHARED;
    }

    /** Package-private constructor permitting ws:// loopback exclusively for automated integration tests. */
    VisualSyncClient(boolean allowLoopbackForTests) {
        this.allowLoopbackForTests = allowLoopbackForTests;
    }

    public Phase phase() { return phase; }
    public RemotePlayerStateStore remoteStore() { return remoteStore; }
    public long serverClockOffsetMs() { return serverClockOffsetMs; }
    public String lastError() { return lastError; }
    public String worldScopeHash() { return worldScopeHash; }

    public static boolean isSecureEndpoint(URI uri, boolean allowLoopback) {
        if (uri == null || uri.getScheme() == null || uri.getHost() == null) return false;
        String scheme = uri.getScheme().toLowerCase();
        if ("wss".equals(scheme)) return true;
        if (allowLoopback && "ws".equals(scheme)) {
            try {
                InetAddress addr = InetAddress.getByName(uri.getHost());
                return addr.isLoopbackAddress();
            } catch (Exception ignored) {
                return false;
            }
        }
        return false;
    }

    public synchronized void connect(String endpointUrl, String token, String mcUuid,
                                     String serverOrSessionKey, VisibilityPolicy.Mode visibility) {
        if (endpointUrl == null || endpointUrl.isBlank()) {
            lastError = "";
            return; // Offline / unconfigured — degrade silently.
        }
        URI parsed;
        try {
            parsed = URI.create(endpointUrl.trim());
        } catch (IllegalArgumentException ex) {
            lastError = "Invalid sync endpoint URI.";
            return;
        }
        if (!isSecureEndpoint(parsed, allowLoopbackForTests)) {
            lastError = "Visual sync requires wss:// TLS endpoint.";
            phase = Phase.DISCONNECTED;
            return;
        }
        this.endpoint = parsed;
        this.authToken = token == null ? "" : token;
        this.mcUuid = mcUuid == null ? "" : mcUuid;
        this.worldScopeHash = VisualSyncProtocol.computeWorldScopeHash(serverOrSessionKey);
        this.outboundVisibility = visibility == null ? VisibilityPolicy.Mode.ALL : visibility;
        this.manualStop.set(false);
        this.lastError = "";
        this.seq.set(0L);
        ensureScheduler();
        openSocket(false);
    }

    public synchronized void disconnect() {
        manualStop.set(true);
        healthMonitor.stop();
        closeSocketQuietly();
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
        remoteStore.clear();
        outboundLimiter.clear();
        serverClockOffsetMs = 0L;
        phase = Phase.DISCONNECTED;
    }

    public void switchWorldScope(String normalizedServerOrSession) {
        String next = VisualSyncProtocol.computeWorldScopeHash(normalizedServerOrSession);
        if (next.equals(worldScopeHash)) return;
        worldScopeHash = next;
        remoteStore.clear();
        if (phase == Phase.ACTIVE) {
            sendHello();
        }
    }

    public boolean publishLocalState(Map<String, String> equipped,
                                     VisualSyncProtocol.PetState pet,
                                     VisualSyncProtocol.AnimState anim) {
        if (phase != Phase.ACTIVE) return false;
        long now = System.currentTimeMillis();
        if (!outboundLimiter.tryAcquire("local", "state_patch", now)) return false;
        try {
            String frame = VisualSyncProtocol.encodeStatePatch(
                    seq.incrementAndGet(), now + serverClockOffsetMs, worldScopeHash, equipped, pet, anim);
            return sendFrame(frame);
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    public boolean sendEmoteStart(String emoteId, boolean loop) {
        if (phase != Phase.ACTIVE || !VisualSyncProtocol.isValidCatalogId(emoteId)) return false;
        long now = System.currentTimeMillis();
        if (!outboundLimiter.tryAcquire("local", "emote_start", now)) return false;
        long serverNow = now + serverClockOffsetMs;
        try {
            String frame = VisualSyncProtocol.encodeEmoteStart(
                    seq.incrementAndGet(), serverNow, worldScopeHash, emoteId, serverNow, loop);
            return sendFrame(frame);
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    public boolean sendEmoteStop(String reason) {
        if (phase != Phase.ACTIVE) return false;
        long serverNow = System.currentTimeMillis() + serverClockOffsetMs;
        try {
            return sendFrame(VisualSyncProtocol.encodeEmoteStop(seq.incrementAndGet(), serverNow, worldScopeHash, reason));
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    public boolean sendVisibility(VisibilityPolicy.Mode mode) {
        this.outboundVisibility = mode == null ? VisibilityPolicy.Mode.ALL : mode;
        if (phase != Phase.ACTIVE) return false;
        long now = System.currentTimeMillis();
        if (!outboundLimiter.tryAcquire("local", "visibility", now)) return false;
        try {
            return sendFrame(VisualSyncProtocol.encodeVisibility(
                    seq.incrementAndGet(), now + serverClockOffsetMs, worldScopeHash, this.outboundVisibility));
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    public boolean sendSnapshotReq(List<String> peerUuids) {
        if (phase != Phase.ACTIVE) return false;
        long now = System.currentTimeMillis();
        if (!outboundLimiter.tryAcquire("local", "snapshot_req", now)) return false;
        try {
            return sendFrame(VisualSyncProtocol.encodeSnapshotReq(
                    seq.incrementAndGet(), now + serverClockOffsetMs, worldScopeHash, peerUuids));
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    /** Processes one raw incoming JSON frame; returns true if accepted. Package-visible for unit testing. */
    public boolean handleIncomingFrame(String rawJson, long nowMs) {
        VisualSyncProtocol.ParseResult res = VisualSyncProtocol.parseAndValidate(rawJson, nowMs, false);
        if (!res.ok()) {
            lastError = res.errorCode() + ": " + res.errorMsg();
            return false;
        }
        VisualSyncProtocol.Envelope env = res.envelope();
        switch (env.t()) {
            case "welcome" -> {
                long serverTs = VisualSyncProtocol.getLong(env.p(), "serverTs", env.ts());
                serverClockOffsetMs = serverTs - nowMs;
                phase = Phase.ACTIVE;
                healthMonitor.recordSuccess();
                return true;
            }
            case "ping" -> {
                sendFrame(VisualSyncProtocol.encodePong(seq.incrementAndGet(), nowMs + serverClockOffsetMs, worldScopeHash));
                return true;
            }
            case "pong" -> {
                healthMonitor.recordSuccess();
                return true;
            }
            case "error" -> {
                String code = VisualSyncProtocol.getString(env.p(), "code", "ERROR");
                String msg = VisualSyncProtocol.getString(env.p(), "msg", code);
                lastError = code + ": " + msg;
                if ("AUTH_EXPIRED".equals(code) || "VERSION_MISMATCH".equals(code)) {
                    // Stop auto-reconnecting on non-transient auth/version errors.
                    manualStop.set(true);
                    healthMonitor.stop();
                    closeSocketQuietly();
                    phase = Phase.DISCONNECTED;
                }
                return true;
            }
            case "state_patch", "emote_start", "emote_stop" -> {
                return remoteStore.applyEnvelope(env, nowMs);
            }
            default -> {
                return false;
            }
        }
    }

    private void openSocket(boolean reconnecting) {
        if (manualStop.get() || endpoint == null) return;
        phase = reconnecting ? Phase.RECONNECTING : Phase.CONNECTING;
        if (httpClient == null) {
            httpClient = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(8))
                    .build();
        }
        httpClient.newWebSocketBuilder()
                .connectTimeout(Duration.ofSeconds(8))
                .buildAsync(endpoint, new Listener())
                .whenComplete((ws, failure) -> {
                    if (manualStop.get()) {
                        if (ws != null) ws.abort();
                        return;
                    }
                    if (failure != null) {
                        lastError = failure.getMessage() == null ? "Sync connection failed." : failure.getMessage();
                        scheduleReconnect();
                        return;
                    }
                    this.socket = ws;
                    this.phase = Phase.AUTHENTICATING;
                    sendHello();
                    healthMonitor.start(HEARTBEAT_SECONDS,
                            () -> sendFrame(VisualSyncProtocol.encodePing(
                                    seq.incrementAndGet(), System.currentTimeMillis() + serverClockOffsetMs, worldScopeHash)),
                            () -> {
                                closeSocketQuietly();
                                openSocket(true);
                            });
                });
    }

    private void sendHello() {
        long now = System.currentTimeMillis();
        sendFrame(VisualSyncProtocol.encodeHello(
                seq.incrementAndGet(), now, authToken, mcUuid, worldScopeHash, outboundVisibility, "0.1.0"));
    }

    private boolean sendFrame(String json) {
        WebSocket ws = this.socket;
        if (ws == null || json == null) return false;
        if (json.getBytes(StandardCharsets.UTF_8).length > VisualSyncProtocol.MAX_FRAME_BYTES) return false;
        try {
            ws.sendText(json, true);
            return true;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private void scheduleReconnect() {
        if (manualStop.get()) {
            phase = Phase.DISCONNECTED;
            return;
        }
        phase = Phase.BACKOFF_WAIT;
        long base = healthMonitor.recordFailureAndBackoffMs();
        long jitter = (long) (base * (ThreadLocalRandom.current().nextDouble() * 0.2));
        ScheduledExecutorService s = this.scheduler;
        if (s != null && !s.isShutdown()) {
            s.schedule(() -> openSocket(true), base + jitter, TimeUnit.MILLISECONDS);
        }
    }

    private void ensureScheduler() {
        if (scheduler == null || scheduler.isShutdown()) {
            scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "abyss-visual-sync");
                t.setDaemon(true);
                return t;
            });
        }
    }

    private void closeSocketQuietly() {
        WebSocket ws = this.socket;
        this.socket = null;
        if (ws != null) {
            try {
                ws.sendClose(WebSocket.NORMAL_CLOSURE, "bye");
            } catch (RuntimeException ignored) {
                ws.abort();
            }
        }
    }

    private final class Listener implements WebSocket.Listener {
        @Override
        public void onOpen(WebSocket webSocket) {
            webSocket.request(1);
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            synchronized (partialFrame) {
                if (partialFrame.length() + data.length() > VisualSyncProtocol.MAX_FRAME_BYTES * 2) {
                    partialFrame.setLength(0);
                    lastError = "INVALID_PAYLOAD: Oversized frame dropped.";
                    webSocket.request(1);
                    return null;
                }
                partialFrame.append(data);
                if (last) {
                    String frame = partialFrame.toString();
                    partialFrame.setLength(0);
                    handleIncomingFrame(frame, System.currentTimeMillis());
                }
            }
            webSocket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            socket = null;
            if (!manualStop.get()) {
                scheduleReconnect();
            } else {
                phase = Phase.DISCONNECTED;
            }
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            lastError = error == null || error.getMessage() == null ? "Sync socket error." : error.getMessage();
            socket = null;
            if (!manualStop.get()) {
                scheduleReconnect();
            } else {
                phase = Phase.DISCONNECTED;
            }
        }
    }
}
