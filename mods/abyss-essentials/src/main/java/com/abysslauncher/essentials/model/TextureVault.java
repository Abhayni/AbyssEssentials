package com.abysslauncher.essentials.model;

import com.abysslauncher.essentials.config.PerformanceProfile;
import com.abysslauncher.essentials.screenshots.ScreenshotStore;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

/**
 * Bounded, security-hardened GPU texture vault for Abyss 3D cosmetics & pets.
 * - HTTPS-only allowlist, Redirect.NEVER, 512 KB cap, optional SHA-256 checksum pinning
 * - Pre-decode PNG IHDR dimension guard before NativeImage.read
 * - True access-ordered LRU that destroys evicted GPU textures cleanly
 * - Zero-download procedural palette-baked textures so built-in 3D cosmetics work offline
 */
public final class TextureVault {
    public static final int MAX_REMOTE_BYTES = 512 * 1024;
    public static final int HARD_MAX_DIMENSION = 512;
    private static final Duration TIMEOUT = Duration.ofSeconds(8);
    private static final Set<String> DEFAULT_ALLOWED_HOSTS = Set.of(
            "textures.minecraft.net",
            "abyss-launcher.cloud.run"
    );

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(TIMEOUT)
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    private static final TextureVault SHARED = new TextureVault(PerformanceProfile.HIGH.maxCachedTextures);

    private final Map<String, Identifier> lru = new LinkedHashMap<>(32, 0.75f, true);
    private volatile int maxEntries;

    public TextureVault(int maxEntries) {
        this.maxEntries = Math.max(4, maxEntries);
    }

    public static TextureVault shared() {
        return SHARED;
    }

    public synchronized void setMaxEntries(int maxEntries) {
        this.maxEntries = Math.max(4, maxEntries);
    }

