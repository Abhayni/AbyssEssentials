package com.abysslauncher.essentials.connection;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.List;

/**
 * Pure-Java RFC 5389 STUN Binding client for public endpoint discovery and NAT diagnostics.
 * Sends genuine UDP STUN Binding Requests over the caller's DatagramSocket so the discovered
 * reflexive address matches the exact port used for hole punching.
 */
public final class StunClient {
    private static final short MSG_BINDING_REQUEST = 0x0001;
    private static final short MSG_BINDING_RESPONSE = 0x0101;
    private static final int MAGIC_COOKIE = 0x2112A442;
    private static final int HEADER_SIZE = 20;
    private static final int ATTR_MAPPED_ADDRESS = 0x0001;
    private static final int ATTR_XOR_MAPPED_ADDRESS = 0x0020;
    private static final int DEFAULT_TIMEOUT_MS = 1_500;
    private static final int DEFAULT_RETRIES = 2;

    private static final SecureRandom RNG = new SecureRandom();

    public static final List<String> DEFAULT_STUN_SERVERS = List.of(
            "stun.l.google.com:19302",
            "stun1.l.google.com:19302",
            "stun.cloudflare.com:3478"
    );

    public enum NatType {
        OPEN_INTERNET,
        ENDPOINT_INDEPENDENT_CONE,
        SYMMETRIC_NAT,
        UDP_BLOCKED,
        UNKNOWN
    }

    public record MappedEndpoint(String ip, int port, String stunServer, long rttMs) {
        public String asAddress() {
            return ip + ":" + port;
        }
    }

    public record NatDiagnostics(
            NatType natType,
            MappedEndpoint primaryEndpoint,
            MappedEndpoint secondaryEndpoint,
            String detail
    ) {
        public boolean holePunchLikely() {
            return natType == NatType.OPEN_INTERNET || natType == NatType.ENDPOINT_INDEPENDENT_CONE;
        }
    }

    private StunClient() {}

    /** Builds a 20-byte RFC 5389 Binding Request with the given 12-byte transaction ID. */
    public static byte[] buildBindingRequest(byte[] transactionId) {
        if (transactionId == null || transactionId.length != 12) {
            throw new IllegalArgumentException("STUN transaction ID must be exactly 12 bytes.");
        }
        ByteBuffer buf = ByteBuffer.allocate(HEADER_SIZE);
        buf.putShort(MSG_BINDING_REQUEST);
        buf.putShort((short) 0); // message length
        buf.putInt(MAGIC_COOKIE);
        buf.put(transactionId);
        return buf.array();
    }

    /**
     * Parses and validates an RFC 5389 Binding Success Response.
     * Enforces message type, magic cookie, exact transaction ID match, and prefers XOR-MAPPED-ADDRESS.
     */
    public static InetSocketAddress parseBindingResponse(byte[] data, int length, byte[] expectedTxId) throws IOException {
        if (data == null || length < HEADER_SIZE) {
            throw new IOException("STUN response too short.");
        }
        if (expectedTxId == null || expectedTxId.length != 12) {
            throw new IllegalArgumentException("Expected STUN transaction ID must be 12 bytes.");
        }
        ByteBuffer buf = ByteBuffer.wrap(data, 0, length);
        short msgType = buf.getShort();
        int msgLen = Short.toUnsignedInt(buf.getShort());
        int cookie = buf.getInt();
        byte[] txId = new byte[12];
        buf.get(txId);

        if (msgType != MSG_BINDING_RESPONSE) {
            throw new IOException("Unexpected STUN message type: 0x" + Integer.toHexString(Short.toUnsignedInt(msgType)));
        }
        if (cookie != MAGIC_COOKIE) {
            throw new IOException("Invalid STUN magic cookie.");
        }
        if (!Arrays.equals(txId, expectedTxId)) {
            throw new IOException("STUN transaction ID mismatch.");
        }
        int end = Math.min(length, HEADER_SIZE + msgLen);
        InetSocketAddress mappedFallback = null;

        while (buf.position() + 4 <= end) {
            int attrType = Short.toUnsignedInt(buf.getShort());
            int attrLen = Short.toUnsignedInt(buf.getShort());
            int attrStart = buf.position();
            if (attrStart + attrLen > end) break;

            if (attrType == ATTR_XOR_MAPPED_ADDRESS) {
                InetSocketAddress parsed = parseAddressAttr(buf, attrLen, true, expectedTxId);
                if (parsed != null) return parsed;
            } else if (attrType == ATTR_MAPPED_ADDRESS && mappedFallback == null) {
                mappedFallback = parseAddressAttr(buf, attrLen, false, expectedTxId);
            }
            int padded = (attrLen + 3) & ~3;
            buf.position(Math.min(end, attrStart + padded));
        }
        if (mappedFallback != null) return mappedFallback;
        throw new IOException("STUN response missing MAPPED-ADDRESS / XOR-MAPPED-ADDRESS.");
    }

