package com.abysslauncher.essentials.api;

import com.abysslauncher.essentials.auth.PortalAuthClient;
import com.abysslauncher.essentials.auth.PortalSession;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * HTTPS client for the Abyss Portal with strict host pinning, bounded GET retries,
 * Retry-After support, explicit timeout errors, and automatic refresh-token rotation
 * so players stay signed in until their password changes or the session is revoked.
 */
public final class PortalApi {
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final int MAX_GET_RETRIES = 1;
    private static final long DEFAULT_RETRY_DELAY_MS = 1_200L;
    private static final long MAX_RETRY_DELAY_MS = 10_000L;
    private static final long REFRESH_LEEWAY_SECONDS = 90L;
    private static final AtomicBoolean AUTH_EXPIRED = new AtomicBoolean(false);
    private static volatile String LAST_TOKEN = "";

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(TIMEOUT)
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private volatile PortalSession session;

    public PortalApi(PortalSession session) {
        this.session = session;
        String token = session != null ? session.token() : "";
        if (!token.equals(LAST_TOKEN)) {
            LAST_TOKEN = token;
            AUTH_EXPIRED.set(false);
        }
    }

    public static boolean isAuthExpired() { return AUTH_EXPIRED.get(); }

    public static void clearAuthExpired() { AUTH_EXPIRED.set(false); }

    public CompletableFuture<JsonElement> get(String path) { return requestWithRefresh("GET", path, null, 0, false); }
    public CompletableFuture<JsonElement> post(String path, String jsonBody) { return requestWithRefresh("POST", path, jsonBody, 0, false); }

    private CompletableFuture<JsonElement> requestWithRefresh(String method, String path, String jsonBody, int attempt, boolean refreshed) {
        PortalSession cur = this.session;
        if (cur != null && !refreshed && cur.hasRefreshToken() && cur.isExpiringSoon(REFRESH_LEEWAY_SECONDS)) {
            return PortalAuthClient.refreshSession(cur).thenCompose(rr -> {
                if (rr.ok()) {
                    adoptSession(rr.session());
                    return request(method, path, jsonBody, attempt, true, false);
                }
                if (rr.revoked()) {
                    AUTH_EXPIRED.set(true);
                    return CompletableFuture.failedFuture(new PortalException(401,
                            "Your Abyss login expired or your password changed. Sign in again."));
                }
                // Transient failure: NEVER log the player out during a temporary outage.
                if (cur.isExpiringSoon(0L)) {
                    return CompletableFuture.failedFuture(new PortalException(503,
                            "Could not refresh login right now. Check your internet connection."));
                }
                return request(method, path, jsonBody, attempt, true, true);
            });
        }
        return request(method, path, jsonBody, attempt, refreshed, false);
    }

    private void adoptSession(PortalSession next) {
        if (next == null) return;
        this.session = next;
        LAST_TOKEN = next.token();
        AUTH_EXPIRED.set(false);
    }

    private CompletableFuture<JsonElement> request(String method, String path, String jsonBody, int attempt, boolean refreshed, boolean transientRefreshFailed) {
        PortalSession cur = this.session;
        URI uri;
        try {
            uri = validateAndResolve(cur.portalUri(), path);
        } catch (RuntimeException ex) {
            return CompletableFuture.failedFuture(new PortalException("Portal URL is invalid or unsafe.", ex));
        }
        if (AUTH_EXPIRED.get() && !cur.hasRefreshToken()) {
            return CompletableFuture.failedFuture(new PortalException(401, "Your Abyss session expired. Sign in again in-game or in the launcher."));
        }
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
                .timeout(TIMEOUT)
                .header("Accept", "application/json")
                .header("Authorization", "Bearer " + cur.token());
        if (jsonBody == null) builder.method(method, HttpRequest.BodyPublishers.noBody());
        else builder.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(jsonBody));

