package com.abysslauncher.essentials.p2p;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;

class TurnRelayClientTest {

    @Test
    void parseTurnCredentialsHandlesCloudflareUnconfiguredTcpAndRedaction() {
        String cfJson = """
                {
                  "configured": true,
                  "ttl": 3600,
                  "iceServers": [
                    {
                      "urls": [
                        "stun:stun.cloudflare.com:3478",
                        "turn:turn.cloudflare.com:3478?transport=tcp",
                        "turns:turn.cloudflare.com:5349?transport=tcp",
                        "turn:turn.cloudflare.com:3478?transport=udp"
                      ],
                      "username": "cf-user-abc",
                      "credential": "super-secret-turn-password"
                    }
                  ]
                }
                """;
        TurnCredentials parsed = TurnCredentials.parseFromJson(JsonParser.parseString(cfJson).getAsJsonObject());
        assertNotNull(parsed);
        assertTrue(parsed.isValid());
        assertEquals("turn.cloudflare.com", parsed.host());
        assertEquals(3478, parsed.port());
        assertEquals("cf-user-abc", parsed.username());
        assertEquals(3600, parsed.ttlSeconds());
        assertFalse(parsed.toString().contains("super-secret-turn-password"), "toString must redact TURN credential");

        String unconf = "{\"configured\":false,\"iceServers\":[]}";
        assertNull(TurnCredentials.parseFromJson(JsonParser.parseString(unconf).getAsJsonObject()));

        String tcpOnly = """
                {
                  "iceServers": [
                    {
                      "urls": ["turn:turn.cloudflare.com:3478?transport=tcp", "turns:turn.cloudflare.com:5349?transport=tcp"],
                      "username": "u",
                      "credential": "p"
                    }
                  ]
                }
                """;
        assertNull(TurnCredentials.parseFromJson(JsonParser.parseString(tcpOnly).getAsJsonObject()));
    }

    @Test
    void invalidPasswordRejectedByTurnServer() throws Exception {
        try (MockTurnServer server = new MockTurnServer("test-user", "correct-pass", "abyss.test")) {
            TurnCredentials bad = new TurnCredentials(
                    "127.0.0.1", server.port(), "test-user", "wrong-pass", 600, List.of());
            try (TurnRelayClient client = new TurnRelayClient(bad, 1200)) {
                assertThrows(IOException.class, client::allocate);
            }
        }
    }

    @Test
    void twoClientsExchangeHmacProbesOverTurnRelay() throws Exception {
        try (MockTurnServer server = new MockTurnServer("u1", "p1", "abyss.test")) {
            TurnCredentials creds = new TurnCredentials("127.0.0.1", server.port(), "u1", "p1", 600, List.of());
            byte[] sessionKey = new byte[32];
            new SecureRandom().nextBytes(sessionKey);

            try (TurnRelayClient host = new TurnRelayClient(creds, 1500);
                 TurnRelayClient guest = new TurnRelayClient(creds, 1500)) {
                InetSocketAddress hostRel = host.allocate();
                InetSocketAddress guestRel = guest.allocate();
                assertNotNull(hostRel);
                assertNotNull(guestRel);
                assertEquals(2, server.activeAllocations());

                host.bindChannel(guestRel);
                guest.bindChannel(hostRel);

                CompletableFuture<Boolean> hOk = CompletableFuture.supplyAsync(() ->
                        IceSessionManager.checkConnectivityOverTurn(host, guestRel, sessionKey, "sess-1", "jti-1", 2500));
                CompletableFuture<Boolean> gOk = CompletableFuture.supplyAsync(() ->
                        IceSessionManager.checkConnectivityOverTurn(guest, hostRel, sessionKey, "sess-1", "jti-1", 2500));

                assertTrue(hOk.get(4, TimeUnit.SECONDS), "Host TURN HMAC probe must succeed");
                assertTrue(gOk.get(4, TimeUnit.SECONDS), "Guest TURN HMAC probe must succeed");
            }
            // Wait briefly for best-effort LIFETIME=0 UDP packet
            long end = System.currentTimeMillis() + 1000L;
            while (server.deallocCount() < 2 && System.currentTimeMillis() < end) Thread.sleep(20L);
            assertEquals(2, server.deallocCount(), "Both TURN clients must send LIFETIME=0 on close");
        }
    }

