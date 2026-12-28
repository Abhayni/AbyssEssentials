package com.abysslauncher.essentials.p2p;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Mutual peer identity verifier and per-direction AES-256-GCM key derivation (HKDF-SHA256).
 * Bound to the backend-issued short-lived session ticket secret, sessionId, ticketJti, and peer UIDs.
 * Never trusts unauthenticated client-claimed identities and blocks nonce replay.
 */
public final class PeerIdentityVerifier {
    public static final int MIN_KEY_BYTES = 32;
    public static final int NONCE_BYTES = 16;
    private static final int MAX_SEEN_NONCES = 512;
    private static final SecureRandom RNG = new SecureRandom();

    private final byte[] sessionKey;
    private final String sessionId;
    private final String ticketJti;
    private final String expectedPeerUid;
    private final Map<String, Long> seenNonces = Collections.synchronizedMap(
            new LinkedHashMap<>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
                    return size() > MAX_SEEN_NONCES;
                }
            }
    );

    public PeerIdentityVerifier(byte[] sessionKey, String sessionId, String ticketJti, String expectedPeerUid) {
        if (sessionKey == null || sessionKey.length < MIN_KEY_BYTES) {
            throw new IllegalArgumentException("P2P session key must be at least " + MIN_KEY_BYTES + " bytes.");
        }
        if (sessionId == null || sessionId.isBlank() || ticketJti == null || ticketJti.isBlank()
                || expectedPeerUid == null || expectedPeerUid.isBlank()) {
            throw new IllegalArgumentException("sessionId, ticketJti, and expectedPeerUid are required.");
        }
        this.sessionKey = sessionKey.clone();
        this.sessionId = sessionId;
        this.ticketJti = ticketJti;
        this.expectedPeerUid = expectedPeerUid;
    }

    public static byte[] generateNonce() {
        byte[] nonce = new byte[NONCE_BYTES];
        RNG.nextBytes(nonce);
        return nonce;
    }

    public static String encodeNonce(byte[] nonce) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(nonce);
    }

    /** Produces a mutual HMAC-SHA256 proof binding sessionId, ticketJti, senderUid, role, and both nonces. */
    public String signProof(String senderUid, String senderRole, byte[] localNonce, byte[] remoteNonce) {
        String material = sessionId + "|" + ticketJti + "|" + senderUid + "|" + senderRole
                + "|" + encodeNonce(localNonce) + "|" + encodeNonce(remoteNonce);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(hmacSha256(sessionKey, material.getBytes(StandardCharsets.UTF_8)));
    }

    /** Verifies peer proof in constant time and enforces one-time nonce replay protection. */
    public boolean verifyProof(String claimedPeerUid, String claimedRole,
                               byte[] peerNonce, byte[] ourNonce, String proofB64, long nowMs) {
        if (claimedPeerUid == null || !expectedPeerUid.equals(claimedPeerUid)) return false;
        if (claimedRole == null || (!"host".equals(claimedRole) && !"guest".equals(claimedRole))) return false;
        if (peerNonce == null || peerNonce.length != NONCE_BYTES || ourNonce == null || ourNonce.length != NONCE_BYTES) {
            return false;
        }
        if (proofB64 == null || proofB64.isBlank() || proofB64.length() > 128) return false;

        String nonceKey = encodeNonce(peerNonce) + ":" + claimedRole;
        synchronized (seenNonces) {
            if (seenNonces.containsKey(nonceKey)) return false;
        }

        byte[] got;
        try {
            got = Base64.getUrlDecoder().decode(proofB64);
        } catch (IllegalArgumentException ex) {
            return false;
        }
        String material = sessionId + "|" + ticketJti + "|" + claimedPeerUid + "|" + claimedRole
                + "|" + encodeNonce(peerNonce) + "|" + encodeNonce(ourNonce);
        byte[] expected = hmacSha256(sessionKey, material.getBytes(StandardCharsets.UTF_8));
        if (!MessageDigest.isEqual(expected, got)) return false;

        seenNonces.put(nonceKey, nowMs);
        return true;
    }

    /** Derives distinct 256-bit AES-GCM keys for host->guest and guest->host traffic using HKDF-SHA256. */
    public SessionKeys deriveTransportKeys(byte[] hostNonce, byte[] guestNonce) {
        byte[] salt = new byte[hostNonce.length + guestNonce.length];
        System.arraycopy(hostNonce, 0, salt, 0, hostNonce.length);
        System.arraycopy(guestNonce, 0, salt, hostNonce.length, guestNonce.length);
        byte[] prk = hmacSha256(salt, sessionKey);
        byte[] h2g = hkdfExpand(prk, ("abyss-p2p-v1-h2g|" + sessionId + "|" + ticketJti).getBytes(StandardCharsets.UTF_8), 32);
        byte[] g2h = hkdfExpand(prk, ("abyss-p2p-v1-g2h|" + sessionId + "|" + ticketJti).getBytes(StandardCharsets.UTF_8), 32);
        return new SessionKeys(h2g, g2h);
    }

    public static byte[] hmacSha256(byte[] key, byte[] data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(data);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HmacSHA256 unavailable", ex);
        }
    }

    private static byte[] hkdfExpand(byte[] prk, byte[] info, int len) {
        byte[] input = new byte[info.length + 1];
        System.arraycopy(info, 0, input, 0, info.length);
        input[info.length] = 0x01;
        byte[] okm = hmacSha256(prk, input);
        byte[] out = new byte[len];
        System.arraycopy(okm, 0, out, 0, Math.min(len, okm.length));
        return out;
    }

    public void wipe() {
        java.util.Arrays.fill(sessionKey, (byte) 0);
        seenNonces.clear();
    }

    public record SessionKeys(byte[] hostToGuestKey, byte[] guestToHostKey) {
        public void wipe() {
            java.util.Arrays.fill(hostToGuestKey, (byte) 0);
            java.util.Arrays.fill(guestToHostKey, (byte) 0);
        }
    }
}
