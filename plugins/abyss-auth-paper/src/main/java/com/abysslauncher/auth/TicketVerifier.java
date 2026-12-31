package com.abysslauncher.auth;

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
 * Pure Java 21 Ed25519 verifier for AbyssAuth tickets (zero Bukkit dependencies).
 * Enforces signature integrity, serverId, nonce, expiry, clock skew, exact username, and single-use jti.
 */
public final class TicketVerifier {
    public static final int PROTOCOL_VERSION = 1;
    public static final int MAX_MESSAGE_BYTES = 8192;
    private static final int MAX_REPLAY_CACHE_SIZE = 10_000;
    private static final Pattern JTI_RE = Pattern.compile("^[0-9a-fA-F]{16,64}$");
    private static final Pattern SERVER_ID_RE = Pattern.compile("^[A-Za-z0-9._-]{3,64}$");
    private static final Pattern NONCE_RE = Pattern.compile("^[A-Za-z0-9_-]{16,128}$");
    private static final Pattern MC_NAME_RE = Pattern.compile("^[A-Za-z0-9_]{1,24}$");

    private final ConcurrentHashMap<String, Long> consumedJtis = new ConcurrentHashMap<>();
    private volatile PublicKey pinnedKey;
    private volatile String pinnedKeyB64 = "";
    private final long clockSkewMs;
    private final long maxTicketAgeMs;
    private final boolean enforceExactNameMatch;

    public TicketVerifier(String publicKeySpkiB64, long clockSkewSeconds, long maxTicketAgeSeconds, boolean enforceExactNameMatch) {
        this.clockSkewMs = Math.max(0L, clockSkewSeconds) * 1000L;
        this.maxTicketAgeMs = Math.max(10L, maxTicketAgeSeconds) * 1000L;
        this.enforceExactNameMatch = enforceExactNameMatch;
        if (publicKeySpkiB64 != null && !publicKeySpkiB64.isBlank()) {
            setPublicKey(publicKeySpkiB64);
        }
    }

    public void setPublicKey(String publicKeySpkiB64) {
        String clean = publicKeySpkiB64 == null ? "" : publicKeySpkiB64.trim();
        if (clean.isEmpty()) {
            this.pinnedKey = null;
            this.pinnedKeyB64 = "";
            return;
        }
        try {
            byte[] der = Base64.getDecoder().decode(clean);
            X509EncodedKeySpec spec = new X509EncodedKeySpec(der);
            this.pinnedKey = KeyFactory.getInstance("Ed25519").generatePublic(spec);
            this.pinnedKeyB64 = clean;
        } catch (Exception ex) {
            throw new IllegalArgumentException("Invalid Ed25519 SPKI public key: " + ex.getMessage(), ex);
        }
    }

    public boolean hasPublicKey() {
        return pinnedKey != null;
    }

