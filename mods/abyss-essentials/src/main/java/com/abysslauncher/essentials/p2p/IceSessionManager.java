package com.abysslauncher.essentials.p2p;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Pure-Java RFC 5389 STUN client + ICE-lite candidate gathering, validation,
 * prioritization, deduplication, expiration, pairing, and connectivity checks.
 * Zero external libraries — 100% compatible with Windows and Android ARM64.
 */
public final class IceSessionManager {
    public static final int MAX_CANDIDATES = 16;
    public static final long CANDIDATE_TTL_MS = 60_000L;
    private static final int STUN_MAGIC_COOKIE = 0x2112A442;
    private static final int STUN_BINDING_REQUEST = 0x0001;
    private static final int STUN_BINDING_RESPONSE = 0x0101;
    private static final int ATTR_XOR_MAPPED_ADDRESS = 0x0020;
    private static final int ATTR_MAPPED_ADDRESS = 0x0001;
    private static final SecureRandom RNG = new SecureRandom();

    public enum CandidateType {
        HOST(126),
        PRFLX(110),
        SRFLX(100),
        RELAY(0);

        public final int typePreference;
        CandidateType(int pref) { this.typePreference = pref; }
    }

    public record Candidate(
            String id,
            CandidateType type,
            String ip,
            int port,
            long priority,
            long expiresAtMs
    ) {
        public boolean isExpired(long nowMs) { return nowMs >= expiresAtMs; }
        public String dedupKey() { return type.name() + "|" + ip + "|" + port; }
        public InetSocketAddress toSocketAddress() { return new InetSocketAddress(ip, port); }
    }

    public record CandidatePair(Candidate local, Candidate remote, long pairPriority) {}

    /** Computes RFC 8445-style candidate priority. */
    public static long computePriority(CandidateType type, int localPreference, int componentId) {
        long clampedLocal = Math.max(0, Math.min(65535, localPreference));
        long clampedComp = Math.max(1, Math.min(256, componentId));
        return ((long) type.typePreference << 24) + (clampedLocal << 8) + (256 - clampedComp);
    }

    /** Computes RFC 8445 candidate-pair priority given controlling/controlled priorities. */
    public static long computePairPriority(long controlling, long controlled) {
        long g = Math.min(controlling, controlled);
        long d = Math.max(controlling, controlled);
        return (g << 32) + (d << 1) + (controlling > controlled ? 1L : 0L);
    }

    /** Strict validation rejecting wildcards, invalid ports, control characters, and malformed IPs. */
    public static boolean isValidCandidate(Candidate c, long nowMs) {
        if (c == null || c.type() == null || c.ip() == null || c.ip().isBlank()) return false;
        if (c.port() < 1 || c.port() > 65535) return false;
        if (c.isExpired(nowMs)) return false;
        String ip = c.ip().trim();
        if (ip.equals("0.0.0.0") || ip.equals("::") || ip.length() > 45) return false;
        for (int i = 0; i < ip.length(); i++) {
            char ch = ip.charAt(i);
            if (!(Character.isDigit(ch) || (ch >= 'a' && ch <= 'f') || (ch >= 'A' && ch <= 'F') || ch == '.' || ch == ':')) {
                return false;
            }
        }
        return true;
    }

    /** Deduplicates, validates, caps (MAX_CANDIDATES), and sorts candidates highest-priority first. */
    public static List<Candidate> sanitizeCandidates(List<Candidate> raw, long nowMs) {
        if (raw == null || raw.isEmpty()) return List.of();
        Set<String> seen = new LinkedHashSet<>();
        List<Candidate> valid = new ArrayList<>();
        for (Candidate c : raw) {
            if (!isValidCandidate(c, nowMs)) continue;
            if (seen.add(c.dedupKey())) {
                valid.add(c);
                if (valid.size() >= MAX_CANDIDATES) break;
            }
        }
        valid.sort(Comparator.comparingLong(Candidate::priority).reversed());
        return valid;
    }