    private static InetSocketAddress parseAddressAttr(ByteBuffer buf, int attrLen, boolean xor, byte[] txId) throws IOException {
        if (attrLen < 8) return null;
        buf.get(); // reserved
        int family = Byte.toUnsignedInt(buf.get());
        int rawPort = Short.toUnsignedInt(buf.getShort());
        int port = xor ? (rawPort ^ (MAGIC_COOKIE >>> 16)) : rawPort;
        if (port <= 0 || port > 65535) return null;

        if (family == 0x01 && attrLen >= 8) {
            byte[] ip = new byte[4];
            buf.get(ip);
            if (xor) {
                byte[] cookieBytes = ByteBuffer.allocate(4).putInt(MAGIC_COOKIE).array();
                for (int i = 0; i < 4; i++) ip[i] ^= cookieBytes[i];
            }
            return new InetSocketAddress(Inet4Address.getByAddress(ip), port);
        }
        if (family == 0x02 && attrLen >= 20) {
            byte[] ip = new byte[16];
            buf.get(ip);
            if (xor) {
                byte[] mask = new byte[16];
                ByteBuffer.wrap(mask).putInt(MAGIC_COOKIE).put(txId);
                for (int i = 0; i < 16; i++) ip[i] ^= mask[i];
            }
            return new InetSocketAddress(Inet6Address.getByAddress(ip), port);
        }
        return null;
    }

    /** Queries a single STUN server using the caller's socket (preserving local port binding). */
    public static MappedEndpoint queryServer(DatagramSocket socket, String stunHostPort, int timeoutMs, int retries)
            throws IOException {
        if (socket == null || socket.isClosed()) {
            throw new IOException("DatagramSocket is closed.");
        }
        HostPort hp = parseHostPort(stunHostPort, 3478);
        InetAddress serverAddr = InetAddress.getByName(hp.host);
        int prevTimeout = socket.getSoTimeout();
        int safeTimeout = Math.max(300, timeoutMs);
        int maxAttempts = Math.max(1, retries);

        try {
            socket.setSoTimeout(safeTimeout);
            byte[] recvBuf = new byte[1500];
            IOException lastErr = null;
            for (int attempt = 0; attempt < maxAttempts; attempt++) {
                byte[] txId = new byte[12];
                RNG.nextBytes(txId);
                byte[] req = buildBindingRequest(txId);
                long sentNs = System.nanoTime();
                socket.send(new DatagramPacket(req, req.length, serverAddr, hp.port));

                long deadlineMs = System.currentTimeMillis() + safeTimeout;
                while (System.currentTimeMillis() < deadlineMs) {
                    int remaining = (int) Math.max(100L, deadlineMs - System.currentTimeMillis());
                    socket.setSoTimeout(remaining);
                    DatagramPacket resp = new DatagramPacket(recvBuf, recvBuf.length);
                    try {
                        socket.receive(resp);
                        InetSocketAddress mapped = parseBindingResponse(resp.getData(), resp.getLength(), txId);
                        long rttMs = Math.max(0L, (System.nanoTime() - sentNs) / 1_000_000L);
                        return new MappedEndpoint(mapped.getAddress().getHostAddress(), mapped.getPort(), hp.host + ":" + hp.port, rttMs);
                    } catch (SocketTimeoutException ex) {
                        lastErr = ex;
                        break;
                    } catch (IOException ignored) {
                        // Ignore unrelated or stale UDP packets on this socket while awaiting STUN reply.
                    }
                }
            }
            throw lastErr != null ? lastErr : new IOException("STUN query timed out: " + stunHostPort);
        } finally {
            try {
                socket.setSoTimeout(prevTimeout);
            } catch (IOException ignored) {}
        }
    }

