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
import java.util.concurrent.CompletableFuture;

/**
 * Pure-JVM HTTPS authentication client for in-game Abyss login.
 * Supports:
 *   1. Abyss ID / Username / Email + Password via POST /api/launcher/login
 *   2. Direct session token verification via GET /api/launcher/bootstrap
 *
 * SECURITY:
 *   - Never logs or persists user passwords.
 *   - Strictly HTTPS, no redirects, 10s timeout, same-host pinned.
 */
public final class PortalAuthClient {
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final Gson GSON = new Gson();
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(TIMEOUT)
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    private PortalAuthClient() {}

    public static CompletableFuture<AuthResult> loginWithPassword(
            String rawPortalUrl, String identifier, String password, String clientLabel) {
        URI base = PortalSession.validatePortalUri(rawPortalUrl);
        if (base == null) {
            return CompletableFuture.completedFuture(AuthResult.fail("Enter a valid HTTPS portal URL (e.g. https://abyss-launcher.cloud.run)."));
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
                    String username = extractUsername(json, id);
                    return AuthResult.ok(new PortalSession(base, token), username);
                });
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

    public record AuthResult(boolean ok, PortalSession session, String username, String error) {
        public static AuthResult ok(PortalSession session, String username) {
            return new AuthResult(true, session, username, "");
        }
        public static AuthResult fail(String error) {
            return new AuthResult(false, null, "", error == null ? "Login failed." : error);
        }
    }
}
