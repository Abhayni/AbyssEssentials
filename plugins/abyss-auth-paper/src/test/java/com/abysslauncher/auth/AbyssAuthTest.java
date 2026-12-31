package com.abysslauncher.auth;

import com.google.gson.JsonObject;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

final class AbyssAuthTest {
    private static final String SERVER_ID = "abyss-srv-test01";
    private static final String NONCE = "nonce_0123456789abcdef012345";
    private static final String JTI = "0123456789abcdef0123456789abcdef";

    private static KeyPair genEd25519() throws Exception {
        return KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
    }

    private static String spkiB64(KeyPair kp) {
        return Base64.getEncoder().encodeToString(kp.getPublic().getEncoded());
    }

    private static byte[] buildSignedResponse(
            KeyPair kp,
            String serverId,
            String nonce,
            String jti,
            String abyssUid,
            String abyssUsername,
            String mcUsername,
            String mcUuid,
            long issuedAtMs,
            long expiresAtMs,
            boolean tamperAfterSign
    ) throws Exception {
        String payload = TicketVerifier.buildCanonicalPayload(
                serverId, nonce, jti, abyssUid, abyssUsername, mcUsername, mcUuid, issuedAtMs, expiresAtMs);
        Signature signer = Signature.getInstance("Ed25519");
        signer.initSign(kp.getPrivate());
        signer.update(payload.getBytes(StandardCharsets.UTF_8));
        String sig = Base64.getUrlEncoder().withoutPadding().encodeToString(signer.sign());

        JsonObject ticket = new JsonObject();
        ticket.addProperty("v", 1);
        ticket.addProperty("serverId", serverId);
        ticket.addProperty("nonce", nonce);
        ticket.addProperty("jti", jti);
        ticket.addProperty("abyssUid", abyssUid);
        ticket.addProperty("abyssUsername", abyssUsername);
        ticket.addProperty("mcUsername", tamperAfterSign ? "Hacker" : mcUsername);
        ticket.addProperty("mcUuid", mcUuid);
        ticket.addProperty("issuedAtMs", issuedAtMs);
        ticket.addProperty("expiresAtMs", expiresAtMs);
        ticket.addProperty("sig", sig);

        JsonObject root = new JsonObject();
        root.addProperty("v", 1);
        root.add("ticket", ticket);
        return root.toString().getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void validEd25519TicketPassesAndReplayIsBlocked() throws Exception {
        KeyPair kp = genEd25519();
        TicketVerifier verifier = new TicketVerifier(spkiB64(kp), 15, 120, true);
        long now = 1_760_000_000_000L;
        byte[] packet = buildSignedResponse(
                kp, SERVER_ID, NONCE, JTI, "uid-1", "Abhay", "Abhay", "", now, now + 45_000L, false);

        TicketVerifier.VerificationResult ok = verifier.verifyResponse(packet, SERVER_ID, NONCE, "abhay", now + 2_000L);
        assertTrue(ok.ok(), ok.message());
        assertEquals("Abhay", ok.identity().abyssUsername());

        // Exact replay must be rejected.
        TicketVerifier.VerificationResult replay = verifier.verifyResponse(packet, SERVER_ID, NONCE, "abhay", now + 3_000L);
        assertFalse(replay.ok());
        assertEquals("REPLAY_DETECTED", replay.code());
    }

    @Test
    void tamperedPayloadRejected() throws Exception {
        KeyPair kp = genEd25519();
        TicketVerifier verifier = new TicketVerifier(spkiB64(kp), 15, 120, true);
        long now = 1_760_000_000_000L;
        byte[] packet = buildSignedResponse(
                kp, SERVER_ID, NONCE, JTI, "uid-1", "Abhay", "Abhay", "", now, now + 45_000L, true);

        TicketVerifier.VerificationResult res = verifier.verifyResponse(packet, SERVER_ID, NONCE, "Hacker", now + 1_000L);
        assertFalse(res.ok());
        assertEquals("BAD_SIGNATURE", res.code());
    }

    @Test
    void wrongPublicKeyRejected() throws Exception {
        KeyPair signerKp = genEd25519();
        KeyPair serverKp = genEd25519();
        TicketVerifier verifier = new TicketVerifier(spkiB64(serverKp), 15, 120, true);
        long now = 1_760_000_000_000L;
        byte[] packet = buildSignedResponse(
                signerKp, SERVER_ID, NONCE, JTI, "uid-1", "Abhay", "Abhay", "", now, now + 45_000L, false);

        TicketVerifier.VerificationResult res = verifier.verifyResponse(packet, SERVER_ID, NONCE, "Abhay", now + 1_000L);
        assertFalse(res.ok());
        assertEquals("BAD_SIGNATURE", res.code());
    }

    @Test
    void expiredNonceServerAndNameMismatchesRejected() throws Exception {
        KeyPair kp = genEd25519();
        TicketVerifier verifier = new TicketVerifier(spkiB64(kp), 15, 120, true);
        long now = 1_760_000_000_000L;
        byte[] packet = buildSignedResponse(
                kp, SERVER_ID, NONCE, JTI, "uid-1", "Abhay", "Abhay", "", now, now + 45_000L, false);

        assertEquals("EXPIRED", verifier.verifyResponse(packet, SERVER_ID, NONCE, "Abhay", now + 90_000L).code());
        assertEquals("NONCE_MISMATCH", verifier.verifyResponse(packet, SERVER_ID, "different_nonce_1234567890", "Abhay", now + 1_000L).code());
        assertEquals("SERVER_MISMATCH", verifier.verifyResponse(packet, "other-server", NONCE, "Abhay", now + 1_000L).code());
        assertEquals("NAME_MISMATCH", verifier.verifyResponse(packet, SERVER_ID, NONCE, "Spoofer", now + 1_000L).code());
    }

    @Test
    void excessiveTtlRejected() throws Exception {
        KeyPair kp = genEd25519();
        TicketVerifier verifier = new TicketVerifier(spkiB64(kp), 15, 60, true);
        long now = 1_760_000_000_000L;
        byte[] packet = buildSignedResponse(
                kp, SERVER_ID, NONCE, JTI, "uid-1", "Abhay", "Abhay", "", now, now + 300_000L, false);
        assertEquals("TTL_TOO_LONG", verifier.verifyResponse(packet, SERVER_ID, NONCE, "Abhay", now + 1_000L).code());
    }

    @Test
    void escalatingThreeStrikeBanPersistsAndUnbans(@TempDir Path dir) {
        Path file = dir.resolve("bans.json");
        StrikeManager sm = new StrikeManager(file, 3, 10, "escalating", List.of(30, 120, 1440), false);
        long t0 = 1_760_000_000_000L;
        String ip = "203.0.113.42";

        var s1 = sm.recordStrike(ip, "bad login", t0);
        assertFalse(s1.bannedNow());
        assertEquals(1, s1.strikes());

        var s2 = sm.recordStrike(ip, "bad login", t0 + 10_000L);
        assertFalse(s2.bannedNow());
        assertEquals(2, s2.strikes());

        var s3 = sm.recordStrike(ip, "spoof", t0 + 20_000L);
        assertTrue(s3.bannedNow());
        assertFalse(s3.permanent());
        assertEquals(30L * 60_000L, s3.banDurationMs());
        assertTrue(sm.checkBan(ip, t0 + 25_000L).banned());

        // Reload from disk — ban must survive restart!
        StrikeManager reloaded = new StrikeManager(file, 3, 10, "escalating", List.of(30, 120, 1440), false);
        assertTrue(reloaded.checkBan(ip, t0 + 30_000L).banned());

        // After 30m ban expires, 3 more strikes escalate to 2h.
        long tAfter = t0 + 31L * 60_000L;
        assertFalse(reloaded.checkBan(ip, tAfter).banned());
        reloaded.recordStrike(ip, "spoof", tAfter);
        reloaded.recordStrike(ip, "spoof", tAfter + 1_000L);
        var s6 = reloaded.recordStrike(ip, "spoof", tAfter + 2_000L);
        assertTrue(s6.bannedNow());
        assertEquals(120L * 60_000L, s6.banDurationMs());

        assertTrue(reloaded.unban(ip));
        assertFalse(reloaded.checkBan(ip, tAfter + 5_000L).banned());
    }

    @Test
    void permanentBanModeAndLocalhostProtection(@TempDir Path dir) {
        StrikeManager sm = new StrikeManager(dir.resolve("bans.json"), 3, 10, "permanent", List.of(30), false);
        long t0 = 1_760_000_000_000L;

        // Localhost never locked out when allowLocalhostBan=false.
        sm.recordStrike("127.0.0.1", "test", t0);
        sm.recordStrike("127.0.0.1", "test", t0 + 1_000L);
        var local = sm.recordStrike("127.0.0.1", "test", t0 + 2_000L);
        assertFalse(local.bannedNow());

        // External IP permanently banned on 3rd strike.
        sm.recordStrike("198.51.100.9", "hack", t0);
        sm.recordStrike("198.51.100.9", "hack", t0 + 1_000L);
        var ext = sm.recordStrike("198.51.100.9", "hack", t0 + 2_000L);
        assertTrue(ext.bannedNow());
        assertTrue(ext.permanent());
        assertTrue(sm.checkBan("198.51.100.9", t0 + 999_999_999L).permanent());
    }

    @Test
    void strikeWindowExpiryResetsOldStrikes(@TempDir Path dir) {
        StrikeManager sm = new StrikeManager(dir.resolve("bans.json"), 3, 5, "escalating", List.of(30), false);
        long t0 = 1_760_000_000_000L;
        String ip = "198.51.100.55";
        sm.recordStrike(ip, "a", t0);
        sm.recordStrike(ip, "b", t0 + 10_000L);
        // 6 minutes later, old strikes expired -> count resets to 1.
        var fresh = sm.recordStrike(ip, "c", t0 + 6L * 60_000L);
        assertFalse(fresh.bannedNow());
        assertEquals(1, fresh.strikes());
    }
}
