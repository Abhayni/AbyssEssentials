package com.abysslauncher.essentials.auth;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Shared Abyss SecureAuth protocol helper (Java 17+, zero Minecraft/AWT deps).
 * Supports BOTH:
 *   - Legacy v1 Paper challenge (abyss:auth -> /api/server-auth/ticket)
 *   - Dual-source v2 Velocity challenge (abyss:auth_launcher & abyss:auth_mod -> /auth/credential/issue)
 * NEVER logs tokens or secrets.
 */
public final class AbyssServerAuthProtocol {
    public static final int PROTOCOL_VERSION = 1;
    public static final int PROTOCOL_VERSION_V2 = 2;
    public static final int MAX_PACKET_BYTES = 16384;
    private static final Pattern SERVER_ID_RE = Pattern.compile("^[A-Za-z0-9._-]{3,64}$");
    private static final Pattern NONCE_RE = Pattern.compile("^[A-Za-z0-9._-]{8,128}$");

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private AbyssServerAuthProtocol() {}

    public static Challenge parseChallenge(byte[] rawBytes) {
        if (rawBytes == null || rawBytes.length == 0 || rawBytes.length > MAX_PACKET_BYTES) return null;
        try {
            JsonObject obj = JsonParser.parseString(new String(rawBytes, StandardCharsets.UTF_8)).getAsJsonObject();
            int v = obj.has("v") ? obj.get("v").getAsInt() : 0;
            if (v != PROTOCOL_VERSION && v != PROTOCOL_VERSION_V2) return null;
            String serverId = str(obj, "serverId");
            String nonceOrConn = v == PROTOCOL_VERSION_V2 ? str(obj, "connectionId") : str(obj, "nonce");
            if (nonceOrConn.isEmpty()) nonceOrConn = str(obj, "nonce");
            long expiresAtMs = obj.has("expiresAtMs") && obj.get("expiresAtMs").isJsonPrimitive()
                    ? obj.get("expiresAtMs").getAsLong() : 0L;
            if (!SERVER_ID_RE.matcher(serverId).matches() || !NONCE_RE.matcher(nonceOrConn).matches()) {
                return null;
            }
            return new Challenge(serverId, nonceOrConn, expiresAtMs, v);
        } catch (Exception ex) {
            return null;
        }
    }

    public static byte[] encodeError(String code) {
        return encodeError(code, PROTOCOL_VERSION);
    }

    public static byte[] encodeError(String code, int version) {
        JsonObject obj = new JsonObject();
        obj.addProperty("v", version);
        obj.addProperty("error", code == null || code.isBlank() ? "AUTH_FAILED" : code);
        return obj.toString().getBytes(StandardCharsets.UTF_8);
    }

    public static byte[] encodeTicketResponse(JsonObject ticketObj) {
        JsonObject obj = new JsonObject();
        obj.addProperty("v", PROTOCOL_VERSION);
        obj.add("ticket", ticketObj);
        return obj.toString().getBytes(StandardCharsets.UTF_8);
    }

