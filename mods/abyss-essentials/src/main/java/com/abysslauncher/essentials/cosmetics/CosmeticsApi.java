package com.abysslauncher.essentials.cosmetics;

import com.abysslauncher.essentials.api.PortalApi;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.concurrent.CompletableFuture;

/**
 * REST client for Abyss Cosmetics equip & favorite routes on the configured HTTPS portal.
 * Uses the existing confirmed launcher routes (/api/cosmetics/equip and /api/cosmetics/favorite).
 */
public final class CosmeticsApi {
    private final PortalApi api;
    private final Gson gson = new Gson();

    public CosmeticsApi(PortalApi api) {
        this.api = api;
    }

    public CompletableFuture<JsonElement> equip(String slot, String cosmeticId) {
        JsonObject body = new JsonObject();
        body.addProperty("slot", slot);
        if (cosmeticId == null || cosmeticId.isBlank()) {
            body.add("cosmeticId", com.google.gson.JsonNull.INSTANCE);
        } else {
            body.addProperty("cosmeticId", cosmeticId);
        }
        return api.post("/api/cosmetics/equip", gson.toJson(body));
    }

    public CompletableFuture<JsonElement> toggleFavorite(String cosmeticId) {
        JsonObject body = new JsonObject();
        body.addProperty("cosmeticId", cosmeticId);
        return api.post("/api/cosmetics/favorite", gson.toJson(body));
    }
}