    @Test
    void endToEndMinecraftTcpBridgeStreamsBidirectionallyOverTurnRelay() throws Exception {
        try (MockTurnServer server = new MockTurnServer("u2", "p2", "abyss.test");
             ServerSocket fakeLanServer = new ServerSocket(0, 4, InetAddress.getLoopbackAddress())) {
            int lanPort = fakeLanServer.getLocalPort();
            byte[] payload = new byte[32 * 1024];
            new SecureRandom().nextBytes(payload);
            byte[] expectedHash = MessageDigest.getInstance("SHA-256").digest(payload);

            // Echo server simulating local Minecraft IntegratedServer on 127.0.0.1:<lanPort>
            Thread echoThread = new Thread(() -> {
                try (Socket s = fakeLanServer.accept()) {
                    InputStream in = s.getInputStream();
                    OutputStream out = s.getOutputStream();
                    byte[] buf = new byte[4096];
                    int read;
                    int total = 0;
                    while (total < payload.length && (read = in.read(buf)) != -1) {
                        out.write(buf, 0, read);
                        total += read;
                    }
                    out.flush();
                } catch (IOException ignored) {}
            }, "mock-mc-lan");
            echoThread.setDaemon(true);
            echoThread.start();

            byte[] sessionKey = new byte[32];
            new SecureRandom().nextBytes(sessionKey);
            PeerIdentityVerifier hv = new PeerIdentityVerifier(sessionKey, "sess-e2e", "jti-e2e", "guest-1");
            byte[] hn = IceSessionManager.deriveProbeKey(sessionKey, "sess-e2e", "host-nonce-jti-e2e");
            byte[] gn = IceSessionManager.deriveProbeKey(sessionKey, "sess-e2e", "guest-nonce-jti-e2e");
            PeerIdentityVerifier.SessionKeys hostKeys = hv.deriveTransportKeys(
                    Arrays.copyOf(hn, PeerIdentityVerifier.NONCE_BYTES),
                    Arrays.copyOf(gn, PeerIdentityVerifier.NONCE_BYTES));
            PeerIdentityVerifier.SessionKeys guestKeys = hv.deriveTransportKeys(
                    Arrays.copyOf(hn, PeerIdentityVerifier.NONCE_BYTES),
                    Arrays.copyOf(gn, PeerIdentityVerifier.NONCE_BYTES));
            hv.wipe();

            TurnCredentials creds = new TurnCredentials("127.0.0.1", server.port(), "u2", "p2", 600, List.of());
            try (TurnRelayClient hostTurn = new TurnRelayClient(creds, 1500);
                 TurnRelayClient guestTurn = new TurnRelayClient(creds, 1500)) {
                InetSocketAddress hostRel = hostTurn.allocate();
                InetSocketAddress guestRel = guestTurn.allocate();
                hostTurn.bindChannel(guestRel);
                guestTurn.bindChannel(hostRel);

                ConnectionDiagnostics hostDiag = new ConnectionDiagnostics();
                hostDiag.setMode(ConnectionDiagnostics.Mode.RELAY_CONNECTED);
                ConnectionDiagnostics guestDiag = new ConnectionDiagnostics();
                guestDiag.setMode(ConnectionDiagnostics.Mode.RELAY_CONNECTED);

                try (UdpReliableStreamTransport hostTx = new UdpReliableStreamTransport(hostTurn.asPacketChannel(), hostKeys, true, hostDiag);
                     UdpReliableStreamTransport guestTx = new UdpReliableStreamTransport(guestTurn.asPacketChannel(), guestKeys, false, guestDiag);
                     MinecraftTcpBridge hostBridge = new MinecraftTcpBridge(hostTx, hostDiag);
                     MinecraftTcpBridge guestBridge = new MinecraftTcpBridge(guestTx, guestDiag)) {
                    hostBridge.startHostConnectorAsync(lanPort, 5000);
                    guestBridge.startGuestListener(5000);

                    try (Socket guestMcClient = new Socket("127.0.0.1", guestBridge.loopbackPort())) {
                        guestMcClient.setSoTimeout(8000);
                        OutputStream out = guestMcClient.getOutputStream();
                        InputStream in = guestMcClient.getInputStream();

                        CompletableFuture<Void> writer = CompletableFuture.runAsync(() -> {
                            try {
                                out.write(payload);
                                out.flush();
                            } catch (IOException e) {
                                throw new RuntimeException(e);
                            }
                        });

                        ByteArrayOutputStream rx = new ByteArrayOutputStream(payload.length);
                        byte[] chunk = new byte[4096];
                        while (rx.size() < payload.length) {
                            int n = in.read(chunk);
                            if (n == -1) break;
                            rx.write(chunk, 0, n);
                        }
                        writer.get(5, TimeUnit.SECONDS);

                        assertEquals(payload.length, rx.size(), "All 32 KB must arrive intact via TURN ChannelData");
                        assertArrayEquals(expectedHash, MessageDigest.getInstance("SHA-256").digest(rx.toByteArray()),
                                "SHA-256 of echoed Minecraft byte stream must match bit-for-bit");
                        assertTrue(server.relayedPackets() > 0, "Traffic must actually pass through Mock TURN server");
                    }
                }
            } finally {
                hostKeys.wipe();
                guestKeys.wipe();
            }
        }
    }

