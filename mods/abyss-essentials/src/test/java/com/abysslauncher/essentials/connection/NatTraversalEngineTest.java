package com.abysslauncher.essentials.connection;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

final class NatTraversalEngineTest {
    private static String randomKeyB64() {
        byte[] k = new byte[32];
        new SecureRandom().nextBytes(k);
        return Base64.getEncoder().encodeToString(k);
    }

    private static byte[] buildStunXorResponse(byte[] txId, byte[] ipv4, int port) {
        int magic = 0x2112A442;
        ByteBuffer resp = ByteBuffer.allocate(32);
        resp.putShort((short) 0x0101); // Binding Success Response
        resp.putShort((short) 12);     // attribute length
        resp.putInt(magic);
        resp.put(txId);
        resp.putShort((short) 0x0020); // XOR-MAPPED-ADDRESS
        resp.putShort((short) 8);
        resp.put((byte) 0);
        resp.put((byte) 0x01);         // IPv4
        resp.putShort((short) (port ^ (magic >>> 16)));
        byte[] cookie = ByteBuffer.allocate(4).putInt(magic).array();
        for (int i = 0; i < 4; i++) resp.put((byte) (ipv4[i] ^ cookie[i]));
        return resp.array();
    }

    @Test
    void stunBuildsParsesXorMappedAndRejectsWrongTxId() throws Exception {
        byte[] txId = new byte[12];
        new SecureRandom().nextBytes(txId);
        byte[] req = StunClient.buildBindingRequest(txId);
        assertEquals(20, req.length);

        byte[] resp = buildStunXorResponse(txId, new byte[]{(byte) 203, 0, 113, 42}, 54321);
        InetSocketAddress mapped = StunClient.parseBindingResponse(resp, resp.length, txId);
        assertEquals("203.0.113.42", mapped.getAddress().getHostAddress());
        assertEquals(54321, mapped.getPort());

        byte[] wrongTx = Arrays.copyOf(txId, 12);
        wrongTx[0] ^= 0x55;
        assertThrows(IOException.class, () -> StunClient.parseBindingResponse(resp, resp.length, wrongTx));
    }

