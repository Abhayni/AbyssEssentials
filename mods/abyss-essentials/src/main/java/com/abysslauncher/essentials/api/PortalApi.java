package com.abysslauncher.essentials.api;

import com.abysslauncher.essentials.auth.PortalSession;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

public final class PortalApi {
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
    private final PortalSession session;

    public PortalApi(PortalSession session) { this.session = session; }

    public CompletableFuture<JsonElement> get(String path) { return request("GET", path, null); }
    public CompletableFuture<JsonElement> post(String path, String jsonBody) { return request("POST", path, jsonBody); }

    private CompletableFuture<JsonElement> request(String method, String path, String jsonBody) {
        URI uri;
        try {
            if (!path.startsWith("/api/") || path.startsWith("//")) throw new IllegalArgumentException("Invalid portal API path.");
            uri = session.portalUri().resolve(path);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || !session.portalUri().getHost().equalsIgnoreCase(uri.getHost())) {
                throw new IllegalArgumentException("Portal request must stay on the configured HTTPS host.");
            }
        } catch (RuntimeException ex) {
            return CompletableFuture.failedFuture(new PortalException("Portal URL is invalid or unsafe.", ex));
        }
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
                .timeout(TIMEOUT)
                .header("Accept", "application/json")
                .header("Authorization", "Bearer " + session.token());
        if (jsonBody == null) builder.method(method, HttpRequest.BodyPublishers.noBody());
        else builder.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(jsonBody));

        return client.sendAsync(builder.build(), HttpResponse.BodyHandlers.ofString())
                .handle((response, error) -> {
                    if (error != null) throw new java.util.concurrent.CompletionException(new PortalException("Portal is offline or timed out.", error));
                    if (response.statusCode() == 401) throw new java.util.concurrent.CompletionException(new PortalException("Your Abyss session expired. Sign in again in the launcher."));
                    if (response.statusCode() < 200 || response.statusCode() >= 300) {
                        throw new java.util.concurrent.CompletionException(new PortalException("Portal request failed (HTTP " + response.statusCode() + ")."));
                    }
                    try { return response.body().isBlank() ? JsonParser.parseString("{}") : JsonParser.parseString(response.body()); }
                    catch (RuntimeException ex) { throw new java.util.concurrent.CompletionException(new PortalException("Portal returned invalid JSON.", ex)); }
                });
    }

    public static final class PortalException extends RuntimeException {
        public PortalException(String message) { super(message); }
        public PortalException(String message, Throwable cause) { super(message, cause); }
    }
}