    @Test
    void p2pConnectionManagerReportsRelayConnectedHonestlyWhenTurnUsed() {
        P2PConnectionManager mgr = new P2PConnectionManager();
        var dummyTransport = new ReliableStreamTransport() {
            @Override public String transportName() { return "MockTurn"; }
            @Override public boolean isEncrypted() { return true; }
            @Override public boolean isOpen() { return true; }
            @Override public void send(byte[] d, int o, int l) {}
            @Override public byte[] receive() { return null; }
            @Override public void closeSend() {}
            @Override public void close() {}
        };
        var res = mgr.connectGuestWithFallback(() -> {
            mgr.diagnostics().setMode(ConnectionDiagnostics.Mode.RELAY_CONNECTED);
            mgr.diagnostics().recordRelayFallback("cloudflare_turn_relay");
            MinecraftTcpBridge b = new MinecraftTcpBridge(dummyTransport, mgr.diagnostics());
            b.startGuestListener(1000);
            return b;
        }, null);

        try {
            assertTrue(res.connected());
            assertEquals(ConnectionDiagnostics.Mode.RELAY_CONNECTED, res.mode());
            assertEquals("cloudflare_turn_relay", res.note());
            assertEquals(P2PConnectionManager.State.CONNECTED, mgr.state());
        } finally {
            mgr.close();
        }
    }

