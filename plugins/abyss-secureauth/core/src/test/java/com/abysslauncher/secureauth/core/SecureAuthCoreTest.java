package com.abysslauncher.secureauth.core;

import com.google.gson.JsonObject;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class SecureAuthCoreTest {
    private static final String SERVER_ID = "abyss-proxy-main";

    private static KeyPair genKey() throws Exception {
        return KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
    }

    private static String spki(KeyPair kp) {
        return Base64.getEncoder().encodeToString(kp.getPublic().getEncoded());
    }

    private static JsonObject signCred(
            KeyPair kp, String kid, String serverId, String connId, String jti,
            String accountId, String abyssName, String mcName, String sessionId,
            AuthSource source, long iat, long exp, boolean tamper
    ) throws Exception {
        String payload = SecureAuthCredentialVerifier.buildV2Payload(
                kid, SecureAuthCredentialVerifier.EXPECTED_ISSUER, serverId, connId, jti,
                accountId, abyssName, mcName, "", sessionId, "", source.wireName(), iat, exp);
        Signature s = Signature.getInstance("Ed25519");
        s.initSign(kp.getPrivate());
        s.update(payload.getBytes(StandardCharsets.UTF_8));
        String sig = Base64.getUrlEncoder().withoutPadding().encodeToString(s.sign());

        JsonObject o = new JsonObject();
        o.addProperty("v", 2);
        o.addProperty("alg", "Ed25519");
        o.addProperty("kid", kid);
        o.addProperty("iss", SecureAuthCredentialVerifier.EXPECTED_ISSUER);
        o.addProperty("aud", serverId);
        o.addProperty("serverId", serverId);
        o.addProperty("connectionId", connId);
        o.addProperty("jti", jti);
        o.addProperty("accountId", accountId);
        o.addProperty("abyssUsername", abyssName);
        o.addProperty("mcUsername", tamper ? "Spoofer" : mcName);
        o.addProperty("mcUuid", "");
        o.addProperty("sessionId", sessionId);
        o.addProperty("deviceId", "");
        o.addProperty("method", source.wireName());
        o.addProperty("iat", iat);
        o.addProperty("exp", exp);
        o.addProperty("sig", sig);
        return o;
    }

    private static String jti() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    @Test
    void scenario1_launcherOnlyAuthenticates() throws Exception {
        KeyPair kp = genKey();
        SecureAuthCredentialVerifier v = new SecureAuthCredentialVerifier(15, 120);
        v.putPublicKey("kid-1", spki(kp));
        long now = System.currentTimeMillis();
        JsonObject cred = signCred(kp, "kid-1", SERVER_ID, "conn-1", jti(), "acct-1", "Abhay", "Abhay", "sess-1", AuthSource.LAUNCHER, now, now + 45_000, false);
        DualSourceAuthCoordinator c = new DualSourceAuthCoordinator("conn-1", "Abhay", now + 30_000, true, false);
        c.recordResult(AuthSource.LAUNCHER, v.verify(cred, SERVER_ID, "conn-1", "Abhay", now));
        var d = c.decision().get(2, TimeUnit.SECONDS);
        assertTrue(d.admitted());
        assertEquals(AuthSource.LAUNCHER, d.source());
        assertEquals(AuthState.AUTHENTICATED, c.state());
    }

    @Test
    void scenario2_modOnlyAuthenticates() throws Exception {
        KeyPair kp = genKey();
        SecureAuthCredentialVerifier v = new SecureAuthCredentialVerifier(15, 120);
        v.putPublicKey("kid-1", spki(kp));
        long now = System.currentTimeMillis();
        JsonObject cred = signCred(kp, "kid-1", SERVER_ID, "conn-2", jti(), "acct-1", "Abhay", "Abhay", "sess-2", AuthSource.MOD, now, now + 45_000, false);
        DualSourceAuthCoordinator c = new DualSourceAuthCoordinator("conn-2", "Abhay", now + 30_000, false, true);
        c.recordResult(AuthSource.MOD, v.verify(cred, SERVER_ID, "conn-2", "Abhay", now));
        var d = c.decision().get(2, TimeUnit.SECONDS);
        assertTrue(d.admitted());
        assertEquals(AuthSource.MOD, d.source());
    }

    @Test
    void scenario3_4_dualParallelLauncherWinsFirstWithoutWaitingForSlowMod() throws Exception {
        KeyPair kp = genKey();
        SecureAuthCredentialVerifier v = new SecureAuthCredentialVerifier(15, 120);
        v.putPublicKey("kid-1", spki(kp));
        long now = System.currentTimeMillis();
        JsonObject lCred = signCred(kp, "kid-1", SERVER_ID, "conn-3", jti(), "acct-1", "Abhay", "Abhay", "sess-l", AuthSource.LAUNCHER, now, now + 45_000, false);
        JsonObject mCred = signCred(kp, "kid-1", SERVER_ID, "conn-3", jti(), "acct-1", "Abhay", "Abhay", "sess-m", AuthSource.MOD, now, now + 45_000, false);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        DualSourceAuthCoordinator c = new DualSourceAuthCoordinator("conn-3", "Abhay", now + 30_000, true, true);
        c.submitAsync(AuthSource.LAUNCHER, pool, () -> v.verify(lCred, SERVER_ID, "conn-3", "Abhay", now));
        c.submitAsync(AuthSource.MOD, pool, () -> {
            try { Thread.sleep(2000); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
            return v.verify(mCred, SERVER_ID, "conn-3", "Abhay", now);
        });
        long t0 = System.currentTimeMillis();
        var d = c.decision().get(1, TimeUnit.SECONDS);
        long elapsed = System.currentTimeMillis() - t0;
        assertTrue(d.admitted());
        assertEquals(AuthSource.LAUNCHER, d.source());
        assertTrue(d.dualAvailable());
        assertTrue(elapsed < 500, "Should NOT wait for slow mod source; elapsed=" + elapsed + "ms");
        pool.shutdownNow();
    }

    @Test
    void scenario5_dualParallelModWinsFirst() throws Exception {
        KeyPair kp = genKey();
        SecureAuthCredentialVerifier v = new SecureAuthCredentialVerifier(15, 120);
        v.putPublicKey("kid-1", spki(kp));
        long now = System.currentTimeMillis();
        JsonObject lCred = signCred(kp, "kid-1", SERVER_ID, "conn-5", jti(), "acct-1", "Abhay", "Abhay", "sess-l", AuthSource.LAUNCHER, now, now + 45_000, false);
        JsonObject mCred = signCred(kp, "kid-1", SERVER_ID, "conn-5", jti(), "acct-1", "Abhay", "Abhay", "sess-m", AuthSource.MOD, now, now + 45_000, false);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        DualSourceAuthCoordinator c = new DualSourceAuthCoordinator("conn-5", "Abhay", now + 30_000, true, true);
        c.submitAsync(AuthSource.LAUNCHER, pool, () -> {
            try { Thread.sleep(2000); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
            return v.verify(lCred, SERVER_ID, "conn-5", "Abhay", now);
        });
        c.submitAsync(AuthSource.MOD, pool, () -> v.verify(mCred, SERVER_ID, "conn-5", "Abhay", now));
        var d = c.decision().get(1, TimeUnit.SECONDS);
        assertTrue(d.admitted());
        assertEquals(AuthSource.MOD, d.source());
        pool.shutdownNow();
    }

    @Test
    void scenario6_7_fastInvalidDoesNotOverridePendingValid() throws Exception {
        KeyPair kp = genKey();
        SecureAuthCredentialVerifier v = new SecureAuthCredentialVerifier(15, 120);
        v.putPublicKey("kid-1", spki(kp));
        long now = System.currentTimeMillis();
        JsonObject badL = signCred(kp, "kid-1", SERVER_ID, "conn-6", jti(), "acct-1", "Abhay", "Abhay", "sess-l", AuthSource.LAUNCHER, now, now + 45_000, true);
        JsonObject goodM = signCred(kp, "kid-1", SERVER_ID, "conn-6", jti(), "acct-1", "Abhay", "Abhay", "sess-m", AuthSource.MOD, now, now + 45_000, false);

        // Launcher fails FIRST, Mod succeeds later -> MUST admit via MOD!
        DualSourceAuthCoordinator c1 = new DualSourceAuthCoordinator("conn-6", "Abhay", now + 30_000, true, true);
        c1.recordResult(AuthSource.LAUNCHER, v.verify(badL, SERVER_ID, "conn-6", "Abhay", now));
        assertFalse(c1.decision().isDone(), "Must wait for pending MOD source!");
        c1.recordResult(AuthSource.MOD, v.verify(goodM, SERVER_ID, "conn-6", "Abhay", now));
        assertTrue(c1.decision().get(1, TimeUnit.SECONDS).admitted());
        assertEquals(AuthSource.MOD, c1.decision().get().source());

        // Mod fails FIRST, Launcher succeeds later -> MUST admit via LAUNCHER!
        JsonObject badM = signCred(kp, "kid-1", SERVER_ID, "conn-7", jti(), "acct-1", "Abhay", "Abhay", "sess-m", AuthSource.MOD, now, now + 45_000, true);
        JsonObject goodL = signCred(kp, "kid-1", SERVER_ID, "conn-7", jti(), "acct-1", "Abhay", "Abhay", "sess-l", AuthSource.LAUNCHER, now, now + 45_000, false);
        DualSourceAuthCoordinator c2 = new DualSourceAuthCoordinator("conn-7", "Abhay", now + 30_000, true, true);
        c2.recordResult(AuthSource.MOD, v.verify(badM, SERVER_ID, "conn-7", "Abhay", now));
        assertFalse(c2.decision().isDone(), "Must wait for pending LAUNCHER source!");
        c2.recordResult(AuthSource.LAUNCHER, v.verify(goodL, SERVER_ID, "conn-7", "Abhay", now));
        assertTrue(c2.decision().get(1, TimeUnit.SECONDS).admitted());
        assertEquals(AuthSource.LAUNCHER, c2.decision().get().source());
    }

    @Test
    void scenario8_bothInvalidRejected() throws Exception {
        KeyPair kp = genKey();
        SecureAuthCredentialVerifier v = new SecureAuthCredentialVerifier(15, 120);
        v.putPublicKey("kid-1", spki(kp));
        long now = System.currentTimeMillis();
        JsonObject bad1 = signCred(kp, "kid-1", SERVER_ID, "conn-8", jti(), "acct-1", "Abhay", "Abhay", "s1", AuthSource.LAUNCHER, now, now + 45_000, true);
        JsonObject bad2 = signCred(kp, "kid-1", SERVER_ID, "conn-8", jti(), "acct-1", "Abhay", "Abhay", "s2", AuthSource.MOD, now, now + 45_000, true);
        DualSourceAuthCoordinator c = new DualSourceAuthCoordinator("conn-8", "Abhay", now + 30_000, true, true);
        c.recordResult(AuthSource.LAUNCHER, v.verify(bad1, SERVER_ID, "conn-8", "Abhay", now));
        c.recordResult(AuthSource.MOD, v.verify(bad2, SERVER_ID, "conn-8", "Abhay", now));
        var d = c.decision().get(1, TimeUnit.SECONDS);
        assertFalse(d.admitted());
        assertEquals(AuthState.REJECTED, d.finalState());
    }

    @Test
    void scenario9_differentAccountsSimultaneousRejectedAsMismatch() throws Exception {
        KeyPair kp = genKey();
        SecureAuthCredentialVerifier v = new SecureAuthCredentialVerifier(15, 120);
        v.putPublicKey("kid-1", spki(kp));
        long now = System.currentTimeMillis();
        JsonObject lCred = signCred(kp, "kid-1", SERVER_ID, "conn-9", jti(), "acct-ALICE", "Alice", "Alice", "s1", AuthSource.LAUNCHER, now, now + 45_000, false);
        JsonObject mCred = signCred(kp, "kid-1", SERVER_ID, "conn-9", jti(), "acct-BOB", "Bob", "Alice", "s2", AuthSource.MOD, now, now + 45_000, false);
        DualSourceAuthCoordinator c = new DualSourceAuthCoordinator("conn-9", "Alice", now + 30_000, true, true);
        c.recordDualResultsSimultaneous(
                v.verify(lCred, SERVER_ID, "conn-9", "Alice", now),
                v.verify(mCred, SERVER_ID, "conn-9", "Alice", now));
        var d = c.decision().get(1, TimeUnit.SECONDS);
        assertFalse(d.admitted());
        assertEquals("ACCOUNT_MISMATCH", d.code());
        assertEquals(AuthState.REJECTED, d.finalState());
    }

    @Test
    void scenario13_14_15_20_expiryReplayRevocationKeyRotationAndForgedRejected() throws Exception {
        KeyPair kpOld = genKey();
        KeyPair kpNew = genKey();
        SecureAuthCredentialVerifier v = new SecureAuthCredentialVerifier(15, 120);
        v.putPublicKey("kid-old", spki(kpOld));
        v.putPublicKey("kid-new", spki(kpNew));
        long now = System.currentTimeMillis();

        // Key rotation works for both old & new kids!
        JsonObject oldValid = signCred(kpOld, "kid-old", SERVER_ID, "c-rot", jti(), "a1", "Abhay", "Abhay", "s-ok", AuthSource.LAUNCHER, now, now + 45_000, false);
        assertTrue(v.verify(oldValid, SERVER_ID, "c-rot", "Abhay", now).ok());
        // Replay rejected!
        assertEquals("REPLAY", v.verify(oldValid, SERVER_ID, "c-rot", "Abhay", now).code());

        JsonObject newValid = signCred(kpNew, "kid-new", SERVER_ID, "c-rot2", jti(), "a1", "Abhay", "Abhay", "s-ok", AuthSource.MOD, now, now + 45_000, false);
        assertTrue(v.verify(newValid, SERVER_ID, "c-rot2", "Abhay", now).ok());

        // Expired
        JsonObject exp = signCred(kpNew, "kid-new", SERVER_ID, "c-exp", jti(), "a1", "Abhay", "Abhay", "s-ok", AuthSource.MOD, now - 90_000, now - 45_000, false);
        assertEquals("EXPIRED", v.verify(exp, SERVER_ID, "c-exp", "Abhay", now).code());

        // Revoked session
        v.markSessionRevoked("s-revoked", now + 60_000);
        JsonObject rev = signCred(kpNew, "kid-new", SERVER_ID, "c-rev", jti(), "a1", "Abhay", "Abhay", "s-revoked", AuthSource.LAUNCHER, now, now + 45_000, false);
        assertEquals("REVOKED", v.verify(rev, SERVER_ID, "c-rev", "Abhay", now).code());

        // Audience / connection / username mismatch
        assertEquals("AUD_MISMATCH", v.verify(signCred(kpNew, "kid-new", "wrong-srv", "c-1", jti(), "a1", "Abhay", "Abhay", "s-ok", AuthSource.MOD, now, now + 45_000, false), SERVER_ID, "c-1", "Abhay", now).code());
        assertEquals("CONNECTION_MISMATCH", v.verify(signCred(kpNew, "kid-new", SERVER_ID, "wrong-c", jti(), "a1", "Abhay", "Abhay", "s-ok", AuthSource.MOD, now, now + 45_000, false), SERVER_ID, "c-1", "Abhay", now).code());
        assertEquals("USERNAME_MISMATCH", v.verify(signCred(kpNew, "kid-new", SERVER_ID, "c-1", jti(), "a1", "Abhay", "Alice", "s-ok", AuthSource.MOD, now, now + 45_000, false), SERVER_ID, "c-1", "Bob", now).code());
        assertEquals("UNKNOWN_KID", v.verify(signCred(kpNew, "kid-unknown", SERVER_ID, "c-1", jti(), "a1", "Abhay", "Abhay", "s-ok", AuthSource.MOD, now, now + 45_000, false), SERVER_ID, "c-1", "Abhay", now).code());
    }

    @Test
    void scenario16_17_25_raceStormAdmitsExactlyOnceAndHandlesDisconnect() throws Exception {
        KeyPair kp = genKey();
        SecureAuthCredentialVerifier v = new SecureAuthCredentialVerifier(15, 120);
        v.putPublicKey("kid-1", spki(kp));
        long now = System.currentTimeMillis();
        DualSourceAuthCoordinator c = new DualSourceAuthCoordinator("conn-race", "Abhay", now + 30_000, true, true);
        int threads = 32;
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        AtomicInteger wins = new AtomicInteger(0);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        c.decision().thenAccept(d -> { if (d.admitted()) wins.incrementAndGet(); });
        for (int i = 0; i < threads; i++) {
            final int idx = i;
            pool.submit(() -> {
                try {
                    start.await();
                    JsonObject cred = signCred(kp, "kid-1", SERVER_ID, "conn-race", jti(), "acct-1", "Abhay", "Abhay", "sess-" + idx,
                            idx % 2 == 0 ? AuthSource.LAUNCHER : AuthSource.MOD, now, now + 45_000, false);
                    c.recordResult(idx % 2 == 0 ? AuthSource.LAUNCHER : AuthSource.MOD, v.verify(cred, SERVER_ID, "conn-race", "Abhay", now));
                } catch (Exception ignored) {
                } finally {
                    done.countDown();
                }
            });
        }
        start.countDown();
        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertTrue(c.decision().get(2, TimeUnit.SECONDS).admitted());
        Thread.sleep(50);
        assertEquals(1, wins.get(), "Exactly ONE admission decision must ever be committed!");
        pool.shutdownNow();

        // Disconnect during verification
        DualSourceAuthCoordinator dc = new DualSourceAuthCoordinator("conn-dc", "Abhay", now + 30_000, true, true);
        dc.markDisconnected();
        assertEquals(AuthState.DISCONNECTED, dc.state());
        assertFalse(dc.wasAdmittedOnce());
    }

    @Test
    void officialMicrosoftRouteAndWarmVerificationLatencyBenchmark() throws Exception {
        KeyPair kp = genKey();
        SecureAuthCredentialVerifier v = new SecureAuthCredentialVerifier(15, 120);
        v.putPublicKey("kid-bench", spki(kp));
        long now = System.currentTimeMillis();

        // Route A: official Microsoft
        DualSourceAuthCoordinator mc = new DualSourceAuthCoordinator("conn-ms", "Notch", now + 30_000, false, false);
        var md = mc.admitOfficialMicrosoft("069a79f4-44e9-4726-a5be-fca90e38aaf5");
        assertTrue(md.admitted());
        assertEquals(AuthSource.OFFICIAL_MICROSOFT, md.source());

        // Warm Ed25519 verification latency benchmark (100 verifications)
        long totalNs = 0;
        for (int i = 0; i < 100; i++) {
            JsonObject cred = signCred(kp, "kid-bench", SERVER_ID, "c-" + i, jti(), "a1", "Abhay", "Abhay", "s1", AuthSource.LAUNCHER, now, now + 45_000, false);
            long t0 = System.nanoTime();
            var res = v.verify(cred, SERVER_ID, "c-" + i, "Abhay", now);
            totalNs += (System.nanoTime() - t0);
            assertTrue(res.ok());
        }
        double avgMs = (totalNs / 100.0) / 1_000_000.0;
        System.out.printf("WARM_ED25519_VERIFY_AVG_MS=%.3f%n", avgMs);
        assertTrue(avgMs < 50.0, "Warm verification should be well under 50ms, got " + avgMs + "ms");
    }
}