    public static byte[] encodeCredentialResponse(JsonObject credObj) {
        JsonObject obj = new JsonObject();
        obj.addProperty("v", PROTOCOL_VERSION_V2);
        obj.add("credential", credObj);
        return obj.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** Answers legacy v1 standalone Paper challenge using PortalSession.read(). */
    public static byte[] answerChallenge(byte[] rawChallenge, String mcUsername, String mcUuid) {
        Challenge ch = parseChallenge(rawChallenge);
        if (ch == null) return encodeError("INVALID_CHALLENGE");
        Optional<PortalSession> opt = PortalSession.read();
        if (opt.isEmpty()) return encodeError("NOT_SIGNED_IN");
        return answerChallengeWithSession(ch, opt.get(), mcUsername, mcUuid, HTTP);
    }

    /** Answers dual-source v2 Velocity challenge for a specific source ("launcher" or "mod"). */
    public static byte[] answerV2Challenge(byte[] rawChallenge, String sourceMethod, String mcUsername, String mcUuid) {
        Challenge ch = parseChallenge(rawChallenge);
        if (ch == null) return encodeError("INVALID_CHALLENGE", PROTOCOL_VERSION_V2);
        Optional<PortalSession> opt = "launcher".equals(sourceMethod)
                ? (PortalSession.sharedLauncherSessionFile() != null
                        ? PortalSession.readFrom(PortalSession.sharedLauncherSessionFile())
                        : Optional.empty())
                : PortalSession.readFrom(PortalSession.sessionFile());
        if (opt.isEmpty()) {
            return encodeError("NOT_SIGNED_IN", PROTOCOL_VERSION_V2);
        }
        return answerV2WithSession(ch, opt.get(), sourceMethod, mcUsername, mcUuid, HTTP);
    }

    public static byte[] answerV2WithSession(
            Challenge ch,
            PortalSession session,
            String sourceMethod,
            String mcUsername,
            String mcUuid,
            HttpClient client
    ) {
        if (ch == null || session == null) return encodeError("NOT_SIGNED_IN", PROTOCOL_VERSION_V2);
        URI base = session.portalUri();
        if (base == null) return encodeError("INVALID_PORTAL", PROTOCOL_VERSION_V2);
        try {
            PortalSession active = session;
            boolean refreshed = false;
            if (active.hasRefreshToken() && active.isExpiringSoon(90L)) {
                PortalAuthClient.RefreshResult rr = PortalAuthClient.refreshSessionSync(active);
                if (rr.ok()) {
                    active = rr.session();
                    refreshed = true;
                } else if (rr.revoked()) {
                    return encodeError("SESSION_EXPIRED", PROTOCOL_VERSION_V2);
                } else if (active.isExpiringSoon(0L)) {
                    return encodeError("NETWORK_ERROR", PROTOCOL_VERSION_V2);
                }
            }

            String endpoint = base.toString().replaceAll("/+$", "") + "/auth/credential/issue";
            JsonObject reqBody = new JsonObject();
            reqBody.addProperty("serverId", ch.serverId());
            reqBody.addProperty("connectionId", ch.nonce());
            reqBody.addProperty("method", sourceMethod);
            reqBody.addProperty("mcUsername", mcUsername == null ? "" : mcUsername.trim());
            if (mcUuid != null && !mcUuid.isBlank()) {
                reqBody.addProperty("mcUuid", mcUuid.trim());
            }

            String payload = reqBody.toString();
            HttpResponse<String> res = postJson(client, endpoint, active.token(), payload, Duration.ofSeconds(4));
            int code = res.statusCode();
            if (code == 401 && !refreshed && active.hasRefreshToken()) {
                PortalAuthClient.RefreshResult rr = PortalAuthClient.refreshSessionSync(active);
                if (rr.ok()) {
                    active = rr.session();
                    res = postJson(client, endpoint, active.token(), payload, Duration.ofSeconds(4));
                    code = res.statusCode();
                } else if (rr.revoked()) {
                    return encodeError("SESSION_EXPIRED", PROTOCOL_VERSION_V2);
                } else {
                    return encodeError("NETWORK_ERROR", PROTOCOL_VERSION_V2);
                }
            }
            if (code == 401) return encodeError("SESSION_EXPIRED", PROTOCOL_VERSION_V2);
            if (code == 403) return encodeError("ACCESS_DENIED", PROTOCOL_VERSION_V2);
            if (code < 200 || code >= 300) return encodeError("HTTP_" + code, PROTOCOL_VERSION_V2);

            JsonObject parsed = JsonParser.parseString(res.body()).getAsJsonObject();
            if (!parsed.has("credential") || !parsed.get("credential").isJsonObject()) {
                return encodeError("MISSING_CREDENTIAL", PROTOCOL_VERSION_V2);
            }
            return encodeCredentialResponse(parsed.getAsJsonObject("credential"));
        } catch (Exception ex) {
            return encodeError("NETWORK_ERROR", PROTOCOL_VERSION_V2);
        }
    }

    public static byte[] answerChallengeWithSession(
            Challenge ch,
            PortalSession session,
            String mcUsername,
            String mcUuid,
            HttpClient client
    ) {
        if (ch == null || session == null) return encodeError("NOT_SIGNED_IN");
        URI base = session.portalUri();
        if (base == null) return encodeError("INVALID_PORTAL");

        try {
            PortalSession active = session;
            boolean refreshed = false;
            if (active.hasRefreshToken() && active.isExpiringSoon(90L)) {
                PortalAuthClient.RefreshResult rr = PortalAuthClient.refreshSessionSync(active);
                if (rr.ok()) {
                    active = rr.session();
                    refreshed = true;
                } else if (rr.revoked()) {
                    return encodeError("SESSION_EXPIRED");
                } else if (active.isExpiringSoon(0L)) {
                    return encodeError("NETWORK_ERROR");
                }
            }

            String endpoint = base.toString().replaceAll("/+$", "") + "/api/server-auth/ticket";
            JsonObject reqBody = new JsonObject();
            reqBody.addProperty("serverId", ch.serverId());
            reqBody.addProperty("nonce", ch.nonce());
            reqBody.addProperty("mcUsername", mcUsername == null ? "" : mcUsername.trim());
            if (mcUuid != null && !mcUuid.isBlank()) {
                reqBody.addProperty("mcUuid", mcUuid.trim());
            }

            String payload = reqBody.toString();
            HttpResponse<String> res = postJson(client, endpoint, active.token(), payload, Duration.ofSeconds(6));
            int code = res.statusCode();
            if (code == 401 && !refreshed && active.hasRefreshToken()) {
                PortalAuthClient.RefreshResult rr = PortalAuthClient.refreshSessionSync(active);
                if (rr.ok()) {
                    active = rr.session();
                    res = postJson(client, endpoint, active.token(), payload, Duration.ofSeconds(6));
                    code = res.statusCode();
                } else if (rr.revoked()) {
                    return encodeError("SESSION_EXPIRED");
                } else {
                    return encodeError("NETWORK_ERROR");
                }
            }
            if (code == 401) return encodeError("SESSION_EXPIRED");
            if (code == 403) return encodeError("USERNAME_TAKEN");
            if (code == 409) return encodeError("CONFLICT");
            if (code < 200 || code >= 300) return encodeError("HTTP_" + code);

            JsonObject parsed = JsonParser.parseString(res.body()).getAsJsonObject();
            if (!parsed.has("ticket") || !parsed.get("ticket").isJsonObject()) {
                return encodeError("MISSING_TICKET");
            }
            return encodeTicketResponse(parsed.getAsJsonObject("ticket"));
        } catch (Exception ex) {
            return encodeError("NETWORK_ERROR");
        }
    }

    private static HttpResponse<String> postJson(
            HttpClient client,
            String endpoint,
            String bearerToken,
            String jsonBody,
            Duration timeout
    ) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + bearerToken)
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
                .build();
        return client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static String str(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString().trim() : "";
    }

    public record Challenge(String serverId, String nonce, long expiresAtMs, int version) {
        public Challenge(String serverId, String nonce, long expiresAtMs) {
            this(serverId, nonce, expiresAtMs, PROTOCOL_VERSION);
        }
    }
}
