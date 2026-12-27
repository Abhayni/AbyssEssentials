package com.abysslauncher.essentials.connection;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.abysslauncher.essentials.world.WorldHostingApi;
import com.google.gson.JsonObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;

final class ConnectionManagerTest {

    @Test
    void sessionManagerTransitionsAndWipesCredentialsOnClear() {
        ConnectionSessionManager sm = new ConnectionSessionManager();
        assertEquals(ConnectionSessionManager.Phase.IDLE, sm.phase());
        assertFalse(sm.hasCredentials());

        var creds = new ConnectionProvider.RelayCredentials("relay.example.test", 25569, 25570, true, "tok-secret", "sid-1");
        sm.setHostSession("sid-1", "AbyssRelay", "relay.example.test:25570", 51234, true, creds);
        sm.transition(ConnectionSessionManager.Phase.HOSTING_RELAY, "Relay Active");

        assertEquals(ConnectionSessionManager.Phase.HOSTING_RELAY, sm.phase());
        assertTrue(sm.hasCredentials());
        assertTrue(sm.isRelayed());
        assertEquals(51234, sm.localLanPort());
        assertTrue(sm.startedAtMs() > 0);

        sm.fail("Lost relay");
        assertEquals(ConnectionSessionManager.Phase.FAILED, sm.phase());
        assertEquals("Lost relay", sm.lastError());

        sm.clear();
        assertEquals(ConnectionSessionManager.Phase.IDLE, sm.phase());
        assertFalse(sm.hasCredentials());
        assertNull(sm.credentials());
        assertEquals("", sm.activeSessionId());
        assertEquals(0, sm.localLanPort());
    }

    @Test
    void healthMonitorComputesCappedExponentialBackoff() {
        ConnectionHealthMonitor monitor = new ConnectionHealthMonitor();
        assertEquals(2_000L, monitor.recordFailureAndBackoffMs());
        assertEquals(4_000L, monitor.recordFailureAndBackoffMs());
        assertEquals(8_000L, monitor.recordFailureAndBackoffMs());
        assertEquals(16_000L, monitor.recordFailureAndBackoffMs());
        assertEquals(30_000L, monitor.recordFailureAndBackoffMs());
        assertEquals(30_000L, monitor.recordFailureAndBackoffMs());
        assertEquals(6, monitor.consecutiveFailures());

        monitor.recordSuccess();
        assertEquals(0, monitor.consecutiveFailures());
        assertEquals(2_000L, monitor.recordFailureAndBackoffMs());
        assertNotNull(ConnectionHealthMonitor.computeNetworkSignature());
    }

    @Test
    void platformSupportReportsAndroidCaveatsHonestly() {
        assertFalse(PlatformSupport.supportsBackgroundHosting(PlatformSupport.Platform.ANDROID_JAVA));
        assertTrue(PlatformSupport.supportsBackgroundHosting(PlatformSupport.Platform.WINDOWS));
        assertTrue(PlatformSupport.hostingAdvisory(PlatformSupport.Platform.ANDROID_JAVA).contains("foreground"));
        assertTrue(PlatformSupport.hostingAdvisory(PlatformSupport.Platform.WINDOWS).contains("Windows PC"));
    }

    @Test
    void parseRelayCredentialsHandlesDefaultsAndMissingFields() {
        JsonObject missing = new JsonObject();
        assertNull(WorldHostingApi.parseRelayCredentials(missing, "s1", "hostToken"));

        JsonObject relay = new JsonObject();
        relay.addProperty("host", "relay.abyss-launcher.cloud.run");
        relay.addProperty("hostToken", "abc.def");
        JsonObject resp = new JsonObject();
        resp.add("relay", relay);

        var creds = WorldHostingApi.parseRelayCredentials(resp, "s1", "hostToken");
        assertNotNull(creds);
        assertEquals("relay.abyss-launcher.cloud.run", creds.relayHost());
        assertEquals(25569, creds.hostPort());
        assertEquals(25570, creds.guestPort());
        assertTrue(creds.useTls());
        assertTrue(creds.isUsableForHost());
        assertNull(WorldHostingApi.parseRelayCredentials(resp, "s1", "guestToken"));
    }

