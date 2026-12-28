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
}