    @Test
    void hostCoordinatorFallsBackToTurnWhenDirectBlocked() throws Exception {
        try (MockTurnServer server = new MockTurnServer("u3", "p3", "abyss.test");
             ServerSocket fakeLan = new ServerSocket(0, 4, InetAddress.getLoopbackAddress());
             HostP2PMultiplexer mux = new HostP2PMultiplexer(fakeLan.getLocalPort());
             DirectP2PHostCoordinator coord = new DirectP2PHostCoordinator("sess-c", "host-1", mux, false, true, 300);
             TurnRelayClient guestTurn = new TurnRelayClient(
                     new TurnCredentials("127.0.0.1", server.port(), "u3", "p3", 600, List.of()), 1500)) {

            TurnCredentials creds = new TurnCredentials("127.0.0.1", server.port(), "u3", "p3", 600, List.of());
            coord.setTurnCredsSupplier(() -> creds);

            byte[] sessionKey = new byte[32];
            new SecureRandom().nextBytes(sessionKey);
            coord.registerTicket("jti-c", "guest-c", "FriendC", sessionKey, System.currentTimeMillis() + 60_000L);

            InetSocketAddress guestRel = guestTurn.allocate();
            CompletableFuture<IceSessionManager.Candidate> hostRelayFuture = new CompletableFuture<>();
            CompletableFuture<Void> guestProbeDone = new CompletableFuture<>();

            coord.setReplyCandidates((gUid, cands) -> {
                for (var c : cands) {
                    if (c.type() == IceSessionManager.CandidateType.RELAY) {
                        hostRelayFuture.complete(c);
                        // Now send guest RELAY candidate back to coordinator
                        var payload = SignalingClient.candidatesToSignalPayload(List.of(guestTurn.relayCandidate(System.currentTimeMillis())));
                        coord.handleSignal(new RealtimeSignalingClient.SignalMessage("ice_candidate", "guest-c", payload));
                        // Start guest probe against host relay
                        CompletableFuture.runAsync(() -> {
                            try {
                                InetSocketAddress hAddr = c.toSocketAddress();
                                guestTurn.bindChannel(hAddr);
                                boolean ok = IceSessionManager.checkConnectivityOverTurn(
                                        guestTurn, hAddr, sessionKey, "sess-c", "jti-c", 4000);
                                if (ok) guestProbeDone.complete(null);
                                else guestProbeDone.completeExceptionally(new AssertionError("guest TURN probe failed"));
                            } catch (Exception ex) {
                                guestProbeDone.completeExceptionally(ex);
                            }
                        });
                    }
                }
            });

            // Send an unreachable direct HOST candidate (port 1) so direct P2P fails and forces TURN fallback
            var deadHostCand = new IceSessionManager.Candidate("dead", IceSessionManager.CandidateType.HOST,
                    "127.0.0.1", 1, IceSessionManager.computePriority(IceSessionManager.CandidateType.HOST, 1, 1),
                    System.currentTimeMillis() + 60_000L);
            coord.handleSignal(new RealtimeSignalingClient.SignalMessage(
                    "ice_candidate", "guest-c", SignalingClient.candidatesToSignalPayload(List.of(deadHostCand))));

            assertNotNull(hostRelayFuture.get(6, TimeUnit.SECONDS), "Host must allocate and advertise a RELAY candidate");
            guestProbeDone.get(6, TimeUnit.SECONDS);

            long waitEnd = System.currentTimeMillis() + 3000L;
            while (mux.activeGuestCount() == 0 && System.currentTimeMillis() < waitEnd) Thread.sleep(25L);
            assertEquals(1, mux.activeGuestCount(), "Host mux must attach guest via TURN fallback");
            assertEquals(ConnectionDiagnostics.Mode.RELAY_CONNECTED, mux.diagnosticsFor("guest-c").mode());
        }
    }

    /**
     * Minimal real UDP RFC 5766/8656 mock TURN server for unit/integration testing.
     * Supports 401 challenge, MD5/HMAC-SHA1 MESSAGE-INTEGRITY, Allocate, CreatePermission,
     * ChannelBind (0x4000), Refresh (LIFETIME=0 dealloc), ChannelData & Data Indication forwarding.
     */
    private static final class MockTurnServer implements AutoCloseable {
        private static final int MAGIC = 0x2112A442;
        private final String username;
        private final String password;
        private final String realm;
        private final DatagramSocket ctrl;
        private final AtomicBoolean running = new AtomicBoolean(true);
        private final AtomicInteger deallocs = new AtomicInteger();
        private final AtomicInteger relayed = new AtomicInteger();
        private final Map<InetSocketAddress, Allocation> byClient = new ConcurrentHashMap<>();
        private final Map<InetSocketAddress, Allocation> byRelay = new ConcurrentHashMap<>();
        private final Thread ctrlThread;

        private final class Allocation {
            final InetSocketAddress client;
            final DatagramSocket relaySock;
            final InetSocketAddress relayAddr;
            final Set<InetAddress> perms = ConcurrentHashMap.newKeySet();
            final Map<Integer, InetSocketAddress> chanToPeer = new ConcurrentHashMap<>();
            final Map<InetSocketAddress, Integer> peerToChan = new ConcurrentHashMap<>();
            final Thread thread;

            Allocation(InetSocketAddress client) throws IOException {
                this.client = client;
                this.relaySock = new DatagramSocket(0, InetAddress.getLoopbackAddress());
                this.relaySock.setSoTimeout(150);
                this.relayAddr = new InetSocketAddress(InetAddress.getLoopbackAddress(), relaySock.getLocalPort());
                this.thread = new Thread(this::relayLoop, "mock-turn-relay-" + relayAddr.getPort());
                this.thread.setDaemon(true);
                this.thread.start();
            }

