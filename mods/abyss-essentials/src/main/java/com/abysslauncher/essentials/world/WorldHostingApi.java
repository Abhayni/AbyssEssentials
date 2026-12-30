package com.abysslauncher.essentials.world;

import com.abysslauncher.essentials.api.PortalApi;
import com.abysslauncher.essentials.connection.ConnectionProvider;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.concurrent.CompletableFuture;

/**
 * REST client for relay-backed World Hosting sessions on the configured HTTPS portal.
 * Supports 3 permission scopes, configurable player limits, pause, revoke, heartbeat, join, and kick.
 */
public final class WorldHostingApi {
    private final PortalApi api;
    private final Gson gson = new Gson();

    public WorldHostingApi(PortalApi api) {
        this.api = api;
    }

    public CompletableFuture<JsonElement> health() {
        return api.get("/api/world-share/health");
    }

    public CompletableFuture<JsonElement> getStatus() {
        return api.get("/api/world-share");
    }

    public CompletableFuture<JsonElement> createSession(
            String worldName, String mcVersion, int lanPort, String privacy, boolean allowCheats, String gameMode, int maxPlayers) {
        JsonObject body = new JsonObject();
        body.addProperty("worldName", WorldInviteInbox.sanitizeWorldName(worldName));
        body.addProperty("mcVersion", mcVersion);
        body.addProperty("lanPort", lanPort);
        body.addProperty("privacy", WorldInviteInbox.PermissionScope.fromApiValue(privacy).apiValue);
        body.addProperty("allowCheats", allowCheats);
        body.addProperty("gameMode", gameMode);
        body.addProperty("maxPlayers", WorldInviteInbox.clampMaxPlayers(maxPlayers));
        return api.post("/api/world-share/create", gson.toJson(body));
    }

    public CompletableFuture<JsonElement> heartbeat(String sessionId) {
        JsonObject body = new JsonObject();
        body.addProperty("sessionId", sessionId);
        return api.post("/api/world-share/heartbeat", gson.toJson(body));
    }

    public CompletableFuture<JsonElement> refreshHostToken(String sessionId) {
        JsonObject body = new JsonObject();
        body.addProperty("sessionId", sessionId);
        return api.post("/api/world-share/refresh-host-token", gson.toJson(body));
    }

    public CompletableFuture<JsonElement> invite(String sessionId, String friendUid) {
        JsonObject body = new JsonObject();
        body.addProperty("sessionId", sessionId);
        body.addProperty("friendUid", friendUid);
        return api.post("/api/world-share/invite", gson.toJson(body));
    }

    public CompletableFuture<JsonElement> join(String inviteId) {
        JsonObject body = new JsonObject();
        body.addProperty("inviteId", inviteId);
        return api.post("/api/world-share/join", gson.toJson(body));
    }

    public CompletableFuture<JsonElement> revokeInvite(String sessionId, String inviteId) {
        JsonObject body = new JsonObject();
        body.addProperty("sessionId", sessionId);
        body.addProperty("inviteId", inviteId);
        return api.post("/api/world-share/revoke", gson.toJson(body));
    }

    public CompletableFuture<JsonElement> setJoinsPaused(String sessionId, boolean paused) {
        JsonObject body = new JsonObject();
        body.addProperty("sessionId", sessionId);
        body.addProperty("paused", paused);
        return api.post("/api/world-share/pause", gson.toJson(body));
    }

    public CompletableFuture<JsonElement> respond(String inviteId, String action) {
        if (!"accept".equals(action) && !"decline".equals(action)) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("Unsupported world invite action."));
        }
        JsonObject body = new JsonObject();
        body.addProperty("inviteId", inviteId);
        body.addProperty("action", action);
        return api.post("/api/world-share/respond", gson.toJson(body));
    }

    public CompletableFuture<JsonElement> stop(String sessionId) {
        JsonObject body = new JsonObject();
        body.addProperty("sessionId", sessionId);
        return api.post("/api/world-share/stop", gson.toJson(body));
    }

    public CompletableFuture<JsonElement> kick(String sessionId, String guestUid) {
        JsonObject body = new JsonObject();
        body.addProperty("sessionId", sessionId);
        body.addProperty("guestUid", guestUid);
        return api.post("/api/world-share/kick", gson.toJson(body));
    }

    public CompletableFuture<JsonElement> listHostTickets(String sessionId) {
        String encoded = java.net.URLEncoder.encode(sessionId == null ? "" : sessionId, java.nio.charset.StandardCharsets.UTF_8);
        return api.get("/api/world-share/tickets?sessionId=" + encoded);
    }

    public CompletableFuture<JsonElement> ackHostTicket(String sessionId, String ticketJti) {
        JsonObject body = new JsonObject();
        body.addProperty("sessionId", sessionId);
        body.addProperty("ticketJti", ticketJti);
        return api.post("/api/world-share/tickets/ack", gson.toJson(body));
    }

    /** Fetches short-lived (1h) Cloudflare Realtime TURN credentials for an authorized session. */
    public CompletableFuture<JsonElement> fetchTurnCredentials(String sessionId) {
        JsonObject body = new JsonObject();
        body.addProperty("sessionId", sessionId == null ? "" : sessionId);
        return api.post("/api/world-share/turn-creds", gson.toJson(body));
    }

    public static ConnectionProvider.RelayCredentials parseRelayCredentials(JsonObject response, String sessionId, String tokenKey) {
        if (response == null || !response.has("relay") || !response.get("relay").isJsonObject()) return null;
        JsonObject r = response.getAsJsonObject("relay");
        String host = string(r, "host");
        int hostPort = intVal(r, "hostPort", 25569);
        int guestPort = intVal(r, "guestPort", 25570);
        boolean useTls = !r.has("useTls") || r.get("useTls").getAsBoolean();
        String token = string(r, tokenKey);
        if (host.isBlank() || token.isBlank()) return null;
        return new ConnectionProvider.RelayCredentials(host, hostPort, guestPort, useTls, token, sessionId == null ? "" : sessionId);
    }

    public static boolean isEndpointMissing(Throwable failure) {
        return PortalApi.isEndpointMissing(failure);
    }

    private static String string(JsonObject obj, String key) {
        try { return obj != null && obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsString().trim() : ""; }
        catch (RuntimeException ignored) { return ""; }
    }

    private static int intVal(JsonObject obj, String key, int fallback) {
        try { return obj != null && obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsInt() : fallback; }
        catch (RuntimeException ignored) { return fallback; }
    }
}
