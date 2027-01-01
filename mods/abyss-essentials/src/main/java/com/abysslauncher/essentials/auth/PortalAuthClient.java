package com.abysslauncher.essentials.auth;

import com.abysslauncher.essentials.api.PortalApi;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * Pure-JVM HTTPS authentication client for in-game Abyss login with automatic refresh-token rotation.
 * Players stay logged in across restarts and 1-hour JWT expirations until they sign out, revoke their
 * session, or change their password.
 *
 * SECURITY:
 *   - Never logs or persists user passwords or raw tokens.
 *   - Single-flight refresh lock prevents concurrent double-refresh invalidating rotating tokens.
 *   - Strictly HTTPS, no redirects, 10s timeout, same-host pinned.
 */
public final class PortalAuthClient {
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final Gson GSON = new Gson();
    private static final Object REFRESH_LOCK = new Object();
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(TIMEOUT)
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    private PortalAuthClient() {}

    public static boolean isSupabaseFunctionUrl(URI base) {
        return base != null
                && "https".equalsIgnoreCase(base.getScheme())
                && base.getHost() != null
                && base.getHost().toLowerCase().endsWith(".supabase.co")
                && base.getRawPath() != null
                && base.getRawPath().contains("/functions/v1/");
    }

    public static URI supabaseAuthTokenUri(URI base) {
        if (!isSupabaseFunctionUrl(base)) {
            throw new IllegalArgumentException("Not a Supabase Edge Function URL.");
        }
        return URI.create("https://" + base.getRawAuthority() + "/auth/v1/token?grant_type=password");
    }