            void relayLoop() {
                byte[] buf = new byte[2048];
                DatagramPacket dp = new DatagramPacket(buf, buf.length);
                while (running.get() && !relaySock.isClosed()) {
                    try {
                        dp.setLength(buf.length);
                        relaySock.receive(dp);
                        InetSocketAddress from = (InetSocketAddress) dp.getSocketAddress();
                        if (!perms.contains(from.getAddress())) continue;
                        byte[] data = Arrays.copyOfRange(buf, 0, dp.getLength());
                        Integer ch = peerToChan.get(from);
                        if (ch != null) {
                            int padded = (data.length + 3) & ~3;
                            ByteBuffer f = ByteBuffer.allocate(4 + padded);
                            f.putShort(ch.shortValue()).putShort((short) data.length).put(data);
                            byte[] out = f.array();
                            ctrl.send(new DatagramPacket(out, out.length, client));
                            relayed.incrementAndGet();
                        } else {
                            byte[] tx = new byte[12];
                            new SecureRandom().nextBytes(tx);
                            ByteBuffer b = ByteBuffer.allocate(128 + data.length);
                            b.putShort((short) 0x0017).putShort((short) 0).putInt(MAGIC).put(tx);
                            writeXorAddr(b, 0x0012, from);
                            writeAttr(b, 0x0013, data);
                            b.putShort(2, (short) (b.position() - 20));
                            byte[] out = Arrays.copyOf(b.array(), b.position());
                            ctrl.send(new DatagramPacket(out, out.length, client));
                            relayed.incrementAndGet();
                        }
                    } catch (SocketTimeoutException ignored) {
                    } catch (IOException ex) {
                        break;
                    }
                }
            }

            void close() {
                relaySock.close();
                byRelay.remove(relayAddr);
            }
        }

        MockTurnServer(String username, String password, String realm) throws IOException {
            this.username = username;
            this.password = password;
            this.realm = realm;
            this.ctrl = new DatagramSocket(0, InetAddress.getLoopbackAddress());
            this.ctrl.setSoTimeout(150);
            this.ctrlThread = new Thread(this::controlLoop, "mock-turn-ctrl");
            this.ctrlThread.setDaemon(true);
            this.ctrlThread.start();
        }

        int port() { return ctrl.getLocalPort(); }
        int activeAllocations() { return byClient.size(); }
        int deallocCount() { return deallocs.get(); }
        int relayedPackets() { return relayed.get(); }