    @Test
    void stunDiagnosesConeAndSymmetricNatViaDualMockServers() throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        AtomicBoolean stop = new AtomicBoolean(false);
        try (DatagramSocket s1 = new DatagramSocket(0, InetAddress.getLoopbackAddress());
             DatagramSocket s2 = new DatagramSocket(0, InetAddress.getLoopbackAddress());
             DatagramSocket client = new DatagramSocket(0, InetAddress.getLoopbackAddress())) {
            Runnable serve = () -> {};
            var f1 = pool.submit(() -> runMockStun(s1, new byte[]{198, 51, 100, 10}, 40000, stop));
            var f2 = pool.submit(() -> runMockStun(s2, new byte[]{198, 51, 100, 10}, 40000, stop));
            List<String> coneServers = List.of("127.0.0.1:" + s1.getLocalPort(), "127.0.0.1:" + s2.getLocalPort());
            var cone = StunClient.diagnoseNat(client, coneServers, 600);
            assertEquals(StunClient.NatType.ENDPOINT_INDEPENDENT_CONE, cone.natType());
            assertTrue(cone.holePunchLikely());
            stop.set(true);
            f1.get();
            f2.get();
        }
        stop.set(false);
        try (DatagramSocket s1 = new DatagramSocket(0, InetAddress.getLoopbackAddress());
             DatagramSocket s2 = new DatagramSocket(0, InetAddress.getLoopbackAddress());
             DatagramSocket client = new DatagramSocket(0, InetAddress.getLoopbackAddress())) {
            var f1 = pool.submit(() -> runMockStun(s1, new byte[]{198, 51, 100, 10}, 40001, stop));
            var f2 = pool.submit(() -> runMockStun(s2, new byte[]{198, 51, 100, 10}, 49999, stop));
            List<String> symServers = List.of("127.0.0.1:" + s1.getLocalPort(), "127.0.0.1:" + s2.getLocalPort());
            var sym = StunClient.diagnoseNat(client, symServers, 600);
            assertEquals(StunClient.NatType.SYMMETRIC_NAT, sym.natType());
            assertFalse(sym.holePunchLikely());
            stop.set(true);
            f1.get();
            f2.get();
        } finally {
            stop.set(true);
            pool.shutdownNow();
        }
    }

    private static void runMockStun(DatagramSocket sock, byte[] fakeIp, int fakePort, AtomicBoolean stop) {
        byte[] buf = new byte[512];
        try {
            sock.setSoTimeout(200);
            while (!stop.get()) {
                DatagramPacket dp = new DatagramPacket(buf, buf.length);
                try {
                    sock.receive(dp);
                    if (dp.getLength() >= 20) {
                        byte[] txId = Arrays.copyOfRange(dp.getData(), 8, 20);
                        byte[] out = buildStunXorResponse(txId, fakeIp, fakePort);
                        sock.send(new DatagramPacket(out, out.length, dp.getSocketAddress()));
                    }
                } catch (IOException ignored) {}
            }
        } catch (Exception ignored) {}
    }

    @Test
    void codecAuthenticatesAndRejectsTamperingWrongKeyAndReplay() throws Exception {
        String key = randomKeyB64();
        var tx = new NatTraversalEngine.PacketCodec("ws_test", key);
        var rx = new NatTraversalEngine.PacketCodec("ws_test", key);
        var wrongKey = new NatTraversalEngine.PacketCodec("ws_test", randomKeyB64());

        byte[] sealed = tx.seal(NatTraversalEngine.PKT_PING, "hello".getBytes(StandardCharsets.UTF_8));
        var decoded = rx.open(sealed, sealed.length);
        assertEquals("hello", new String(decoded.payload(), StandardCharsets.UTF_8));

        // Replay must be rejected
        assertThrows(IOException.class, () -> rx.open(sealed, sealed.length));

        // Wrong key must fail GCM tag verification
        assertThrows(IOException.class, () -> wrongKey.open(sealed, sealed.length));

        // Tampered ciphertext must fail GCM tag verification
        byte[] tampered = Arrays.copyOf(sealed, sealed.length);
        tampered[tampered.length - 1] ^= 0x01;
        assertThrows(IOException.class, () -> rx.open(tampered, tampered.length));

        // Short key must be rejected
        assertThrows(IllegalArgumentException.class, () -> new NatTraversalEngine.PacketCodec("ws_test", "dG9vc2hvcnQ="));
    }

    @Test
    void replayWindowAllowsOutOfOrderButRejectsDuplicateAndStale() {
        var win = new NatTraversalEngine.ReplayWindow();
        assertTrue(win.accept(1, 10));
        assertTrue(win.accept(1, 8));
        assertTrue(win.accept(1, 12));
        assertFalse(win.accept(1, 10)); // duplicate
        assertTrue(win.accept(1, 100));
        assertFalse(win.accept(1, 30)); // stale (>64 behind 100)
    }

    @Test
    void endToEndEncryptedUdpBridgeTransfersMultiKbTcpData() throws Exception {
        // Spin up local TCP echo server simulating Minecraft integrated server LAN port
        try (ServerSocket echoSrv = new ServerSocket(0, 4, InetAddress.getLoopbackAddress())) {
            int lanPort = echoSrv.getLocalPort();
            var pool = Executors.newFixedThreadPool(4);
            AtomicBoolean stopEcho = new AtomicBoolean(false);
            pool.submit(() -> {
                while (!stopEcho.get()) {
                    try (Socket s = echoSrv.accept()) {
                        InputStream in = s.getInputStream();
                        OutputStream out = s.getOutputStream();
                        byte[] buf = new byte[4096];
                        int n;
                        while ((n = in.read(buf)) >= 0) {
                            out.write(buf, 0, n);
                            out.flush();
                        }
                    } catch (IOException ignored) {}
                }
            });

            // In-memory signaling transport mimicking WorldHostingApi
            Map<String, List<NatTraversalEngine.IceCandidate>> bus = new ConcurrentHashMap<>();
            NatTraversalEngine.SignalTransport signal = new NatTraversalEngine.SignalTransport() {
                @Override
                public void publishCandidates(String sid, String role, List<NatTraversalEngine.IceCandidate> cands) {
                    bus.computeIfAbsent(sid + ":" + role, k -> new CopyOnWriteArrayList<>()).addAll(cands);
                }
                @Override
                public List<NatTraversalEngine.IceCandidate> pollRemoteCandidates(String sid, String remoteRole) {
                    return List.copyOf(bus.getOrDefault(sid + ":" + remoteRole, List.of()));
                }
                @Override
                public void reportState(String sid, String state, String mode) {}
            };

            String key = randomKeyB64();
            var cfg = new NatTraversalEngine.P2pSessionConfig("ws_e2e_1", "jti_ok", key, List.of(), 6_000L, true);

            Future<NatTraversalEngine.PeerSession> hostFut = pool.submit(() -> NatTraversalEngine.establishHost(lanPort, cfg, signal));
            Future<NatTraversalEngine.PeerSession> guestFut = pool.submit(() -> NatTraversalEngine.establishGuest(cfg, signal));

            try (var host = hostFut.get(); var guest = guestFut.get()) {
                InetSocketAddress loopback = guest.startGuestBridge();
                byte[] payload = new byte[3500]; // spans 4 MTU chunks
                new SecureRandom().nextBytes(payload);
                try (Socket client = new Socket(loopback.getAddress(), loopback.getPort())) {
                    client.setSoTimeout(5_000);
                    client.getOutputStream().write(payload);
                    client.getOutputStream().flush();
                    byte[] echoed = client.getInputStream().readNBytes(payload.length);
                    assertArrayEquals(payload, echoed);
                }
            } finally {
                stopEcho.set(true);
                pool.shutdownNow();
            }
        }
    }

    @Test
    void connectionManagerFallsBackToRelayWhenP2pFails() throws Exception {
        AtomicBoolean relayCalled = new AtomicBoolean(false);
        ConnectionProvider stubRelay = new ConnectionProvider() {
            private boolean active;
            @Override public String name() { return "StubRelay"; }
            @Override public boolean isActive() { return active; }
            @Override public String statusMessage() { return active ? "Relay Active" : "Idle"; }
            @Override public HostEndpoint startHost(int p, RelayCredentials c) { throw new UnsupportedOperationException(); }
            @Override public GuestEndpoint startGuest(RelayCredentials c) {
                relayCalled.set(true);
                active = true;
                return new GuestEndpoint("StubRelay", "127.0.0.1:45555", 45555, true);
            }
            @Override public void stop() { active = false; }
        };

        var mgr = new AbyssConnectionManager(new DirectConnectionProvider(), stubRelay);
        NatTraversalEngine.SignalTransport emptySignal = new NatTraversalEngine.SignalTransport() {
            @Override public void publishCandidates(String s, String r, List<NatTraversalEngine.IceCandidate> c) {}
            @Override public List<NatTraversalEngine.IceCandidate> pollRemoteCandidates(String s, String r) { return List.of(); }
            @Override public void reportState(String s, String st, String m) {}
        };
        var p2pCfg = new NatTraversalEngine.P2pSessionConfig("ws_fb", "jti_fb", randomKeyB64(), List.of(), 2_000L, true);
        var relayCreds = new ConnectionProvider.RelayCredentials("relay.test", 25569, 25570, true, "tok_ok", "ws_fb");

        var ep = mgr.startGuestAuto(p2pCfg, emptySignal, relayCreds);
        assertTrue(relayCalled.get());
        assertTrue(ep.relayed());
        assertEquals(ConnectionSessionManager.Phase.CONNECTED, mgr.session().phase());
        mgr.stop();
        assertEquals(ConnectionSessionManager.Phase.IDLE, mgr.session().phase());
    }
}
