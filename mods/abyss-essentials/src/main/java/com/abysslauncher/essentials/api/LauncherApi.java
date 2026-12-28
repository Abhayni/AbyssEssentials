package com.abysslauncher.essentials.api;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.concurrent.CompletableFuture;

public final class LauncherApi {
    private final PortalApi api;
    private final Gson gson = new Gson();

    public LauncherApi(PortalApi api) { this.api = api; }
    public CompletableFuture<JsonElement> bootstrap() { return api.get("/api/launcher/bootstrap"); }
    public CompletableFuture<JsonElement> getProfileMe() { return api.get("/api/profile/me"); }
    public CompletableFuture<JsonElement> updateProfile(JsonObject patch) {
        return api.post("/api/profile/update", gson.toJson(patch == null ? new JsonObject() : patch));
    }
    public CompletableFuture<JsonElement> setPresence(String status, String mcVersion) {
        JsonObject body = new JsonObject();
        body.addProperty("status", status);
        if (mcVersion != null) body.addProperty("mcVersion", mcVersion);
        return api.post("/api/presence", gson.toJson(body));
    }
    public CompletableFuture<JsonElement> setPresenceOffline() {
        return api.post("/api/presence/offline", "{}");
    }
    public CompletableFuture<JsonElement> listNotifications(boolean unreadOnly) {
        return api.get("/api/notifications?unread=" + unreadOnly);
    }
    public CompletableFuture<JsonElement> markNotificationsRead(java.util.List<String> ids) {
        JsonObject body = new JsonObject();
        if (ids != null && !ids.isEmpty()) {
            com.google.gson.JsonArray arr = new com.google.gson.JsonArray();
            for (String id : ids) if (id != null && !id.isBlank()) arr.add(id);
            body.add("ids", arr);
        }
        return api.post("/api/notifications/read", gson.toJson(body));
    }
}

