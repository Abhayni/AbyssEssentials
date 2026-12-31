package com.abysslauncher.secureauth.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Ed25519 v2 credential verifier with kid key-ring rotation support, strict audience/connection
 * binding, replay cache, revocation hook, and zero secret storage.
 */
public final class SecureAuthCredentialVerifier {
    public static final String EXPECTED_ISSUER = "abyss-secureauth";
    public static final int MAX_PAYLOAD_BYTES = 16_384;
    private static final int MAX_REPLAY_ENTRIES = 25_000;
    private static final Pattern JTI_RE = Pattern.compile("^[0-9a-fA-F]{16,64}$");

    private final ConcurrentHashMap<String, PublicKey> keysByKid = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Long> consumedJtis = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Long> revokedSessions = new ConcurrentHashMap<>();
    private final long clockSkewMs;
    private final long maxLifetimeMs;

    public SecureAuthCredentialVerifier(long clockSkewSeconds, long maxLifetimeSeconds) {
        this.clockSkewMs = Math.max(0L, clockSkewSeconds) * 1000L;
        this.maxLifetimeMs = Math.max(10L, maxLifetimeSeconds) * 1000L;
    }

    public void putPublicKey(String kid, String spkiBase64) {
        if (kid == null || kid.isBlank() || spkiBase64 == null || spkiBase64.isBlank()) return;
        try {
            byte[] der = Base64.getDecoder().decode(spkiBase64.trim());
            PublicKey key = KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(der));
            keysByKid.put(kid.trim(), key);
        } catch (Exception ex) {
            throw new IllegalArgumentException("Invalid Ed25519 SPKI key for kid=" + kid, ex);
        }
    }

    public void loadJwksJson(String jwksJson) {
        if (jwksJson == null || jwksJson.isBlank()) return;
        JsonObject root = JsonParser.parseString(jwksJson).getAsJsonObject();
        if (!root.has("keys") || !root.get("keys").isJsonArray()) return;
        JsonArray arr = root.getAsJsonArray("keys");
        for (JsonElement el : arr) {
            if (!el.isJsonObject()) continue;
            JsonObject k = el.getAsJsonObject();
            String kid = str(k, "kid");
            String alg = str(k, "alg");
            String spki = str(k, "spkiB64");
            if (!kid.isEmpty() && "Ed25519".equalsIgnoreCase(alg) && !spki.isEmpty()) {
                putPublicKey(kid, spki);
            }
        }
    }

    public int keyCount() {
        return keysByKid.size();
    }

    public boolean hasKey(String kid) {
        return kid != null && keysByKid.containsKey(kid);
    }

    public void markSessionRevoked(String sessionId, long retainUntilMs) {
        if (sessionId != null && !sessionId.isBlank()) {
            revokedSessions.put(sessionId, retainUntilMs);
        }
    }

    public boolean isSessionRevoked(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) return false;
        Long until = revokedSessions.get(sessionId);
        if (until == null) return false;
        if (System.currentTimeMillis() > until) {
            revokedSessions.remove(sessionId, until);
            return false;
        }
        return true;
    }

    public static String buildV2Payload(
            String kid, String iss, String serverId, String connectionId, String jti,
            String accountId, String abyssUsername, String mcUsername, String mcUuid,
            String sessionId, String deviceId, String method, long iat, long exp
    ) {
        return String.join("|",
                "v2", kid, iss, serverId, connectionId, jti, accountId, abyssUsername,
                mcUsername, mcUuid == null ? "" : mcUuid,
                sessionId == null ? "" : sessionId,
                deviceId == null ? "" : deviceId,
                method, Long.toString(iat), Long.toString(exp));
    }

    public VerificationResult verify(
            JsonObject cred,
            String expectedServerId,
            String expectedConnectionId,
            String expectedMcUsername,
            long nowMs
    ) {
        if (cred == null) return VerificationResult.fail("MISSING_CREDENTIAL", "Missing credential.");
        try {
            int v = cred.has("v") ? cred.get("v").getAsInt() : 0;
            String alg = str(cred, "alg");
            if (v != 2 || !"Ed25519".equalsIgnoreCase(alg)) {
                return VerificationResult.fail("UNSUPPORTED_VERSION", "Unsupported credential version or algorithm.");
            }
            String kid = str(cred, "kid");
            String iss = str(cred, "iss");
            String serverId = str(cred, "serverId");
            String connectionId = str(cred, "connectionId");
            String jti = str(cred, "jti");
            String accountId = str(cred, "accountId");
            String abyssUsername = str(cred, "abyssUsername");
            String mcUsername = str(cred, "mcUsername");
            String mcUuid = str(cred, "mcUuid");
            String sessionId = str(cred, "sessionId");
            String deviceId = str(cred, "deviceId");
            String method = str(cred, "method");
            String sigB64u = str(cred, "sig");
            long iat = cred.has("iat") ? cred.get("iat").getAsLong() : 0L;
            long exp = cred.has("exp") ? cred.get("exp").getAsLong() : 0L;

            PublicKey pub = keysByKid.get(kid);
            if (pub == null) return VerificationResult.fail("UNKNOWN_KID", "Unknown credential signing key.");
            if (!EXPECTED_ISSUER.equals(iss)) return VerificationResult.fail("BAD_ISSUER", "Invalid credential issuer.");
            if (!constEq(serverId, expectedServerId)) return VerificationResult.fail("AUD_MISMATCH", "Credential issued for another server.");
            if (!constEq(connectionId, expectedConnectionId)) return VerificationResult.fail("CONNECTION_MISMATCH", "Challenge mismatch (possible replay).");
            if (!JTI_RE.matcher(jti).matches()) return VerificationResult.fail("BAD_JTI", "Invalid credential ID.");
            if (accountId.isEmpty() || abyssUsername.isEmpty() || mcUsername.isEmpty()) {
                return VerificationResult.fail("BAD_IDENTITY", "Missing identity fields.");
            }
            if (!mcUsername.equalsIgnoreCase(expectedMcUsername)) {
                return VerificationResult.fail("USERNAME_MISMATCH", "Credential username does not match player.");
            }
            if (iat <= 0 || exp <= iat || exp - iat > maxLifetimeMs) {
                return VerificationResult.fail("INVALID_LIFETIME", "Invalid credential lifetime.");
            }
            if (iat > nowMs + clockSkewMs) return VerificationResult.fail("NOT_YET_VALID", "Credential issued in the future.");
            if (nowMs > exp + clockSkewMs) return VerificationResult.fail("EXPIRED", "Credential expired.");
            if (isSessionRevoked(sessionId)) return VerificationResult.fail("REVOKED", "Session has been revoked.");
            if (sigB64u.isEmpty()) return VerificationResult.fail("MISSING_SIG", "Missing credential signature.");

            String payload = buildV2Payload(kid, iss, serverId, connectionId, jti, accountId, abyssUsername, mcUsername, mcUuid, sessionId, deviceId, method, iat, exp);
            Signature verifier = Signature.getInstance("Ed25519");
            verifier.initVerify(pub);
            verifier.update(payload.getBytes(StandardCharsets.UTF_8));
            if (!verifier.verify(Base64.getUrlDecoder().decode(sigB64u))) {
                return VerificationResult.fail("BAD_SIGNATURE", "Invalid credential signature.");
            }

            pruneReplay(nowMs);
            if (consumedJtis.putIfAbsent(jti.toLowerCase(), exp + clockSkewMs) != null) {
                return VerificationResult.fail("REPLAY", "Credential already consumed.");
            }

            AuthSource src = AuthSource.fromWire(method);
            return VerificationResult.ok(new VerifiedCredential(
                    kid, serverId, connectionId, jti, accountId, abyssUsername,
                    mcUsername, mcUuid, sessionId, deviceId, src, iat, exp
            ));
        } catch (Exception ex) {
            return VerificationResult.fail("VERIFY_ERROR", "Credential verification failed.");
        }
    }

    private void pruneReplay(long nowMs) {
        if (consumedJtis.size() < 1024) return;
        Iterator<Map.Entry<String, Long>> it = consumedJtis.entrySet().iterator();
        while (it.hasNext()) {
            if (it.next().getValue() < nowMs) it.remove();
        }
        if (consumedJtis.size() > MAX_REPLAY_ENTRIES) {
            int drop = consumedJtis.size() - (MAX_REPLAY_ENTRIES / 2);
            Iterator<String> k = consumedJtis.keySet().iterator();
            while (drop-- > 0 && k.hasNext()) {
                k.next();
                k.remove();
            }
        }
    }

    private static boolean constEq(String a, String b) {
        if (a == null || b == null) return false;
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString().trim() : "";
    }

    public record VerificationResult(boolean ok, String code, String message, VerifiedCredential credential) {
        public static VerificationResult ok(VerifiedCredential c) {
            return new VerificationResult(true, "OK", "Verified", c);
        }

        public static VerificationResult fail(String code, String message) {
            return new VerificationResult(false, code, message, null);
        }
    }
}
