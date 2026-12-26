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
    public CompletableFuture<JsonElement> setPresence(String status, String mcVersion) {
        JsonObject body = new JsonObject();
        body.addProperty("status", status);
        if (mcVersion != null) body.addProperty("mcVersion", mcVersion);
        return api.post("/api/presence", gson.toJson(body));
    }
}
