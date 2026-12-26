package com.abysslauncher.essentials.friends;

import com.abysslauncher.essentials.api.PortalApi;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.concurrent.CompletableFuture;

public final class FriendsApi {
    private final PortalApi api;
    private final Gson gson = new Gson();
    public FriendsApi(PortalApi api) { this.api = api; }
    public CompletableFuture<JsonElement> search(String query) { return api.get("/api/friends/search?q=" + java.net.URLEncoder.encode(query, java.nio.charset.StandardCharsets.UTF_8)); }
    public CompletableFuture<JsonElement> sendRequest(String ref) {
        JsonObject body = new JsonObject(); body.addProperty("ref", ref);
        return api.post("/api/friends/request", gson.toJson(body));
    }
    public CompletableFuture<JsonElement> respond(JsonElement id, String action) {
        if (!action.equals("accept") && !action.equals("reject")) return CompletableFuture.failedFuture(new IllegalArgumentException("Unsupported friend request action."));
        JsonObject body = new JsonObject(); body.add("requestId", id); body.addProperty("action", action);
        return api.post("/api/friends/respond", gson.toJson(body));
    }
    public CompletableFuture<JsonElement> remove(String friendUid) {
        JsonObject body = new JsonObject(); body.addProperty("friendUid", friendUid);
        return api.post("/api/friends/remove", gson.toJson(body));
    }
}