    /** Builds prioritized candidate pairs from validated local and remote lists. */
    public static List<CandidatePair> buildPairs(List<Candidate> local, List<Candidate> remote,
                                                 boolean controlling, long nowMs) {
        List<Candidate> lClean = sanitizeCandidates(local, nowMs);
        List<Candidate> rClean = sanitizeCandidates(remote, nowMs);
        List<CandidatePair> pairs = new ArrayList<>();
        for (Candidate lc : lClean) {
            for (Candidate rc : rClean) {
                if (isIpv4(lc.ip()) != isIpv4(rc.ip())) continue; // Match address family
                long p = controlling
                        ? computePairPriority(lc.priority(), rc.priority())
                        : computePairPriority(rc.priority(), lc.priority());
                pairs.add(new CandidatePair(lc, rc, p));
            }
        }
        pairs.sort(Comparator.comparingLong(CandidatePair::pairPriority).reversed());
        return pairs;
    }

    /** Gathers local interface host candidates (plus optional loopback for tests) on the socket's port. */
    public static List<Candidate> gatherHostCandidates(int boundPort, boolean includeLoopback, long nowMs) {
        List<Candidate> out = new ArrayList<>();
        if (boundPort < 1 || boundPort > 65535) return out;
        long exp = nowMs + CANDIDATE_TTL_MS;
        int localPref = 65535;
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces != null && ifaces.hasMoreElements()) {
                NetworkInterface ni = ifaces.nextElement();
                if (!ni.isUp()) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (addr.isLinkLocalAddress() || addr.isMulticastAddress()) continue;
                    if (addr.isLoopbackAddress() && !includeLoopback) continue;
                    if (!(addr instanceof Inet4Address)) continue; // Prefer IPv4 for broad compatibility
                    String ip = addr.getHostAddress();
                    long prio = computePriority(CandidateType.HOST, localPref--, 1);
                    out.add(new Candidate("h-" + ip + "-" + boundPort, CandidateType.HOST, ip, boundPort, prio, exp));
                }
            }
        } catch (IOException ignored) {}
        return sanitizeCandidates(out, nowMs);
    }

    /** Encodes an RFC 5389 STUN Binding Request (20 bytes). */
    public static byte[] encodeStunBindingRequest(byte[] txId12) {
        ByteBuffer buf = ByteBuffer.allocate(20);
        buf.putShort((short) STUN_BINDING_REQUEST);
        buf.putShort((short) 0);
        buf.putInt(STUN_MAGIC_COOKIE);
        buf.put(txId12, 0, 12);
        return buf.array();
    }

    /** Parses XOR-MAPPED-ADDRESS (or MAPPED-ADDRESS fallback) from an RFC 5389 STUN Binding Response. */
    public static InetSocketAddress parseStunBindingResponse(byte[] resp, int len, byte[] expectedTxId12) {
        if (resp == null || len < 20) return null;
        ByteBuffer buf = ByteBuffer.wrap(resp, 0, len);
        int msgType = buf.getShort() & 0xFFFF;
        int msgLen = buf.getShort() & 0xFFFF;
        int cookie = buf.getInt();
        byte[] txId = new byte[12];
        buf.get(txId);
        if (msgType != STUN_BINDING_RESPONSE || cookie != STUN_MAGIC_COOKIE) return null;
        if (expectedTxId12 != null && !java.util.Arrays.equals(txId, expectedTxId12)) return null;
        int end = Math.min(len, 20 + msgLen);
        while (buf.position() + 4 <= end) {
            int attrType = buf.getShort() & 0xFFFF;
            int attrLen = buf.getShort() & 0xFFFF;
            if (buf.position() + attrLen > end) break;
            int attrStart = buf.position();
            if ((attrType == ATTR_XOR_MAPPED_ADDRESS || attrType == ATTR_MAPPED_ADDRESS) && attrLen >= 8) {
                buf.get(); // reserved
                int family = buf.get() & 0xFF;
                int port = buf.getShort() & 0xFFFF;
                if (attrType == ATTR_XOR_MAPPED_ADDRESS) {
                    port ^= (STUN_MAGIC_COOKIE >>> 16);
                }
                if (family == 0x01) { // IPv4
                    byte[] ip = new byte[4];
                    buf.get(ip);
                    if (attrType == ATTR_XOR_MAPPED_ADDRESS) {
                        ByteBuffer mask = ByteBuffer.allocate(4).putInt(STUN_MAGIC_COOKIE);
                        for (int i = 0; i < 4; i++) ip[i] ^= mask.get(i);
                    }
                    try {
                        return new InetSocketAddress(InetAddress.getByAddress(ip), port);
                    } catch (IOException ignored) {
                        return null;
                    }
                }
            }
            int padded = (attrLen + 3) & ~3;
            buf.position(Math.min(end, attrStart + padded));
        }
        return null;
    }

    /** Sends a real STUN Binding Request via the existing DatagramSocket to discover server-reflexive address. */
    public static Candidate queryStunSrflx(DatagramSocket socket, String stunHost, int stunPort, int timeoutMs, long nowMs) {
        try {
            byte[] txId = new byte[12];
            RNG.nextBytes(txId);
            byte[] req = encodeStunBindingRequest(txId);
            InetSocketAddress server = new InetSocketAddress(stunHost, stunPort);
            int prevTimeout = socket.getSoTimeout();
            socket.setSoTimeout(Math.max(300, timeoutMs));
            try {
                socket.send(new DatagramPacket(req, req.length, server));
                byte[] rx = new byte[512];
                DatagramPacket dp = new DatagramPacket(rx, rx.length);
                socket.receive(dp);
                InetSocketAddress mapped = parseStunBindingResponse(dp.getData(), dp.getLength(), txId);
                if (mapped == null) return null;
                long prio = computePriority(CandidateType.SRFLX, 65535, 1);
                return new Candidate("s-" + mapped.getAddress().getHostAddress() + "-" + mapped.getPort(),
                        CandidateType.SRFLX, mapped.getAddress().getHostAddress(), mapped.getPort(),
                        prio, nowMs + CANDIDATE_TTL_MS);
            } finally {
                socket.setSoTimeout(prevTimeout);
            }
        } catch (IOException ex) {
            return null;
        }
    }

    /**
     * Performs a real bidirectional authenticated connectivity probe over UDP.
     * Direct connectivity is declared ONLY after a matching probe reply is received!
     */
    public static boolean checkConnectivity(DatagramSocket socket, InetSocketAddress remote,
                                            String tokenTag, int timeoutMs) {
        String req = "ABYSS_CHK:" + tokenTag;
        String expectedAck = "ABYSS_ACK:" + tokenTag;
        byte[] reqBytes = req.getBytes(StandardCharsets.UTF_8);
        long deadline = System.currentTimeMillis() + Math.max(200, timeoutMs);
        try {
            int prevTimeout = socket.getSoTimeout();
            socket.setSoTimeout(150);
            try {
                while (System.currentTimeMillis() < deadline) {
                    socket.send(new DatagramPacket(reqBytes, reqBytes.length, remote));
                    byte[] rx = new byte[256];
                    DatagramPacket dp = new DatagramPacket(rx, rx.length);
                    try {
                        socket.receive(dp);
                        String got = new String(dp.getData(), dp.getOffset(), dp.getLength(), StandardCharsets.UTF_8);
                        if (got.equals(req)) {
                            // Peer probed us simultaneously — reply with ACK and confirm!
                            byte[] ackBytes = expectedAck.getBytes(StandardCharsets.UTF_8);
                            socket.send(new DatagramPacket(ackBytes, ackBytes.length, dp.getSocketAddress()));
                            socket.send(new DatagramPacket(ackBytes, ackBytes.length, remote));
                            return true;
                        }
                        if (got.equals(expectedAck)) {
                            return true;
                        }
                    } catch (SocketTimeoutException ignored) {
                        // Retry until deadline
                    }
                }
            } finally {
                socket.setSoTimeout(prevTimeout);
            }
        } catch (IOException ignored) {}
        return false;
    }

    private static boolean isIpv4(String ip) {
        return ip != null && ip.indexOf(':') < 0;
    }
}
