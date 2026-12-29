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

    public CompletableFuture<JsonElement> allocateRelay(String sessionId, String region) {
        JsonObject body = new JsonObject();
        body.addProperty("sessionId", sessionId);
        if (region != null && !region.isBlank()) body.addProperty("region", region);
        return api.post("/api/world-share/allocate-relay", gson.toJson(body));
    }

    public CompletableFuture<JsonElement> registerHost(String sessionId) {
        JsonObject body = new JsonObject();
        body.addProperty("sessionId", sessionId);
        return api.post("/api/world-share/register-host", gson.toJson(body));
    }

    public CompletableFuture<JsonElement> registerGuest(String sessionId, String state) {
        JsonObject body = new JsonObject();
        body.addProperty("sessionId", sessionId);
        body.addProperty("state", state == null || state.isBlank() ? "connected" : state);
        return api.post("/api/world-share/register-guest", gson.toJson(body));
    }

    public CompletableFuture<JsonElement> updateSettings(String sessionId, String worldName, String privacy, int maxPlayers) {
        JsonObject body = new JsonObject();
        body.addProperty("sessionId", sessionId);
        if (worldName != null && !worldName.isBlank()) body.addProperty("worldName", WorldInviteInbox.sanitizeWorldName(worldName));
        if (privacy != null && !privacy.isBlank()) body.addProperty("privacy", WorldInviteInbox.PermissionScope.fromApiValue(privacy).apiValue);
        if (maxPlayers > 0) body.addProperty("maxPlayers", WorldInviteInbox.clampMaxPlayers(maxPlayers));
        return api.post("/api/world-share/settings", gson.toJson(body));
    }

    public CompletableFuture<JsonElement> inviteParty(String sessionId) {
        JsonObject body = new JsonObject();
        body.addProperty("sessionId", sessionId);
        return api.post("/api/world-share/invite-party", gson.toJson(body));
    }

    public CompletableFuture<JsonElement> listInvitations() {
        return api.get("/api/world-share/invitations");
    }

    public CompletableFuture<JsonElement> listMembers(String sessionId) {
        String q = (sessionId == null || sessionId.isBlank()) ? "" : "?sessionId=" + java.net.URLEncoder.encode(sessionId, java.nio.charset.StandardCharsets.UTF_8);
        return api.get("/api/world-share/members" + q);
    }

    public CompletableFuture<JsonElement> revokeAll(String sessionId) {
        JsonObject body = new JsonObject();
        body.addProperty("sessionId", sessionId);
        return api.post("/api/world-share/revoke-all", gson.toJson(body));
    }

    public CompletableFuture<JsonElement> requestJoinAuth(String inviteId, String inviteSecret) {
        JsonObject body = new JsonObject();
        body.addProperty("inviteId", inviteId);
        body.addProperty("protocolVersion", com.abysslauncher.essentials.connection.RelayControlProtocol.VERSION);
        if (inviteSecret != null && !inviteSecret.isBlank()) body.addProperty("inviteSecret", inviteSecret);
        return api.post("/api/world-share/join-auth", gson.toJson(body));
    }

    public CompletableFuture<JsonElement> joinWithTicket(String inviteId, String inviteSecret, String joinTicket) {
        JsonObject body = new JsonObject();
        body.addProperty("inviteId", inviteId);
        body.addProperty("protocolVersion", com.abysslauncher.essentials.connection.RelayControlProtocol.VERSION);
        if (inviteSecret != null && !inviteSecret.isBlank()) body.addProperty("inviteSecret", inviteSecret);
        if (joinTicket != null && !joinTicket.isBlank()) body.addProperty("joinTicket", joinTicket);
        return api.post("/api/world-share/join", gson.toJson(body));
    }

    /** Joins a friends-only / public-friends session directly by sessionId (Free Direct P2P + STUN). */
    public CompletableFuture<JsonElement> joinSession(String sessionId) {
        JsonObject body = new JsonObject();
        body.addProperty("sessionId", sessionId);
        return api.post("/api/world-share/join", gson.toJson(body));
    }

    /** Host-only: fetches unconsumed, unredacted, unexpired P2P tickets for active guests. */
    public CompletableFuture<JsonElement> getTickets(String sessionId) {
        String q = (sessionId == null || sessionId.isBlank())
                ? ""
                : "?sessionId=" + java.net.URLEncoder.encode(sessionId, java.nio.charset.StandardCharsets.UTF_8);
        return api.get("/api/world-share/tickets" + q);
    }

    /** Host-only: acknowledges a guest ticket and redacts its sessionKeyB64 server-side. */
    public CompletableFuture<JsonElement> ackTicket(String sessionId, String ticketJti) {
        JsonObject body = new JsonObject();
        body.addProperty("sessionId", sessionId);
        body.addProperty("ticketJti", ticketJti);
        return api.post("/api/world-share/tickets/ack", gson.toJson(body));
    }

    /** Host or active guest: publishes ephemeral ICE candidates (server caps at 20, TTL <= 10m). */
    public CompletableFuture<JsonElement> postSignalCandidates(
            String sessionId, String role, com.google.gson.JsonArray candidates) {
        JsonObject body = new JsonObject();
        body.addProperty("sessionId", sessionId);
        if (role != null && !role.isBlank()) body.addProperty("role", role);
        body.add("candidates", candidates == null ? new com.google.gson.JsonArray() : candidates);
        return api.post("/api/world-share/signal/candidates", gson.toJson(body));
    }

    /** Host or active guest: polls ephemeral host/guest ICE candidates and connection states. */
    public CompletableFuture<JsonElement> getSignal(String sessionId) {
        String q = (sessionId == null || sessionId.isBlank())
                ? ""
                : "?sessionId=" + java.net.URLEncoder.encode(sessionId, java.nio.charset.StandardCharsets.UTF_8);
        return api.get("/api/world-share/signal" + q);
    }

    /** Host or active guest: updates connection signaling state for the session. */
    public CompletableFuture<JsonElement> postSignalState(String sessionId, String state, String mode) {
        JsonObject body = new JsonObject();
        body.addProperty("sessionId", sessionId);
        body.addProperty("state", state == null || state.isBlank() ? "idle" : state);
        body.addProperty("mode", mode == null || mode.isBlank() ? "p2p-stun-only" : mode);
        return api.post("/api/world-share/signal/state", gson.toJson(body));
    }

    /** Signed P2P + STUN ticket returned by POST /api/world-share/join. */
    public record P2pTicket(
            String sessionId,
            String ticketJti,
            String ticketSig,
            String ticketAlg,
            String hostUid,
            String guestUid,
            String sessionKeyB64,
            int maxPlayers,
            String realtimeChannel,
            long expiresAt,
            java.util.List<String> stunServers
    ) {}

    public static P2pTicket parseP2pTicket(JsonObject response) {
        if (response == null || !response.has("p2p") || !response.get("p2p").isJsonObject()) return null;
        JsonObject p = response.getAsJsonObject("p2p");
        String sessionId = string(p, "sessionId");
        String ticketJti = string(p, "ticketJti");
        String ticketSig = string(p, "ticketSig");
        String sessionKeyB64 = string(p, "sessionKeyB64");
        if (sessionId.isBlank() || ticketJti.isBlank() || ticketSig.isBlank() || sessionKeyB64.isBlank()) return null;
        java.util.List<String> stuns = new java.util.ArrayList<>();
        if (p.has("stunServers") && p.get("stunServers").isJsonArray()) {
            for (JsonElement el : p.getAsJsonArray("stunServers")) {
                if (el != null && el.isJsonPrimitive()) stuns.add(el.getAsString());
            }
        }
        return new P2pTicket(
                sessionId,
                ticketJti,
                ticketSig,
                string(p, "ticketAlg").isBlank() ? "HS256" : string(p, "ticketAlg"),
                string(p, "hostUid"),
                string(p, "guestUid"),
                sessionKeyB64,
                intVal(p, "maxPlayers", 5),
                string(p, "realtimeChannel"),
                longVal(p, "expiresAt", 0L),
                java.util.List.copyOf(stuns)
        );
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

    private static long longVal(JsonObject obj, String key, long fallback) {
        try { return obj != null && obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsLong() : fallback; }
        catch (RuntimeException ignored) { return fallback; }
    }
}