    public String keyFingerprint() {
        String b64 = pinnedKeyB64;
        if (b64.isEmpty()) return "UNCONFIGURED";
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(Base64.getDecoder().decode(b64));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 6; i++) {
                if (i > 0) sb.append(':');
                sb.append(String.format("%02x", hash[i]));
            }
            return sb.toString();
        } catch (Exception ignored) {
            return "UNKNOWN";
        }
    }

    public static String buildCanonicalPayload(
            String serverId,
            String nonce,
            String jti,
            String abyssUid,
            String abyssUsername,
            String mcUsername,
            String mcUuid,
            long issuedAtMs,
            long expiresAtMs
    ) {
        return String.join("|",
                "v1",
                serverId,
                nonce,
                jti,
                abyssUid,
                abyssUsername,
                mcUsername,
                mcUuid == null ? "" : mcUuid,
                Long.toString(issuedAtMs),
                Long.toString(expiresAtMs));
    }

    public static byte[] encodeChallenge(String serverId, String nonce, long expiresAtMs) {
        JsonObject obj = new JsonObject();
        obj.addProperty("v", PROTOCOL_VERSION);
        obj.addProperty("serverId", serverId);
        obj.addProperty("nonce", nonce);
        obj.addProperty("expiresAtMs", expiresAtMs);
        return obj.toString().getBytes(StandardCharsets.UTF_8);
    }

    public VerificationResult verifyResponse(
            byte[] rawBytes,
            String expectedServerId,
            String expectedNonce,
            String expectedMcUsername,
            long nowMs
    ) {
        if (rawBytes == null || rawBytes.length == 0 || rawBytes.length > MAX_MESSAGE_BYTES) {
            return VerificationResult.fail("INVALID_PACKET", "Invalid authentication packet size.");
        }
        PublicKey key = this.pinnedKey;
        if (key == null) {
            return VerificationResult.fail("SERVER_KEY_MISSING", "Server public key is not configured.");
        }
        JsonObject root;
        try {
            root = JsonParser.parseString(new String(rawBytes, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (Exception ex) {
            return VerificationResult.fail("INVALID_JSON", "Malformed authentication response.");
        }

        if (root.has("error") && root.get("error").isJsonPrimitive()) {
            String err = root.get("error").getAsString().trim();
            if ("NOT_SIGNED_IN".equals(err)) {
                return VerificationResult.fail("NOT_SIGNED_IN", "Sign in via Abyss Launcher (or press [O] in-game) first.");
            }
            if ("SESSION_EXPIRED".equals(err)) {
                return VerificationResult.fail("SESSION_EXPIRED", "Your Abyss login expired. Sign in again.");
            }
            return VerificationResult.fail("CLIENT_ERROR", "Abyss authentication failed (" + sanitizeShort(err) + ").");
        }

        if (!root.has("ticket") || !root.get("ticket").isJsonObject()) {
            return VerificationResult.fail("MISSING_TICKET", "Missing Abyss authentication ticket.");
        }

        return verifyTicket(root.getAsJsonObject("ticket"), key, expectedServerId, expectedNonce, expectedMcUsername, nowMs);
    }

    VerificationResult verifyTicket(
            JsonObject ticket,
            PublicKey key,
            String expectedServerId,
            String expectedNonce,
            String expectedMcUsername,
            long nowMs
    ) {
        try {
            int version = ticket.has("v") ? ticket.get("v").getAsInt() : 0;
            if (version != PROTOCOL_VERSION) {
                return VerificationResult.fail("BAD_VERSION", "Unsupported AbyssAuth ticket version.");
            }

            String serverId = str(ticket, "serverId");
            String nonce = str(ticket, "nonce");
            String jti = str(ticket, "jti");
            String abyssUid = str(ticket, "abyssUid");
            String abyssUsername = str(ticket, "abyssUsername");
            String mcUsername = str(ticket, "mcUsername");
            String mcUuid = str(ticket, "mcUuid");
            String sigB64Url = str(ticket, "sig");
            long issuedAtMs = ticket.has("issuedAtMs") ? ticket.get("issuedAtMs").getAsLong() : 0L;
            long expiresAtMs = ticket.has("expiresAtMs") ? ticket.get("expiresAtMs").getAsLong() : 0L;

            if (!SERVER_ID_RE.matcher(serverId).matches() || !constantTimeEquals(serverId, expectedServerId)) {
                return VerificationResult.fail("SERVER_MISMATCH", "Ticket was issued for a different server.");
            }
            if (!NONCE_RE.matcher(nonce).matches() || !constantTimeEquals(nonce, expectedNonce)) {
                return VerificationResult.fail("NONCE_MISMATCH", "Authentication challenge mismatch (possible replay).");
            }
            if (!JTI_RE.matcher(jti).matches()) {
                return VerificationResult.fail("INVALID_JTI", "Invalid ticket identifier.");
            }
            if (abyssUid.isEmpty() || abyssUsername.isEmpty() || !MC_NAME_RE.matcher(mcUsername).matches()) {
                return VerificationResult.fail("INVALID_IDENTITY", "Invalid identity fields in ticket.");
            }
            if (enforceExactNameMatch && !mcUsername.equalsIgnoreCase(expectedMcUsername)) {
                return VerificationResult.fail("NAME_MISMATCH", "Ticket username does not match joining player.");
            }
            if (issuedAtMs <= 0 || expiresAtMs <= issuedAtMs) {
                return VerificationResult.fail("INVALID_TIMESTAMPS", "Invalid ticket timestamps.");
            }
            if (expiresAtMs - issuedAtMs > maxTicketAgeMs) {
                return VerificationResult.fail("TTL_TOO_LONG", "Ticket lifetime exceeds server policy.");
            }
            if (issuedAtMs > nowMs + clockSkewMs) {
                return VerificationResult.fail("NOT_YET_VALID", "Ticket issued in the future.");
            }
            if (nowMs > expiresAtMs + clockSkewMs) {
                return VerificationResult.fail("EXPIRED", "Authentication ticket expired. Reconnect.");
            }
            if (sigB64Url.isEmpty()) {
                return VerificationResult.fail("MISSING_SIG", "Missing ticket signature.");
            }

            byte[] sigBytes = Base64.getUrlDecoder().decode(sigB64Url);
            String payload = buildCanonicalPayload(
                    serverId, nonce, jti, abyssUid, abyssUsername, mcUsername, mcUuid, issuedAtMs, expiresAtMs);

            Signature verifier = Signature.getInstance("Ed25519");
            verifier.initVerify(key);
            verifier.update(payload.getBytes(StandardCharsets.UTF_8));
            if (!verifier.verify(sigBytes)) {
                return VerificationResult.fail("BAD_SIGNATURE", "Forged or corrupted AbyssAuth ticket.");
            }

            pruneExpiredJtis(nowMs);
            Long prev = consumedJtis.putIfAbsent(jti.toLowerCase(), expiresAtMs + clockSkewMs);
            if (prev != null) {
                return VerificationResult.fail("REPLAY_DETECTED", "Authentication ticket already used.");
            }

            return VerificationResult.ok(new VerifiedIdentity(abyssUid, abyssUsername, mcUsername, mcUuid, jti));
        } catch (Exception ex) {
            return VerificationResult.fail("VERIFY_ERROR", "Could not verify authentication ticket.");
        }
    }

    private void pruneExpiredJtis(long nowMs) {
        if (consumedJtis.size() < 512 && consumedJtis.size() < MAX_REPLAY_CACHE_SIZE) return;
        Iterator<Map.Entry<String, Long>> it = consumedJtis.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Long> e = it.next();
            if (e.getValue() < nowMs) it.remove();
        }
        // Hard cap safety: clear oldest entries if under extreme flood.
        if (consumedJtis.size() > MAX_REPLAY_CACHE_SIZE) {
            int toDrop = consumedJtis.size() - (MAX_REPLAY_CACHE_SIZE / 2);
            Iterator<String> keys = consumedJtis.keySet().iterator();
            while (toDrop > 0 && keys.hasNext()) {
                keys.next();
                keys.remove();
                toDrop--;
            }
        }
    }

    private static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) return false;
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    private static String str(JsonObject obj, String key) {
        return obj.has(key) && obj.get(key).isJsonPrimitive() ? obj.get(key).getAsString().trim() : "";
    }

    private static String sanitizeShort(String raw) {
        String s = raw.replaceAll("[^A-Za-z0-9_ -]", "");
        return s.length() > 32 ? s.substring(0, 32) : s;
    }

    public record VerifiedIdentity(String abyssUid, String abyssUsername, String mcUsername, String mcUuid, String jti) {}

    public record VerificationResult(boolean ok, String code, String message, VerifiedIdentity identity) {
        static VerificationResult ok(VerifiedIdentity identity) {
            return new VerificationResult(true, "OK", "Verified", identity);
        }

        static VerificationResult fail(String code, String message) {
            return new VerificationResult(false, code, message, null);
        }
    }
}
