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
 * Shared AbyssAuth protocol helper (Java 17+, zero Minecraft/AWT deps).
 * Automatically answers Paper AbyssAuth challenges using the player's existing
 * PortalSession token — no second login, no token logging, no secrets in client.
 */
public final class AbyssServerAuthProtocol {
    public static final int PROTOCOL_VERSION = 1;
    public static final int MAX_PACKET_BYTES = 8192;
    private static final Pattern SERVER_ID_RE = Pattern.compile("^[A-Za-z0-9._-]{3,64}$");
    private static final Pattern NONCE_RE = Pattern.compile("^[A-Za-z0-9_-]{16,128}$");

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private AbyssServerAuthProtocol() {}

    public static Challenge parseChallenge(byte[] rawBytes) {
        if (rawBytes == null || rawBytes.length == 0 || rawBytes.length > MAX_PACKET_BYTES) return null;
        try {
            JsonObject obj = JsonParser.parseString(new String(rawBytes, StandardCharsets.UTF_8)).getAsJsonObject();
            int v = obj.has("v") ? obj.get("v").getAsInt() : 0;
            if (v != PROTOCOL_VERSION) return null;
            String serverId = obj.has("serverId") && obj.get("serverId").isJsonPrimitive()
                    ? obj.get("serverId").getAsString().trim() : "";
            String nonce = obj.has("nonce") && obj.get("nonce").isJsonPrimitive()
                    ? obj.get("nonce").getAsString().trim() : "";
            long expiresAtMs = obj.has("expiresAtMs") && obj.get("expiresAtMs").isJsonPrimitive()
                    ? obj.get("expiresAtMs").getAsLong() : 0L;
            if (!SERVER_ID_RE.matcher(serverId).matches() || !NONCE_RE.matcher(nonce).matches()) {
                return null;
            }
            return new Challenge(serverId, nonce, expiresAtMs);
        } catch (Exception ex) {
            return null;
        }
    }

    public static byte[] encodeError(String code) {
        JsonObject obj = new JsonObject();
        obj.addProperty("v", PROTOCOL_VERSION);
        obj.addProperty("error", code == null || code.isBlank() ? "AUTH_FAILED" : code);
        return obj.toString().getBytes(StandardCharsets.UTF_8);
    }

    public static byte[] encodeTicketResponse(JsonObject ticketObj) {
        JsonObject obj = new JsonObject();
        obj.addProperty("v", PROTOCOL_VERSION);
        obj.add("ticket", ticketObj);
        return obj.toString().getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Fetches a short-lived Ed25519-signed ticket from the user's Abyss backend session.
     * NEVER logs tokens or secrets. Safe to invoke on a background worker thread.
     */
    public static byte[] answerChallenge(byte[] rawChallenge, String mcUsername, String mcUuid) {
        Challenge ch = parseChallenge(rawChallenge);
        if (ch == null) return encodeError("INVALID_CHALLENGE");

        Optional<PortalSession> opt = PortalSession.read();
        if (opt.isEmpty()) {
            return encodeError("NOT_SIGNED_IN");
        }
        return answerChallengeWithSession(ch, opt.get(), mcUsername, mcUuid, HTTP);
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
            String endpoint = base.toString().replaceAll("/+$", "") + "/api/server-auth/ticket";
            JsonObject reqBody = new JsonObject();
            reqBody.addProperty("serverId", ch.serverId());
            reqBody.addProperty("nonce", ch.nonce());
            reqBody.addProperty("mcUsername", mcUsername == null ? "" : mcUsername.trim());
            if (mcUuid != null && !mcUuid.isBlank()) {
                reqBody.addProperty("mcUuid", mcUuid.trim());
            }

            HttpRequest req = HttpRequest.newBuilder(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(6))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + session.token())
                    .POST(HttpRequest.BodyPublishers.ofString(reqBody.toString(), StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> res = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int code = res.statusCode();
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

    public record Challenge(String serverId, String nonce, long expiresAtMs) {}
}
