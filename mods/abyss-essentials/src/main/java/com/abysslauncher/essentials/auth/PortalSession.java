package com.abysslauncher.essentials.auth;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Local HTTPS Abyss portal session reader/writer (<gameDir>/abyss_essentials/session.json).
 * SECURITY: Stores ONLY the HTTPS portal URL and issued session token — NEVER the user's password.
 */
public record PortalSession(URI portalUri, String token) {
    public static final String DEFAULT_PORTAL_URL = "https://pxevwfkhrlesfsllsoqm.supabase.co/functions/v1/abyss-api";
    public static final String DEFAULT_WEB_URL = "https://abhayni.github.io/abyss-accounts/";
    public static final String DEFAULT_SUPABASE_URL = "https://pxevwfkhrlesfsllsoqm.supabase.co";
    public static final String DEFAULT_SUPABASE_PUBLISHABLE_KEY = "sb_publishable_FD16I_-Chtq84rw60nj4lA_KmvRSwex";
    public static final String LEGACY_CLOUD_RUN_URL = "https://abyss-launcher.cloud.run";
    public static final int MAX_TOKEN_LEN = 8192;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static Path sessionFile() {
        return FabricLoader.getInstance().getGameDir().resolve("abyss_essentials").resolve("session.json");
    }

    /** Shared session file written by Abyss Launcher PC/Desktop across all instances. */
    public static Path sharedLauncherSessionFile() {
        String home = System.getProperty("user.home", "");
        if (home == null || home.isBlank()) return null;
        return Path.of(home, ".abysslauncher", "session.json");
    }

    public static Optional<PortalSession> read() {
        Optional<PortalSession> local = readFrom(sessionFile());
        if (local.isPresent()) return local;
        Path shared = sharedLauncherSessionFile();
        return shared != null ? readFrom(shared) : Optional.empty();
    }

    public static Optional<PortalSession> readFrom(Path file) {
        if (file == null || !Files.isRegularFile(file)) return Optional.empty();
        try {
            if (Files.size(file) > 32 * 1024) return Optional.empty();
            JsonObject json = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            String portalUrl = firstString(json, "portalUrl", "portal_url", "backend_url", "backendUrl");
            String token = firstString(json, "token", "accessToken", "access_token");
            URI uri = validatePortalUri(portalUrl);
            if (uri == null) return Optional.empty();
            String cleanToken = token == null ? "" : token.trim();
            if (cleanToken.isEmpty() || cleanToken.length() > MAX_TOKEN_LEN) return Optional.empty();
            return Optional.of(new PortalSession(uri, cleanToken));
        } catch (IOException | IllegalStateException | IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    private static String firstString(JsonObject json, String... keys) {
        for (String key : keys) {
            if (json.has(key) && json.get(key).isJsonPrimitive()) {
                String v = json.get(key).getAsString().trim();
                if (!v.isEmpty()) return v;
            }
        }
        return "";
    }

    public static boolean save(URI portalUri, String token) {
        return saveTo(sessionFile(), portalUri, token);
    }

    public static boolean saveTo(Path file, URI portalUri, String token) {
        if (file == null || portalUri == null || token == null) return false;
        URI safeUri = validatePortalUri(portalUri.toString());
        String cleanToken = token.trim();
        if (safeUri == null || cleanToken.isEmpty() || cleanToken.length() > MAX_TOKEN_LEN) {
            return false;
        }
        try {
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            JsonObject json = new JsonObject();
            json.addProperty("portalUrl", safeUri.toString().replaceAll("/+$", ""));
            json.addProperty("token", cleanToken);
            Files.writeString(file, GSON.toJson(json), StandardCharsets.UTF_8);
            trySetOwnerOnly(file);
            return true;
        } catch (IOException ex) {
            return false;
        }
    }

    public static boolean clear() {
        return clearAt(sessionFile());
    }

    public static boolean clearAt(Path file) {
        if (file == null) return false;
        try {
            return Files.deleteIfExists(file);
        } catch (IOException ex) {
            return false;
        }
    }

    /** Derives the HTTPS Supabase origin from portalUri when pointing to a Supabase Edge Function URL. */
    public String supabaseBaseUrl() {
        if (portalUri != null && portalUri.getHost() != null
                && portalUri.getPath() != null && portalUri.getPath().startsWith("/functions/v1")) {
            return "https://" + portalUri.getHost() + (portalUri.getPort() > 0 ? ":" + portalUri.getPort() : "");
        }
        return DEFAULT_SUPABASE_URL;
    }

    /** Validates that the portal URL is strictly HTTPS, has a host, has no embedded credentials, and no CRLF. */
    public static URI validatePortalUri(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) return null;
        String trimmed = rawUrl.trim().replaceAll("/+$", "");
        if (trimmed.contains("\r") || trimmed.contains("\n") || trimmed.contains("\\")) return null;
        try {
            URI uri = URI.create(trimmed);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getHost().isBlank()) {
                return null;
            }
            if (uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null) {
                return null;
            }
            return uri;
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static void trySetOwnerOnly(Path file) {
        try {
            Set<PosixFilePermission> perms = EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
            Files.setPosixFilePermissions(file, perms);
        } catch (UnsupportedOperationException | IOException ignored) {
            // Non-POSIX filesystems (Windows) manage permissions via user profile ACLs.
        }
    }
}