    @Test
    void relayProviderRefusesInsecureNonLoopbackHost() {
        RelayConnectionProvider provider = new RelayConnectionProvider();
        var bad = new ConnectionProvider.RelayCredentials("example.com", 25569, 25570, false, "tok", "sid");
        Exception ex = assertThrows(Exception.class, () -> provider.startGuest(bad));
        assertTrue(ex.getMessage().toLowerCase().contains("unencrypted"));
    }

    @Test
    void javaHostAndMultipleGuestsForwardThroughGoRelayBinary() throws Exception {
        File relayBin = new File("/tmp/abyss-relay");
        assumeTrue(relayBin.isFile() && relayBin.canExecute(), "Go relay binary not present at /tmp/abyss-relay");

        byte[] secretBytes = new byte[32];
        new SecureRandom().nextBytes(secretBytes);
        String secret = Base64.getUrlEncoder().withoutPadding().encodeToString(secretBytes);
        byte[] signingKey = secret.getBytes(StandardCharsets.UTF_8);

        int hostPort = freePort();
        int guestPort = freePort();
        int healthPort = freePort();

        ProcessBuilder pb = new ProcessBuilder(relayBin.getAbsolutePath(), "--dev-insecure-loopback");
        pb.environment().put("RELAY_SIGNING_SECRET", secret);
        pb.environment().put("RELAY_HOST_ADDR", "127.0.0.1:" + hostPort);
        pb.environment().put("RELAY_GUEST_ADDR", "127.0.0.1:" + guestPort);
        pb.environment().put("RELAY_HEALTH_ADDR", "127.0.0.1:" + healthPort);
        pb.redirectErrorStream(true);
        Process proc = pb.start();

        ServerSocket fakeMcServer = new ServerSocket(0, 8, InetAddress.getLoopbackAddress());
        ExecutorService echoPool = Executors.newCachedThreadPool();
        echoPool.submit(() -> {
            while (!fakeMcServer.isClosed()) {
                try {
                    Socket s = fakeMcServer.accept();
                    echoPool.submit(() -> {
                        try (s) {
                            InputStream in = s.getInputStream();
                            OutputStream out = s.getOutputStream();
                            byte[] buf = new byte[8192];
                            int n;
                            while ((n = in.read(buf)) != -1) {
                                out.write(buf, 0, n);
                                out.flush();
                            }
                        } catch (Exception ignored) {}
                    });
                } catch (Exception ignored) {
                    break;
                }
            }
        });

        AbyssConnectionManager hostMgr = new AbyssConnectionManager();
        AbyssConnectionManager guest1Mgr = new AbyssConnectionManager();
        AbyssConnectionManager guest2Mgr = new AbyssConnectionManager();

        try {
            waitForPort("127.0.0.1", guestPort, 5_000);

            long exp = Instant.now().getEpochSecond() + 120;
            String hostToken = signToken(signingKey, "jti-host-1", "sid-java-go", "host", "host-uid", 4, exp);
            var hostCreds = new ConnectionProvider.RelayCredentials("127.0.0.1", hostPort, guestPort, false, hostToken, "sid-java-go");
            var hostEp = hostMgr.startHost(fakeMcServer.getLocalPort(), hostCreds, null, null);
            assertTrue(hostEp.relayed());
            assertEquals(ConnectionSessionManager.Phase.HOSTING_RELAY, hostMgr.session().phase());

            // Multi-frame payload (>32KB) verifies binary mux fragmentation & reassembly.
            byte[] largePayload = new byte[48 * 1024];
            new SecureRandom().nextBytes(largePayload);

            String guest1Token = signToken(signingKey, "jti-g1", "sid-java-go", "guest", "guest-1", 0, exp);
            var g1Creds = new ConnectionProvider.RelayCredentials("127.0.0.1", hostPort, guestPort, false, guest1Token, "sid-java-go");
            var g1Ep = guest1Mgr.startGuest(g1Creds);

            String guest2Token = signToken(signingKey, "jti-g2", "sid-java-go", "guest", "guest-2", 0, exp);
            var g2Creds = new ConnectionProvider.RelayCredentials("127.0.0.1", hostPort, guestPort, false, guest2Token, "sid-java-go");
            var g2Ep = guest2Mgr.startGuest(g2Creds);

            // Simulate a zero-byte readiness probe before real game handshake (BUG-2 fix check).
            try (Socket probe = new Socket("127.0.0.1", g1Ep.localProxyPort())) {
                probe.setSoTimeout(500);
            }

            assertEchoEquals(g1Ep.localProxyPort(), largePayload);
            assertEchoEquals(g2Ep.localProxyPort(), "hello-guest-2".getBytes(StandardCharsets.UTF_8));

            // Replay protection: reusing guest1Token MUST fail.
            AbyssConnectionManager replayMgr = new AbyssConnectionManager();
            assertThrows(Exception.class, () -> replayMgr.startGuest(g1Creds));

            // Expired token MUST fail.
            String expiredTok = signToken(signingKey, "jti-exp", "sid-java-go", "guest", "guest-3", 0, Instant.now().getEpochSecond() - 10);
            var expCreds = new ConnectionProvider.RelayCredentials("127.0.0.1", hostPort, guestPort, false, expiredTok, "sid-java-go");
            assertThrows(Exception.class, () -> replayMgr.startGuest(expCreds));

            // Wrong-role token (host token presented to guest port) MUST fail.
            String wrongRole = signToken(signingKey, "jti-role", "sid-java-go", "host", "guest-4", 0, exp);
            var roleCreds = new ConnectionProvider.RelayCredentials("127.0.0.1", hostPort, guestPort, false, wrongRole, "sid-java-go");
            assertThrows(Exception.class, () -> replayMgr.startGuest(roleCreds));

            // Host stop must wipe credentials immediately and return to IDLE.
            hostMgr.stop();
            assertEquals(ConnectionSessionManager.Phase.IDLE, hostMgr.session().phase());
            assertFalse(hostMgr.session().hasCredentials());
        } finally {
            guest1Mgr.stop();
            guest2Mgr.stop();
            hostMgr.stop();
            try { fakeMcServer.close(); } catch (Exception ignored) {}
            echoPool.shutdownNow();
            proc.destroy();
            proc.waitFor(3, TimeUnit.SECONDS);
            proc.destroyForcibly();
        }
    }