    /**
     * Discovers public endpoint and classifies NAT mapping behavior by querying two distinct
     * STUN servers over the SAME local DatagramSocket.
     */
    public static NatDiagnostics diagnoseNat(DatagramSocket socket, List<String> stunServers, int timeoutMs) {
        List<String> servers = (stunServers == null || stunServers.isEmpty()) ? DEFAULT_STUN_SERVERS : stunServers;
        MappedEndpoint first = null;
        MappedEndpoint second = null;
        StringBuilder errs = new StringBuilder();

        for (String server : servers) {
            try {
                MappedEndpoint ep = queryServer(socket, server, timeoutMs > 0 ? timeoutMs : DEFAULT_TIMEOUT_MS, DEFAULT_RETRIES);
                if (first == null) {
                    first = ep;
                } else if (!server.equalsIgnoreCase(first.stunServer())) {
                    second = ep;
                    break;
                }
            } catch (IOException ex) {
                if (errs.length() > 0) errs.append("; ");
                errs.append(server).append(": ").append(ex.getMessage());
            }
        }

        if (first == null) {
            return new NatDiagnostics(NatType.UDP_BLOCKED, null, null,
                    "All STUN servers unreachable (" + errs + "). Relay fallback required.");
        }

        InetAddress localAddr = socket.getLocalAddress();
        if (localAddr != null && !localAddr.isAnyLocalAddress()
                && localAddr.getHostAddress().equals(first.ip())
                && socket.getLocalPort() == first.port()) {
            return new NatDiagnostics(NatType.OPEN_INTERNET, first, second,
                    "Public endpoint matches local socket (" + first.asAddress() + ").");
        }

        if (second == null) {
            return new NatDiagnostics(NatType.UNKNOWN, first, null,
                    "Discovered " + first.asAddress() + " via " + first.stunServer() + " (single server responded).");
        }

        if (first.ip().equals(second.ip()) && first.port() == second.port()) {
            return new NatDiagnostics(NatType.ENDPOINT_INDEPENDENT_CONE, first, second,
                    "Consistent mapping " + first.asAddress() + " across 2 STUN servers (UDP hole punching supported).");
        }

        return new NatDiagnostics(NatType.SYMMETRIC_NAT, first, second,
                "Symmetric NAT detected (" + first.asAddress() + " vs " + second.asAddress()
                        + "). Direct P2P unlikely; relay fallback recommended.");
    }

    public record HostPort(String host, int port) {}

    public static HostPort parseHostPort(String spec, int defaultPort) throws IOException {
        if (spec == null || spec.isBlank()) throw new IOException("STUN server address is blank.");
        String s = spec.trim();
        if (s.startsWith("stun:")) s = s.substring(5);
        int port = defaultPort;
        String host = s;
        if (s.startsWith("[")) {
            int close = s.indexOf(']');
            if (close < 0) throw new IOException("Invalid IPv6 STUN address: " + spec);
            host = s.substring(1, close);
            if (close + 1 < s.length() && s.charAt(close + 1) == ':') {
                port = parsePort(s.substring(close + 2), defaultPort);
            }
        } else {
            int colon = s.lastIndexOf(':');
            if (colon > 0) {
                host = s.substring(0, colon);
                port = parsePort(s.substring(colon + 1), defaultPort);
            }
        }
        if (host.isBlank()) throw new IOException("STUN host is empty: " + spec);
        return new HostPort(host, port);
    }

    private static int parsePort(String s, int fallback) throws IOException {
        try {
            int p = Integer.parseInt(s.trim());
            if (p <= 0 || p > 65535) throw new IOException("Invalid STUN port: " + s);
            return p;
        } catch (NumberFormatException ex) {
            throw new IOException("Invalid STUN port: " + s, ex);
        }
    }
}