        private void controlLoop() {
            byte[] buf = new byte[2048];
            DatagramPacket dp = new DatagramPacket(buf, buf.length);
            while (running.get() && !ctrl.isClosed()) {
                try {
                    dp.setLength(buf.length);
                    ctrl.receive(dp);
                    int len = dp.getLength();
                    if (len < 4) continue;
                    InetSocketAddress client = (InetSocketAddress) dp.getSocketAddress();
                    int firstTwo = u16(buf, 0);

                    if ((firstTwo & 0xC000) == 0x4000) {
                        Allocation a = byClient.get(client);
                        if (a == null) continue;
                        int payloadLen = u16(buf, 2);
                        if (4 + payloadLen > len) continue;
                        InetSocketAddress peer = a.chanToPeer.get(firstTwo);
                        if (peer != null) {
                            byte[] p = Arrays.copyOfRange(buf, 4, 4 + payloadLen);
                            a.relaySock.send(new DatagramPacket(p, p.length, peer));
                            relayed.incrementAndGet();
                        }
                        continue;
                    }
                    if (len < 20 || ByteBuffer.wrap(buf, 4, 4).getInt() != MAGIC) continue;
                    byte[] msg = Arrays.copyOf(buf, len);
                    byte[] txId = Arrays.copyOfRange(msg, 8, 20);

                    if (firstTwo == 0x0016) { // Send Indication
                        Allocation a = byClient.get(client);
                        if (a == null) continue;
                        InetSocketAddress peer = parseXorAddr(msg, 0x0012);
                        byte[] data = parseAttr(msg, 0x0013);
                        if (peer != null && data != null && a.perms.contains(peer.getAddress())) {
                            a.relaySock.send(new DatagramPacket(data, data.length, peer));
                            relayed.incrementAndGet();
                        }
                        continue;
                    }

                    if (!verifyIntegrity(msg)) {
                        send401(client, firstTwo | 0x0110, txId);
                        continue;
                    }

                    switch (firstTwo) {
                        case 0x0003 -> { // Allocate
                            Allocation a = byClient.computeIfAbsent(client, c -> {
                                try {
                                    Allocation na = new Allocation(c);
                                    byRelay.put(na.relayAddr, na);
                                    return na;
                                } catch (IOException ex) {
                                    throw new RuntimeException(ex);
                                }
                            });
                            ByteBuffer r = ByteBuffer.allocate(256);
                            r.putShort((short) 0x0103).putShort((short) 0).putInt(MAGIC).put(txId);
                            writeXorAddr(r, 0x0016, a.relayAddr);
                            writeXorAddr(r, 0x0020, client);
                            writeAttr(r, 0x000D, ByteBuffer.allocate(4).putInt(600).array());
                            r.putShort(2, (short) (r.position() - 20));
                            sendBytes(client, r);
                        }
                        case 0x0004 -> { // Refresh
                            byte[] ltBytes = parseAttr(msg, 0x000D);
                            int lt = ltBytes != null && ltBytes.length >= 4 ? ByteBuffer.wrap(ltBytes).getInt() : 600;
                            if (lt == 0) {
                                Allocation rem = byClient.remove(client);
                                if (rem != null) {
                                    rem.close();
                                    deallocs.incrementAndGet();
                                }
                            }
                            ByteBuffer r = ByteBuffer.allocate(128);
                            r.putShort((short) 0x0104).putShort((short) 0).putInt(MAGIC).put(txId);
                            writeAttr(r, 0x000D, ByteBuffer.allocate(4).putInt(lt).array());
                            r.putShort(2, (short) (r.position() - 20));
                            sendBytes(client, r);
                        }
                        case 0x0008 -> { // CreatePermission
                            Allocation a = byClient.get(client);
                            InetSocketAddress peer = parseXorAddr(msg, 0x0012);
                            if (a != null && peer != null) a.perms.add(peer.getAddress());
                            ByteBuffer r = ByteBuffer.allocate(64);
                            r.putShort((short) 0x0108).putShort((short) 0).putInt(MAGIC).put(txId);
                            sendBytes(client, r);
                        }
                        case 0x0009 -> { // ChannelBind
                            Allocation a = byClient.get(client);
                            InetSocketAddress peer = parseXorAddr(msg, 0x0012);
                            byte[] chBytes = parseAttr(msg, 0x000C);
                            if (a != null && peer != null && chBytes != null && chBytes.length >= 2) {
                                int ch = u16(chBytes, 0);
                                a.perms.add(peer.getAddress());
                                a.chanToPeer.put(ch, peer);
                                a.peerToChan.put(peer, ch);
                            }
                            ByteBuffer r = ByteBuffer.allocate(64);
                            r.putShort((short) 0x0109).putShort((short) 0).putInt(MAGIC).put(txId);
                            sendBytes(client, r);
                        }
                        default -> {}
                    }
                } catch (SocketTimeoutException ignored) {
                } catch (IOException | RuntimeException ex) {
                    if (!running.get()) break;
                }
            }
        }

        private void send401(InetSocketAddress to, int errType, byte[] txId) throws IOException {
            ByteBuffer r = ByteBuffer.allocate(256);
            r.putShort((short) errType).putShort((short) 0).putInt(MAGIC).put(txId);
            writeAttr(r, 0x0009, new byte[]{0, 0, 4, 1, 'U', 'n', 'a', 'u', 't', 'h'});
            writeAttr(r, 0x0014, realm.getBytes(StandardCharsets.UTF_8));
            writeAttr(r, 0x0015, "mock-nonce-1".getBytes(StandardCharsets.UTF_8));
            r.putShort(2, (short) (r.position() - 20));
            sendBytes(to, r);
        }

