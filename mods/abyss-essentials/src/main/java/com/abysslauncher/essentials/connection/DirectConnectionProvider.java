package com.abysslauncher.essentials.connection;

import com.abysslauncher.essentials.net.AddressValidator;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Checks direct TCP reachability for local LAN or explicitly reachable direct addresses.
 * Never attempts router UPnP or automatic port-forwarding hacks.
 */
public final class DirectConnectionProvider implements ConnectionProvider {
    private static final int PROBE_TIMEOUT_MS = 1_500;
    private volatile boolean active;
    private volatile String status = "Idle";

    @Override
    public String name() { return "DirectTCP"; }

    @Override
    public boolean isActive() { return active; }

    @Override
    public String statusMessage() { return status; }

    @Override
    public HostEndpoint startHost(int localLanPort, RelayCredentials credentials) throws IOException {
        if (localLanPort <= 0 || localLanPort > 65535) {
            throw new IOException("Invalid local LAN port.");
        }
        // Verify local integrated server port is genuinely listening.
        if (!probe("127.0.0.1", localLanPort, PROBE_TIMEOUT_MS)) {
            throw new IOException("Local Minecraft LAN server is not listening on port " + localLanPort + ".");
        }
        // Direct internet hosting only works when a caller explicitly probes a reachable public address.
        if (credentials != null && credentials.relayHost() != null && !credentials.relayHost().isBlank()) {
            throw new IOException("Relay credentials present; prefer relay when direct internet path is unverified.");
        }
        active = true;
        status = "Local LAN listening on port " + localLanPort;
        return new HostEndpoint(name(), "direct", "127.0.0.1:" + localLanPort, false);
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
        return new GuestEndpoint(name(), info.normalized(), credentials.guestPort(), false);
    }

    @Override
    public void stop() {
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
