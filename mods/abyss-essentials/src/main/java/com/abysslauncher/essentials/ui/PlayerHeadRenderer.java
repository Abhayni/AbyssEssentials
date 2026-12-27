package com.abysslauncher.essentials.ui;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

/**
 * Renders player heads for friends, requests, and chat entries.
 * Uses real Minecraft skin/avatar textures asynchronously when the backend supplies a
 * validated HTTPS texture URL or Minecraft UUID, and falls back immediately to an
 * Obsidian/Magma initial avatar with a presence status dot.
 */
public final class PlayerHeadRenderer {
    private static final Duration TIMEOUT = Duration.ofSeconds(8);
    private static final int MAX_BYTES = 512 * 1024;
    private static final int MAX_CACHE_ENTRIES = 128;
    private static final long FAILURE_RETRY_MS = 5 * 60_000L;
    private static final Set<String> ALLOWED_TEXTURE_HOSTS = Set.of(
            "textures.minecraft.net",
            "crafatar.com",
            "mc-heads.net",
            "minotar.net"
    );
    private static final int[] AVATAR_ACCENTS = {
            0xFFFF6B35, 0xFFF59E0B, 0xFF10B981, 0xFF06B6D4,
            0xFF8B5CF6, 0xFFEC4899, 0xFF3B82F6, 0xFFEF4444
    };

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(TIMEOUT)
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    private static final int MAX_AVATAR_DIMENSION = 1024;
    private static final Map<String, CacheEntry> CACHE = java.util.Collections.synchronizedMap(
            new java.util.LinkedHashMap<>(64, 0.75f, true));

    private PlayerHeadRenderer() {}

    public static void draw(DrawContext context, TextRenderer textRenderer, JsonObject player,
                            String fallbackName, String portalHost, int x, int y, int size, int statusRank) {
        String name = PlainText.sanitize(firstNonBlank(player, fallbackName, "username", "fromUsername"));
        String cacheKey = extractCacheKey(player, portalHost);
        Identifier texture = null;
        if (cacheKey != null) {
            CacheEntry entry;
            synchronized (CACHE) {
                entry = CACHE.get(cacheKey);
                if (entry == null) {
                    if (CACHE.size() >= MAX_CACHE_ENTRIES) {
                        evictOldest(MinecraftClient.getInstance());
                    }
                    CACHE.put(cacheKey, CacheEntry.createPending());
                    startLoad(cacheKey, player, portalHost);
                } else if (entry.textureId != null) {
                    texture = entry.textureId;
                } else if (!entry.pending && System.currentTimeMillis() >= entry.retryAfterMs) {
                    CACHE.put(cacheKey, CacheEntry.createPending());
                    startLoad(cacheKey, player, portalHost);
                }
            }
        }

        int ringColor = statusRank == 2 ? 0xFF22D3EE : statusRank == 1 ? 0xFF34D399 : 0xFF574A4C;
        context.fill(x - 1, y - 1, x + size + 1, y + size + 1, ringColor);

        if (texture != null) {
            CacheEntry loaded = CACHE.get(cacheKey);
            int texW = loaded != null ? loaded.width : 8;
            int texH = loaded != null ? loaded.height : 8;
            context.fill(x, y, x + size, y + size, 0xFF171112);
            context.drawTexture(RenderLayer::getGuiTextured, texture, x, y, 0.0f, 0.0f, size, size, texW, texH);
        } else {
            int accent = AVATAR_ACCENTS[Math.floorMod(name.toLowerCase(Locale.ROOT).hashCode(), AVATAR_ACCENTS.length)];
            context.fill(x, y, x + size, y + size, 0xFF1F1617);
            context.fill(x, y + size - 2, x + size, y + size, accent);
            String initial = name.isBlank() ? "?" : name.substring(0, 1).toUpperCase(Locale.ROOT);
            int textX = x + (size - textRenderer.getWidth(initial)) / 2;
            int textY = y + (size - 8) / 2;
            context.drawTextWithShadow(textRenderer, initial, textX, textY, 0xFFFFF4EF);
        }

        if (statusRank > 0 && size >= 16) {
            int dot = Math.max(4, size / 4);
            int dx = x + size - dot + 1;
            int dy = y + size - dot + 1;
            context.fill(dx - 1, dy - 1, dx + dot + 1, dy + dot + 1, 0xFF151112);
            context.fill(dx, dy, dx + dot, dy + dot, statusRank == 2 ? 0xFF22D3EE : 0xFF34D399);
        }
    }

    private static String extractCacheKey(JsonObject player, String portalHost) {
        if (player == null) return null;
        String directUrl = firstNonBlank(player, "", "avatarUrl", "headUrl", "skinUrl");
        if (!directUrl.isBlank() && isAllowedTextureUrl(directUrl, portalHost)) {
            return "url:" + directUrl;
        }
        String uuid = normalizeUuid(firstNonBlank(player, "", "mcUuid", "minecraftUuid", "uuid"));
        if (uuid != null) {
            return "uuid:" + uuid;
        }
        return null;
    }