        private boolean verifyIntegrity(byte[] msg) {
            byte[] gotUser = parseAttr(msg, 0x0006);
            if (gotUser == null) return false;
            if (!username.equals(new String(gotUser, StandardCharsets.UTF_8))) return false;
            int msgLen = u16(msg, 2);
            int end = Math.min(msg.length, 20 + msgLen);
            int pos = 20;
            while (pos + 4 <= end) {
                int type = u16(msg, pos);
                int alen = u16(msg, pos + 2);
                if (type == 0x0008 && alen == 20 && pos + 24 <= msg.length) {
                    try {
                        byte[] key = MessageDigest.getInstance("MD5")
                                .digest((username + ":" + realm + ":" + password).getBytes(StandardCharsets.UTF_8));
                        byte[] prefix = Arrays.copyOf(msg, pos);
                        ByteBuffer.wrap(prefix, 2, 2).putShort((short) ((pos - 20) + 24));
                        Mac mac = Mac.getInstance("HmacSHA1");
                        mac.init(new SecretKeySpec(key, "HmacSHA1"));
                        byte[] expected = mac.doFinal(prefix);
                        byte[] actual = Arrays.copyOfRange(msg, pos + 4, pos + 24);
                        return MessageDigest.isEqual(expected, actual);
                    } catch (GeneralSecurityException ex) {
                        return false;
                    }
                }
                pos += 4 + ((alen + 3) & ~3);
            }
            return false;
        }

        private void sendBytes(InetSocketAddress to, ByteBuffer b) throws IOException {
            byte[] out = Arrays.copyOf(b.array(), b.position());
            ctrl.send(new DatagramPacket(out, out.length, to));
        }

        private static byte[] parseAttr(byte[] msg, int wanted) {
            int end = Math.min(msg.length, 20 + u16(msg, 2));
            int pos = 20;
            while (pos + 4 <= end) {
                int t = u16(msg, pos);
                int l = u16(msg, pos + 2);
                if (pos + 4 + l > end) break;
                if (t == wanted) return Arrays.copyOfRange(msg, pos + 4, pos + 4 + l);
                pos += 4 + ((l + 3) & ~3);
            }
            return null;
        }

        private static InetSocketAddress parseXorAddr(byte[] msg, int wanted) {
            byte[] v = parseAttr(msg, wanted);
            if (v == null || v.length < 8 || (v[1] & 0xFF) != 0x01) return null;
            int port = u16(v, 2) ^ (MAGIC >>> 16);
            byte[] ip = new byte[4];
            byte[] mask = ByteBuffer.allocate(4).putInt(MAGIC).array();
            for (int i = 0; i < 4; i++) ip[i] = (byte) (v[4 + i] ^ mask[i]);
            try { return new InetSocketAddress(InetAddress.getByAddress(ip), port); }
            catch (IOException ex) { return null; }
        }

        private static void writeXorAddr(ByteBuffer b, int attrType, InetSocketAddress addr) {
            byte[] raw = addr.getAddress().getAddress();
            byte[] val = new byte[8];
            val[1] = 0x01;
            int xp = addr.getPort() ^ (MAGIC >>> 16);
            val[2] = (byte) (xp >>> 8);
            val[3] = (byte) xp;
            byte[] mask = ByteBuffer.allocate(4).putInt(MAGIC).array();
            for (int i = 0; i < 4; i++) val[4 + i] = (byte) (raw[i] ^ mask[i]);
            writeAttr(b, attrType, val);
        }

        private static void writeAttr(ByteBuffer b, int type, byte[] val) {
            b.putShort((short) type).putShort((short) val.length).put(val);
            int pad = (4 - (val.length & 3)) & 3;
            for (int i = 0; i < pad; i++) b.put((byte) 0);
        }

        private static int u16(byte[] b, int off) {
            return ((b[off] & 0xFF) << 8) | (b[off + 1] & 0xFF);
        }

        @Override
        public void close() {
            running.set(false);
            for (Allocation a : byClient.values()) a.close();
            byClient.clear();
            ctrl.close();
        }
    }
}
