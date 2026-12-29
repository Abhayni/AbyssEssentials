package com.abysslauncher.essentials.connection;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Real coordinated UDP hole-punching engine with AES-256-GCM authenticated encryption,
 * 64-bit sliding replay protection, mutual nonce challenge-response handshake, and a
 * reliable in-order ARQ stream bridge for Minecraft TCP traffic over UDP.
 *
 * Security invariants:
 * - Strictly requires a 32-byte (256-bit) sessionKeyB64 issued by the portal backend.
 * - Never claims connectivity until encrypted HELLO -> WELCOME -> ACK succeeds end-to-end.
 * - Every datagram uses a unique 12-byte GCM IV ([4B senderPrefix][8B monotonic seq]) and AAD.
 * - Duplicate or stale (>64 behind max) sequence numbers are dropped by ReplayWindow.
 */
public final class NatTraversalEngine {
    public static final int KEY_BYTES = 32;
    public static final int GCM_TAG_BITS = 128;
    public static final int IV_BYTES = 12;
    public static final int MAGIC = 0x41425953; // "ABYS"
    public static final byte VERSION = 0x01;

    // Control & reliable data packet types
    public static final byte PKT_HELLO      = 0x01;
    public static final byte PKT_WELCOME    = 0x02;
    public static final byte PKT_ACK_HS     = 0x03;
    public static final byte PKT_STREAM_DAT = 0x10;
    public static final byte PKT_STREAM_ACK = 0x11;
    public static final byte PKT_PING       = 0x20;
    public static final byte PKT_PONG       = 0x21;
    public static final byte PKT_CLOSE      = 0x30;

    // Stream frame sub-types carried inside PKT_STREAM_DAT
    private static final byte SUB_OPEN  = 0x01;
    private static final byte SUB_DATA  = 0x02;
    private static final byte SUB_CLOSE = 0x03;

    public static final int MAX_CHUNK_BYTES = 1000; // MTU-safe after IP+UDP+ABYS+GCM headers
    private static final long RETRANSMIT_MS = 180L;
    private static final long MAX_RETRANSMIT_MS = 5_000L;
    private static final long KEEPALIVE_INTERVAL_MS = 5_000L;
    private static final long PEER_TIMEOUT_MS = 20_000L;

    private static final SecureRandom RNG = new SecureRandom();

    public record IceCandidate(String id, String type, String ip, int port, int priority, long expiresAtMs) {
        public InetSocketAddress toSocketAddress() throws IOException {
            return new InetSocketAddress(InetAddress.getByName(ip), port);
        }
    }

    public record P2pSessionConfig(
            String sessionId,
            String ticketJti,
            String sessionKeyB64,
            List<String> stunServers,
            long connectTimeoutMs,
            boolean includeLoopback
    ) {
        public P2pSessionConfig(String sessionId, String ticketJti, String sessionKeyB64,
                                List<String> stunServers, long connectTimeoutMs) {
            this(sessionId, ticketJti, sessionKeyB64, stunServers, connectTimeoutMs, false);
        }
    }

    /** Pluggable signaling bridge backed by existing WorldHostingApi endpoints. */
    public interface SignalTransport {
        void publishCandidates(String sessionId, String role, List<IceCandidate> candidates) throws IOException;
        List<IceCandidate> pollRemoteCandidates(String sessionId, String remoteRole) throws IOException;
        void reportState(String sessionId, String state, String mode);
    }

    public record HandshakeResult(
            InetSocketAddress peerAddress,
            StunClient.NatDiagnostics natDiagnostics,
            long handshakeRttMs
    ) {}

    /** AES-256-GCM packet codec with monotonic nonce generation and sliding replay window. */
    public static final class PacketCodec {
        private final String sessionId;
        private final SecretKey key;
        private final byte[] localPrefix = new byte[4];
        private final AtomicLong txSeq = new AtomicLong(1L);
        private final ReplayWindow rxWindow = new ReplayWindow();