    /**
     * Gets or procedurally bakes a crisp 64×64 pixel-art texture from a cosmetic's 3-color palette.
     * Works 100% offline with zero network calls and registers into GpuResourceRegistry for cleanup.
     */
    public synchronized Identifier getOrBakeProcedural(MinecraftClient client, String key,
                                                       int primaryArgb, int secondaryArgb, int accentArgb,
                                                       boolean emissiveOverlay) {
        String cacheKey = (emissiveOverlay ? "glow:" : "base:") + key;
        Identifier existing = lru.get(cacheKey);
        if (existing != null) return existing;
        if (client == null) return null;

        int size = 64;
        NativeImage img = new NativeImage(size, size, true);
        try {
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    if (emissiveOverlay) {
                        boolean vein = ((x + y) % 16 == 0) || ((x - y + 64) % 16 == 0)
                                || (y >= 4 && y <= 6) || (y >= 57 && y <= 59);
                        img.setColorArgb(x, y, vein ? (accentArgb | 0xFF000000) : 0x00000000);
                    } else {
                        int shade = (((x / 4) + (y / 4)) % 2 == 0) ? 0 : -12;
                        boolean band = (y % 16 == 0) || (x % 16 == 0);
                        boolean highlight = (x + y) % 16 == 0 || (y >= 4 && y <= 6);
                        int base = highlight ? accentArgb : (band ? secondaryArgb : primaryArgb);
                        img.setColorArgb(x, y, adjustBrightness(base | 0xFF000000, shade));
                    }
                }
            }
            Identifier id = Identifier.of("abyss_essentials",
                    (emissiveOverlay ? "cosmetics/glow_" : "cosmetics/tex_") + sha256Short(cacheKey));
            client.getTextureManager().registerTexture(id, new NativeImageBackedTexture(img));
            GpuResourceRegistry.register(GpuResourceRegistry.SCOPE_COSMETICS, id);
            lru.put(cacheKey, id);
            evictIfNeeded(client);
            return id;
        } catch (RuntimeException ex) {
            img.close();
            return null;
        }
    }

    /** Downloads, verifies SHA-256 + IHDR bounds, and registers a remote HTTPS PNG texture. */
    public Identifier fetchAndRegister(MinecraftClient client, String url, String expectedSha256,
                                       String portalHost, int maxDimension) throws IOException, InterruptedException {
        if (!isAllowedTextureUrl(url, portalHost)) {
            throw new IOException("Disallowed texture URL.");
        }
        String cacheKey = "url:" + url;
        synchronized (this) {
            Identifier existing = lru.get(cacheKey);
            if (existing != null) return existing;
        }
        byte[] bytes = downloadBounded(URI.create(url.trim()));
        if (expectedSha256 != null && !expectedSha256.isBlank() && !matchesSha256(bytes, expectedSha256)) {
            throw new IOException("Texture SHA-256 checksum mismatch.");
        }
        int cap = Math.min(HARD_MAX_DIMENSION, Math.max(16, maxDimension));
        int[] dims = ScreenshotStore.readPngDimensionsFromBytes(bytes);
        if (dims[0] <= 0 || dims[1] <= 0 || dims[0] > cap || dims[1] > cap) {
            throw new IOException("Texture PNG dimensions exceed cap (" + cap + ").");
        }
        NativeImage image = NativeImage.read(bytes);
        Identifier id = Identifier.of("abyss_essentials", "cosmetics/remote_" + sha256Short(cacheKey));
        client.execute(() -> {
            try {
                client.getTextureManager().registerTexture(id, new NativeImageBackedTexture(image));
                GpuResourceRegistry.register(GpuResourceRegistry.SCOPE_COSMETICS, id);
                synchronized (this) {
                    lru.put(cacheKey, id);
                    evictIfNeeded(client);
                }
            } catch (RuntimeException ex) {
                image.close();
            }
        });
        return id;
    }

    public synchronized void clear(MinecraftClient client) {
        lru.clear();
        GpuResourceRegistry.destroyScope(GpuResourceRegistry.SCOPE_COSMETICS, client);
    }

    public synchronized int size() {
        return lru.size();
    }

    private void evictIfNeeded(MinecraftClient client) {
        var it = lru.entrySet().iterator();
        while (lru.size() > maxEntries && it.hasNext()) {
            Identifier evicted = it.next().getValue();
            it.remove();
            GpuResourceRegistry.unregister(GpuResourceRegistry.SCOPE_COSMETICS, evicted);
            if (client != null) {
                client.execute(() -> {
                    try {
                        client.getTextureManager().destroyTexture(evicted);
                    } catch (RuntimeException ignored) {}
                });
            }
        }
    }

    private static byte[] downloadBounded(URI uri) throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(uri)
                .timeout(TIMEOUT)
                .header("Accept", "image/png")
                .GET()
                .build();
        HttpResponse<InputStream> response = HTTP.send(req, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream in = response.body()) {
            if (response.statusCode() != 200) {
                throw new IOException("Texture HTTP " + response.statusCode());
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int total = 0;
            int n;
            while ((n = in.read(buf)) != -1) {
                total += n;
                if (total > MAX_REMOTE_BYTES) {
                    throw new IOException("Texture exceeds 512 KB cap.");
                }
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    /** Pure-JVM HTTPS allowlist check (no HTTP, no userInfo, no custom port, no unlisted hosts). */
    public static boolean isAllowedTextureUrl(String raw, String portalHost) {
        if (raw == null || raw.isBlank() || raw.length() > 1024) return false;
        try {
            URI uri = URI.create(raw.trim());
            if (!"https".equalsIgnoreCase(uri.getScheme())) return false;
            if (uri.getUserInfo() != null || uri.getHost() == null) return false;
            int port = uri.getPort();
            if (port != -1 && port != 443) return false;
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            if (DEFAULT_ALLOWED_HOSTS.contains(host)) return true;
            return portalHost != null && !portalHost.isBlank() && host.equals(portalHost.toLowerCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    public static String sha256Hex(byte[] data) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format(Locale.ROOT, "%02x", b & 0xFF));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    public static boolean matchesSha256(byte[] data, String expectedHex) {
        if (data == null || expectedHex == null || expectedHex.isBlank()) return false;
        String actual = sha256Hex(data);
        String want = expectedHex.trim().toLowerCase(Locale.ROOT);
        return MessageDigest.isEqual(
                actual.getBytes(StandardCharsets.US_ASCII),
                want.getBytes(StandardCharsets.US_ASCII)
        );
    }

    private static String sha256Short(String input) {
        return sha256Hex(input.getBytes(StandardCharsets.UTF_8)).substring(0, 24);
    }

    private static int adjustBrightness(int argb, int delta) {
        int a = (argb >>> 24) & 0xFF;
        int r = clampByte(((argb >>> 16) & 0xFF) + delta);
        int g = clampByte(((argb >>> 8) & 0xFF) + delta);
        int b = clampByte((argb & 0xFF) + delta);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static int clampByte(int v) {
        return Math.max(0, Math.min(255, v));
    }
}
