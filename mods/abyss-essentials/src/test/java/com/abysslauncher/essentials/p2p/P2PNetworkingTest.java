package com.abysslauncher.essentials.p2p;

import static org.junit.jupiter.api.Assertions.*;

import com.abysslauncher.essentials.connection.ConnectionProvider;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class P2PNetworkingTest {

    @Test
    void iceValidatesDedupsExpiresCapsAndPrioritizesCandidates() {
        long now = 100_000L;
        var host1 = new IceSessionManager.Candidate("1", IceSessionManager.CandidateType.HOST, "192.168.1.10", 5000,
                IceSessionManager.computePriority(IceSessionManager.CandidateType.HOST, 65535, 1), now + 10_000);
        var hostDup = new IceSessionManager.Candidate("dup", IceSessionManager.CandidateType.HOST, "192.168.1.10", 5000,
                IceSessionManager.computePriority(IceSessionManager.CandidateType.HOST, 100, 1), now + 10_000);
        var srflx = new IceSessionManager.Candidate("2", IceSessionManager.CandidateType.SRFLX, "203.0.113.5", 51000,
                IceSessionManager.computePriority(IceSessionManager.CandidateType.SRFLX, 65535, 1), now + 10_000);
        var expired = new IceSessionManager.Candidate("3", IceSessionManager.CandidateType.HOST, "192.168.1.11", 5001, 100, now - 1);
        var wildcard = new IceSessionManager.Candidate("4", IceSessionManager.CandidateType.HOST, "0.0.0.0", 5002, 100, now + 10_000);
        var badPort = new IceSessionManager.Candidate("5", IceSessionManager.CandidateType.HOST, "192.168.1.12", 70000, 100, now + 10_000);
        var injected = new IceSessionManager.Candidate("6", IceSessionManager.CandidateType.HOST, "1.2.3.4;rm", 5003, 100, now + 10_000);

        List<IceSessionManager.Candidate> clean = IceSessionManager.sanitizeCandidates(
                List.of(srflx, host1, hostDup, expired, wildcard, badPort, injected), now);
        assertEquals(2, clean.size());
        assertEquals(IceSessionManager.CandidateType.HOST, clean.get(0).type());
        assertEquals(IceSessionManager.CandidateType.SRFLX, clean.get(1).type());

        var pairs = IceSessionManager.buildPairs(clean, clean, true, now);
        assertEquals(4, pairs.size());
        assertTrue(pairs.get(0).pairPriority() >= pairs.get(1).pairPriority());
    }

    @Test
    void stunParserDecodesXorMappedAddressCorrectly() {
        byte[] txId = new byte[12];
        new SecureRandom().nextBytes(txId);
        int cookie = 0x2112A442;
        int port = 49152;
        byte[] ip = {(byte) 203, 0, 113, 42};
        ByteBuffer pkt = ByteBuffer.allocate(32);
        pkt.putShort((short) 0x0101); // Binding Response
        pkt.putShort((short) 12);     // Attr len
        pkt.putInt(cookie);
        pkt.put(txId);
        pkt.putShort((short) 0x0020); // XOR-MAPPED-ADDRESS
        pkt.putShort((short) 8);
        pkt.put((byte) 0);
        pkt.put((byte) 0x01);         // IPv4
        pkt.putShort((short) (port ^ (cookie >>> 16)));
        ByteBuffer mask = ByteBuffer.allocate(4).putInt(cookie);
        for (int i = 0; i < 4; i++) pkt.put((byte) (ip[i] ^ mask.get(i)));

        InetSocketAddress parsed = IceSessionManager.parseStunBindingResponse(pkt.array(), 32, txId);
        assertNotNull(parsed);
        assertEquals("203.0.113.42", parsed.getAddress().getHostAddress());
        assertEquals(port, parsed.getPort());
    }

    @Test
    void iceBidirectionalConnectivityCheckSucceedsOverLoopback() throws Exception {
        byte[] sessionKey = new byte[32];
        new SecureRandom().nextBytes(sessionKey);
        try (DatagramSocket a = new DatagramSocket(0, InetAddress.getLoopbackAddress());
             DatagramSocket b = new DatagramSocket(0, InetAddress.getLoopbackAddress())) {
            InetSocketAddress addrA = new InetSocketAddress(InetAddress.getLoopbackAddress(), a.getLocalPort());
            InetSocketAddress addrB = new InetSocketAddress(InetAddress.getLoopbackAddress(), b.getLocalPort());
            var fa = CompletableFuture.supplyAsync(() -> IceSessionManager.checkConnectivity(a, addrB, sessionKey, "sess-lb", "jti-lb", 2000));
            var fb = CompletableFuture.supplyAsync(() -> IceSessionManager.checkConnectivity(b, addrA, sessionKey, "sess-lb", "jti-lb", 2000));
            assertTrue(fa.get(3, TimeUnit.SECONDS));
            assertTrue(fb.get(3, TimeUnit.SECONDS));
        }
    }

    @Test
    void peerIdentityVerifierAuthenticatesMutuallyAndBlocksReplayAndTampering() {
        byte[] secret = new byte[32];
        new SecureRandom().nextBytes(secret);
        var hostVerifier = new PeerIdentityVerifier(secret, "sess-1", "jti-1", "bob-uid");
        var guestVerifier = new PeerIdentityVerifier(secret, "sess-1", "jti-1", "alice-uid");

        byte[] hostNonce = PeerIdentityVerifier.generateNonce();
        byte[] guestNonce = PeerIdentityVerifier.generateNonce();
        String hostProof = hostVerifier.signProof("alice-uid", "host", hostNonce, guestNonce);
        String guestProof = guestVerifier.signProof("bob-uid", "guest", guestNonce, hostNonce);

        long now = System.currentTimeMillis();
        assertTrue(guestVerifier.verifyProof("alice-uid", "host", hostNonce, guestNonce, hostProof, now));
        assertFalse(guestVerifier.verifyProof("alice-uid", "host", hostNonce, guestNonce, hostProof, now)); // Replay!
        assertTrue(hostVerifier.verifyProof("bob-uid", "guest", guestNonce, hostNonce, guestProof, now));
        assertFalse(hostVerifier.verifyProof("eve-uid", "guest", guestNonce, hostNonce, guestProof, now)); // Wrong UID!

        var hk = hostVerifier.deriveTransportKeys(hostNonce, guestNonce);
        var gk = guestVerifier.deriveTransportKeys(hostNonce, guestNonce);
        assertArrayEquals(hk.hostToGuestKey(), gk.hostToGuestKey());
        assertArrayEquals(hk.guestToHostKey(), gk.guestToHostKey());
        assertFalse(java.util.Arrays.equals(hk.hostToGuestKey(), hk.guestToHostKey()));
    }

    @Test
    void minecraftTcpBridgePreservesExact128KiBStreamOverEncryptedUdp() throws Exception {
        byte[] secret = new byte[32];
        new SecureRandom().nextBytes(secret);
        var v = new PeerIdentityVerifier(secret, "s-bridge", "j-bridge", "peer");
        var keys = v.deriveTransportKeys(PeerIdentityVerifier.generateNonce(), PeerIdentityVerifier.generateNonce());
        var diag = new ConnectionDiagnostics();

        // Fake local Minecraft server echoing every byte back
        try (ServerSocket fakeMcServer = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
             DatagramSocket hostUdp = new DatagramSocket(0, InetAddress.getLoopbackAddress());
             DatagramSocket guestUdp = new DatagramSocket(0, InetAddress.getLoopbackAddress())) {

            CompletableFuture.runAsync(() -> {
                try (Socket s = fakeMcServer.accept()) {
                    s.setTcpNoDelay(true);
                    InputStream in = s.getInputStream();
                    OutputStream out = s.getOutputStream();
                    byte[] b = new byte[2048];
                    int n;
                    while ((n = in.read(b)) != -1) {
                        out.write(b, 0, n);
                        out.flush();
                    }
                } catch (Exception ignored) {}
            });

            var hostAddr = new InetSocketAddress(InetAddress.getLoopbackAddress(), hostUdp.getLocalPort());
            var guestAddr = new InetSocketAddress(InetAddress.getLoopbackAddress(), guestUdp.getLocalPort());
            try (var hostT = new UdpReliableStreamTransport(hostUdp, guestAddr, keys, true, diag);
                 var guestT = new UdpReliableStreamTransport(guestUdp, hostAddr, keys, false, diag);
                 var hostBridge = new MinecraftTcpBridge(hostT, diag);
                 var guestBridge = new MinecraftTcpBridge(guestT, diag)) {

                var hostReady = CompletableFuture.runAsync(() -> {
                    try { hostBridge.startHostConnector(fakeMcServer.getLocalPort(), 3000); }
                    catch (Exception e) { throw new RuntimeException("hostBridge failed: " + e.getMessage(), e); }
                });
                String guestConnect = guestBridge.startGuestListener(3000);
                int port = Integer.parseInt(guestConnect.split(":")[1]);

                byte[] payload = new byte[128 * 1024];
                new SecureRandom().nextBytes(payload);
                byte[] expectedHash = MessageDigest.getInstance("SHA-256").digest(payload);

                try (Socket mcClient = new Socket(InetAddress.getLoopbackAddress(), port)) {
                    mcClient.setSoTimeout(5_000);
                    mcClient.setTcpNoDelay(true);
                    var writer = CompletableFuture.runAsync(() -> {
                        try {
                            mcClient.getOutputStream().write(payload);
                            mcClient.getOutputStream().flush();
                            mcClient.shutdownOutput();
                        } catch (Exception e) {
                            throw new RuntimeException(e);
                        }
                    });
                    ByteArrayOutputStream echoed = new ByteArrayOutputStream(payload.length);
                    byte[] buf = new byte[4096];
                    int n;
                    try {
                        while (echoed.size() < payload.length && (n = mcClient.getInputStream().read(buf)) != -1) {
                            echoed.write(buf, 0, n);
                        }
                    } catch (java.net.SocketTimeoutException ste) {
                        var snap = diag.snapshot();
                        fail("Timed out at " + echoed.size() + "/" + payload.length
                                + " sent=" + snap.bytesSent() + " recv=" + snap.bytesReceived()
                                + " retx=" + snap.retransmits()
                                + " hostInFlight=" + hostT.inFlightCount() + " guestInFlight=" + guestT.inFlightCount()
                                + " hostErr=" + (hostReady.isCompletedExceptionally() ? "YES" : "NO"));
                    }
                    writer.get(5, TimeUnit.SECONDS);
                    assertEquals(payload.length, echoed.size());
                    byte[] actualHash = MessageDigest.getInstance("SHA-256").digest(echoed.toByteArray());
                    assertArrayEquals(expectedHash, actualHash);
                }
            }
        }
    }

    @Test
    void p2pManagerEnforcesStateMachineAndFallsBackToRelayAutomatically() {
        var fakeRelay = new ConnectionProvider() {
            boolean running = false;
            @Override public String name() { return "FakeRelay"; }
            @Override public boolean isActive() { return running; }
            @Override public String statusMessage() { return "ok"; }
            @Override public HostEndpoint startHost(int p, RelayCredentials c) { running = true; return new HostEndpoint("FakeRelay", "relay", "relay.test:25570", true); }
            @Override public GuestEndpoint startGuest(RelayCredentials c) { running = true; return new GuestEndpoint("FakeRelay", "127.0.0.1:45678", 45678, true); }
            @Override public void stop() { running = false; }
        };

        try (var mgr = new P2PConnectionManager(new RelayFallbackTransport(fakeRelay))) {
            assertThrows(IllegalStateException.class, () -> mgr.transition(P2PConnectionManager.State.CONNECTED));
            var creds = new ConnectionProvider.RelayCredentials("relay.test", 25569, 25570, true, "tok", "sess-1");
            var res = mgr.connectGuestWithFallback(() -> { throw new java.io.IOException("symmetric_nat_timeout"); }, creds);
            assertTrue(res.connected());
            assertEquals(ConnectionDiagnostics.Mode.RELAY_CONNECTED, res.mode());
            assertEquals("127.0.0.1:45678", res.localConnectAddress());
            assertEquals(1, mgr.diagnostics().snapshot().directAttempts());
            assertEquals(1, mgr.diagnostics().snapshot().relayFallbacks());
            assertEquals("symmetric_nat_timeout", mgr.diagnostics().snapshot().fallbackReason());
        }
    }

    @Test
    void p2pManagerShowsExactFreeOnlyFailureMessageWhenNoRelayConfigured() {
        try (var mgr = new P2PConnectionManager()) {
            var res = mgr.connectGuestWithFallback(() -> { throw new java.io.IOException("symmetric_nat"); }, null);
            assertFalse(res.connected());
            assertEquals(ConnectionDiagnostics.Mode.FAILED, res.mode());
            assertEquals("Direct connection unavailable. No free relay fallback is configured.", res.note());
            assertEquals("Direct connection unavailable. No free relay fallback is configured.", mgr.diagnostics().snapshot().lastError());
        }
    }

    @Test
    void authenticatedIceProbeAcceptsValidHmacRejectsForgedExpiredReplayedAndPlaintext() throws Exception {
        byte[] sessionKey = new byte[32];
        new SecureRandom().nextBytes(sessionKey);
        byte[] wrongKey = new byte[32];
        new SecureRandom().nextBytes(wrongKey);

        byte[] probeKey = IceSessionManager.deriveProbeKey(sessionKey, "sess-p2p", "jti-1");
        byte[] wrongProbeKey = IceSessionManager.deriveProbeKey(wrongKey, "sess-p2p", "jti-1");
        var cache = IceSessionManager.newProbeReplayCache();
        long now = System.currentTimeMillis();

        // 1. Valid fresh HMAC-SHA256 probe accepted
        byte[] nonce1 = new byte[IceSessionManager.PROBE_NONCE_BYTES];
        new SecureRandom().nextBytes(nonce1);
        byte[] validFrame = IceSessionManager.encodeProbeFrame(probeKey, "sess-p2p", "jti-1", "CHK", now, nonce1);
        var ok = IceSessionManager.verifyProbeFrame(probeKey, "sess-p2p", "jti-1", validFrame, 0, validFrame.length, now, cache);
        assertNotNull(ok);
        assertEquals("CHK", ok.kind());

        // 2. Replayed identical frame rejected
        assertNull(IceSessionManager.verifyProbeFrame(probeKey, "sess-p2p", "jti-1", validFrame, 0, validFrame.length, now, cache));

        // 3. Invalid/forged HMAC signature rejected (wrong key & tampered MAC)
        byte[] nonce2 = new byte[IceSessionManager.PROBE_NONCE_BYTES];
        new SecureRandom().nextBytes(nonce2);
        byte[] forgedFrame = IceSessionManager.encodeProbeFrame(wrongProbeKey, "sess-p2p", "jti-1", "CHK", now, nonce2);
        assertNull(IceSessionManager.verifyProbeFrame(probeKey, "sess-p2p", "jti-1", forgedFrame, 0, forgedFrame.length, now, cache));

        byte[] tampered = IceSessionManager.encodeProbeFrame(probeKey, "sess-p2p", "jti-1", "CHK", now, nonce2);
        tampered[tampered.length - 1] = (byte) (tampered[tampered.length - 1] == 'A' ? 'B' : 'A');
        assertNull(IceSessionManager.verifyProbeFrame(probeKey, "sess-p2p", "jti-1", tampered, 0, tampered.length, now, cache));

        // 4. Expired timestamp probe (> ±30s) rejected
        byte[] nonce3 = new byte[IceSessionManager.PROBE_NONCE_BYTES];
        new SecureRandom().nextBytes(nonce3);
        byte[] expiredFrame = IceSessionManager.encodeProbeFrame(probeKey, "sess-p2p", "jti-1", "CHK", now - 45_000L, nonce3);
        assertNull(IceSessionManager.verifyProbeFrame(probeKey, "sess-p2p", "jti-1", expiredFrame, 0, expiredFrame.length, now, cache));
        byte[] futureFrame = IceSessionManager.encodeProbeFrame(probeKey, "sess-p2p", "jti-1", "CHK", now + 45_000L, nonce3);
        assertNull(IceSessionManager.verifyProbeFrame(probeKey, "sess-p2p", "jti-1", futureFrame, 0, futureFrame.length, now, cache));

        // 5. Legacy plaintext ABYSS_CHK probe rejected unconditionally
        byte[] legacy = "ABYSS_CHK:deadbeef".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        assertNull(IceSessionManager.verifyProbeFrame(probeKey, "sess-p2p", "jti-1", legacy, 0, legacy.length, now, cache));

        // 6. Live UDP check: mismatched session keys fail; matching keys succeed
        try (DatagramSocket sA = new DatagramSocket(0, InetAddress.getLoopbackAddress());
             DatagramSocket sB = new DatagramSocket(0, InetAddress.getLoopbackAddress())) {
            InetSocketAddress addrA = (InetSocketAddress) sA.getLocalSocketAddress();
            InetSocketAddress addrB = (InetSocketAddress) sB.getLocalSocketAddress();

            CompletableFuture<Boolean> bWrong = CompletableFuture.supplyAsync(
                    () -> IceSessionManager.checkConnectivity(sB, addrA, wrongKey, "sess-p2p", "jti-1", 450));
            assertFalse(IceSessionManager.checkConnectivity(sA, addrB, sessionKey, "sess-p2p", "jti-1", 450));
            assertFalse(bWrong.get(2, TimeUnit.SECONDS));

            CompletableFuture<Boolean> bOk = CompletableFuture.supplyAsync(
                    () -> IceSessionManager.checkConnectivity(sB, addrA, sessionKey, "sess-p2p", "jti-1", 1500));
            assertTrue(IceSessionManager.checkConnectivity(sA, addrB, sessionKey, "sess-p2p", "jti-1", 1500));
            assertTrue(bOk.get(3, TimeUnit.SECONDS));
        }
    }

    @Test
    void realtimeSignalingValidatesEventsCandidatesAndRejectsGameplayPayloads() {
        var wss = RealtimeSignalingClient.deriveWebSocketUri("https://example.supabase.co", "sb_pub_123");
        assertEquals("wss", wss.getScheme());
        assertTrue(wss.getRawQuery().contains("apikey=sb_pub_123"));
        assertFalse(wss.getRawQuery().contains("access_token"));
        assertThrows(IllegalArgumentException.class, () ->
                RealtimeSignalingClient.deriveWebSocketUri("http://insecure.supabase.co", "sb_pub_123"));

        String topic = "realtime:abyss-p2p:sess-99";
        var join = RealtimeSignalingClient.buildPhoenixJoinFrame(topic, "jwt-secret", 1);
        assertTrue(join.contains("\"private\":true"));
        assertTrue(join.contains("\"access_token\":\"jwt-secret\""));

        // Gameplay packet event MUST be rejected
        assertThrows(IllegalArgumentException.class, () ->
                RealtimeSignalingClient.buildBroadcastFrame(topic, "mc_packet", "alice", new com.google.gson.JsonObject(), 2));

        // Valid ICE candidate broadcast parsed & sanitized (drops wildcard/bad port)
        com.google.gson.JsonObject body = new com.google.gson.JsonObject();
        com.google.gson.JsonArray arr = new com.google.gson.JsonArray();
        com.google.gson.JsonObject good = new com.google.gson.JsonObject();
        good.addProperty("id", "c1"); good.addProperty("type", "srflx"); good.addProperty("ip", "203.0.113.10");
        good.addProperty("port", 41234); good.addProperty("priority", 1000L);
        good.addProperty("expiresAtMs", System.currentTimeMillis() + 30_000L);
        com.google.gson.JsonObject bad = new com.google.gson.JsonObject();
        bad.addProperty("id", "c2"); bad.addProperty("type", "host"); bad.addProperty("ip", "0.0.0.0");
        bad.addProperty("port", 41234); bad.addProperty("priority", 2000L);
        arr.add(good); arr.add(bad);
        body.add("candidates", arr);
        String frame = RealtimeSignalingClient.buildBroadcastFrame(topic, "ice_candidate", "host-uid", body, 3);

        // Self-echo dropped
        assertNull(RealtimeSignalingClient.parseBroadcastFrame(topic, frame, "host-uid"));
        // Peer parses only sanitized candidate
        var parsed = RealtimeSignalingClient.parseBroadcastFrame(topic, frame, "guest-uid");
        assertNotNull(parsed);
        assertEquals("ice_candidate", parsed.event());
        assertEquals("host-uid", parsed.senderUid());
        assertEquals(1, parsed.payload().getAsJsonArray("candidates").size());
        assertEquals("203.0.113.10", parsed.payload().getAsJsonArray("candidates").get(0).getAsJsonObject().get("ip").getAsString());
    }

    @Test
    void p2pManagerClassifiesNatFailureReasonsAccurately() {
        assertEquals(ConnectionDiagnostics.FailureReason.SYMMETRIC_NAT,
                P2PConnectionManager.classifyFailure(new java.io.IOException("symmetric_nat_probe_failed")));
        assertEquals(ConnectionDiagnostics.FailureReason.NO_CANDIDATES,
                P2PConnectionManager.classifyFailure(new java.io.IOException("no_candidates_from_host")));
        assertEquals(ConnectionDiagnostics.FailureReason.TICKET_INVALID,
                P2PConnectionManager.classifyFailure(new IllegalStateException("ticket_invalid: short key")));
        assertEquals(ConnectionDiagnostics.FailureReason.PROBE_TIMEOUT,
                P2PConnectionManager.classifyFailure(new java.io.IOException("probe_timeout")));
        try (var mgr = new P2PConnectionManager()) {
            var res = mgr.connectGuestWithFallback(() -> { throw new java.io.IOException("symmetric_nat"); }, null);
            assertFalse(res.connected());
            assertEquals(ConnectionDiagnostics.FailureReason.SYMMETRIC_NAT, mgr.diagnostics().snapshot().failureReason());
            assertEquals("Direct connection unavailable. No free relay fallback is configured.", res.note());
        }
    }

    @Test
    void hostMultiplexerSupportsFiveTotalPlayersRejectsSixthAndKicksIndividually() throws Exception {
        // Fake local Minecraft LAN echo server
        try (java.net.ServerSocket lanServer = new java.net.ServerSocket(0, 8, java.net.InetAddress.getLoopbackAddress());
             HostP2PMultiplexer mux = new HostP2PMultiplexer(lanServer.getLocalPort())) {
            java.util.concurrent.ExecutorService echoExec = java.util.concurrent.Executors.newCachedThreadPool();
            echoExec.submit(() -> {
                while (!lanServer.isClosed()) {
                    try {
                        java.net.Socket s = lanServer.accept();
                        echoExec.submit(() -> {
                            try (s) {
                                byte[] buf = new byte[512];
                                int n;
                                while ((n = s.getInputStream().read(buf)) != -1) {
                                    s.getOutputStream().write(buf, 0, n);
                                    s.getOutputStream().flush();
                                }
                            } catch (Exception ignored) {}
                        });
                    } catch (Exception ignored) {
                        break;
                    }
                }
            });

            java.util.List<MinecraftTcpBridge> guestBridges = new java.util.ArrayList<>();
            java.util.List<java.net.DatagramSocket> guestSockets = new java.util.ArrayList<>();
            try {
                // Attach 4 guests (= 5 total players including host)
                for (int i = 1; i <= HostP2PMultiplexer.MAX_GUESTS; i++) {
                    byte[] secret = new byte[32];
                    new java.security.SecureRandom().nextBytes(secret);
                    byte[] hNonce = PeerIdentityVerifier.generateNonce();
                    byte[] gNonce = PeerIdentityVerifier.generateNonce();
                    String uid = "guest-" + i;
                    PeerIdentityVerifier verifier = new PeerIdentityVerifier(secret, "sess-5p", "jti-" + i, uid);
                    PeerIdentityVerifier.SessionKeys hostKeys = verifier.deriveTransportKeys(hNonce, gNonce);
                    PeerIdentityVerifier.SessionKeys guestKeys = verifier.deriveTransportKeys(hNonce, gNonce);

                    java.net.DatagramSocket hSock = new java.net.DatagramSocket(0, java.net.InetAddress.getLoopbackAddress());
                    java.net.DatagramSocket gSock = new java.net.DatagramSocket(0, java.net.InetAddress.getLoopbackAddress());
                    guestSockets.add(gSock);

                    mux.attachGuest(uid, hSock, (java.net.InetSocketAddress) gSock.getLocalSocketAddress(), hostKeys, 3000);
                    UdpReliableStreamTransport gTrans = new UdpReliableStreamTransport(
                            gSock, (java.net.InetSocketAddress) hSock.getLocalSocketAddress(), guestKeys, false, null);
                    MinecraftTcpBridge gBridge = new MinecraftTcpBridge(gTrans, null);
                    String connectAddr = gBridge.startGuestListener(3000);
                    guestBridges.add(gBridge);

                    // Verify end-to-end echo for this guest
                    int port = Integer.parseInt(connectAddr.split(":")[1]);
                    try (java.net.Socket client = new java.net.Socket("127.0.0.1", port)) {
                        client.setSoTimeout(3000);
                        byte[] payload = ("HELLO_PLAYER_" + i).getBytes(java.nio.charset.StandardCharsets.UTF_8);
                        client.getOutputStream().write(payload);
                        client.getOutputStream().flush();
                        byte[] got = client.getInputStream().readNBytes(payload.length);
                        assertArrayEquals(payload, got);
                    }
                }
                assertEquals(4, mux.activeGuestCount());
                assertEquals(5, mux.totalPlayerCount());

                // 5th guest (6th player total) MUST be rejected!
                byte[] extraSecret = new byte[32];
                new java.security.SecureRandom().nextBytes(extraSecret);
                PeerIdentityVerifier extraV = new PeerIdentityVerifier(extraSecret, "sess-5p", "jti-5", "guest-5");
                PeerIdentityVerifier.SessionKeys extraKeys = extraV.deriveTransportKeys(
                        PeerIdentityVerifier.generateNonce(), PeerIdentityVerifier.generateNonce());
                java.net.DatagramSocket extraSock = new java.net.DatagramSocket(0, java.net.InetAddress.getLoopbackAddress());
                assertThrows(IllegalStateException.class, () ->
                        mux.attachGuest("guest-5", extraSock, (java.net.InetSocketAddress) extraSock.getLocalSocketAddress(), extraKeys, 1000));
                assertTrue(extraSock.isClosed());

                // Kick guest-2 only; 3 guests remain active
                assertTrue(mux.kickGuest("guest-2"));
                assertFalse(mux.kickGuest("guest-2"));
                assertEquals(3, mux.activeGuestCount());
                assertEquals(4, mux.totalPlayerCount());
            } finally {
                for (MinecraftTcpBridge b : guestBridges) b.close();
                for (java.net.DatagramSocket s : guestSockets) s.close();
                echoExec.shutdownNow();
            }
        }
    }

    @Test
    void hostCoordinatorCompletesCandidateBeforeTicketHandshakeAndRejectsStrangers() throws Exception {
        byte[] secret = new byte[32];
        new java.security.SecureRandom().nextBytes(secret);
        String sessionId = "sess-coord-1";
        String hostUid = "host-uid-1";
        String guestUid = "guest-uid-1";
        String ticketJti = "jti-coord-1";

        java.util.concurrent.ExecutorService echoExec = java.util.concurrent.Executors.newCachedThreadPool();
        try (java.net.ServerSocket lanServer = new java.net.ServerSocket(0, 16, java.net.InetAddress.getLoopbackAddress());
             HostP2PMultiplexer mux = new HostP2PMultiplexer(lanServer.getLocalPort());
             DirectP2PHostCoordinator coord = new DirectP2PHostCoordinator(sessionId, hostUid, mux, false, true, 2500);
             java.net.DatagramSocket guestUdp = new java.net.DatagramSocket(0, java.net.InetAddress.getLoopbackAddress())) {

            echoExec.submit(() -> {
                while (!lanServer.isClosed()) {
                    try (java.net.Socket s = lanServer.accept()) {
                        byte[] buf = new byte[256];
                        int n;
                        while ((n = s.getInputStream().read(buf)) != -1) {
                            s.getOutputStream().write(buf, 0, n);
                            s.getOutputStream().flush();
                        }
                    } catch (Exception ignored) {
                        break;
                    }
                }
            });

            java.util.concurrent.CompletableFuture<java.util.List<IceSessionManager.Candidate>> hostCandsFuture =
                    new java.util.concurrent.CompletableFuture<>();
            java.util.concurrent.CompletableFuture<String> consumedJti = new java.util.concurrent.CompletableFuture<>();
            java.util.concurrent.CompletableFuture<String> unknownGuestSeen = new java.util.concurrent.CompletableFuture<>();

            coord.setReplyCandidates((gid, cands) -> hostCandsFuture.complete(cands));
            coord.setOnTicketConsumed(t -> consumedJti.complete(t.ticketJti()));
            coord.setOnUnknownGuestCandidate(unknownGuestSeen::complete);

            // 1. Guest sends ICE candidates BEFORE host receives backend ticket.
            long now = System.currentTimeMillis();
            com.google.gson.JsonArray candArr = new com.google.gson.JsonArray();
            com.google.gson.JsonObject gc = new com.google.gson.JsonObject();
            gc.addProperty("id", "g1");
            gc.addProperty("type", "host");
            gc.addProperty("ip", "127.0.0.1");
            gc.addProperty("port", guestUdp.getLocalPort());
            gc.addProperty("priority", 1000L);
            gc.addProperty("expiresAtMs", now + 30_000L);
            candArr.add(gc);
            com.google.gson.JsonObject payload = new com.google.gson.JsonObject();
            payload.add("candidates", candArr);
            coord.handleSignal(new RealtimeSignalingClient.SignalMessage("ice_candidate", guestUid, payload));

            assertEquals(guestUid, unknownGuestSeen.get(2, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(0, mux.activeGuestCount());

            // 2. Stranger without ticket must NOT be attached.
            coord.handleSignal(new RealtimeSignalingClient.SignalMessage("ice_candidate", "stranger-uid", payload));
            assertFalse(hostCandsFuture.isDone());
            assertEquals(0, mux.activeGuestCount());

            // 3. Cancel signal wipes a registered ticket immediately.
            coord.registerTicket("jti-cancel", "cancel-uid", "CancelUser", secret, now + 30_000L);
            assertEquals(1, coord.pendingTicketCount());
            coord.handleSignal(new RealtimeSignalingClient.SignalMessage("cancel", "cancel-uid", new com.google.gson.JsonObject()));
            assertEquals(0, coord.pendingTicketCount());

            // 4. Register ticket for guestUid -> triggers buffered handshake automatically!
            coord.registerTicket(ticketJti, guestUid, "FriendOne", secret, now + 30_000L);
            java.util.List<IceSessionManager.Candidate> hostCands = hostCandsFuture.get(5, java.util.concurrent.TimeUnit.SECONDS);
            assertFalse(hostCands.isEmpty());
            java.net.InetSocketAddress hostAddr = hostCands.get(0).toSocketAddress();

            // Guest executes matching HMAC connectivity probe + derives matching keys.
            assertTrue(IceSessionManager.checkConnectivity(guestUdp, hostAddr, secret, sessionId, ticketJti, 3000));
            assertEquals(ticketJti, consumedJti.get(5, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(1, mux.activeGuestCount());

            PeerIdentityVerifier gv = new PeerIdentityVerifier(secret, sessionId, ticketJti, hostUid);
            byte[] hNonce = IceSessionManager.deriveProbeKey(secret, sessionId, "host-nonce-" + ticketJti);
            byte[] gNonce = IceSessionManager.deriveProbeKey(secret, sessionId, "guest-nonce-" + ticketJti);
            PeerIdentityVerifier.SessionKeys gKeys = gv.deriveTransportKeys(
                    java.util.Arrays.copyOf(hNonce, PeerIdentityVerifier.NONCE_BYTES),
                    java.util.Arrays.copyOf(gNonce, PeerIdentityVerifier.NONCE_BYTES));
            UdpReliableStreamTransport gTrans = new UdpReliableStreamTransport(guestUdp, hostAddr, gKeys, false, null);
            try (MinecraftTcpBridge gBridge = new MinecraftTcpBridge(gTrans, null)) {
                String addr = gBridge.startGuestListener(3000);
                int port = Integer.parseInt(addr.split(":")[1]);
                try (java.net.Socket mc = new java.net.Socket("127.0.0.1", port)) {
                    mc.setSoTimeout(3000);
                    byte[] msg = "ABYSS_P2P_HOST_RESPONDER_OK".getBytes(java.nio.charset.StandardCharsets.UTF_8);
                    mc.getOutputStream().write(msg);
                    mc.getOutputStream().flush();
                    assertArrayEquals(msg, mc.getInputStream().readNBytes(msg.length));
                }
            }
        } finally {
            echoExec.shutdownNow();
        }
    }

    @Test
    void natBehaviorClassifierHandlesConsistentUnstableAndEndpointDependentSamples() {
        long exp = System.currentTimeMillis() + 60_000L;
        var a1 = new IceSessionManager.Candidate("a1", IceSessionManager.CandidateType.SRFLX, "203.0.113.10", 40001, 100L, exp);
        var a2Same = new IceSessionManager.Candidate("a2", IceSessionManager.CandidateType.SRFLX, "203.0.113.10", 40001, 100L, exp);
        var a2Jitter = new IceSessionManager.Candidate("a2j", IceSessionManager.CandidateType.SRFLX, "203.0.113.10", 40099, 100L, exp);
        var bSame = new IceSessionManager.Candidate("b1", IceSessionManager.CandidateType.SRFLX, "203.0.113.10", 40001, 100L, exp);
        var bDiff = new IceSessionManager.Candidate("b2", IceSessionManager.CandidateType.SRFLX, "203.0.113.10", 40002, 100L, exp);

        assertEquals(IceSessionManager.NatBehavior.STUN_UNREACHABLE,
                IceSessionManager.classifyNatBehaviorFromSamples(null, null, null));
        assertEquals(IceSessionManager.NatBehavior.UNKNOWN,
                IceSessionManager.classifyNatBehaviorFromSamples(a1, null, null));
        assertEquals(IceSessionManager.NatBehavior.UNKNOWN,
                IceSessionManager.classifyNatBehaviorFromSamples(a1, a2Jitter, bDiff));
        assertEquals(IceSessionManager.NatBehavior.ENDPOINT_INDEPENDENT,
                IceSessionManager.classifyNatBehaviorFromSamples(a1, a2Same, bSame));
        assertEquals(IceSessionManager.NatBehavior.ENDPOINT_DEPENDENT_OR_SYMMETRIC,
                IceSessionManager.classifyNatBehaviorFromSamples(a1, a2Same, bDiff));
    }
}