        public PacketCodec(String sessionId, String sessionKeyB64) {
            if (sessionId == null || sessionId.isBlank()) {
                throw new IllegalArgumentException("sessionId is required.");
            }
            if (sessionKeyB64 == null || sessionKeyB64.isBlank()) {
                throw new IllegalArgumentException("sessionKeyB64 is required.");
            }
            byte[] rawKey;
            try {
                rawKey = Base64.getDecoder().decode(sessionKeyB64.trim());
            } catch (IllegalArgumentException ex) {
                throw new IllegalArgumentException("Invalid base64 sessionKeyB64.", ex);
            }
            if (rawKey.length != KEY_BYTES) {
                throw new IllegalArgumentException("sessionKeyB64 must decode to exactly 32 bytes.");
            }
            this.sessionId = sessionId;
            this.key = new SecretKeySpec(rawKey, "AES");
            RNG.nextBytes(this.localPrefix);
            Arrays.fill(rawKey, (byte) 0);
        }

        public byte[] seal(byte type, byte[] plaintext) throws IOException {
            byte[] body = plaintext == null ? new byte[0] : plaintext;
            long seq = txSeq.getAndIncrement();
            byte[] iv = new byte[IV_BYTES];
            ByteBuffer.wrap(iv).put(localPrefix).putLong(seq);
            byte[] aad = buildAad(type);

            try {
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
                cipher.updateAAD(aad);
                byte[] ct = cipher.doFinal(body);

                // Wire format: [4B magic][1B ver][1B type][12B iv][ciphertext+16B tag]
                ByteBuffer out = ByteBuffer.allocate(6 + IV_BYTES + ct.length);
                out.putInt(MAGIC);
                out.put(VERSION);
                out.put(type);
                out.put(iv);
                out.put(ct);
                return out.array();
            } catch (GeneralSecurityException ex) {
                throw new IOException("AES-256-GCM encryption failed.", ex);
            }
        }

        public DecodedPacket open(byte[] datagram, int length) throws IOException {
            if (datagram == null || length < 6 + IV_BYTES + 16) {
                throw new IOException("Encrypted packet too short.");
            }
            ByteBuffer in = ByteBuffer.wrap(datagram, 0, length);
            int magic = in.getInt();
            byte ver = in.get();
            byte type = in.get();
            if (magic != MAGIC || ver != VERSION) {
                throw new IOException("Invalid Abyss P2P packet header.");
            }
            byte[] iv = new byte[IV_BYTES];
            in.get(iv);
            int peerPrefix = ByteBuffer.wrap(iv, 0, 4).getInt();
            long seq = ByteBuffer.wrap(iv, 4, 8).getLong();
            byte[] ct = new byte[in.remaining()];
            in.get(ct);

            byte[] pt;
            try {
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
                cipher.updateAAD(buildAad(type));
                pt = cipher.doFinal(ct);
            } catch (GeneralSecurityException ex) {
                throw new IOException("AES-256-GCM authentication failed (wrong key or tampered packet).", ex);
            }
            // Enforce replay protection AFTER authenticating ciphertext so forged packets cannot shift the window.
            if (!rxWindow.accept(peerPrefix, seq)) {
                throw new IOException("Replayed or stale P2P packet dropped (seq=" + seq + ").");
            }
            return new DecodedPacket(type, seq, pt);
        }

        private byte[] buildAad(byte type) {
            byte[] sidBytes = sessionId.getBytes(StandardCharsets.UTF_8);
            ByteBuffer buf = ByteBuffer.allocate(sidBytes.length + 2);
            buf.put(sidBytes).put(VERSION).put(type);
            return buf.array();
        }
    }

    public record DecodedPacket(byte type, long seq, byte[] payload) {}

    /**
     * Thread-safe 64-bit sliding replay window keyed by sender's 32-bit random IV prefix.
     * Prevents replay attacks while tolerating normal UDP reordering up to 64 packets.
     */
    public static final class ReplayWindow {
        private final Map<Integer, long[]> stateByPrefix = new ConcurrentHashMap<>();

