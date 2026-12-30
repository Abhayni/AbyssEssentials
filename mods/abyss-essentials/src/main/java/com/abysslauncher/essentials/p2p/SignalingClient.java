package com.abysslauncher.essentials.p2p;

import com.abysslauncher.essentials.api.PortalApi;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Authenticated HTTPS signaling client for P2P ICE candidate exchange & state events.
 * Sends metadata/candidates ONLY via the portal backend — NEVER Minecraft gameplay packets.
 */
public final class SignalingClient {
    private final PortalApi api;
    private final Gson gson = new Gson();

    public SignalingClient(PortalApi api) {
        this.api = api;
    }

    public CompletableFuture<JsonElement> publishCandidates(String sessionId, String role, List<IceSessionManager.Candidate> candidates) {
        JsonObject body = new JsonObject();
        body.addProperty("sessionId", sessionId);
        body.addProperty("role", role);
        JsonArray arr = new JsonArray();
        List<IceSessionManager.Candidate> safe = IceSessionManager.sanitizeCandidates(candidates, System.currentTimeMillis());
        for (IceSessionManager.Candidate c : safe) {
            JsonObject o = new JsonObject();
            o.addProperty("id", c.id());
            o.addProperty("type", c.type().name().toLowerCase());
            o.addProperty("ip", c.ip());
            o.addProperty("port", c.port());
            o.addProperty("priority", c.priority());
            o.addProperty("expiresAtMs", c.expiresAtMs());
            arr.add(o);
        }
        body.add("candidates", arr);
        return api.post("/api/world-share/signal/candidates", gson.toJson(body));
    }

    public CompletableFuture<JsonElement> fetchPeerCandidates(String sessionId) {
        return api.get("/api/world-share/signal?sessionId=" + java.net.URLEncoder.encode(sessionId, java.nio.charset.StandardCharsets.UTF_8));
    }

    public CompletableFuture<JsonElement> reportConnectionState(String sessionId, String state, String mode) {
        JsonObject body = new JsonObject();
        body.addProperty("sessionId", sessionId);
        body.addProperty("state", state);
        body.addProperty("mode", mode);
        return api.post("/api/world-share/signal/state", gson.toJson(body));
    }

    /** Returns true when the portal URI is a Supabase Edge Function URL supporting Supabase Realtime Broadcast. */
    public static boolean isSupabaseEdgePortal(java.net.URI portalUri) {
        return portalUri != null
                && portalUri.getPath() != null
                && portalUri.getPath().startsWith("/functions/v1");
    }

    /** Parses a JSON array of ICE candidates returned by {@code GET /api/world-share/signal}. */
    public static List<IceSessionManager.Candidate> parseCandidateArray(JsonElement el) {
        List<IceSessionManager.Candidate> list = new java.util.ArrayList<>();
        if (el == null || !el.isJsonArray()) return list;
        long now = System.currentTimeMillis();
        for (JsonElement item : el.getAsJsonArray()) {
            if (!item.isJsonObject()) continue;
            JsonObject o = item.getAsJsonObject();
            if (!o.has("port") || o.get("port").isJsonNull()) continue;
            try {
                String id = o.has("id") && !o.get("id").isJsonNull() ? o.get("id").getAsString() : "";
                String typeRaw = o.has("type") && !o.get("type").isJsonNull() ? o.get("type").getAsString() : "host";
                String ip = o.has("ip") && !o.get("ip").isJsonNull() ? o.get("ip").getAsString() : "";
                int port = o.get("port").getAsInt();
                long prio = o.has("priority") && !o.get("priority").isJsonNull() ? o.get("priority").getAsLong() : 0L;
                long exp = o.has("expiresAtMs") && !o.get("expiresAtMs").isJsonNull() ? o.get("expiresAtMs").getAsLong() : now + 60_000L;
                if (!ip.isBlank() && port > 0 && port <= 65535 && exp > now) {
                    list.add(new IceSessionManager.Candidate(
                            id,
                            IceSessionManager.CandidateType.valueOf(typeRaw.toUpperCase(java.util.Locale.ROOT)),
                            ip,
                            port,
                            prio,
                            exp
                    ));
                }
            } catch (RuntimeException ignored) {}
        }
        return list;
    }

    /** Converts a list of candidates into the exact JSON payload expected by DirectP2PHostCoordinator. */
    public static JsonObject candidatesToSignalPayload(List<IceSessionManager.Candidate> candidates) {
        JsonObject payload = new JsonObject();
        JsonArray arr = new JsonArray();
        for (IceSessionManager.Candidate c : candidates) {
            JsonObject o = new JsonObject();
            o.addProperty("id", c.id());
            o.addProperty("type", c.type().name().toLowerCase(java.util.Locale.ROOT));
            o.addProperty("ip", c.ip());
            o.addProperty("port", c.port());
            o.addProperty("priority", c.priority());
            o.addProperty("expiresAtMs", c.expiresAtMs());
            arr.add(o);
        }
        payload.add("candidates", arr);
        return payload;
    }
}