    public static CompletableFuture<AuthResult> loginWithPassword(
            String rawPortalUrl, String identifier, String password, String clientLabel) {
        URI base = PortalSession.validatePortalUri(rawPortalUrl);
        if (base == null) {
            return CompletableFuture.completedFuture(AuthResult.fail("Enter a valid HTTPS portal URL."));
        }
        String id = identifier == null ? "" : identifier.trim();
        if (id.isEmpty()) {
            return CompletableFuture.completedFuture(AuthResult.fail("Enter your Abyss ID, username, or email."));
        }
        if (password == null || password.isEmpty()) {
            return CompletableFuture.completedFuture(AuthResult.fail("Enter your Abyss password."));
        }
        URI target;
        try {
            target = PortalApi.validateAndResolve(base, "/api/launcher/login");
        } catch (IllegalArgumentException ex) {
            return CompletableFuture.completedFuture(AuthResult.fail("Portal URL is invalid or unsafe."));
        }

        JsonObject body = new JsonObject();
        body.addProperty("identifier", id);
        body.addProperty("password", password);
        body.addProperty("client", clientLabel == null || clientLabel.isBlank() ? "Abyss Essentials MC 1.21.4" : clientLabel);

        HttpRequest req = HttpRequest.newBuilder(target)
                .timeout(TIMEOUT)
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(body)))
                .build();

        return HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString())
                .handle((res, err) -> {
                    if (err != null) {
                        Throwable root = err.getCause() != null ? err.getCause() : err;
                        boolean timeout = root instanceof HttpTimeoutException;
                        return AuthResult.fail(timeout
                                ? "Login request timed out. Check your internet connection."
                                : "Cannot reach Abyss Portal. Check connection or Portal URL.");
                    }
                    int code = res.statusCode();
                    String text = res.body() == null ? "" : res.body();
                    if (code < 200 || code >= 300) {
                        return AuthResult.fail(friendlyError(code, text));
                    }
                    JsonObject json = parseObject(text);
                    String token = extractToken(json);
                    if (token == null || token.isBlank()) {
                        return AuthResult.fail("Portal responded without a session token. Try Token Login.");
                    }
                    String refreshToken = extractRefreshToken(json);
                    long expiresAt = extractExpiresAt(json);
                    String username = extractUsername(json, id);
                    return AuthResult.ok(new PortalSession(base, token, refreshToken, expiresAt), username);
                });
    }

    /**
     * Async single-flight session refresh using POST /api/launcher/refresh.
     * Persists rotated tokens atomically to disk when successful.
     */
    public static CompletableFuture<RefreshResult> refreshSession(PortalSession current) {
        return CompletableFuture.supplyAsync(() -> refreshSessionSync(current));
    }

    /** Synchronous single-flight session refresh for background workers. */
    public static RefreshResult refreshSessionSync(PortalSession current) {
        if (current == null || current.portalUri() == null || !current.hasRefreshToken()) {
            return RefreshResult.revoked("No refresh token saved. Please sign in once.");
        }
        synchronized (REFRESH_LOCK) {
            // Double-check disk in case another thread already rotated the token.
            try {
                Optional<PortalSession> disk = PortalSession.read();
                if (disk.isPresent()
                        && !disk.get().token().equals(current.token())
                        && disk.get().hasRefreshToken()
                        && !disk.get().isExpiringSoon(60L)) {
                    return RefreshResult.ok(disk.get());
                }
            } catch (RuntimeException ignored) {
                // FabricLoader unavailable in pure unit tests.
            }

            URI target;
            try {
                target = PortalApi.validateAndResolve(current.portalUri(), "/api/launcher/refresh");
            } catch (IllegalArgumentException ex) {
                return RefreshResult.transientFailure("Portal URL invalid.");
            }
            return refreshWithEndpointSync(HTTP, target, current, true);
        }
    }

    /** Testable refresh helper using caller-supplied HttpClient and target URI. */
    public static RefreshResult refreshWithEndpointSync(
            HttpClient client, URI refreshUri, PortalSession current, boolean persistToDisk) {
        if (current == null || !current.hasRefreshToken() || refreshUri == null) {
            return RefreshResult.revoked("No refresh token available.");
        }
        try {
            JsonObject body = new JsonObject();
            body.addProperty("refreshToken", current.refreshToken());
            HttpRequest req = HttpRequest.newBuilder(refreshUri)
                    .timeout(TIMEOUT)
                    .header("Accept", "application/json")
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(body)))
                    .build();

            HttpResponse<String> res = client.send(req, HttpResponse.BodyHandlers.ofString());
            int code = res.statusCode();
            String text = res.body() == null ? "" : res.body();
            if (code == 401 || code == 403 || code == 400) {
                return RefreshResult.revoked(friendlyError(code, text));
            }
            if (code < 200 || code >= 300) {
                return RefreshResult.transientFailure("Portal temporarily unavailable (HTTP " + code + ").");
            }
            JsonObject json = parseObject(text);
            String newToken = extractToken(json);
            if (newToken == null || newToken.isBlank()) {
                return RefreshResult.transientFailure("Portal returned no refreshed token.");
            }
            String newRefresh = extractRefreshToken(json);
            if (newRefresh.isEmpty()) newRefresh = current.refreshToken();
            long newExpiresAt = extractExpiresAt(json);
            PortalSession refreshed = new PortalSession(current.portalUri(), newToken, newRefresh, newExpiresAt);
            if (persistToDisk) {
                PortalSession.persistRefreshed(current, refreshed);
            }
            return RefreshResult.ok(refreshed);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return RefreshResult.transientFailure("Refresh interrupted.");
        } catch (Exception ex) {
            return RefreshResult.transientFailure("Cannot reach Abyss Portal right now.");
        }
    }

    public static CompletableFuture<AuthResult> verifyToken(String rawPortalUrl, String rawToken) {
        URI base = PortalSession.validatePortalUri(rawPortalUrl);
        if (base == null) {
            return CompletableFuture.completedFuture(AuthResult.fail("Enter a valid HTTPS portal URL."));
        }
        String token = rawToken == null ? "" : rawToken.trim();
        if (token.isEmpty() || token.length() > PortalSession.MAX_TOKEN_LEN) {
            return CompletableFuture.completedFuture(AuthResult.fail("Paste a valid session token."));
        }
        URI target;
        try {
            target = PortalApi.validateAndResolve(base, "/api/launcher/bootstrap");
        } catch (IllegalArgumentException ex) {
            return CompletableFuture.completedFuture(AuthResult.fail("Portal URL is invalid or unsafe."));
        }

        HttpRequest req = HttpRequest.newBuilder(target)
                .timeout(TIMEOUT)
                .header("Accept", "application/json")
                .header("Authorization", "Bearer " + token)
                .GET()
                .build();

        return HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString())
                .handle((res, err) -> {
                    if (err != null) {
                        Throwable root = err.getCause() != null ? err.getCause() : err;
                        boolean timeout = root instanceof HttpTimeoutException;
                        return AuthResult.fail(timeout
                                ? "Token verification timed out."
                                : "Cannot reach Abyss Portal.");
                    }
                    int code = res.statusCode();
                    String text = res.body() == null ? "" : res.body();
                    if (code < 200 || code >= 300) {
                        return AuthResult.fail(friendlyError(code, text));
                    }
                    JsonObject json = parseObject(text);
                    String username = extractUsername(json, "Player");
                    return AuthResult.ok(new PortalSession(base, token), username);
                });
    }

    /** Extracts a bearer token from common portal/Supabase response JSON shapes. */
    public static String extractToken(JsonObject json) {
        if (json == null) return null;
        for (String key : new String[]{"token", "accessToken", "access_token"}) {
            String v = stringField(json, key);
            if (!v.isEmpty()) return v;
        }
        if (json.has("session") && json.get("session").isJsonObject()) {
            JsonObject session = json.getAsJsonObject("session");
            for (String key : new String[]{"token", "accessToken", "access_token"}) {
                String v = stringField(session, key);
                if (!v.isEmpty()) return v;
            }
        }
        return null;
    }

    /** Extracts a refresh token from common portal/Supabase response JSON shapes. */
    public static String extractRefreshToken(JsonObject json) {
        if (json == null) return "";
        for (String key : new String[]{"refreshToken", "refresh_token"}) {
            String v = stringField(json, key);
            if (!v.isEmpty()) return v;
        }
        if (json.has("session") && json.get("session").isJsonObject()) {
            JsonObject session = json.getAsJsonObject("session");
            for (String key : new String[]{"refreshToken", "refresh_token"}) {
                String v = stringField(session, key);
                if (!v.isEmpty()) return v;
            }
        }
        return "";
    }

    /** Extracts epoch-second expiry timestamp from expiresAt/expires_at or expiresIn/expires_in. */
    public static long extractExpiresAt(JsonObject json) {
        if (json == null) return 0L;
        for (String key : new String[]{"expiresAt", "expires_at"}) {
            long v = longField(json, key);
            if (v > 0L) return v > 10_000_000_000L ? v / 1000L : v;
        }
        for (String key : new String[]{"expiresIn", "expires_in"}) {
            long secs = longField(json, key);
            if (secs > 0L) return (System.currentTimeMillis() / 1000L) + secs;
        }
        if (json.has("session") && json.get("session").isJsonObject()) {
            return extractExpiresAt(json.getAsJsonObject("session"));
        }
        return 0L;
    }

    public static String extractUsername(JsonObject json, String fallback) {
        if (json != null && json.has("profile") && json.get("profile").isJsonObject()) {
            String u = stringField(json.getAsJsonObject("profile"), "username");
            if (!u.isEmpty()) return u;
        }
        if (json != null) {
            String u = stringField(json, "username");
            if (!u.isEmpty()) return u;
        }
        return fallback == null || fallback.isBlank() ? "Player" : fallback;
    }

    public static String friendlyError(int statusCode, String body) {
        JsonObject json = parseObject(body);
        String msg = json != null ? stringField(json, "error") : "";
        if (msg.isEmpty() && json != null) msg = stringField(json, "message");
        if (!msg.isEmpty() && msg.length() <= 140) return msg;
        return switch (statusCode) {
            case 400 -> "Invalid login details.";
            case 401 -> "Incorrect ID/password or expired token.";
            case 403 -> "Access denied by portal.";
            case 404 -> "Login endpoint not found on this portal URL.";
            case 429 -> "Too many login attempts. Wait a moment and retry.";
            default -> "Portal login failed (HTTP " + statusCode + ").";
        };
    }

    private static JsonObject parseObject(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            JsonElement el = JsonParser.parseString(raw);
            return el.isJsonObject() ? el.getAsJsonObject() : null;
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static String stringField(JsonObject obj, String key) {
        try {
            return obj != null && obj.has(key) && !obj.get(key).isJsonNull() && obj.get(key).isJsonPrimitive()
                    ? obj.get(key).getAsString().trim() : "";
        } catch (RuntimeException ex) {
            return "";
        }
    }

    private static long longField(JsonObject obj, String key) {
        try {
            return obj != null && obj.has(key) && !obj.get(key).isJsonNull() && obj.get(key).isJsonPrimitive()
                    ? obj.get(key).getAsLong() : 0L;
        } catch (RuntimeException ex) {
            return 0L;
        }
    }

    public enum RefreshStatus { OK, REVOKED_OR_CHANGED, TRANSIENT_FAILURE }

    public record RefreshResult(RefreshStatus status, PortalSession session, String error) {
        public boolean ok() { return status == RefreshStatus.OK && session != null; }
        public boolean revoked() { return status == RefreshStatus.REVOKED_OR_CHANGED; }
        public static RefreshResult ok(PortalSession session) {
            return new RefreshResult(RefreshStatus.OK, session, "");
        }
        public static RefreshResult revoked(String error) {
            return new RefreshResult(RefreshStatus.REVOKED_OR_CHANGED, null, error == null ? "Session revoked." : error);
        }
        public static RefreshResult transientFailure(String error) {
            return new RefreshResult(RefreshStatus.TRANSIENT_FAILURE, null, error == null ? "Network unavailable." : error);
        }
    }

    public record AuthResult(boolean ok, PortalSession session, String username, String error) {
        public static AuthResult ok(PortalSession session, String username) {
            return new AuthResult(true, session, username, "");
        }
        public static AuthResult fail(String error) {
            return new AuthResult(false, null, "", error == null ? "Login failed." : error);
        }
    }
}
