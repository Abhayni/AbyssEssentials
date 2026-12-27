package com.abysslauncher.essentials.auth;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import net.fabricmc.loader.api.FabricLoader;

public record PortalSession(URI portalUri, String token) {
    private static final long CACHE_TTL_MS = 2_000L;
    private static volatile Optional<PortalSession> cached = Optional.empty();
    private static volatile long cachedAtMs = 0L;

    public static Optional<PortalSession> read() {
        long now = System.currentTimeMillis();
        if (cachedAtMs > 0L && (now - cachedAtMs) < CACHE_TTL_MS) {
            return cached;
        }
        Optional<PortalSession> loaded = readFromDisk();
        cached = loaded;
        cachedAtMs = now;
        return loaded;
    }

    public static void invalidateCache() {
        cached = Optional.empty();
        cachedAtMs = 0L;
    }

    private static Optional<PortalSession> readFromDisk() {
        Path file = FabricLoader.getInstance().getGameDir().resolve("abyss_essentials").resolve("session.json");
        if (!Files.isRegularFile(file)) return Optional.empty();
        try {
            JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            String portalUrl = json.has("portalUrl") ? json.get("portalUrl").getAsString() : "";
            String token = json.has("token") ? json.get("token").getAsString() : "";
            URI uri = URI.create(portalUrl);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null) {
                return Optional.empty();
            }
            if (token.isBlank() || token.length() > 8192) return Optional.empty();
            return Optional.of(new PortalSession(uri, token));
        } catch (IOException | IllegalStateException | IllegalArgumentException ex) {
            return Optional.empty();
        }
    }
}