    private static void startLoad(String cacheKey, JsonObject player, String portalHost) {
        MinecraftClient client = MinecraftClient.getInstance();
        Thread.ofVirtual().name("abyss-head-loader").start(() -> {
            try {
                byte[] imageBytes;
                boolean forceFullSquare;
                if (cacheKey.startsWith("url:")) {
                    String url = cacheKey.substring(4);
                    if (!isAllowedTextureUrl(url, portalHost)) {
                        CACHE.put(cacheKey, CacheEntry.failed());
                        return;
                    }
                    imageBytes = fetchBytes(URI.create(url));
                    forceFullSquare = player != null && (!string(player, "avatarUrl").isBlank() || !string(player, "headUrl").isBlank());
                } else {
                    String uuid = cacheKey.substring(5);
                    URI skinUri = resolveMojangSkinUrl(uuid);
                    if (skinUri == null) {
                        CACHE.put(cacheKey, CacheEntry.failed());
                        return;
                    }
                    imageBytes = fetchBytes(skinUri);
                    forceFullSquare = false;
                }
                if (imageBytes == null || imageBytes.length == 0) {
                    CACHE.put(cacheKey, CacheEntry.failed());
                    return;
                }
                NativeImage prepared = prepareHeadImage(imageBytes, forceFullSquare);
                int w = prepared.getWidth();
                int h = prepared.getHeight();
                client.execute(() -> {
                    try {
                        String path = "heads/" + sha256Short(cacheKey);
                        Identifier id = Identifier.of("abyss_essentials", path);
                        NativeImageBackedTexture tex = new NativeImageBackedTexture(prepared);
                        client.getTextureManager().registerTexture(id, tex);
                        CACHE.put(cacheKey, CacheEntry.loaded(id, w, h));
                    } catch (RuntimeException ex) {
                        prepared.close();
                        CACHE.put(cacheKey, CacheEntry.failed());
                    }
                });
            } catch (IOException | InterruptedException | RuntimeException ex) {
                if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
                CACHE.put(cacheKey, CacheEntry.failed());
            }
        });
    }

    private static NativeImage prepareHeadImage(byte[] pngBytes, boolean forceFullSquare) throws IOException {
        int[] dims = com.abysslauncher.essentials.screenshots.ScreenshotStore.readPngDimensionsFromBytes(pngBytes);
        if (dims[0] <= 0 || dims[1] <= 0
                || dims[0] > MAX_AVATAR_DIMENSION || dims[1] > MAX_AVATAR_DIMENSION) {
            throw new IOException("Avatar PNG dimensions rejected.");
        }
        NativeImage source = NativeImage.read(pngBytes);
        int w = source.getWidth();
        int h = source.getHeight();
        boolean isMinecraftSkin = !forceFullSquare && w == 64 && (h == 64 || h == 32);
        if (!isMinecraftSkin) {
            return source;
        }
        try {
            NativeImage head = new NativeImage(8, 8, false);
            for (int y = 0; y < 8; y++) {
                for (int x = 0; x < 8; x++) {
                    int base = source.getColorArgb(8 + x, 8 + y);
                    int hat = source.getColorArgb(40 + x, 8 + y);
                    head.setColorArgb(x, y, compositeOver(base, hat));
                }
            }
            return head;
        } finally {
            source.close();
        }
    }

    private static int compositeOver(int dst, int src) {
        int sa = (src >>> 24) & 0xFF;
        if (sa == 0) return dst;
        if (sa == 255) return src;
        int da = (dst >>> 24) & 0xFF;
        int sr = (src >>> 16) & 0xFF, sg = (src >>> 8) & 0xFF, sb = src & 0xFF;
        int dr = (dst >>> 16) & 0xFF, dg = (dst >>> 8) & 0xFF, db = dst & 0xFF;
        int invSa = 255 - sa;
        int outA = sa + (da * invSa + 127) / 255;
        if (outA == 0) return 0;
        int outR = (sr * sa + (dr * da * invSa) / 255) / outA;
        int outG = (sg * sa + (dg * da * invSa) / 255) / outA;
        int outB = (sb * sa + (db * da * invSa) / 255) / outA;
        return (outA << 24) | (Math.min(255, outR) << 16) | (Math.min(255, outG) << 8) | Math.min(255, outB);
    }

