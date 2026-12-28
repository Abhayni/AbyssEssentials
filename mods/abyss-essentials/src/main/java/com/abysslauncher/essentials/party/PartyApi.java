package com.abysslauncher.essentials.party;

import com.abysslauncher.essentials.api.PortalApi;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.concurrent.CompletableFuture;

/**
 * REST client for Abyss Essentials Parties on the configured HTTPS portal.
 * All mutations must be authorized server-side against caller membership and party role.
 */
public final class PartyApi {
    private final PortalApi api;
    private final Gson gson = new Gson();

    public PartyApi(PortalApi api) {
        this.api = api;
    }

    public CompletableFuture<JsonElement> getParty() {
        return api.get("/api/party");
    }

    public CompletableFuture<JsonElement> create() {
        return api.post("/api/party/create", "{}");
    }

    public CompletableFuture<JsonElement> create(int maxMembers) {
        JsonObject body = new JsonObject();
        body.addProperty("maxMembers", Math.max(2, Math.min(16, maxMembers)));
        return api.post("/api/party/create", gson.toJson(body));
    }

    public CompletableFuture<JsonElement> invite(String friendUid) {
        JsonObject body = new JsonObject();
        body.addProperty("friendUid", friendUid);
        return api.post("/api/party/invite", gson.toJson(body));
    }

    public CompletableFuture<JsonElement> cancelInvite(String inviteId) {
        JsonObject body = new JsonObject();
        body.addProperty("inviteId", inviteId);
        return api.post("/api/party/invite/cancel", gson.toJson(body));
    }

    public CompletableFuture<JsonElement> respond(String inviteId, String action) {
        if (!"accept".equals(action) && !"decline".equals(action)) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("Unsupported party invite action."));
        }
        JsonObject body = new JsonObject();
        body.addProperty("inviteId", inviteId);
        body.addProperty("action", action);
        return api.post("/api/party/respond", gson.toJson(body));
    }

    public CompletableFuture<JsonElement> leave() {
        return api.post("/api/party/leave", "{}");
    }

    public CompletableFuture<JsonElement> disband() {
        return api.post("/api/party/disband", "{}");
    }

    public CompletableFuture<JsonElement> kick(String memberUid) {
        JsonObject body = new JsonObject();
        body.addProperty("memberUid", memberUid);
        return api.post("/api/party/kick", gson.toJson(body));
    }

    public CompletableFuture<JsonElement> promote(String memberUid) {
        JsonObject body = new JsonObject();
        body.addProperty("memberUid", memberUid);
        return api.post("/api/party/promote", gson.toJson(body));
    }

    public static boolean isEndpointMissing(Throwable failure) {
        Throwable cursor = failure;
        while (cursor != null) {
            if (cursor instanceof PortalApi.PortalException ex) {
                int status = ex.statusCode();
                return status == 404 || status == 405 || status == 501;
            }
            cursor = cursor.getCause();
        }
        return false;
    }
}
