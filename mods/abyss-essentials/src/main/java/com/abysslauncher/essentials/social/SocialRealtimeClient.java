package com.abysslauncher.essentials.social;

import com.abysslauncher.essentials.api.PortalApi;
import com.abysslauncher.essentials.auth.PortalSession;
import com.abysslauncher.essentials.connection.ConnectionHealthMonitor;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Authenticated HTTPS Server-Sent Events (SSE) realtime client for Phase 8.
 * Features:
 * - Last-Event-ID replay on reconnect for missed-event recovery.
 * - Jittered exponential backoff (2s..30s) via ConnectionHealthMonitor.
 * - Stops auto-reconnect on HTTP 401 (AUTH_EXPIRED) or HTTP 404 (ENDPOINT_MISSING).
 * - Adaptive fallback polling interval: slower when SSE is CONNECTED, faster when disconnected.
 */
public final class SocialRealtimeClient {
    public enum State { DISCONNECTED, CONNECTING, CONNECTED, BACKOFF_WAIT, UNAVAILABLE }

    private static final long POLL_CONNECTED_MS = 60_000L;
    private static final long POLL_DISCONNECTED_MS = 18_000L;
    private static final SocialRealtimeClient SHARED = new SocialRealtimeClient();

    private final ConnectionHealthMonitor healthMonitor = new ConnectionHealthMonitor();
    private final AtomicBoolean stopped = new AtomicBoolean(true);
    private final AtomicLong lastEventId = new AtomicLong(0L);
    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    private volatile State state = State.DISCONNECTED;
    private volatile ScheduledExecutorService scheduler;
    private volatile Consumer<SocialModels.SocialEvent> eventHandler;
    private volatile PortalSession session;
    private volatile String lastError = "";

    public static SocialRealtimeClient shared() { return SHARED; }

    public State state() { return state; }
    public String lastError() { return lastError; }
    public long lastEventId() { return lastEventId.get(); }

    /** Adaptive fallback polling interval in ms (never just shortens polling blindly). */
    public long recommendedPollIntervalMs() {
        return state == State.CONNECTED ? POLL_CONNECTED_MS : POLL_DISCONNECTED_MS;
    }

    public synchronized void start(PortalSession session, Consumer<SocialModels.SocialEvent> onEvent) {
        if (session == null || onEvent == null) return;
        this.session = session;
        this.eventHandler = onEvent;
        if (!stopped.compareAndSet(true, false)) return;
        this.lastError = "";
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "abyss-social-sse");
            t.setDaemon(true);
            return t;
        });
        healthMonitor.start(30L, () -> {}, () -> {
            if (!stopped.get() && state != State.CONNECTED && state != State.UNAVAILABLE) {
                scheduleConnect(250L);
            }
        });
        scheduleConnect(0L);
    }

    public synchronized void stop() {
        stopped.set(true);
        healthMonitor.stop();
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
        state = State.DISCONNECTED;
    }

    /** Parses a single SSE JSON event block; exposed for unit testing. */
    public SocialModels.SocialEvent parseEventBlock(String idLine, String eventLine, String dataLine) {
        if (dataLine == null || dataLine.isBlank()) return null;
        try {
            JsonObject root = JsonParser.parseString(dataLine).getAsJsonObject();
            long id = SocialModels.longVal(root, "id", 0L);
            if (id <= 0L && idLine != null && !idLine.isBlank()) {
                id = Long.parseLong(idLine.trim());
            }
            String type = SocialModels.str(root, "type", eventLine == null ? "" : eventLine.trim());
            long ts = SocialModels.longVal(root, "ts", System.currentTimeMillis());
            JsonObject data = root.has("data") && root.get("data").isJsonObject()
                    ? root.getAsJsonObject("data") : new JsonObject();
            if (type.isBlank() || id <= 0L) return null;
            if (id <= lastEventId.get()) return null; // Duplicate guard
            lastEventId.set(id);
            return new SocialModels.SocialEvent(id, type, ts, data);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private void scheduleConnect(long delayMs) {
        ScheduledExecutorService s = this.scheduler;
        if (stopped.get() || s == null || s.isShutdown()) return;
        s.schedule(this::runStream, Math.max(0L, delayMs), TimeUnit.MILLISECONDS);
    }

    private void runStream() {
        if (stopped.get() || session == null) return;
        URI uri;
        try {
            uri = PortalApi.validateAndResolve(session.portalUri(), "/api/realtime/stream");
        } catch (RuntimeException ex) {
            state = State.DISCONNECTED;
            lastError = "Invalid realtime URI.";
            return;
        }
        state = State.CONNECTING;
        HttpRequest.Builder req = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofMinutes(5))
                .header("Accept", "text/event-stream")
                .header("Authorization", "Bearer " + session.token());
        if (lastEventId.get() > 0L) {
            req.header("Last-Event-ID", String.valueOf(lastEventId.get()));
        }
        try {
            HttpResponse<java.io.InputStream> res = client.send(req.build(), HttpResponse.BodyHandlers.ofInputStream());
            int code = res.statusCode();
            if (code == 401) {
                lastError = "Session expired.";
                state = State.DISCONNECTED;
                stop();
                return;
            }
            if (code == 404 || code == 405 || code == 501) {
                lastError = "Realtime endpoint not deployed yet (using fallback polling).";
                state = State.UNAVAILABLE;
                return;
            }
            if (code != 200) {
                lastError = "Realtime HTTP " + code;
                scheduleBackoff();
                return;
            }
            state = State.CONNECTED;
            healthMonitor.recordSuccess();
            lastError = "";

            try (BufferedReader reader = new BufferedReader(new InputStreamReader(res.body(), StandardCharsets.UTF_8))) {
                String line;
                String idLine = "";
                String eventLine = "";
                StringBuilder dataBuf = new StringBuilder();
                while (!stopped.get() && (line = reader.readLine()) != null) {
                    if (line.startsWith(":")) continue; // Comment / keepalive
                    if (line.isEmpty()) {
                        if (dataBuf.length() > 0) {
                            var evt = parseEventBlock(idLine, eventLine, dataBuf.toString());
                            if (evt != null && eventHandler != null) eventHandler.accept(evt);
                        }
                        idLine = "";
                        eventLine = "";
                        dataBuf.setLength(0);
                    } else if (line.startsWith("id:")) {
                        idLine = line.substring(3).trim();
                    } else if (line.startsWith("event:")) {
                        eventLine = line.substring(6).trim();
                    } else if (line.startsWith("data:") && dataBuf.length() < 16_384) {
                        dataBuf.append(line.substring(5).trim());
                    }
                }
            }
            if (!stopped.get()) scheduleBackoff();
        } catch (Exception ex) {
            if (!stopped.get()) {
                lastError = "Realtime disconnected.";
                scheduleBackoff();
            }
        }
    }

    private void scheduleBackoff() {
        if (stopped.get()) return;
        state = State.BACKOFF_WAIT;
        long base = healthMonitor.recordFailureAndBackoffMs();
        long jitter = (long) (base * (ThreadLocalRandom.current().nextDouble() * 0.2));
        scheduleConnect(base + jitter);
    }
}