    private static void assertEchoEquals(int localPort, byte[] payload) throws Exception {
        try (Socket sock = new Socket("127.0.0.1", localPort)) {
            sock.setSoTimeout(5_000);
            OutputStream out = sock.getOutputStream();
            out.write(payload);
            out.flush();

            InputStream in = sock.getInputStream();
            ByteArrayOutputStream got = new ByteArrayOutputStream(payload.length);
            byte[] buf = new byte[8192];
            while (got.size() < payload.length) {
                int n = in.read(buf);
                if (n == -1) break;
                got.write(buf, 0, n);
            }
            assertArrayEquals(payload, got.toByteArray());
        }
    }

    private static int freePort() throws Exception {
        try (ServerSocket ss = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return ss.getLocalPort();
        }
    }

    private static void waitForPort(String host, int port, long timeoutMs) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            try (Socket s = new Socket(host, port)) {
                return;
            } catch (Exception ignored) {
                Thread.sleep(50);
            }
        }
        fail("Timed out waiting for relay port " + port);
    }

    private static String signToken(byte[] secret, String jti, String sid, String role, String uid, int maxConn, long exp) throws Exception {
        JsonObject claims = new JsonObject();
        claims.addProperty("jti", jti);
        claims.addProperty("sid", sid);
        claims.addProperty("role", role);
        claims.addProperty("uid", uid);
        if (maxConn > 0) claims.addProperty("maxConn", maxConn);
        claims.addProperty("exp", exp);
        String payload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(claims.toString().getBytes(StandardCharsets.UTF_8));
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret, "HmacSHA256"));
        String sig = Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        return payload + "." + sig;
    }

    @Test
    void relayConfiguresHttpsEndpointIdentification() throws Exception {
        javax.net.ssl.SSLSocketFactory factory = (javax.net.ssl.SSLSocketFactory) javax.net.ssl.SSLSocketFactory.getDefault();
        try (javax.net.ssl.SSLSocket socket = (javax.net.ssl.SSLSocket) factory.createSocket()) {
            RelayConnectionProvider.configureTlsParameters(socket);
            assertEquals("HTTPS", socket.getSSLParameters().getEndpointIdentificationAlgorithm());
        }
    }
}
