package com.abysslauncher.essentials.connection;

import com.abysslauncher.essentials.net.AddressValidator;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Provides both:
 * 1. Local LAN TCP reachability verification (startHost / startGuest — preserves existing LAN multiplayer).
 * 2. Real RFC 5389 STUN discovery, coordinated UDP hole punching, and AES-256-GCM encrypted
 *    peer-to-peer tunneling via NatTraversalEngine (startP2pHost / startP2pGuest).
 *
 * Never treats a basic TCP probe as NAT traversal and never reports P2P connectivity
 * until the mutual encrypted HELLO -> WELCOME -> ACK handshake completes end-to-end.
 */
public final class DirectConnectionProvider implements ConnectionProvider {
    private static final int PROBE_TIMEOUT_MS = 1_500;
    private volatile boolean active;
    private volatile String status = "Idle";
    private volatile NatTraversalEngine.PeerSession activeP2pSession;
    private volatile StunClient.NatDiagnostics lastNatDiagnostics;
    private volatile Runnable onUnexpectedDisconnect;

    @Override
    public String name() { return "DirectP2P"; }

    @Override
    public boolean isActive() {
        NatTraversalEngine.PeerSession p2p = activeP2pSession;
        return active && (p2p == null || p2p.isActive());
    }

    @Override
    public String statusMessage() { return status; }

    public StunClient.NatDiagnostics lastNatDiagnostics() { return lastNatDiagnostics; }

    public void setOnUnexpectedDisconnect(Runnable callback) {
        this.onUnexpectedDisconnect = callback;
    }

    @Override
    public HostEndpoint startHost(int localLanPort, RelayCredentials credentials) throws IOException {
        if (localLanPort <= 0 || localLanPort > 65535) {
            throw new IOException("Invalid local LAN port.");
        }
        // Verify local integrated server port is genuinely listening.
        if (!probe("127.0.0.1", localLanPort, PROBE_TIMEOUT_MS)) {
            throw new IOException("Local Minecraft LAN server is not listening on port " + localLanPort + ".");
        }
        // Direct internet hosting requires verified P2P NAT traversal (startP2pHost) or relay fallback.
        if (credentials != null && credentials.relayHost() != null && !credentials.relayHost().isBlank()) {
            throw new IOException("Relay credentials present; prefer relay when direct internet path is unverified.");
        }
        active = true;
        status = "Local LAN listening on port " + localLanPort;
        return new HostEndpoint("DirectTCP", "direct", "127.0.0.1:" + localLanPort, false);
    }

    /**
     * Real internet P2P host: verifies local LAN server is listening, runs STUN NAT diagnostics,
     * exchanges ICE candidates via existing signaling APIs, punches UDP pinhole, and verifies
     * mutual encrypted peer communication before returning HostEndpoint.
     */
    public HostEndpoint startP2pHost(
            int localLanPort,
            NatTraversalEngine.P2pSessionConfig cfg,
            NatTraversalEngine.SignalTransport signal
    ) throws IOException {
        if (localLanPort <= 0 || localLanPort > 65535) {
            throw new IOException("Invalid local LAN port.");
        }
        if (!probe("127.0.0.1", localLanPort, PROBE_TIMEOUT_MS)) {
            throw new IOException("Local Minecraft LAN server is not listening on port " + localLanPort + ".");
        }
        stop();
        status = "Gathering STUN/ICE candidates...";
        NatTraversalEngine.PeerSession session = NatTraversalEngine.establishHost(localLanPort, cfg, signal);
        this.activeP2pSession = session;
        this.lastNatDiagnostics = session.handshake().natDiagnostics();
        this.active = true;
        session.setOnDisconnect(() -> {
            this.active = false;
            this.status = "P2P peer disconnected.";
            Runnable cb = this.onUnexpectedDisconnect;
            if (cb != null) cb.run();
        });
        String peerLabel = session.handshake().peerAddress().getAddress().getHostAddress()
                + ":" + session.handshake().peerAddress().getPort();
        this.status = "P2P Direct (" + peerLabel + ", " + session.handshake().handshakeRttMs() + "ms)";
        return new HostEndpoint(name(), "p2p-stun", peerLabel, false);
    }

    @Override
    public GuestEndpoint startGuest(RelayCredentials credentials) throws IOException {
        if (credentials == null || credentials.relayHost() == null || credentials.guestPort() <= 0) {
            throw new IOException("Direct address missing.");
        }
        String candidate = credentials.relayHost() + ":" + credentials.guestPort();
        AddressValidator.AddressInfo info = AddressValidator.analyze(candidate);
        if (!info.valid()) {
            throw new IOException(info.error());
        }
        if (!probe(credentials.relayHost(), credentials.guestPort(), PROBE_TIMEOUT_MS)) {
            throw new IOException("Direct TCP connection unreachable.");
        }
        active = true;
        status = "Direct connection reachable: " + info.normalized();
        return new GuestEndpoint("DirectTCP", info.normalized(), credentials.guestPort(), false);
    }

    /**
     * Real internet P2P guest: runs STUN NAT diagnostics, exchanges ICE candidates via existing
     * signaling APIs, performs coordinated UDP hole punching + mutual encrypted handshake, and
     * exposes a local loopback TCP port for Minecraft's ConnectScreen.
     */
    public GuestEndpoint startP2pGuest(
            NatTraversalEngine.P2pSessionConfig cfg,
            NatTraversalEngine.SignalTransport signal
    ) throws IOException {
        stop();
        status = "Gathering STUN/ICE candidates...";
        NatTraversalEngine.PeerSession session = NatTraversalEngine.establishGuest(cfg, signal);
        InetSocketAddress loopback;
        try {
            loopback = session.startGuestBridge();
        } catch (IOException ex) {
            session.close();
            throw ex;
        }
        this.activeP2pSession = session;
        this.lastNatDiagnostics = session.handshake().natDiagnostics();
        this.active = true;
        session.setOnDisconnect(() -> {
            this.active = false;
            this.status = "P2P host disconnected.";
            Runnable cb = this.onUnexpectedDisconnect;
            if (cb != null) cb.run();
        });
        String connectAddr = loopback.getAddress().getHostAddress() + ":" + loopback.getPort();
        this.status = "P2P Direct (" + session.handshake().handshakeRttMs() + "ms)";
        return new GuestEndpoint(name(), connectAddr, loopback.getPort(), false);
    }

    @Override
    public void stop() {
        NatTraversalEngine.PeerSession p2p = this.activeP2pSession;
        this.activeP2pSession = null;
        if (p2p != null) {
            p2p.setOnDisconnect(null);
            p2p.close();
        }
        active = false;
        status = "Stopped";
    }

    public static boolean probe(String host, int port, int timeoutMs) {
        if (host == null || host.isBlank() || port <= 0 || port > 65535) return false;
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), Math.max(200, timeoutMs));
            return true;
        } catch (IOException ex) {
            return false;
        }
    }
}
