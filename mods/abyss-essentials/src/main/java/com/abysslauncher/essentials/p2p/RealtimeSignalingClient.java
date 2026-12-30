package com.abysslauncher.essentials.p2p;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Pure Java 21 Supabase Realtime Broadcast signaling client (zero external deps, zero DB tables).
 *
 * Carries ONLY ephemeral authenticated WebRTC/ICE signaling events on private channel
 * {@code abyss-p2p:<sessionId>}: offer, answer, ice_candidate, cancel, state.
 * STRICT RULE: Never transmits Minecraft gameplay TCP packets through Supabase.
 */
public final class RealtimeSignalingClient implements AutoCloseable {
    public static final int MAX_SIGNAL_BYTES = 8192;
    public static final Set<String> ALLOWED_EVENTS = Set.of(
            "offer", "answer", "ice_candidate", "cancel", "state"
    );

    private static final Gson GSON = new Gson();
    private final URI wsUri;
    private final String accessToken;
    private final String sessionId;
    private final String topic;
    private final String selfUid;
    private final AtomicInteger refSeq = new AtomicInteger(1);
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final StringBuilder partialText = new StringBuilder();
    private volatile HttpClient httpClient;
    private volatile WebSocket webSocket;
    private volatile Consumer<SignalMessage> onMessage;
    private volatile Consumer<Throwable> onError;

    public record SignalMessage(String event, String senderUid, JsonObject payload) {}

    public RealtimeSignalingClient(String supabaseHttpsUrl, String publishableKey,
                                   String accessToken, String sessionId, String selfUid) {
        this.wsUri = deriveWebSocketUri(supabaseHttpsUrl, publishableKey);
        if (accessToken == null || accessToken.isBlank()) {
            throw new IllegalArgumentException("accessToken is required for Realtime signaling.");
        }
        if (sessionId == null || sessionId.isBlank() || sessionId.contains(":") || sessionId.length() > 80) {
            throw new IllegalArgumentException("Invalid signaling sessionId.");
        }
        if (selfUid == null || selfUid.isBlank()) {
            throw new IllegalArgumentException("selfUid is required.");
        }
        this.accessToken = accessToken.trim();
        this.sessionId = sessionId.trim();
        this.topic = "realtime:abyss-p2p:" + this.sessionId;
        this.selfUid = selfUid.trim();
    }

    public String topic() { return topic; }
    public String sessionId() { return sessionId; }
    public boolean isConnected() { return webSocket != null && !closed.get(); }

    public void setOnMessage(Consumer<SignalMessage> listener) { this.onMessage = listener; }
    public void setOnError(Consumer<Throwable> listener) { this.onError = listener; }

    /** Validates HTTPS Supabase base URL and converts it to a WSS Realtime endpoint (no JWT in URL). */
    public static URI deriveWebSocketUri(String supabaseHttpsUrl, String publishableKey) {
        if (supabaseHttpsUrl == null || supabaseHttpsUrl.isBlank()) {
            throw new IllegalArgumentException("Supabase URL is required.");
        }
        if (publishableKey == null || publishableKey.isBlank()) {
            throw new IllegalArgumentException("Supabase publishable key is required.");
        }
        URI base = URI.create(supabaseHttpsUrl.trim().replaceAll("/+$", ""));
        if (!"https".equalsIgnoreCase(base.getScheme()) || base.getHost() == null || base.getHost().isBlank()) {
            throw new IllegalArgumentException("Realtime signaling requires an HTTPS Supabase URL.");
        }
        String keyParam = URLEncoder.encode(publishableKey.trim(), StandardCharsets.UTF_8);
        return URI.create("wss://" + base.getHost()
                + (base.getPort() > 0 ? ":" + base.getPort() : "")
                + "/realtime/v1/websocket?apikey=" + keyParam + "&vsn=1.0.0");
    }

    public static boolean isAllowedEvent(String event) {
        return event != null && ALLOWED_EVENTS.contains(event);
    }

    /** Builds a Phoenix v1 {@code phx_join} frame for a private Broadcast channel carrying the JWT in TLS payload. */
    public static String buildPhoenixJoinFrame(String topic, String accessToken, int ref) {
        JsonObject config = new JsonObject();
        JsonObject broadcast = new JsonObject();
        broadcast.addProperty("self", false);
        broadcast.addProperty("ack", true);
        config.add("broadcast", broadcast);
        config.addProperty("private", true);

        JsonObject payload = new JsonObject();
        payload.add("config", config);
        payload.addProperty("access_token", accessToken);

        JsonObject frame = new JsonObject();
        frame.addProperty("topic", topic);
        frame.addProperty("event", "phx_join");
        frame.add("payload", payload);
        frame.addProperty("ref", String.valueOf(ref));
        return GSON.toJson(frame);
    }