        boolean canRetry = "GET".equals(method) && attempt < MAX_GET_RETRIES;
        return client.sendAsync(builder.build(), HttpResponse.BodyHandlers.ofString())
                .handle((response, error) -> {
                    if (error != null) {
                        Throwable cause = unwrap(error);
                        boolean timeout = cause instanceof HttpTimeoutException;
                        if (canRetry) {
                            return retryAfter(method, path, jsonBody, attempt + 1, DEFAULT_RETRY_DELAY_MS, refreshed, transientRefreshFailed);
                        }
                        throw new CompletionException(new PortalException(
                                timeout ? "Portal request timed out." : "Portal is offline or unreachable.", error));
                    }
                    int code = response.statusCode();
                    if (code == 401) {
                        if (transientRefreshFailed) {
                            return CompletableFuture.<JsonElement>failedFuture(new PortalException(503,
                                    "Could not refresh login right now. Check your internet connection."));
                        }
                        if (!refreshed && cur.hasRefreshToken()) {
                            return PortalAuthClient.refreshSession(cur).thenCompose(rr -> {
                                if (rr.ok()) {
                                    adoptSession(rr.session());
                                    return request(method, path, jsonBody, attempt, true, false);
                                }
                                if (rr.revoked()) {
                                    AUTH_EXPIRED.set(true);
                                    return CompletableFuture.<JsonElement>failedFuture(new PortalException(401,
                                            "Your Abyss login expired or your password changed. Sign in again."));
                                }
                                // Keep player logged in across temporary outages.
                                return CompletableFuture.<JsonElement>failedFuture(new PortalException(503,
                                        "Could not refresh login right now. Check your internet connection."));
                            });
                        }
                        AUTH_EXPIRED.set(true);
                        throw new CompletionException(new PortalException(401, "Your Abyss session expired. Sign in again in-game or in the launcher."));
                    }
                    if (code == 429 || code == 502 || code == 503 || code == 504) {
                        if (canRetry) {
                            long delayMs = parseRetryAfterMs(response.headers().firstValue("Retry-After").orElse(""));
                            return retryAfter(method, path, jsonBody, attempt + 1, delayMs, refreshed, transientRefreshFailed);
                        }
                        throw new CompletionException(new PortalException(code,
                                code == 429 ? "Portal rate limit reached. Please wait." : "Portal temporarily unavailable (HTTP " + code + ")."));
                    }
                    if (code < 200 || code >= 300) {
                        String detail = extractErrorMessage(response.body(), code);
                        throw new CompletionException(new PortalException(code, detail));
                    }
                    AUTH_EXPIRED.set(false);
                    try {
                        String body = response.body();
                        JsonElement parsed = (body == null || body.isBlank()) ? JsonParser.parseString("{}") : JsonParser.parseString(body);
                        return CompletableFuture.completedFuture(parsed);
                    } catch (RuntimeException ex) {
                        throw new CompletionException(new PortalException("Portal returned invalid JSON.", ex));
                    }
                }).thenCompose(f -> f);
    }

    private static String extractErrorMessage(String rawBody, int code) {
        if (rawBody != null && !rawBody.isBlank()) {
            try {
                JsonElement el = JsonParser.parseString(rawBody);
                if (el.isJsonObject()) {
                    var obj = el.getAsJsonObject();
                    for (String key : new String[]{"error", "message"}) {
                        if (obj.has(key) && obj.get(key).isJsonPrimitive()) {
                            String msg = obj.get(key).getAsString().replaceAll("[\\r\\n\\t]", " ").trim();
                            if (!msg.isEmpty()) {
                                return msg.length() > 140 ? msg.substring(0, 140) : msg;
                            }
                        }
                    }
                }
            } catch (RuntimeException ignored) {}
        }
        return "Portal request failed (HTTP " + code + ").";
    }

    private CompletableFuture<JsonElement> retryAfter(
            String method, String path, String jsonBody, int nextAttempt, long delayMs, boolean refreshed, boolean transientRefreshFailed) {
        long safeDelay = Math.max(200L, Math.min(MAX_RETRY_DELAY_MS, delayMs));
        return CompletableFuture.supplyAsync(() -> null,
                CompletableFuture.delayedExecutor(safeDelay, TimeUnit.MILLISECONDS))
                .thenCompose(ignored -> request(method, path, jsonBody, nextAttempt, refreshed, transientRefreshFailed));
    }

    public static URI validateAndResolve(URI base, String path) {
        if (base == null || !"https".equalsIgnoreCase(base.getScheme()) || base.getHost() == null || base.getUserInfo() != null) {
            throw new IllegalArgumentException("Portal request must stay on the configured HTTPS host.");
        }
        if (path == null || !path.startsWith("/api/") || path.startsWith("//")
                || path.contains("\r") || path.contains("\n") || path.contains("\\") || path.contains("..")) {
            throw new IllegalArgumentException("Invalid portal API path.");
        }
        String basePath = base.getRawPath() == null ? "" : base.getRawPath().replaceAll("/+$", "");
        URI uri;
        if (basePath.isEmpty()) {
            uri = base.resolve(path);
        } else {
            String full = "https://" + base.getRawAuthority() + basePath + path;
            uri = URI.create(full);
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null
                || !base.getHost().equalsIgnoreCase(uri.getHost())) {
            throw new IllegalArgumentException("Portal request must stay on the configured HTTPS host.");
        }
        return uri;
    }

    public static long parseRetryAfterMs(String header) {
        if (header == null || header.isBlank()) return DEFAULT_RETRY_DELAY_MS;
        try {
            long seconds = Long.parseLong(header.trim());
            return Math.max(500L, Math.min(MAX_RETRY_DELAY_MS, seconds * 1000L));
        } catch (NumberFormatException ignored) {
            return DEFAULT_RETRY_DELAY_MS;
        }
    }

    public static boolean isEndpointMissing(Throwable failure) {
        int code = statusCodeOf(failure);
        return code == 404 || code == 405 || code == 501;
    }

    public static boolean isAuthFailure(Throwable failure) {
        return statusCodeOf(failure) == 401;
    }

    public static int statusCodeOf(Throwable failure) {
        Throwable cursor = failure;
        while (cursor != null) {
            if (cursor instanceof PortalException ex && ex.statusCode() > 0) return ex.statusCode();
            cursor = cursor.getCause();
        }
        return 0;
    }

    private static Throwable unwrap(Throwable error) {
        Throwable cursor = error;
        while (cursor instanceof CompletionException && cursor.getCause() != null) cursor = cursor.getCause();
        return cursor;
    }

    public static final class PortalException extends RuntimeException {
        private final int statusCode;
        public PortalException(String message) { this(0, message); }
        public PortalException(int statusCode, String message) { super(message); this.statusCode = statusCode; }
        public PortalException(String message, Throwable cause) { super(message, cause); this.statusCode = 0; }
        public int statusCode() { return statusCode; }
        public boolean isAuthExpired() { return statusCode == 401; }
    }
}
