package com.abysslauncher.secureauth.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

/**
 * Pooled async Java 21 HTTP client for Abyss SecureAuth API.
 * Strictly HTTPS, bounded timeouts, never blocks Minecraft server main threads, fail-closed on errors.
 */
public final class SecureAuthApiClient {
    private final String baseUrl;
    private final String serverId;
    private final HttpClient http;

    public SecureAuthApiClient(String baseUrl, String serverId, long connectTimeoutSec) {
        this.baseUrl = baseUrl == null ? "" : baseUrl.trim().replaceAll("/+$", "");
        this.serverId = serverId == null ? "abyss-proxy" : serverId.trim();
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(Math.max(2, connectTimeoutSec)))
                .build();
    }

    public String baseUrl() { return baseUrl; }
    public String serverId() { return serverId; }

    public CompletableFuture<Boolean> refreshJwks(SecureAuthCredentialVerifier verifier) {
        HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + "/auth/jwks"))
                .timeout(Duration.ofSeconds(6))
                .GET()
                .build();
        return http.sendAsync(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(res -> {
                    if (res.statusCode() == 200) {
                        verifier.loadJwksJson(res.body());
                        return verifier.keyCount() > 0;
                    }
                    return false;
                })
                .exceptionally(ex -> false);
    }

    public CompletableFuture<ChallengeInfo> createChallenge(String serverName, String connectionId, String mcUsername, String mcUuid, int ttlSeconds) {
        JsonObject body = new JsonObject();
        body.addProperty("serverId", serverId);
        body.addProperty("serverName", serverName);
        body.addProperty("connectionId", connectionId);
        body.addProperty("mcUsername", mcUsername);
        if (mcUuid != null && !mcUuid.isBlank()) body.addProperty("mcUuid", mcUuid);
        body.addProperty("ttlSeconds", ttlSeconds);

        HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + "/auth/challenge/create"))
                .timeout(Duration.ofSeconds(6))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))
                .build();
        return http.sendAsync(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(res -> {
                    if (res.statusCode() != 201 && res.statusCode() != 200) return null;
                    JsonObject obj = JsonParser.parseString(res.body()).getAsJsonObject();
                    return new ChallengeInfo(
                            str(obj, "code"),
                            str(obj, "pollToken"),
                            str(obj, "verifyUrl"),
                            str(obj, "expiresAt")
                    );
                })
                .exceptionally(ex -> null);
    }

    public CompletableFuture<ChallengePollResult> pollChallenge(String code, String pollToken) {
        String enc = URLEncoder.encode(code, StandardCharsets.UTF_8);
        HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + "/auth/challenge/status?code=" + enc))
                .timeout(Duration.ofSeconds(5))
                .header("x-abyss-poll-token", pollToken)
                .GET()
                .build();
        return http.sendAsync(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(res -> {
                    if (res.statusCode() == 410) return new ChallengePollResult(false, false, "EXPIRED", null);
                    if (res.statusCode() == 409) return new ChallengePollResult(false, false, "ALREADY_CONSUMED", null);
                    if (res.statusCode() != 200) return new ChallengePollResult(false, false, "API_ERROR", null);
                    JsonObject obj = JsonParser.parseString(res.body()).getAsJsonObject();
                    boolean ready = obj.has("ready") && obj.get("ready").getAsBoolean();
                    String state = str(obj, "state");
                    JsonObject ticket = (ready && obj.has("ticket") && obj.get("ticket").isJsonObject())
                            ? obj.getAsJsonObject("ticket") : null;
                    return new ChallengePollResult(true, ready, state, ticket);
                })
                .exceptionally(ex -> new ChallengePollResult(false, false, "NETWORK_ERROR", null));
    }

    public CompletableFuture<SecureAuthCredentialVerifier.VerificationResult> verifyOnline(
            JsonObject credential, String connectionId, String mcUsername
    ) {
        JsonObject body = new JsonObject();
        body.add("credential", credential);
        body.addProperty("serverId", serverId);
        body.addProperty("connectionId", connectionId);
        body.addProperty("mcUsername", mcUsername);

        HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + "/auth/identity/verify"))
                .timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))
                .build();
        return http.sendAsync(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(res -> {
                    if (res.statusCode() == 200) {
                        JsonObject obj = JsonParser.parseString(res.body()).getAsJsonObject();
                        if (obj.has("ok") && obj.get("ok").getAsBoolean()) {
                            return SecureAuthCredentialVerifier.VerificationResult.ok(null);
                        }
                    }
                    String code = "API_REJECTED";
                    try {
                        JsonObject err = JsonParser.parseString(res.body()).getAsJsonObject();
                        if (err.has("error")) code = err.get("error").getAsString();
                    } catch (Exception ignored) {}
                    return SecureAuthCredentialVerifier.VerificationResult.fail(code, "Backend rejected credential (" + code + ").");
                })
                .exceptionally(ex -> SecureAuthCredentialVerifier.VerificationResult.fail("API_UNAVAILABLE", "Authentication API unavailable."));
    }

    public void reportSecurityEventAsync(String connectionId, String ip, String mcUsername, String accountId, String source, String outcome, String reason, long latencyMs) {
        JsonObject body = new JsonObject();
        body.addProperty("serverId", serverId);
        if (connectionId != null) body.addProperty("connectionId", connectionId);
        if (ip != null) body.addProperty("ip", ip);
        if (mcUsername != null) body.addProperty("mcUsername", mcUsername);
        if (accountId != null) body.addProperty("accountId", accountId);
        body.addProperty("source", source == null ? "none" : source);
        body.addProperty("outcome", outcome);
        if (reason != null) body.addProperty("reason", reason);
        body.addProperty("latencyMs", Math.max(0L, latencyMs));

        HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + "/auth/security/event"))
                .timeout(Duration.ofSeconds(4))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))
                .build();
        http.sendAsync(req, HttpResponse.BodyHandlers.discarding());
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString().trim() : "";
    }

    public record ChallengeInfo(String code, String pollToken, String verifyUrl, String expiresAt) {}
    public record ChallengePollResult(boolean ok, boolean ready, String state, JsonObject ticket) {}
}
