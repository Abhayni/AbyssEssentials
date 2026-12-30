package com.abysslauncher.essentials.p2p;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Pure-Java 21 RFC 5389 / 5766 / 8656 TURN UDP Relay Client (compatible with Cloudflare Realtime TURN).
 * Zero native dependencies, zero java.awt — runs identically on Windows PC and Android ARM64 launchers.
 *
 * Supports:
 * - Long-term credential auth (401 Unauthorized / 438 Stale Nonce + HMAC-SHA1 MESSAGE-INTEGRITY).
 * - Allocate (UDP relay address), Refresh (auto keep-alive), CreatePermission, ChannelBind.
 * - Low-overhead 4-byte ChannelData (0x4000) framing + transparent Data Indication (0x0017) fallback.
 * - Clean LIFETIME=0 deallocation on close().
 * - End-to-end encryption is provided above TURN by UdpReliableStreamTransport (AES-256-GCM),
 *   so Cloudflare TURN never sees plaintext Minecraft gameplay packets.
 */
public final class TurnRelayClient implements AutoCloseable {
    private static final int STUN_MAGIC_COOKIE = 0x2112A442;
    private static final int DEFAULT_CHANNEL_NUM = 0x4000;
    private static final int MAX_UDP_READ = 2048;
    private static final int MAX_INBOUND_QUEUE = 128;

    // STUN / TURN message types
    private static final int MSG_ALLOCATE_REQ       = 0x0003;
    private static final int MSG_ALLOCATE_OK        = 0x0103;
    private static final int MSG_ALLOCATE_ERR       = 0x0113;
    private static final int MSG_REFRESH_REQ        = 0x0004;
    private static final int MSG_REFRESH_OK         = 0x0104;
    private static final int MSG_SEND_INDICATION    = 0x0016;
    private static final int MSG_DATA_INDICATION    = 0x0017;
    private static final int MSG_CREATE_PERM_REQ    = 0x0008;
    private static final int MSG_CREATE_PERM_OK     = 0x0108;
    private static final int MSG_CREATE_PERM_ERR    = 0x0118;
    private static final int MSG_CHANNEL_BIND_REQ   = 0x0009;
    private static final int MSG_CHANNEL_BIND_OK    = 0x0109;
    private static final int MSG_CHANNEL_BIND_ERR   = 0x0119;

    // STUN / TURN attribute types
    private static final int ATTR_USERNAME          = 0x0006;
    private static final int ATTR_MESSAGE_INTEGRITY = 0x0008;
    private static final int ATTR_ERROR_CODE        = 0x0009;
    private static final int ATTR_CHANNEL_NUMBER    = 0x000C;
    private static final int ATTR_LIFETIME          = 0x000D;
    private static final int ATTR_XOR_PEER_ADDRESS  = 0x0012;
    private static final int ATTR_DATA              = 0x0013;
    private static final int ATTR_REALM             = 0x0014;
    private static final int ATTR_NONCE             = 0x0015;
    private static final int ATTR_XOR_RELAYED_ADDR  = 0x0016;
    private static final int ATTR_REQ_TRANSPORT     = 0x0019;
    private static final int ATTR_XOR_MAPPED_ADDR   = 0x0020;

    private static final SecureRandom RNG = new SecureRandom();

    public record InboundPacket(InetSocketAddress from, byte[] data) {}

    private final TurnCredentials creds;
    private final InetSocketAddress serverAddr;
    private final DatagramSocket socket;
    private final boolean ownsSocket;
    private final int requestTimeoutMs;

    private final AtomicBoolean open = new AtomicBoolean(true);
    private final Map<String, CompletableFuture<byte[]>> pendingTx = new ConcurrentHashMap<>();
    private final BlockingQueue<InboundPacket> inbound = new LinkedBlockingQueue<>(MAX_INBOUND_QUEUE);
    private final Thread readerThread;
    private final ScheduledExecutorService refresher;

    private volatile String realm = "";
    private volatile String nonce = "";
    private volatile int lifetimeSec = 600;
    private volatile InetSocketAddress relayedAddress;
    private volatile InetSocketAddress mappedAddress;
    private volatile InetSocketAddress boundPeer;
    private volatile int boundChannel = 0;

    public TurnRelayClient(TurnCredentials creds, int requestTimeoutMs) throws IOException {
        this(creds, new DatagramSocket(0), true, requestTimeoutMs);
    }