        public synchronized boolean accept(int senderPrefix, long seq) {
            if (seq <= 0L) return false;
            long[] st = stateByPrefix.get(senderPrefix);
            if (st == null) {
                stateByPrefix.put(senderPrefix, new long[]{seq, 1L});
                return true;
            }
            long maxSeq = st[0];
            long bitmap = st[1];
            if (seq > maxSeq) {
                long shift = seq - maxSeq;
                bitmap = (shift >= 64L) ? 1L : ((bitmap << shift) | 1L);
                st[0] = seq;
                st[1] = bitmap;
                return true;
            }
            long diff = maxSeq - seq;
            if (diff >= 64L) return false;
            long mask = 1L << diff;
            if ((bitmap & mask) != 0L) return false;
            st[1] = bitmap | mask;
            return true;
        }
    }

    /** Gathers host + STUN server-reflexive ICE candidates on the caller's DatagramSocket. */
    public static List<IceCandidate> gatherCandidates(
            DatagramSocket socket,
            StunClient.NatDiagnostics diag,
            boolean includeLoopback
    ) {
        List<IceCandidate> out = new ArrayList<>();
        int port = socket.getLocalPort();
        long expiresAt = System.currentTimeMillis() + 5 * 60_000L;

        if (diag != null && diag.primaryEndpoint() != null) {
            StunClient.MappedEndpoint ep = diag.primaryEndpoint();
            out.add(new IceCandidate("srflx-1", "srflx", ep.ip(), ep.port(), 100, expiresAt));
        }
        if (diag != null && diag.secondaryEndpoint() != null
                && (diag.primaryEndpoint() == null
                || !diag.secondaryEndpoint().asAddress().equals(diag.primaryEndpoint().asAddress()))) {
            StunClient.MappedEndpoint ep2 = diag.secondaryEndpoint();
            out.add(new IceCandidate("srflx-2", "srflx", ep2.ip(), ep2.port(), 90, expiresAt));
        }

        int hostIdx = 1;
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces != null && ifaces.hasMoreElements()) {
                NetworkInterface ni = ifaces.nextElement();
                if (!ni.isUp()) continue;
                if (ni.isLoopback() && !includeLoopback) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (!(addr instanceof Inet4Address)) continue;
                    if (addr.isLinkLocalAddress() || addr.isAnyLocalAddress()) continue;
                    if (addr.isLoopbackAddress() && !includeLoopback) continue;
                    int prio = addr.isLoopbackAddress() ? 10 : 120;
                    out.add(new IceCandidate("host-" + hostIdx++, "host", addr.getHostAddress(), port, prio, expiresAt));
                    if (out.size() >= 18) return out;
                }
            }
        } catch (SocketException ignored) {}

        if (includeLoopback && out.stream().noneMatch(c -> "127.0.0.1".equals(c.ip()))) {
            out.add(new IceCandidate("host-lo", "host", "127.0.0.1", port, 10, expiresAt));
        }
        return out;
    }

    /**
     * Active authenticated P2P session carrying reliable ordered TCP streams over encrypted UDP.
     * Supports both host mode (forwards guest streams to 127.0.0.1:localLanPort) and guest mode
     * (exposes a local loopback ServerSocket for Minecraft's ConnectScreen).
     */
    public static final class PeerSession implements AutoCloseable {
        private final DatagramSocket socket;
        private final PacketCodec codec;
        private final InetSocketAddress peerAddress;
        private final boolean isHost;
        private final int localLanPort;
        private final HandshakeResult handshake;
        private final AtomicBoolean closed = new AtomicBoolean(false);
        private final AtomicBoolean connected = new AtomicBoolean(true);

        // Reliable stop-and-wait framing per session (strictly ordered, bounded memory, simple & rock-solid)
        private final Object sendLock = new Object();
        private final AtomicLong nextReliableSeq = new AtomicLong(1L);
        private final Map<Long, CompletableAck> pendingAcks = new ConcurrentHashMap<>();
        private long expectedReliableSeq = 1L;
        private final Map<Integer, Socket> streams = new ConcurrentHashMap<>();
        private final AtomicLong nextStreamId = new AtomicLong(1L);
        private volatile ServerSocket guestLoopback;
        private volatile long lastRxMs = System.currentTimeMillis();
        private volatile Runnable onDisconnect;

        private static final class CompletableAck {
            volatile boolean acked;
        }

        public PeerSession(DatagramSocket socket, PacketCodec codec, InetSocketAddress peerAddress,
                           boolean isHost, int localLanPort, HandshakeResult handshake) {
            this.socket = socket;
            this.codec = codec;
            this.peerAddress = peerAddress;
            this.isHost = isHost;
            this.localLanPort = localLanPort;
            this.handshake = handshake;
        }

        public void setOnDisconnect(Runnable cb) {
            this.onDisconnect = cb;
        }

        public boolean isActive() {
            return connected.get() && !closed.get();
        }

        public HandshakeResult handshake() {
            return handshake;
        }

        public InetSocketAddress peerAddress() {
            return peerAddress;
        }

        public void startHostBridge() {
            startLoops();
        }

        public InetSocketAddress startGuestBridge() throws IOException {
            ServerSocket srv = new ServerSocket();
            srv.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 8);
            this.guestLoopback = srv;
            startLoops();

            Thread acceptThread = new Thread(() -> runGuestAcceptLoop(srv), "abyss-p2p-accept");
            acceptThread.setDaemon(true);
            acceptThread.start();
            return (InetSocketAddress) srv.getLocalSocketAddress();
        }

        private void startLoops() {
            Thread rx = new Thread(this::runReceiveLoop, isHost ? "abyss-p2p-host-rx" : "abyss-p2p-guest-rx");
            rx.setDaemon(true);
            rx.start();

            Thread ka = new Thread(this::runKeepaliveLoop, isHost ? "abyss-p2p-host-ka" : "abyss-p2p-guest-ka");
            ka.setDaemon(true);
            ka.start();
        }

        private void runGuestAcceptLoop(ServerSocket srv) {
            while (!closed.get()) {
                try {
                    Socket localSock = srv.accept();
                    localSock.setTcpNoDelay(true);
                    int streamId = (int) nextStreamId.getAndIncrement();
                    streams.put(streamId, localSock);
                    sendReliable(SUB_OPEN, streamId, new byte[0]);
                    startTcpReader(streamId, localSock);
                } catch (IOException ex) {
                    if (!closed.get()) close();
                    return;
                }
            }
        }

        private void startTcpReader(int streamId, Socket tcp) {
            Thread t = new Thread(() -> {
                byte[] buf = new byte[MAX_CHUNK_BYTES];
                try {
                    InputStream in = tcp.getInputStream();
                    while (!closed.get()) {
                        int n = in.read(buf);
                        if (n < 0) break;
                        if (n > 0) {
                            byte[] chunk = Arrays.copyOf(buf, n);
                            sendReliable(SUB_DATA, streamId, chunk);
                        }
                    }
                } catch (IOException ignored) {
                } finally {
                    streams.remove(streamId);
                    safeClose(tcp);
                    if (!closed.get()) {
                        try {
                            sendReliable(SUB_CLOSE, streamId, new byte[0]);
                        } catch (IOException ignored) {}
                    }
                }
            }, "abyss-p2p-tcp-" + streamId);
            t.setDaemon(true);
            t.start();
        }

        private void sendReliable(byte subType, int streamId, byte[] payload) throws IOException {
            synchronized (sendLock) {
                if (closed.get()) throw new IOException("P2P session closed.");
                long relSeq = nextReliableSeq.getAndIncrement();
                ByteBuffer inner = ByteBuffer.allocate(8 + 1 + 4 + payload.length);
                inner.putLong(relSeq);
                inner.put(subType);
                inner.putInt(streamId);
                inner.put(payload);
                byte[] innerBytes = inner.array();

                CompletableAck ack = new CompletableAck();
                pendingAcks.put(relSeq, ack);
                long deadline = System.currentTimeMillis() + MAX_RETRANSMIT_MS;
                try {
                    while (!closed.get() && !ack.acked) {
                        byte[] sealed = codec.seal(PKT_STREAM_DAT, innerBytes);
                        socket.send(new DatagramPacket(sealed, sealed.length, peerAddress));
                        long waitUntil = System.currentTimeMillis() + RETRANSMIT_MS;
                        while (!closed.get() && !ack.acked && System.currentTimeMillis() < waitUntil) {
                            try {
                                Thread.sleep(10L);
                            } catch (InterruptedException ex) {
                                Thread.currentThread().interrupt();
                                throw new IOException("P2P send interrupted.", ex);
                            }
                        }
                        if (!ack.acked && System.currentTimeMillis() >= deadline) {
                            throw new IOException("P2P peer stopped acknowledging stream data.");
                        }
                    }
                } finally {
                    pendingAcks.remove(relSeq);
                }
            }
        }

        private void sendRaw(byte type, byte[] payload) throws IOException {
            if (closed.get()) return;
            byte[] sealed = codec.seal(type, payload);
            socket.send(new DatagramPacket(sealed, sealed.length, peerAddress));
        }

        private void runReceiveLoop() {
            byte[] buf = new byte[2048];
            try {
                socket.setSoTimeout(1_000);
            } catch (SocketException ignored) {}

            while (!closed.get()) {
                DatagramPacket dp = new DatagramPacket(buf, buf.length);
                try {
                    socket.receive(dp);
                } catch (SocketTimeoutException ex) {
                    continue;
                } catch (IOException ex) {
                    if (!closed.get()) disconnectWithCallback();
                    return;
                }

                DecodedPacket pkt;
                try {
                    pkt = codec.open(dp.getData(), dp.getLength());
                } catch (IOException ignored) {
                    // Drop unauthenticated, tampered, or replayed packets silently.
                    continue;
                }

                // Restrict authenticated session traffic to the verified peer endpoint.
                if (!dp.getSocketAddress().equals(peerAddress)) continue;
                lastRxMs = System.currentTimeMillis();

                switch (pkt.type()) {
                    case PKT_STREAM_ACK -> handleAck(pkt.payload());
                    case PKT_STREAM_DAT -> handleStreamData(pkt.payload());
                    case PKT_PING -> {
                        try { sendRaw(PKT_PONG, pkt.payload()); } catch (IOException ignored) {}
                    }
                    case PKT_PONG -> { /* lastRxMs updated */ }
                    case PKT_CLOSE -> {
                        disconnectWithCallback();
                        return;
                    }
                    default -> { /* Ignore handshake replays on established session */ }
                }
            }
        }

        private void handleAck(byte[] payload) {
            if (payload.length < 8) return;
            long relSeq = ByteBuffer.wrap(payload).getLong();
            CompletableAck ack = pendingAcks.get(relSeq);
            if (ack != null) ack.acked = true;
        }

        private void handleStreamData(byte[] payload) {
            if (payload.length < 13) return;
            ByteBuffer in = ByteBuffer.wrap(payload);
            long relSeq = in.getLong();
            byte subType = in.get();
            int streamId = in.getInt();
            byte[] data = new byte[in.remaining()];
            in.get(data);

            // Always ACK immediately so sender stops retransmitting even on duplicate delivery.
            byte[] ackBuf = ByteBuffer.allocate(8).putLong(relSeq).array();
            try { sendRaw(PKT_STREAM_ACK, ackBuf); } catch (IOException ignored) {}

            // Deliver strictly in-order, ignoring duplicates.
            if (relSeq != expectedReliableSeq) return;
            expectedReliableSeq++;

            switch (subType) {
                case SUB_OPEN -> {
                    if (!isHost) return;
                    try {
                        Socket localLan = new Socket();
                        localLan.setTcpNoDelay(true);
                        localLan.connect(new InetSocketAddress("127.0.0.1", localLanPort), 3_000);
                        streams.put(streamId, localLan);
                        startTcpReader(streamId, localLan);
                    } catch (IOException ex) {
                        try { sendReliable(SUB_CLOSE, streamId, new byte[0]); } catch (IOException ignored) {}
                    }
                }
                case SUB_DATA -> {
                    Socket target = streams.get(streamId);
                    if (target == null) return;
                    try {
                        OutputStream out = target.getOutputStream();
                        out.write(data);
                        out.flush();
                    } catch (IOException ex) {
                        streams.remove(streamId);
                        safeClose(target);
                    }
                }
                case SUB_CLOSE -> {
                    Socket target = streams.remove(streamId);
                    safeClose(target);
                }
                default -> {}
            }
        }

        private void runKeepaliveLoop() {
            while (!closed.get()) {
                try {
                    Thread.sleep(KEEPALIVE_INTERVAL_MS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    return;
                }
                if (closed.get()) return;
                if (System.currentTimeMillis() - lastRxMs > PEER_TIMEOUT_MS) {
                    disconnectWithCallback();
                    return;
                }
                byte[] ts = ByteBuffer.allocate(8).putLong(System.currentTimeMillis()).array();
                try { sendRaw(PKT_PING, ts); } catch (IOException ignored) {}
            }
        }

        private void disconnectWithCallback() {
            boolean wasActive = connected.getAndSet(false);
            close();
            if (wasActive && onDisconnect != null) {
                try { onDisconnect.run(); } catch (RuntimeException ignored) {}
            }
        }

        @Override
        public void close() {
            if (!closed.compareAndSet(false, true)) return;
            connected.set(false);
            try { sendRaw(PKT_CLOSE, new byte[0]); } catch (IOException ignored) {}
            for (Socket s : streams.values()) safeClose(s);
            streams.clear();
            safeClose(guestLoopback);
            guestLoopback = null;
            socket.close();
        }
    }

    /**
     * Performs host-side STUN discovery, candidate publication, guest candidate polling,
     * coordinated UDP punch replies, and mutual encrypted HELLO -> WELCOME -> ACK validation.
     */
    public static PeerSession establishHost(int localLanPort, P2pSessionConfig cfg, SignalTransport signal)
            throws IOException {
        PacketCodec codec = new PacketCodec(cfg.sessionId(), cfg.sessionKeyB64());
        DatagramSocket socket = new DatagramSocket(0);
        boolean handedOff = false;
        try {
            StunClient.NatDiagnostics diag = cfg.includeLoopback()
                    ? new StunClient.NatDiagnostics(StunClient.NatType.OPEN_INTERNET, null, null, "Loopback test mode")
                    : StunClient.diagnoseNat(socket, cfg.stunServers(), 1_200);
            List<IceCandidate> localCands = gatherCandidates(socket, diag, cfg.includeLoopback());
            if (signal != null) {
                signal.reportState(cfg.sessionId(), "gathering", "p2p-stun-only");
                signal.publishCandidates(cfg.sessionId(), "host", localCands);
                signal.reportState(cfg.sessionId(), "connecting", "p2p-stun-only");
            }

            long deadline = System.currentTimeMillis() + Math.max(2_000L, cfg.connectTimeoutMs());
            long lastPollMs = 0L;
            List<IceCandidate> remoteCands = new ArrayList<>();
            byte[] hostNonce = new byte[16];
            RNG.nextBytes(hostNonce);
            byte[] recvBuf = new byte[2048];
            InetSocketAddress verifiedPeer = null;
            long hsStartNs = 0L;
            boolean welcomed = false;

            socket.setSoTimeout(300);
            while (System.currentTimeMillis() < deadline) {
                long now = System.currentTimeMillis();
                if (signal != null && now - lastPollMs >= 600L) {
                    lastPollMs = now;
                    try {
                        remoteCands = signal.pollRemoteCandidates(cfg.sessionId(), "guest");
                    } catch (IOException ignored) {}
                }

                // Send empty unencrypted hole-punch warmups ONLY toward guest candidates so our NAT opens return pinhole.
                if (!welcomed && !remoteCands.isEmpty()) {
                    for (IceCandidate rc : remoteCands) {
                        try {
                            socket.send(new DatagramPacket(new byte[]{0}, 1, rc.toSocketAddress()));
                        } catch (IOException ignored) {}
                    }
                }

                DatagramPacket dp = new DatagramPacket(recvBuf, recvBuf.length);
                try {
                    socket.receive(dp);
                } catch (SocketTimeoutException ex) {
                    continue;
                }
                if (dp.getLength() <= 1) continue; // ignore pinhole warmup byte

                DecodedPacket pkt;
                try {
                    pkt = codec.open(dp.getData(), dp.getLength());
                } catch (IOException ignored) {
                    continue;
                }

                if (pkt.type() == PKT_HELLO) {
                    ByteBuffer in = ByteBuffer.wrap(pkt.payload());
                    if (in.remaining() < 16 + 2) continue;
                    byte[] guestNonce = new byte[16];
                    in.get(guestNonce);
                    int jtiLen = Short.toUnsignedInt(in.getShort());
                    if (in.remaining() < jtiLen) continue;
                    byte[] jtiBytes = new byte[jtiLen];
                    in.get(jtiBytes);
                    String receivedJti = new String(jtiBytes, StandardCharsets.UTF_8);
                    if (cfg.ticketJti() != null && !cfg.ticketJti().isBlank() && !cfg.ticketJti().equals(receivedJti)) {
                        continue;
                    }
                    InetSocketAddress candidateAddr = (InetSocketAddress) dp.getSocketAddress();
                    if (!welcomed) {
                        hsStartNs = System.nanoTime();
                    }
                    ByteBuffer welcome = ByteBuffer.allocate(32);
                    welcome.put(hostNonce).put(guestNonce);
                    byte[] sealed = codec.seal(PKT_WELCOME, welcome.array());
                    socket.send(new DatagramPacket(sealed, sealed.length, candidateAddr));
                    welcomed = true;
                } else if (pkt.type() == PKT_ACK_HS && welcomed) {
                    // Only the peer holding both sessionKeyB64 and the fresh hostNonce from PKT_WELCOME can pass.
                    if (pkt.payload().length == 16 && Arrays.equals(pkt.payload(), hostNonce)) {
                        verifiedPeer = (InetSocketAddress) dp.getSocketAddress();
                        long rttMs = Math.max(0L, (System.nanoTime() - hsStartNs) / 1_000_000L);
                        if (signal != null) signal.reportState(cfg.sessionId(), "connected", "p2p-stun-only");
                        PeerSession session = new PeerSession(socket, codec, verifiedPeer, true, localLanPort,
                                new HandshakeResult(verifiedPeer, diag, rttMs));
                        session.startHostBridge();
                        handedOff = true;
                        return session;
                    }
                }
            }
            if (signal != null) signal.reportState(cfg.sessionId(), "failed", "p2p-stun-only");
            throw new IOException("P2P NAT traversal timed out (" + diag.natType() + "). " + diag.detail());
        } finally {
            if (!handedOff) socket.close();
        }
    }

    /**
     * Performs guest-side STUN discovery, candidate publication, host candidate polling,
     * coordinated UDP hole punching, and mutual encrypted HELLO -> WELCOME -> ACK validation.
     */
    public static PeerSession establishGuest(P2pSessionConfig cfg, SignalTransport signal) throws IOException {
        PacketCodec codec = new PacketCodec(cfg.sessionId(), cfg.sessionKeyB64());
        DatagramSocket socket = new DatagramSocket(0);
        boolean handedOff = false;
        try {
            StunClient.NatDiagnostics diag = cfg.includeLoopback()
                    ? new StunClient.NatDiagnostics(StunClient.NatType.OPEN_INTERNET, null, null, "Loopback test mode")
                    : StunClient.diagnoseNat(socket, cfg.stunServers(), 1_200);
            List<IceCandidate> localCands = gatherCandidates(socket, diag, cfg.includeLoopback());
            if (signal != null) {
                signal.reportState(cfg.sessionId(), "gathering", "p2p-stun-only");
                signal.publishCandidates(cfg.sessionId(), "guest", localCands);
                signal.reportState(cfg.sessionId(), "connecting", "p2p-stun-only");
            }

            long deadline = System.currentTimeMillis() + Math.max(2_000L, cfg.connectTimeoutMs());
            long lastPollMs = 0L;
            long lastSendMs = 0L;
            List<IceCandidate> remoteCands = new ArrayList<>();
            byte[] guestNonce = new byte[16];
            RNG.nextBytes(guestNonce);
            byte[] jtiBytes = (cfg.ticketJti() == null ? "" : cfg.ticketJti()).getBytes(StandardCharsets.UTF_8);
            ByteBuffer helloBuf = ByteBuffer.allocate(16 + 2 + jtiBytes.length);
            helloBuf.put(guestNonce).putShort((short) jtiBytes.length).put(jtiBytes);
            byte[] helloPayload = helloBuf.array();
            byte[] recvBuf = new byte[2048];
            long hsStartNs = System.nanoTime();

            socket.setSoTimeout(250);
            while (System.currentTimeMillis() < deadline) {
                long now = System.currentTimeMillis();
                if (signal != null && now - lastPollMs >= 500L) {
                    lastPollMs = now;
                    try {
                        remoteCands = signal.pollRemoteCandidates(cfg.sessionId(), "host");
                    } catch (IOException ignored) {}
                }

                if (!remoteCands.isEmpty() && now - lastSendMs >= 250L) {
                    lastSendMs = now;
                    for (IceCandidate rc : remoteCands) {
                        try {
                            byte[] sealed = codec.seal(PKT_HELLO, helloPayload);
                            socket.send(new DatagramPacket(sealed, sealed.length, rc.toSocketAddress()));
                        } catch (IOException ignored) {}
                    }
                }

                DatagramPacket dp = new DatagramPacket(recvBuf, recvBuf.length);
                try {
                    socket.receive(dp);
                } catch (SocketTimeoutException ex) {
                    continue;
                }
                if (dp.getLength() <= 1) continue;

                DecodedPacket pkt;
                try {
                    pkt = codec.open(dp.getData(), dp.getLength());
                } catch (IOException ignored) {
                    continue;
                }

                if (pkt.type() == PKT_WELCOME && pkt.payload().length == 32) {
                    byte[] hostNonce = Arrays.copyOfRange(pkt.payload(), 0, 16);
                    byte[] echoedGuest = Arrays.copyOfRange(pkt.payload(), 16, 32);
                    if (!Arrays.equals(echoedGuest, guestNonce)) continue;

                    InetSocketAddress peerAddr = (InetSocketAddress) dp.getSocketAddress();
                    byte[] ackSealed = codec.seal(PKT_ACK_HS, hostNonce);
                    socket.send(new DatagramPacket(ackSealed, ackSealed.length, peerAddr));

                    long rttMs = Math.max(0L, (System.nanoTime() - hsStartNs) / 1_000_000L);
                    if (signal != null) signal.reportState(cfg.sessionId(), "connected", "p2p-stun-only");
                    PeerSession session = new PeerSession(socket, codec, peerAddr, false, 0,
                            new HandshakeResult(peerAddr, diag, rttMs));
                    handedOff = true;
                    return session;
                }
            }
            if (signal != null) signal.reportState(cfg.sessionId(), "failed", "p2p-stun-only");
            throw new IOException("P2P connection to host timed out (" + diag.natType() + "). " + diag.detail());
        } finally {
            if (!handedOff) socket.close();
        }
    }

    private static void safeClose(Socket s) {
        if (s != null) {
            try { s.close(); } catch (IOException ignored) {}
        }
    }

    private static void safeClose(ServerSocket s) {
        if (s != null) {
            try { s.close(); } catch (IOException ignored) {}
        }
    }
}
