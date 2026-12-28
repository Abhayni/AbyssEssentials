package com.abysslauncher.essentials.friends;

import com.abysslauncher.essentials.api.PortalApi;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;

public final class FriendsApi {
    private final PortalApi api;
    private final Gson gson = new Gson();
    public FriendsApi(PortalApi api) { this.api = api; }

    public CompletableFuture<JsonElement> search(String query) {
        return search(query, 20, 0);
    }

    public CompletableFuture<JsonElement> search(String query, int limit, int offset) {
        int safeLimit = Math.max(1, Math.min(25, limit));
        int safeOffset = Math.max(0, offset);
        return api.get("/api/friends/search?q=" + URLEncoder.encode(query, StandardCharsets.UTF_8)
                + "&limit=" + safeLimit + "&offset=" + safeOffset);
    }

    public CompletableFuture<JsonElement> listFriends(String query, boolean onlineOnly, int limit, int offset) {
        String q = query == null ? "" : URLEncoder.encode(query, StandardCharsets.UTF_8);
        return api.get("/api/friends?q=" + q + "&online=" + onlineOnly
                + "&limit=" + Math.max(1, Math.min(100, limit))
                + "&offset=" + Math.max(0, offset));
    }

    public CompletableFuture<JsonElement> listRequests() {
        return api.get("/api/friends/requests");
    }

    public CompletableFuture<JsonElement> sendRequest(String ref) {
        JsonObject body = new JsonObject();
        body.addProperty("ref", ref);
        return api.post("/api/friends/request", gson.toJson(body));
    }

    public CompletableFuture<JsonElement> respond(JsonElement id, String action) {
        if (!action.equals("accept") && !action.equals("reject")) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("Unsupported friend request action."));
        }
        JsonObject body = new JsonObject();
        body.add("requestId", id);
        body.addProperty("action", action);
        return api.post("/api/friends/respond", gson.toJson(body));
    }

    public CompletableFuture<JsonElement> cancelRequest(String requestId) {
        JsonObject body = new JsonObject();
        body.addProperty("requestId", requestId);
        return api.post("/api/friends/cancel", gson.toJson(body));
    }

    public CompletableFuture<JsonElement> remove(String friendUid) {
        JsonObject body = new JsonObject();
        body.addProperty("friendUid", friendUid);
        return api.post("/api/friends/remove", gson.toJson(body));
    }

    public CompletableFuture<JsonElement> block(String targetUid, String reason) {
        JsonObject body = new JsonObject();
        body.addProperty("targetUid", targetUid);
        if (reason != null && !reason.isBlank()) body.addProperty("reason", reason);
        return api.post("/api/blocks/add", gson.toJson(body));
    }

    public CompletableFuture<JsonElement> unblock(String targetUid) {
        JsonObject body = new JsonObject();
        body.addProperty("targetUid", targetUid);
        return api.post("/api/blocks/remove", gson.toJson(body));
    }

    public CompletableFuture<JsonElement> listBlocked() {
        return api.get("/api/blocks");
    }
}