    /** Builds a bounded Phoenix Broadcast frame after rejecting forbidden events & oversized payloads. */
    public static String buildBroadcastFrame(String topic, String event, String senderUid, JsonObject body, int ref) {
        if (!isAllowedEvent(event)) {
            throw new IllegalArgumentException("Forbidden signaling event: " + event);
        }
        JsonObject inner = body == null ? new JsonObject() : body.deepCopy();
        inner.addProperty("senderUid", senderUid);

        JsonObject payload = new JsonObject();
        payload.addProperty("type", "broadcast");
        payload.addProperty("event", event);
        payload.add("payload", inner);

        JsonObject frame = new JsonObject();
        frame.addProperty("topic", topic);
        frame.addProperty("event", "broadcast");
        frame.add("payload", payload);
        frame.addProperty("ref", String.valueOf(ref));

        String json = GSON.toJson(frame);
        if (json.getBytes(StandardCharsets.UTF_8).length > MAX_SIGNAL_BYTES) {
            throw new IllegalArgumentException("Signaling frame exceeds " + MAX_SIGNAL_BYTES + " bytes limit.");
        }
        return json;
    }

    /** Parses and strictly validates an incoming Phoenix Broadcast frame; drops gameplay/spoofed/oversized frames. */
    public static SignalMessage parseBroadcastFrame(String expectedTopic, String rawJson, String selfUid) {
        if (rawJson == null || rawJson.isBlank()) return null;
        if (rawJson.getBytes(StandardCharsets.UTF_8).length > MAX_SIGNAL_BYTES) return null;
        try {
            JsonObject root = JsonParser.parseString(rawJson).getAsJsonObject();
            String topic = root.has("topic") && !root.get("topic").isJsonNull() ? root.get("topic").getAsString() : "";
            if (!expectedTopic.equals(topic)) return null;
            String phoenixEvent = root.has("event") && !root.get("event").isJsonNull() ? root.get("event").getAsString() : "";
            if (!"broadcast".equals(phoenixEvent)) return null;
            if (!root.has("payload") || !root.get("payload").isJsonObject()) return null;

            JsonObject outer = root.getAsJsonObject("payload");
            String sigEvent = outer.has("event") && !outer.get("event").isJsonNull() ? outer.get("event").getAsString() : "";
            if (!isAllowedEvent(sigEvent)) return null;
            if (!outer.has("payload") || !outer.get("payload").isJsonObject()) return null;

            JsonObject inner = outer.getAsJsonObject("payload");
            String senderUid = inner.has("senderUid") && !inner.get("senderUid").isJsonNull()
                    ? inner.get("senderUid").getAsString().trim() : "";
            if (senderUid.isEmpty() || senderUid.equals(selfUid)) return null;

            // Enforce candidate sanitization for ice_candidate events
            if ("ice_candidate".equals(sigEvent) && inner.has("candidates") && inner.get("candidates").isJsonArray()) {
                List<IceSessionManager.Candidate> raw = new ArrayList<>();
                long now = System.currentTimeMillis();
                for (JsonElement el : inner.getAsJsonArray("candidates")) {
                    if (!el.isJsonObject()) continue;
                    JsonObject o = el.getAsJsonObject();
                    try {
                        String id = o.has("id") ? o.get("id").getAsString() : "";
                        String typeStr = o.has("type") ? o.get("type").getAsString().toUpperCase(java.util.Locale.ROOT) : "HOST";
                        IceSessionManager.CandidateType type = IceSessionManager.CandidateType.valueOf(typeStr);
                        String ip = o.has("ip") ? o.get("ip").getAsString() : "";
                        int port = o.has("port") ? o.get("port").getAsInt() : 0;
                        long prio = o.has("priority") ? o.get("priority").getAsLong() : 0L;
                        long exp = o.has("expiresAtMs") ? o.get("expiresAtMs").getAsLong() : (now + IceSessionManager.CANDIDATE_TTL_MS);
                        raw.add(new IceSessionManager.Candidate(id, type, ip, port, prio, exp));
                    } catch (RuntimeException ignored) {}
                }
                JsonArray clean = new JsonArray();
                for (IceSessionManager.Candidate c : IceSessionManager.sanitizeCandidates(raw, now)) {
                    JsonObject co = new JsonObject();
                    co.addProperty("id", c.id());
                    co.addProperty("type", c.type().name().toLowerCase(java.util.Locale.ROOT));
                    co.addProperty("ip", c.ip());
                    co.addProperty("port", c.port());
                    co.addProperty("priority", c.priority());
                    co.addProperty("expiresAtMs", c.expiresAtMs());
                    clean.add(co);
                }
                inner.add("candidates", clean);
            }
            return new SignalMessage(sigEvent, senderUid, inner);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    public CompletableFuture<Void> connect() {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(8))
                .build();
        this.httpClient = client;
        return client.newWebSocketBuilder()
                .connectTimeout(Duration.ofSeconds(8))
                .buildAsync(wsUri, new WebSocket.Listener() {
                    @Override
                    public void onOpen(WebSocket ws) {
                        webSocket = ws;
                        ws.request(1);
                    }

                    @Override
                    public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
                        partialText.append(data);
                        if (partialText.length() > MAX_SIGNAL_BYTES * 2) {
                            partialText.setLength(0);
                        } else if (last) {
                            String full = partialText.toString();
                            partialText.setLength(0);
                            SignalMessage msg = parseBroadcastFrame(topic, full, selfUid);
                            Consumer<SignalMessage> cb = onMessage;
                            if (msg != null && cb != null) cb.accept(msg);
                        }
                        ws.request(1);
                        return null;
                    }

                    @Override
                    public void onError(WebSocket ws, Throwable error) {
                        Consumer<Throwable> cb = onError;
                        if (cb != null) cb.accept(error);
                    }
                })
                .thenCompose(ws -> {
                    String joinFrame = buildPhoenixJoinFrame(topic, accessToken, refSeq.getAndIncrement());
                    return ws.sendText(joinFrame, true).thenApply(ignored -> null);
                });
    }

