package com.abysslauncher.essentials.auth;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Local HTTPS Abyss portal session reader/writer (<gameDir>/abyss_essentials/session.json).
 * Persists portalUrl + access token + rotating refreshToken + expiresAt so players stay signed in
 * across game restarts and 1-hour JWT expirations until they sign out, revoke, or change password.
 *
 * SECURITY: NEVER stores the user's password. Uses atomic writes with owner-only POSIX perms.
 */
public record PortalSession(URI portalUri, String token, String refreshToken, long expiresAtEpochSec) {
    public static final String DEFAULT_PORTAL_URL = "https://pxevwfkhrlesfsllsoqm.supabase.co/functions/v1/abyss-api";
    public static final String DEFAULT_WEB_URL = "https://abhayni.github.io/abyss-accounts/";
    public static final String DEFAULT_SUPABASE_URL = "https://pxevwfkhrlesfsllsoqm.supabase.co";
    public static final String DEFAULT_SUPABASE_PUBLISHABLE_KEY = "sb_publishable_FD16I_-Chtq84rw60nj4lA_KmvRSwex";
    public static final String LEGACY_CLOUD_RUN_URL = "https://abyss-launcher.cloud.run";
    public static final int MAX_TOKEN_LEN = 8192;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public PortalSession(URI portalUri, String token) {
        this(portalUri, token, "", 0L);
    }

    public PortalSession {
        refreshToken = refreshToken == null ? "" : refreshToken.trim();
        if (expiresAtEpochSec < 0L) expiresAtEpochSec = 0L;
        // Normalize millisecond timestamps (13 digits) into epoch seconds.
        if (expiresAtEpochSec > 10_000_000_000L) expiresAtEpochSec = expiresAtEpochSec / 1000L;
    }

    public boolean hasRefreshToken() {
        return refreshToken != null && !refreshToken.isEmpty() && refreshToken.length() <= MAX_TOKEN_LEN;
    }

    public boolean isExpiringSoon(long leewaySeconds) {
        if (expiresAtEpochSec <= 0L) return false;
        long nowSec = System.currentTimeMillis() / 1000L;
        return nowSec + Math.max(0L, leewaySeconds) >= expiresAtEpochSec;
    }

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
            String refresh = firstString(json, "refreshToken", "refresh_token");
            long expiresAt = firstLong(json, "expiresAt", "expires_at");
            URI uri = validatePortalUri(portalUrl);
            if (uri == null) return Optional.empty();
            String cleanToken = token == null ? "" : token.trim();
            if (cleanToken.isEmpty() || cleanToken.length() > MAX_TOKEN_LEN) return Optional.empty();
            if (refresh.length() > MAX_TOKEN_LEN) refresh = "";
            return Optional.of(new PortalSession(uri, cleanToken, refresh, expiresAt));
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

    private static long firstLong(JsonObject json, String... keys) {
        for (String key : keys) {
            if (json.has(key) && json.get(key).isJsonPrimitive()) {
                JsonElement el = json.get(key);
                try {
                    long v = el.getAsLong();
                    if (v > 0L) return v;
                } catch (NumberFormatException ignored) {
                    // Ignore non-numeric expiry values.
                }
            }
        }
        return 0L;
    }

    public static boolean save(PortalSession session) {
        return saveTo(sessionFile(), session);
    }

    public static boolean save(URI portalUri, String token) {
        return saveTo(sessionFile(), new PortalSession(portalUri, token, "", 0L));
    }

    public static boolean saveTo(Path file, URI portalUri, String token) {
        return saveTo(file, new PortalSession(portalUri, token, "", 0L));
    }

    public static boolean saveTo(Path file, PortalSession session) {
        if (file == null || session == null || session.portalUri() == null || session.token() == null) return false;
        URI safeUri = validatePortalUri(session.portalUri().toString());
        String cleanToken = session.token().trim();
        if (safeUri == null || cleanToken.isEmpty() || cleanToken.length() > MAX_TOKEN_LEN) {
            return false;
        }
        try {
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            JsonObject json = new JsonObject();
            json.addProperty("portalUrl", safeUri.toString().replaceAll("/+$", ""));
            json.addProperty("token", cleanToken);
            if (session.hasRefreshToken()) {
                json.addProperty("refreshToken", session.refreshToken());
            }
            if (session.expiresAtEpochSec() > 0L) {
                json.addProperty("expiresAt", session.expiresAtEpochSec());
            }
            Path tmp = file.resolveSibling(file.getFileName().toString() + ".tmp");
            Files.writeString(tmp, GSON.toJson(json), StandardCharsets.UTF_8);
            trySetOwnerOnly(tmp);
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            trySetOwnerOnly(file);
            return true;
        } catch (IOException ex) {
            return false;
        }
    }

    /** Updates whichever session file currently stores the matching refresh token (or local sessionFile). */
    public static boolean persistRefreshed(PortalSession previous, PortalSession refreshed) {
        if (refreshed == null) return false;
        try {
            Path local = sessionFile();
            Optional<PortalSession> localCur = readFrom(local);
            if (localCur.isPresent() && previous != null && localCur.get().refreshToken().equals(previous.refreshToken())) {
                return saveTo(local, refreshed);
            }
            Path shared = sharedLauncherSessionFile();
            if (shared != null) {
                Optional<PortalSession> sharedCur = readFrom(shared);
                if (sharedCur.isPresent() && previous != null && sharedCur.get().refreshToken().equals(previous.refreshToken())) {
                    return saveTo(shared, refreshed);
                }
            }
            return saveTo(local, refreshed);
        } catch (RuntimeException ex) {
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
