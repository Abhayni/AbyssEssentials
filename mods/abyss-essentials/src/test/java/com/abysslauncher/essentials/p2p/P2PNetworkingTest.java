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
        try (DatagramSocket a = new DatagramSocket(0, InetAddress.getLoopbackAddress());
             DatagramSocket b = new DatagramSocket(0, InetAddress.getLoopbackAddress())) {
            InetSocketAddress addrA = new InetSocketAddress(InetAddress.getLoopbackAddress(), a.getLocalPort());
            InetSocketAddress addrB = new InetSocketAddress(InetAddress.getLoopbackAddress(), b.getLocalPort());
            var fa = CompletableFuture.supplyAsync(() -> IceSessionManager.checkConnectivity(a, addrB, "tok-xyz", 2000));
            var fb = CompletableFuture.supplyAsync(() -> IceSessionManager.checkConnectivity(b, addrA, "tok-xyz", 2000));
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
}