    public TurnRelayClient(TurnCredentials creds, DatagramSocket socket, boolean ownsSocket, int requestTimeoutMs) throws IOException {
        if (creds == null || !creds.isValid()) {
            if (ownsSocket && socket != null) socket.close();
            throw new IllegalArgumentException("Valid TurnCredentials are required.");
        }
        this.creds = creds;
        this.serverAddr = new InetSocketAddress(InetAddress.getByName(creds.host()), creds.port());
        this.socket = socket;
        this.ownsSocket = ownsSocket;
        this.requestTimeoutMs = Math.max(400, Math.min(8000, requestTimeoutMs));
        this.socket.setSoTimeout(250);

        this.readerThread = new Thread(this::readLoop, "Abyss-TURN-Recv");
        this.readerThread.setDaemon(true);
        this.readerThread.start();

        this.refresher = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "Abyss-TURN-Refresh");
            t.setDaemon(true);
            return t;
        });
    }

    public InetSocketAddress relayedAddress() { return relayedAddress; }
    public InetSocketAddress mappedAddress() { return mappedAddress; }
    public InetSocketAddress serverAddress() { return serverAddr; }
    public InetSocketAddress boundPeer() { return boundPeer; }
    public int lifetimeSeconds() { return lifetimeSec; }
    public boolean isOpen() { return open.get(); }

    public IceSessionManager.Candidate relayCandidate(long nowMs) {
        InetSocketAddress rel = relayedAddress;
        if (rel == null) return null;
        String ip = rel.getAddress().getHostAddress();
        int port = rel.getPort();
        long prio = IceSessionManager.computePriority(IceSessionManager.CandidateType.RELAY, 32767, 1);
        long ttlMs = Math.max(30_000L, Math.min(IceSessionManager.CANDIDATE_TTL_MS * 5, lifetimeSec * 1000L));
        return new IceSessionManager.Candidate("r-" + ip + "-" + port, IceSessionManager.CandidateType.RELAY, ip, port, prio, nowMs + ttlMs);
    }

    /** Performs RFC 5766/8656 Allocate (including 401/438 challenge auth) and starts auto-refresh. */
    public InetSocketAddress allocate() throws IOException {
        byte[] resp = sendAuthTransaction(MSG_ALLOCATE_REQ, buf -> {
            // REQUESTED-TRANSPORT = UDP (protocol 17 in high byte)
            writeAttr(buf, ATTR_REQ_TRANSPORT, new byte[]{17, 0, 0, 0});
        });
        int msgType = readU16(resp, 0);
        if (msgType != MSG_ALLOCATE_OK) {
            throw new IOException("TURN Allocate failed: " + describeError(resp));
        }
        InetSocketAddress rel = parseXorAddressAttr(resp, ATTR_XOR_RELAYED_ADDR);
        if (rel == null) {
            throw new IOException("TURN Allocate response missing XOR-RELAYED-ADDRESS.");
        }
        this.relayedAddress = rel;
        this.mappedAddress = parseXorAddressAttr(resp, ATTR_XOR_MAPPED_ADDR);
        int lt = parseU32Attr(resp, ATTR_LIFETIME);
        if (lt > 0) this.lifetimeSec = lt;

        long refreshIntervalSec = Math.max(30L, Math.min(240L, this.lifetimeSec / 2L));
        refresher.scheduleAtFixedRate(this::refreshSafe, refreshIntervalSec, refreshIntervalSec, TimeUnit.SECONDS);
        return rel;
    }

    /** Authorizes a peer IP on this allocation (required by RFC 5766/8656 before relaying). */
    public void createPermission(InetSocketAddress peer) throws IOException {
        if (peer == null || peer.getAddress() == null) throw new IllegalArgumentException("peer address required");
        byte[] resp = sendAuthTransaction(MSG_CREATE_PERM_REQ, buf -> {
            writeXorAddressAttr(buf, ATTR_XOR_PEER_ADDRESS, peer, lastTxId(buf));
        });
        int msgType = readU16(resp, 0);
        if (msgType != MSG_CREATE_PERM_OK) {
            throw new IOException("TURN CreatePermission failed: " + describeError(resp));
        }
    }

    /** Binds ChannelData number 0x4000 to peer (4-byte framing overhead for Minecraft gameplay). */
    public void bindChannel(InetSocketAddress peer) throws IOException {
        if (peer == null || peer.getAddress() == null) throw new IllegalArgumentException("peer address required");
        createPermission(peer);
        int ch = DEFAULT_CHANNEL_NUM;
        byte[] resp = sendAuthTransaction(MSG_CHANNEL_BIND_REQ, buf -> {
            ByteBuffer cb = ByteBuffer.allocate(4);
            cb.putShort((short) ch).putShort((short) 0);
            writeAttr(buf, ATTR_CHANNEL_NUMBER, cb.array());
            writeXorAddressAttr(buf, ATTR_XOR_PEER_ADDRESS, peer, lastTxId(buf));
        });
        int msgType = readU16(resp, 0);
        if (msgType != MSG_CHANNEL_BIND_OK) {
            throw new IOException("TURN ChannelBind failed: " + describeError(resp));
        }
        this.boundPeer = peer;
        this.boundChannel = ch;
    }

    /** Sends a datagram to peer via ChannelData (if bound) or Send Indication fallback. */
    public void sendToPeer(InetSocketAddress peer, byte[] data, int offset, int length) throws IOException {
        if (!open.get()) throw new IOException("TURN relay closed");
        if (peer == null) peer = boundPeer;
        if (peer == null) throw new IOException("TURN peer not bound");

        int ch = boundChannel;
        if (ch >= 0x4000 && ch <= 0x7FFE && peer.equals(boundPeer)) {
            int paddedLen = (length + 3) & ~3;
            ByteBuffer frame = ByteBuffer.allocate(4 + paddedLen);
            frame.putShort((short) ch).putShort((short) length);
            frame.put(data, offset, length);
            byte[] bytes = frame.array();
            socket.send(new DatagramPacket(bytes, bytes.length, serverAddr));
            return;
        }
        // Fallback: Send Indication (0x0016)
        byte[] txId = new byte[12];
        RNG.nextBytes(txId);
        ByteBuffer buf = ByteBuffer.allocate(128 + length + 16);
        buf.putShort((short) MSG_SEND_INDICATION);
        buf.putShort((short) 0);
        buf.putInt(STUN_MAGIC_COOKIE);
        buf.put(txId);
        writeXorAddressAttr(buf, ATTR_XOR_PEER_ADDRESS, peer, txId);
        byte[] slice = Arrays.copyOfRange(data, offset, offset + length);
        writeAttr(buf, ATTR_DATA, slice);
        finalizeHeaderLength(buf);
        byte[] out = Arrays.copyOf(buf.array(), buf.position());
        socket.send(new DatagramPacket(out, out.length, serverAddr));
    }

    /** Polls next relayed payload received from any authorized peer (returns null on timeout). */
    public InboundPacket receiveFromPeer(int timeoutMs) throws IOException {
        if (!open.get() && inbound.isEmpty()) return null;
        try {
            return inbound.poll(Math.max(10, timeoutMs), TimeUnit.MILLISECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted waiting for TURN packet", ex);
        }
    }

    /** Adapter plugging this TURN relay directly into UdpReliableStreamTransport (AES-256-GCM E2EE). */
    public UdpReliableStreamTransport.PacketChannel asPacketChannel() {
        return new UdpReliableStreamTransport.PacketChannel() {
            @Override
            public void send(byte[] data, int offset, int length) throws IOException {
                sendToPeer(boundPeer, data, offset, length);
            }

            @Override
            public byte[] receive(int timeoutMs) throws IOException {
                InboundPacket pkt = receiveFromPeer(timeoutMs);
                return pkt == null ? null : pkt.data();
            }

            @Override
            public void close() {
                TurnRelayClient.this.close();
            }
        };
    }

    private void refreshSafe() {
        if (!open.get() || relayedAddress == null) return;
        try {
            byte[] resp = sendAuthTransaction(MSG_REFRESH_REQ, buf -> {
                ByteBuffer lt = ByteBuffer.allocate(4).putInt(Math.max(60, lifetimeSec));
                writeAttr(buf, ATTR_LIFETIME, lt.array());
            });
            if (readU16(resp, 0) == MSG_REFRESH_OK) {
                int nextLt = parseU32Attr(resp, ATTR_LIFETIME);
                if (nextLt > 0) lifetimeSec = nextLt;
            }
            InetSocketAddress peer = boundPeer;
            if (peer != null) {
                // Re-affirm ChannelBind/Permission (RFC 5766 permission expires after 5 min, channel after 10 min)
                bindChannel(peer);
            }
        } catch (IOException | RuntimeException ignored) {
            // Next tick retries while session stays active
        }
    }

    private interface AttrWriter {
        void write(ByteBuffer buf) throws IOException;
    }

    private byte[] sendAuthTransaction(int msgType, AttrWriter writer) throws IOException {
        // Attempt 1: send with existing realm/nonce if we already have one, otherwise unauthenticated to get challenge
        byte[] resp = sendOnce(msgType, writer, !realm.isEmpty() && !nonce.isEmpty());
        for (int retry = 0; retry < 2; retry++) {
            int code = parseErrorCode(resp);
            if (code == 401 || code == 438) {
                String r = parseStringAttr(resp, ATTR_REALM);
                String n = parseStringAttr(resp, ATTR_NONCE);
                if (!r.isEmpty()) this.realm = r;
                if (!n.isEmpty()) this.nonce = n;
                if (this.realm.isEmpty() || this.nonce.isEmpty()) {
                    throw new IOException("TURN " + code + " challenge missing realm/nonce.");
                }
                resp = sendOnce(msgType, writer, true);
                continue;
            }
            break;
        }
        return resp;
    }

    private byte[] sendOnce(int msgType, AttrWriter writer, boolean includeAuth) throws IOException {
        byte[] txId = new byte[12];
        RNG.nextBytes(txId);
        String txKey = hex(txId);
        CompletableFuture<byte[]> fut = new CompletableFuture<>();
        pendingTx.put(txKey, fut);

        try {
            ByteBuffer buf = ByteBuffer.allocate(1024);
            buf.putShort((short) msgType);
            buf.putShort((short) 0);
            buf.putInt(STUN_MAGIC_COOKIE);
            buf.put(txId);
            writer.write(buf);

            if (includeAuth) {
                writeAttr(buf, ATTR_USERNAME, creds.username().getBytes(StandardCharsets.UTF_8));
                writeAttr(buf, ATTR_REALM, realm.getBytes(StandardCharsets.UTF_8));
                writeAttr(buf, ATTR_NONCE, nonce.getBytes(StandardCharsets.UTF_8));
                appendMessageIntegrity(buf, deriveLongTermKey(creds.username(), realm, creds.credential()));
            } else {
                finalizeHeaderLength(buf);
            }

            byte[] out = Arrays.copyOf(buf.array(), buf.position());
            // Simple UDP retransmit for control packets (up to 3 tries)
            int perTry = Math.max(300, requestTimeoutMs / 2);
            for (int i = 0; i < 3; i++) {
                socket.send(new DatagramPacket(out, out.length, serverAddr));
                try {
                    return fut.get(perTry, TimeUnit.MILLISECONDS);
                } catch (TimeoutException ignored) {
                    if (!open.get()) throw new IOException("TURN relay closed");
                }
            }
            throw new IOException("TURN request timed out (server " + creds.host() + ":" + creds.port() + ").");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException("TURN request interrupted", ex);
        } catch (ExecutionException ex) {
            throw new IOException("TURN request failed", ex.getCause());
        } finally {
            pendingTx.remove(txKey);
        }
    }

    private void readLoop() {
        byte[] buf = new byte[MAX_UDP_READ];
        DatagramPacket dp = new DatagramPacket(buf, buf.length);
        while (open.get()) {
            try {
                dp.setLength(buf.length);
                socket.receive(dp);
                int len = dp.getLength();
                if (len < 4) continue;
                int firstTwo = readU16(buf, 0);

                // ChannelData frame: top two bits == 01 (0x4000..0x7FFE)
                if ((firstTwo & 0xC000) == 0x4000) {
                    int payloadLen = readU16(buf, 2);
                    if (4 + payloadLen > len) continue;
                    byte[] payload = Arrays.copyOfRange(buf, 4, 4 + payloadLen);
                    inbound.offer(new InboundPacket(boundPeer, payload));
                    continue;
                }

                // STUN/TURN message requires 20-byte header + magic cookie
                if (len < 20 || readI32(buf, 4) != STUN_MAGIC_COOKIE) continue;
                if (firstTwo == MSG_DATA_INDICATION) {
                    byte[] copy = Arrays.copyOf(buf, len);
                    byte[] data = parseRawAttr(copy, ATTR_DATA);
                    InetSocketAddress from = parseXorAddressAttr(copy, ATTR_XOR_PEER_ADDRESS);
                    if (data != null && data.length > 0) {
                        inbound.offer(new InboundPacket(from != null ? from : boundPeer, data));
                    }
                    continue;
                }

                String txKey = hex(Arrays.copyOfRange(buf, 8, 20));
                CompletableFuture<byte[]> fut = pendingTx.get(txKey);
                if (fut != null) {
                    fut.complete(Arrays.copyOf(buf, len));
                }
            } catch (SocketTimeoutException ignored) {
                // Check open flag
            } catch (IOException ex) {
                if (!open.get()) break;
            }
        }
    }

    @Override
    public void close() {
        if (!open.compareAndSet(true, false)) return;
        refresher.shutdownNow();
        // Best-effort LIFETIME=0 deallocation
        if (relayedAddress != null && !realm.isEmpty() && !nonce.isEmpty()) {
            try {
                byte[] txId = new byte[12];
                RNG.nextBytes(txId);
                ByteBuffer buf = ByteBuffer.allocate(512);
                buf.putShort((short) MSG_REFRESH_REQ).putShort((short) 0).putInt(STUN_MAGIC_COOKIE).put(txId);
                writeAttr(buf, ATTR_LIFETIME, new byte[]{0, 0, 0, 0});
                writeAttr(buf, ATTR_USERNAME, creds.username().getBytes(StandardCharsets.UTF_8));
                writeAttr(buf, ATTR_REALM, realm.getBytes(StandardCharsets.UTF_8));
                writeAttr(buf, ATTR_NONCE, nonce.getBytes(StandardCharsets.UTF_8));
                appendMessageIntegrity(buf, deriveLongTermKey(creds.username(), realm, creds.credential()));
                byte[] out = Arrays.copyOf(buf.array(), buf.position());
                socket.send(new DatagramPacket(out, out.length, serverAddr));
            } catch (IOException | RuntimeException ignored) {}
        }
        for (CompletableFuture<byte[]> fut : pendingTx.values()) {
            fut.cancel(true);
        }
        pendingTx.clear();
        if (ownsSocket) socket.close();
    }

    // ---- STUN/TURN binary codec helpers ----

    private static byte[] deriveLongTermKey(String username, String realm, String password) throws IOException {
        try {
            MessageDigest md5 = MessageDigest.getInstance("MD5");
            return md5.digest((username + ":" + realm + ":" + password).getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException ex) {
            throw new IOException("MD5 unavailable", ex);
        }
    }

    private static void appendMessageIntegrity(ByteBuffer buf, byte[] key) throws IOException {
        int attrStart = buf.position();
        // RFC 5389 §15.4: length field during HMAC includes MESSAGE-INTEGRITY (24 bytes = 4 hdr + 20 HMAC)
        int lenForHmac = (attrStart - 20) + 24;
        buf.putShort(2, (short) lenForHmac);
        byte[] prefix = Arrays.copyOf(buf.array(), attrStart);
        byte[] hmac;
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(key, "HmacSHA1"));
            hmac = mac.doFinal(prefix);
        } catch (GeneralSecurityException ex) {
            throw new IOException("HmacSHA1 unavailable", ex);
        }
        buf.putShort((short) ATTR_MESSAGE_INTEGRITY);
        buf.putShort((short) 20);
        buf.put(hmac);
        finalizeHeaderLength(buf);
    }

    private static void finalizeHeaderLength(ByteBuffer buf) {
        buf.putShort(2, (short) (buf.position() - 20));
    }

    private static byte[] lastTxId(ByteBuffer buf) {
        byte[] out = new byte[12];
        for (int i = 0; i < 12; i++) out[i] = buf.get(8 + i);
        return out;
    }

    private static void writeAttr(ByteBuffer buf, int type, byte[] value) {
        buf.putShort((short) type);
        buf.putShort((short) value.length);
        buf.put(value);
        int pad = (4 - (value.length % 4)) % 4;
        for (int i = 0; i < pad; i++) buf.put((byte) 0);
    }

    private static void writeXorAddressAttr(ByteBuffer buf, int type, InetSocketAddress addr, byte[] txId) {
        byte[] rawIp = addr.getAddress().getAddress();
        int xPort = addr.getPort() ^ (STUN_MAGIC_COOKIE >>> 16);
        boolean v4 = rawIp.length == 4;
        ByteBuffer v = ByteBuffer.allocate(4 + rawIp.length);
        v.put((byte) 0);
        v.put((byte) (v4 ? 0x01 : 0x02));
        v.putShort((short) xPort);
        byte[] mask = ByteBuffer.allocate(16).putInt(STUN_MAGIC_COOKIE).put(txId).array();
        for (int i = 0; i < rawIp.length; i++) v.put((byte) (rawIp[i] ^ mask[i]));
        writeAttr(buf, type, v.array());
    }

    private static InetSocketAddress parseXorAddressAttr(byte[] msg, int targetType) {
        byte[] val = parseRawAttr(msg, targetType);
        if (val == null || val.length < 8) return null;
        int family = val[1] & 0xFF;
        int xPort = ((val[2] & 0xFF) << 8) | (val[3] & 0xFF);
        int port = xPort ^ (STUN_MAGIC_COOKIE >>> 16);
        try {
            if (family == 0x01 && val.length >= 8) {
                byte[] ip = new byte[4];
                byte[] cookie = ByteBuffer.allocate(4).putInt(STUN_MAGIC_COOKIE).array();
                for (int i = 0; i < 4; i++) ip[i] = (byte) (val[4 + i] ^ cookie[i]);
                return new InetSocketAddress(Inet4Address.getByAddress(ip), port);
            }
            if (family == 0x02 && val.length >= 20) {
                byte[] ip = new byte[16];
                byte[] mask = ByteBuffer.allocate(16).putInt(STUN_MAGIC_COOKIE).put(msg, 8, 12).array();
                for (int i = 0; i < 16; i++) ip[i] = (byte) (val[4 + i] ^ mask[i]);
                return new InetSocketAddress(Inet6Address.getByAddress(ip), port);
            }
        } catch (IOException ignored) {}
        return null;
    }

    private static int parseU32Attr(byte[] msg, int targetType) {
        byte[] val = parseRawAttr(msg, targetType);
        if (val == null || val.length < 4) return -1;
        return readI32(val, 0);
    }

    private static String parseStringAttr(byte[] msg, int targetType) {
        byte[] val = parseRawAttr(msg, targetType);
        return val == null ? "" : new String(val, StandardCharsets.UTF_8);
    }

    private static int parseErrorCode(byte[] msg) {
        byte[] val = parseRawAttr(msg, ATTR_ERROR_CODE);
        if (val == null || val.length < 4) return 0;
        int cls = val[2] & 0x07;
        int num = val[3] & 0xFF;
        return cls * 100 + num;
    }

    private static String describeError(byte[] msg) {
        byte[] val = parseRawAttr(msg, ATTR_ERROR_CODE);
        if (val == null || val.length < 4) return "type=0x" + Integer.toHexString(readU16(msg, 0));
        int code = ((val[2] & 0x07) * 100) + (val[3] & 0xFF);
        String reason = val.length > 4 ? new String(val, 4, val.length - 4, StandardCharsets.UTF_8) : "";
        return code + (reason.isBlank() ? "" : " " + reason);
    }

    private static byte[] parseRawAttr(byte[] msg, int targetType) {
        if (msg == null || msg.length < 20) return null;
        int msgLen = Math.min(msg.length - 20, readU16(msg, 2));
        int pos = 20;
        int end = 20 + msgLen;
        while (pos + 4 <= end) {
            int type = readU16(msg, pos);
            int len = readU16(msg, pos + 2);
            pos += 4;
            if (pos + len > end) break;
            if (type == targetType) return Arrays.copyOfRange(msg, pos, pos + len);
            pos += (len + 3) & ~3;
        }
        return null;
    }

    private static int readU16(byte[] b, int off) {
        return ((b[off] & 0xFF) << 8) | (b[off + 1] & 0xFF);
    }

    private static int readI32(byte[] b, int off) {
        return ((b[off] & 0xFF) << 24) | ((b[off + 1] & 0xFF) << 16)
                | ((b[off + 2] & 0xFF) << 8) | (b[off + 3] & 0xFF);
    }

    private static String hex(byte[] data) {
        char[] chars = new char[data.length * 2];
        final char[] hex = "0123456789abcdef".toCharArray();
        for (int i = 0; i < data.length; i++) {
            int v = data[i] & 0xFF;
            chars[i * 2] = hex[v >>> 4];
            chars[i * 2 + 1] = hex[v & 0x0F];
        }
        return new String(chars);
    }
}