    private static URI resolveMojangSkinUrl(String noDashUuid) throws IOException, InterruptedException {
        URI uri = URI.create("https://sessionserver.mojang.com/session/minecraft/profile/" + noDashUuid);
        byte[] body = fetchBytes(uri);
        if (body == null || body.length == 0) return null;
        JsonObject profile = JsonParser.parseString(new String(body, StandardCharsets.UTF_8)).getAsJsonObject();
        JsonArray properties = profile.has("properties") && profile.get("properties").isJsonArray()
                ? profile.getAsJsonArray("properties") : null;
        if (properties == null) return null;
        for (JsonElement el : properties) {
            if (!el.isJsonObject()) continue;
            JsonObject prop = el.getAsJsonObject();
            if (!"textures".equals(string(prop, "name"))) continue;
            String value = string(prop, "value");
            if (value.isBlank()) continue;
            String decoded = new String(Base64.getDecoder().decode(value), StandardCharsets.UTF_8);
            JsonObject texObj = JsonParser.parseString(decoded).getAsJsonObject();
            JsonObject textures = texObj.has("textures") && texObj.get("textures").isJsonObject()
                    ? texObj.getAsJsonObject("textures") : null;
            JsonObject skin = textures != null && textures.has("SKIN") && textures.get("SKIN").isJsonObject()
                    ? textures.getAsJsonObject("SKIN") : null;
            String skinUrl = skin != null ? string(skin, "url") : "";
            if (skinUrl.startsWith("http://textures.minecraft.net/")) {
                skinUrl = "https://" + skinUrl.substring("http://".length());
            }
            if (isAllowedTextureUrl(skinUrl, null)) {
                return URI.create(skinUrl);
            }
        }
        return null;
    }

    private static byte[] fetchBytes(URI uri) throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(uri)
                .timeout(TIMEOUT)
                .header("Accept", "image/png, application/json")
                .GET()
                .build();
        HttpResponse<InputStream> response = HTTP.send(req, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream in = response.body()) {
            if (response.statusCode() != 200) return null;
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int total = 0;
            int read;
            while ((read = in.read(buf)) != -1) {
                total += read;
                if (total > MAX_BYTES) return null;
                out.write(buf, 0, read);
            }
            return out.toByteArray();
        }
    }

    static boolean isAllowedTextureUrl(String raw, String portalHost) {
        if (raw == null || raw.isBlank() || raw.length() > 1024) return false;
        try {
            URI uri = URI.create(raw.trim());
            if (!"https".equalsIgnoreCase(uri.getScheme())) return false;
            if (uri.getUserInfo() != null || uri.getHost() == null) return false;
            int port = uri.getPort();
            if (port != -1 && port != 443) return false;
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            if (ALLOWED_TEXTURE_HOSTS.contains(host)) return true;
            return portalHost != null && !portalHost.isBlank() && host.equals(portalHost.toLowerCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private static String normalizeUuid(String raw) {
        if (raw == null) return null;
        String cleaned = raw.trim().replace("-", "").toLowerCase(Locale.ROOT);
        if (cleaned.length() != 32) return null;
        for (int i = 0; i < 32; i++) {
            char c = cleaned.charAt(i);
            boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
            if (!hex) return null;
        }
        return cleaned;
    }

    private static void evictOldest(MinecraftClient client) {
        var it = CACHE.entrySet().iterator();
        int removed = 0;
        while (it.hasNext() && removed < 16) {
            var entry = it.next();
            CacheEntry val = entry.getValue();
            if (!val.pending) {
                it.remove();
                removed++;
                Identifier id = val.textureId;
                if (id != null && client != null) {
                    client.execute(() -> {
                        try {
                            client.getTextureManager().destroyTexture(id);
                        } catch (RuntimeException ignored) {
                            // Ignore if already destroyed during shutdown.
                        }
                    });
                }
            }
        }
    }

    private static String sha256Short(String input) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(24);
            for (int i = 0; i < 12; i++) {
                sb.append(String.format(Locale.ROOT, "%02x", digest[i] & 0xFF));
            }
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private static String firstNonBlank(JsonObject obj, String fallback, String... keys) {
        for (String key : keys) {
            String value = string(obj, key);
            if (!value.isBlank()) return value;
        }
        return fallback == null ? "" : fallback;
    }

    private static String string(JsonObject obj, String key) {
        try {
            return obj != null && obj.has(key) && !obj.get(key).isJsonNull()
                    ? obj.get(key).getAsString().trim() : "";
        } catch (RuntimeException ignored) {
            return "";
        }
    }

    private record CacheEntry(Identifier textureId, int width, int height, boolean pending, long retryAfterMs) {
        static CacheEntry createPending() { return new CacheEntry(null, 0, 0, true, 0L); }
        static CacheEntry failed() { return new CacheEntry(null, 0, 0, false, System.currentTimeMillis() + FAILURE_RETRY_MS); }
        static CacheEntry loaded(Identifier id, int w, int h) { return new CacheEntry(id, w, h, false, 0L); }
    }
}
