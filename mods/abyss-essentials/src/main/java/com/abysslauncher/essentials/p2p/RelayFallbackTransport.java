package com.abysslauncher.essentials.p2p;

import com.abysslauncher.essentials.connection.ConnectionProvider;
import com.abysslauncher.essentials.connection.RelayConnectionProvider;

/**
 * Fallback transport adapter preserving the existing Go TLS TCP mux relay
 * (RelayConnectionProvider) without modifying or deleting working relay code.
 */
public final class RelayFallbackTransport {
    private final ConnectionProvider relayProvider;
    private volatile boolean active = false;

    public RelayFallbackTransport() {
        this(new RelayConnectionProvider());
    }

    public RelayFallbackTransport(ConnectionProvider relayProvider) {
        this.relayProvider = relayProvider;
    }

    public boolean isActive() { return active && relayProvider.isActive(); }

    public ConnectionProvider.HostEndpoint startHost(int localLanPort, ConnectionProvider.RelayCredentials creds) throws Exception {
        if (creds == null || !creds.isUsableForHost()) {
            throw new IllegalArgumentException("Relay host credentials are missing or invalid.");
        }
        ConnectionProvider.HostEndpoint ep = relayProvider.startHost(localLanPort, creds);
        active = true;
        return ep;
    }

    public ConnectionProvider.GuestEndpoint startGuest(ConnectionProvider.RelayCredentials creds) throws Exception {
        if (creds == null || !creds.isUsableForGuest()) {
            throw new IllegalArgumentException("Relay guest credentials are missing or invalid.");
        }
        ConnectionProvider.GuestEndpoint ep = relayProvider.startGuest(creds);
        active = true;
        return ep;
    }

    public void stop() {
        active = false;
        relayProvider.stop();
    }
}
