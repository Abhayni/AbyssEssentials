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
    public static final List<StunServer> DEFAULT_STUN_SERVERS = List.of(
            new StunServer("stun.cloudflare.com", 3478),
            new StunServer("stun.l.google.com", 19302),
            new StunServer("stun1.l.google.com", 19302)
    );
    private static final int STUN_MAGIC_COOKIE = 0x2112A442;
    private static final int STUN_BINDING_REQUEST = 0x0001;
    private static final int STUN_BINDING_RESPONSE = 0x0101;
    private static final int ATTR_XOR_MAPPED_ADDRESS = 0x0020;
    private static final int ATTR_MAPPED_ADDRESS = 0x0001;
    private static final SecureRandom RNG = new SecureRandom();

    public record StunServer(String host, int port) {}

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
                    if (addr instanceof java.net.Inet6Address v6 && !includeLoopback) {
                        byte[] bytes = v6.getAddress();
                        if ((bytes[0] & 0xFE) == 0xFC) continue; // Skip unique-local (ULA) for public P2P
                    }
                    if (!(addr instanceof Inet4Address) && !(addr instanceof java.net.Inet6Address)) continue;
                    String ip = addr.getHostAddress();
                    int zoneIdx = ip.indexOf('%');
                    if (zoneIdx >= 0) ip = ip.substring(0, zoneIdx);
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

    public static final String PROBE_VERSION = "v1";
    public static final long MAX_PROBE_SKEW_MS = 30_000L;
    public static final int PROBE_NONCE_BYTES = 16;
    private static final int MAX_PROBE_FRAME_BYTES = 256;
    private static final int MAX_PROBE_REPLAY_ENTRIES = 512;

    public record VerifiedProbe(String kind, long tsMs, String nonceB64) {}

    /**
     * Derives a dedicated 32-byte HMAC-SHA256 probe key from the backend-issued sessionKey,
     * sessionId, and ticketJti. Never uses a hardcoded client secret.
     */
    public static byte[] deriveProbeKey(byte[] sessionKey, String sessionId, String ticketJti) {
        if (sessionKey == null || sessionKey.length < PeerIdentityVerifier.MIN_KEY_BYTES) {
            throw new IllegalArgumentException("Session key must be at least " + PeerIdentityVerifier.MIN_KEY_BYTES + " bytes.");
        }
        if (sessionId == null || sessionId.isBlank() || ticketJti == null || ticketJti.isBlank()) {
            throw new IllegalArgumentException("sessionId and ticketJti are required for probe key derivation.");
        }
        String mat = "abyss-ice-probe-key-v1|" + sessionId + "|" + ticketJti;
        return PeerIdentityVerifier.hmacSha256(sessionKey, mat.getBytes(StandardCharsets.UTF_8));
    }

    /** Creates a bounded synchronized LRU nonce set for probe replay prevention. */
    public static Set<String> newProbeReplayCache() {
        return java.util.Collections.newSetFromMap(java.util.Collections.synchronizedMap(
                new java.util.LinkedHashMap<>(64, 0.75f, true) {
                    @Override
                    protected boolean removeEldestEntry(java.util.Map.Entry<String, Boolean> eldest) {
                        return size() > MAX_PROBE_REPLAY_ENTRIES;
                    }
                }
        ));
    }

    /**
     * Encodes an HMAC-SHA256 authenticated ICE probe frame:
     * {@code v1|<CHK|ACK>|<tsMs>|<nonceB64>|<hmacB64>}.
     */
    public static byte[] encodeProbeFrame(byte[] probeKey, String sessionId, String ticketJti,
                                          String kind, long tsMs, byte[] nonce) {
        if (probeKey == null || probeKey.length < PeerIdentityVerifier.MIN_KEY_BYTES) {
            throw new IllegalArgumentException("Probe key must be at least " + PeerIdentityVerifier.MIN_KEY_BYTES + " bytes.");
        }
        if (!"CHK".equals(kind) && !"ACK".equals(kind)) {
            throw new IllegalArgumentException("Probe kind must be CHK or ACK.");
        }
        if (nonce == null || nonce.length < 12) {
            throw new IllegalArgumentException("Probe nonce must be at least 12 bytes.");
        }
        String nonceB64 = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(nonce);
        String body = PROBE_VERSION + "|" + kind + "|" + tsMs + "|" + nonceB64;
        String signInput = body + "|" + sessionId + "|" + ticketJti;
        byte[] mac = PeerIdentityVerifier.hmacSha256(probeKey, signInput.getBytes(StandardCharsets.UTF_8));
        String macB64 = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(mac);
        return (body + "|" + macB64).getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Verifies an authenticated ICE probe frame in constant time: checks version, kind,
     * timestamp skew (±30s), nonce format, HMAC-SHA256 signature, and replay cache.
     * Records the nonce ONLY after signature and freshness succeed.
     */
    public static VerifiedProbe verifyProbeFrame(byte[] probeKey, String sessionId, String ticketJti,
                                                 byte[] raw, int offset, int length,
                                                 long nowMs, Set<String> replayCache) {
        if (probeKey == null || probeKey.length < PeerIdentityVerifier.MIN_KEY_BYTES) return null;
        if (sessionId == null || sessionId.isBlank() || ticketJti == null || ticketJti.isBlank()) return null;
        if (raw == null || length <= 0 || length > MAX_PROBE_FRAME_BYTES) return null;
        if (offset < 0 || offset + length > raw.length) return null;

        String text = new String(raw, offset, length, StandardCharsets.UTF_8);
        String[] parts = text.split("\\|", -1);
        if (parts.length != 5) return null;
        if (!PROBE_VERSION.equals(parts[0])) return null;
        String kind = parts[1];
        if (!"CHK".equals(kind) && !"ACK".equals(kind)) return null;

        long tsMs;
        try {
            tsMs = Long.parseLong(parts[2]);
        } catch (NumberFormatException ex) {
            return null;
        }
        if (Math.abs(nowMs - tsMs) > MAX_PROBE_SKEW_MS) return null;

        String nonceB64 = parts[3];
        String macB64 = parts[4];
        byte[] nonceBytes;
        byte[] gotMac;
        try {
            nonceBytes = java.util.Base64.getUrlDecoder().decode(nonceB64);
            gotMac = java.util.Base64.getUrlDecoder().decode(macB64);
        } catch (IllegalArgumentException ex) {
            return null;
        }
        if (nonceBytes.length < 12 || gotMac.length != 32) return null;
        // Reject non-canonical trailing padding-bit mutations in Base64URL strings.
        String canonNonce = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(nonceBytes);
        String canonMac = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(gotMac);
        if (!canonNonce.equals(nonceB64) || !canonMac.equals(macB64)) return null;

        String signInput = PROBE_VERSION + "|" + kind + "|" + tsMs + "|" + nonceB64 + "|" + sessionId + "|" + ticketJti;
        byte[] expectedMac = PeerIdentityVerifier.hmacSha256(probeKey, signInput.getBytes(StandardCharsets.UTF_8));
        if (!java.security.MessageDigest.isEqual(expectedMac, gotMac)) return null;

        if (replayCache != null) {
            String key = kind + ":" + nonceB64;
            if (!replayCache.add(key)) {
                return null; // Replay detected!
            }
        }
        return new VerifiedProbe(kind, tsMs, nonceB64);
    }

    /** Queries the free STUN server list in order and returns the first valid server-reflexive candidate. */
    public static Candidate queryAnyStunSrflx(DatagramSocket socket, List<StunServer> servers, int timeoutMs, long nowMs) {
        List<StunServer> list = (servers == null || servers.isEmpty()) ? DEFAULT_STUN_SERVERS : servers;
        for (StunServer s : list) {
            Candidate c = queryStunSrflx(socket, s.host(), s.port(), timeoutMs, nowMs);
            if (c != null) return c;
        }
        return null;
    }

    public enum NatBehavior {
        UNKNOWN,
        STUN_UNREACHABLE,
        ENDPOINT_INDEPENDENT,
        /**
         * Suspected endpoint-dependent mapping (RFC 4787 ADM or APDM/Symmetric NAT).
         * Two-server STUN port comparison alone cannot distinguish ADM from true Symmetric NAT
         * without RFC 5780 CHANGE-REQUEST support or actual peer-to-peer probe results.
         */
        ENDPOINT_DEPENDENT_OR_SYMMETRIC
    }

    /**
     * Classifies NAT mapping behavior from three same-socket STUN samples:
     *   a1 = server A first query, a2 = server A repeat query (filters transient port churn),
     *   b  = independent server B query.
     */
    public static NatBehavior classifyNatBehaviorFromSamples(Candidate a1, Candidate a2, Candidate b) {
        if (a1 == null && a2 == null && b == null) return NatBehavior.STUN_UNREACHABLE;
        if (a1 == null || b == null) return NatBehavior.UNKNOWN;
        // If even the SAME STUN server returns unstable mappings, classify conservatively as unknown.
        if (a2 != null && (a1.port() != a2.port() || !a1.ip().equals(a2.ip()))) {
            return NatBehavior.UNKNOWN;
        }
        if (a1.port() != b.port() || !a1.ip().equals(b.ip())) {
            return NatBehavior.ENDPOINT_DEPENDENT_OR_SYMMETRIC;
        }
        return NatBehavior.ENDPOINT_INDEPENDENT;
    }

    /**
     * Probes NAT mapping behavior over a single UDP socket using two independent STUN servers
     * plus a repeat query on the first server to avoid false positives from transient churn.
     * Note: real reachability is ALWAYS determined by authenticated ICE peer probes, not STUN alone.
     */
    public static NatBehavior detectNatBehavior(DatagramSocket socket, int timeoutMs) {
        if (DEFAULT_STUN_SERVERS.size() < 2) return NatBehavior.UNKNOWN;
        long now = System.currentTimeMillis();
        StunServer first = DEFAULT_STUN_SERVERS.get(0);
        StunServer second = DEFAULT_STUN_SERVERS.size() > 2 ? DEFAULT_STUN_SERVERS.get(2) : DEFAULT_STUN_SERVERS.get(1);
        Candidate a1 = queryStunSrflx(socket, first.host(), first.port(), timeoutMs, now);
        Candidate a2 = a1 != null ? queryStunSrflx(socket, first.host(), first.port(), timeoutMs, now) : null;
        Candidate b = queryStunSrflx(socket, second.host(), second.port(), timeoutMs, now);
        return classifyNatBehaviorFromSamples(a1, a2, b);
    }

    /**
     * Convenience wrapper returning true only for suspected endpoint-dependent mapping (not conclusive
     * Symmetric NAT — actual peer ICE probes remain the authoritative connectivity check).
     */
    public static boolean detectSymmetricNat(DatagramSocket socket, int timeoutMs) {
        return detectNatBehavior(socket, timeoutMs) == NatBehavior.ENDPOINT_DEPENDENT_OR_SYMMETRIC;
    }

    /**
     * Performs a real bidirectional HMAC-SHA256 authenticated connectivity probe over UDP with
     * per-packet CSPRNG nonces, ±30s timestamp freshness checks, constant-time MAC verification,
     * and bounded replay protection. Direct connectivity is declared ONLY after a verified reply.
     */
    public static boolean checkConnectivity(DatagramSocket socket, InetSocketAddress remote,
                                            byte[] sessionKey, String sessionId, String ticketJti,
                                            int timeoutMs) {
        byte[] probeKey = deriveProbeKey(sessionKey, sessionId, ticketJti);
        Set<String> replayCache = newProbeReplayCache();
        long deadline = System.currentTimeMillis() + Math.max(200, timeoutMs);
        try {
            int prevTimeout = socket.getSoTimeout();
            socket.setSoTimeout(150);
            try {
                while (System.currentTimeMillis() < deadline) {
                    long now = System.currentTimeMillis();
                    byte[] chkNonce = new byte[PROBE_NONCE_BYTES];
                    RNG.nextBytes(chkNonce);
                    byte[] reqBytes = encodeProbeFrame(probeKey, sessionId, ticketJti, "CHK", now, chkNonce);
                    socket.send(new DatagramPacket(reqBytes, reqBytes.length, remote));

                    byte[] rx = new byte[MAX_PROBE_FRAME_BYTES + 16];
                    DatagramPacket dp = new DatagramPacket(rx, rx.length);
                    try {
                        socket.receive(dp);
                        long rxNow = System.currentTimeMillis();
                        VerifiedProbe vp = verifyProbeFrame(probeKey, sessionId, ticketJti,
                                dp.getData(), dp.getOffset(), dp.getLength(), rxNow, replayCache);
                        if (vp == null) {
                            continue; // Drop unauthenticated, expired, malformed, or replayed probe.
                        }
                        if ("CHK".equals(vp.kind())) {
                            byte[] ackNonce = new byte[PROBE_NONCE_BYTES];
                            RNG.nextBytes(ackNonce);
                            byte[] ackBytes = encodeProbeFrame(probeKey, sessionId, ticketJti, "ACK", rxNow, ackNonce);
                            socket.send(new DatagramPacket(ackBytes, ackBytes.length, dp.getSocketAddress()));
                            socket.send(new DatagramPacket(ackBytes, ackBytes.length, remote));
                            return true;
                        }
                        if ("ACK".equals(vp.kind())) {
                            return true;
                        }
                    } catch (SocketTimeoutException ignored) {
                        // Retry until deadline with fresh nonce & timestamp
                    }
                }
            } finally {
                socket.setSoTimeout(prevTimeout);
                java.util.Arrays.fill(probeKey, (byte) 0);
            }
        } catch (IOException ignored) {
            java.util.Arrays.fill(probeKey, (byte) 0);
        }
        return false;
    }

    /**
     * Performs a bidirectional HMAC-SHA256 authenticated connectivity probe through an allocated
     * {@link TurnRelayClient}. Sends ACK twice on receiving CHK to minimize asymmetric handshake loss.
     */
    public static boolean checkConnectivityOverTurn(TurnRelayClient turn, InetSocketAddress peerAddr,
                                                    byte[] sessionKey, String sessionId, String ticketJti,
                                                    int timeoutMs) {
        if (turn == null || !turn.isOpen() || peerAddr == null) return false;
        byte[] probeKey = deriveProbeKey(sessionKey, sessionId, ticketJti);
        Set<String> replayCache = newProbeReplayCache();
        long deadline = System.currentTimeMillis() + Math.max(400, timeoutMs);
        try {
            while (System.currentTimeMillis() < deadline && turn.isOpen()) {
                long now = System.currentTimeMillis();
                byte[] chkNonce = new byte[PROBE_NONCE_BYTES];
                RNG.nextBytes(chkNonce);
                byte[] reqBytes = encodeProbeFrame(probeKey, sessionId, ticketJti, "CHK", now, chkNonce);
                turn.sendToPeer(peerAddr, reqBytes, 0, reqBytes.length);

                long stepEnd = Math.min(deadline, System.currentTimeMillis() + 220L);
                while (System.currentTimeMillis() < stepEnd && turn.isOpen()) {
                    TurnRelayClient.InboundPacket pkt = turn.receiveFromPeer(110);
                    if (pkt == null || pkt.data() == null || pkt.data().length == 0) continue;
                    long rxNow = System.currentTimeMillis();
                    VerifiedProbe vp = verifyProbeFrame(probeKey, sessionId, ticketJti,
                            pkt.data(), 0, pkt.data().length, rxNow, replayCache);
                    if (vp == null) continue;
                    if ("CHK".equals(vp.kind())) {
                        InetSocketAddress replyTo = pkt.from() != null ? pkt.from() : peerAddr;
                        for (int i = 0; i < 2; i++) {
                            byte[] ackNonce = new byte[PROBE_NONCE_BYTES];
                            RNG.nextBytes(ackNonce);
                            byte[] ackBytes = encodeProbeFrame(probeKey, sessionId, ticketJti, "ACK", rxNow, ackNonce);
                            turn.sendToPeer(replyTo, ackBytes, 0, ackBytes.length);
                        }
                        return true;
                    }
                    if ("ACK".equals(vp.kind())) {
                        return true;
                    }
                }
            }
        } catch (IOException ignored) {
            return false;
        } finally {
            java.util.Arrays.fill(probeKey, (byte) 0);
        }
        return false;
    }

    private static boolean isIpv4(String ip) {
        return ip != null && ip.indexOf(':') < 0;
    }
}