    public CompletableFuture<Void> sendSignal(String event, JsonObject payload) {
        WebSocket ws = webSocket;
        if (ws == null || closed.get()) {
            return CompletableFuture.failedFuture(new IllegalStateException("Signaling WebSocket is not connected."));
        }
        String frame = buildBroadcastFrame(topic, event, selfUid, payload, refSeq.getAndIncrement());
        return ws.sendText(frame, true).thenApply(ignored -> null);
    }

    public CompletableFuture<Void> sendCandidates(List<IceSessionManager.Candidate> candidates) {
        JsonObject body = new JsonObject();
        JsonArray arr = new JsonArray();
        for (IceSessionManager.Candidate c : IceSessionManager.sanitizeCandidates(candidates, System.currentTimeMillis())) {
            JsonObject o = new JsonObject();
            o.addProperty("id", c.id());
            o.addProperty("type", c.type().name().toLowerCase(java.util.Locale.ROOT));
            o.addProperty("ip", c.ip());
            o.addProperty("port", c.port());
            o.addProperty("priority", c.priority());
            o.addProperty("expiresAtMs", c.expiresAtMs());
            arr.add(o);
        }
        body.add("candidates", arr);
        return sendSignal("ice_candidate", body);
    }

    public CompletableFuture<Void> sendCancel(String reason) {
        JsonObject body = new JsonObject();
        body.addProperty("reason", reason == null ? "cancelled" : reason);
        return sendSignal("cancel", body);
    }

    public CompletableFuture<Void> sendState(String stateName, String mode) {
        JsonObject body = new JsonObject();
        body.addProperty("state", stateName == null ? "" : stateName);
        body.addProperty("mode", mode == null ? "" : mode);
        return sendSignal("state", body);
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        WebSocket ws = webSocket;
        webSocket = null;
        if (ws != null) {
            try {
                ws.sendClose(WebSocket.NORMAL_CLOSURE, "bye");
            } catch (RuntimeException ignored) {}
        }
        HttpClient client = httpClient;
        httpClient = null;
        if (client != null) {
            try {
                try { client.getClass().getMethod("shutdown").invoke(client); } catch (ReflectiveOperationException ignored) {}
            } catch (RuntimeException ignored) {}
        }
    }
}
