package com.abysslauncher.essentials.connection;

/**
 * Orchestrates automatic world hosting and guest joining across modular ConnectionProviders:
 * tries DirectConnectionProvider when appropriate, automatically falls back to RelayConnectionProvider
 * when relay credentials are available, monitors connection health/network changes, and ensures
 * full resource and credential cleanup on stop().
 */
public final class AbyssConnectionManager {
    private final ConnectionProvider directProvider;
    private final ConnectionProvider relayProvider;
    private final ConnectionHealthMonitor healthMonitor = new ConnectionHealthMonitor();
    private final ConnectionSessionManager sessionManager = new ConnectionSessionManager();
    private volatile ConnectionProvider activeProvider;

    public AbyssConnectionManager() {
        this(new DirectConnectionProvider(), new RelayConnectionProvider());
    }

    public AbyssConnectionManager(ConnectionProvider directProvider, ConnectionProvider relayProvider) {
        this.directProvider = directProvider;
        this.relayProvider = relayProvider;
    }

    public ConnectionSessionManager session() { return sessionManager; }
    public ConnectionHealthMonitor health() { return healthMonitor; }
    public PlatformSupport.Platform platform() { return PlatformSupport.detect(); }

    public void setOnUnexpectedDisconnect(Runnable callback) {
        if (relayProvider instanceof RelayConnectionProvider r) {
            r.setOnUnexpectedDisconnect(callback);
        }
    }

    public ConnectionProvider.HostEndpoint startHost(int localLanPort, ConnectionProvider.RelayCredentials relayCreds,
                                                     Runnable onHeartbeatTick, Runnable onNetworkSwitch) throws Exception {
        stop();
        // Attempt direct check first when no relay credentials are provided.
        if (relayCreds == null || !relayCreds.isUsableForHost()) {
            sessionManager.transition(ConnectionSessionManager.Phase.CONNECTING_DIRECT, "Checking local LAN port...");
            try {
                ConnectionProvider.HostEndpoint ep = directProvider.startHost(localLanPort, null);
                activeProvider = directProvider;
                sessionManager.setHostSession("local-" + localLanPort, directProvider.name(), ep.publicAddress(), localLanPort, false, null);
                sessionManager.transition(ConnectionSessionManager.Phase.HOSTING_DIRECT, ep.publicAddress());
                healthMonitor.start(15, onHeartbeatTick, onNetworkSwitch);
                return ep;
            } catch (Exception ex) {
                sessionManager.fail(ex.getMessage());
                throw ex;
            }
        }

        // Relay-backed internet hosting (no port-forwarding or raw IP exposure).
        sessionManager.transition(ConnectionSessionManager.Phase.CONNECTING_RELAY, "Connecting to Abyss Relay...");
        try {
            ConnectionProvider.HostEndpoint ep = relayProvider.startHost(localLanPort, relayCreds);
            activeProvider = relayProvider;
            sessionManager.setHostSession(relayCreds.sessionId(), relayProvider.name(), ep.publicAddress(), localLanPort, true, relayCreds);
            sessionManager.transition(ConnectionSessionManager.Phase.HOSTING_RELAY, "Relay Active (" + ep.publicAddress() + ")");
            healthMonitor.recordSuccess();
            healthMonitor.start(15, onHeartbeatTick, () -> {
                sessionManager.transition(ConnectionSessionManager.Phase.RECONNECTING, "Network change detected");
                if (onNetworkSwitch != null) onNetworkSwitch.run();
            });
            return ep;
        } catch (Exception ex) {
            healthMonitor.recordFailureAndBackoffMs();
            sessionManager.fail("Relay unavailable: " + ex.getMessage());
            throw ex;
        }
    }

    public ConnectionProvider.GuestEndpoint startGuest(ConnectionProvider.RelayCredentials creds) throws Exception {
        stop();
        if (creds == null) {
            sessionManager.fail("Missing connection details.");
            throw new IllegalArgumentException("Missing connection details.");
        }
        sessionManager.transition(ConnectionSessionManager.Phase.JOINING, "Validating connection...");
        // Try direct TCP if no relay token is attached.
        if (creds.token() == null || creds.token().isBlank()) {
            try {
                ConnectionProvider.GuestEndpoint ep = directProvider.startGuest(creds);
                activeProvider = directProvider;
                sessionManager.setGuestSession(creds.sessionId(), directProvider.name(), ep.localConnectAddress(), false, null);
                sessionManager.transition(ConnectionSessionManager.Phase.CONNECTED, ep.localConnectAddress());
                return ep;
            } catch (Exception ex) {
                sessionManager.fail(ex.getMessage());
                throw ex;
            }
        }
        // Authenticated relay guest proxy.
        try {
            ConnectionProvider.GuestEndpoint ep = relayProvider.startGuest(creds);
            activeProvider = relayProvider;
            sessionManager.setGuestSession(creds.sessionId(), relayProvider.name(), ep.localConnectAddress(), true, creds);
            sessionManager.transition(ConnectionSessionManager.Phase.CONNECTED, "Connected via Abyss Relay");
            healthMonitor.recordSuccess();
            return ep;
        } catch (Exception ex) {
            healthMonitor.recordFailureAndBackoffMs();
            sessionManager.fail("Could not connect to relay: " + ex.getMessage());
            throw ex;
        }
    }

    public void kickStream(int streamId) {
        ConnectionProvider current = activeProvider;
        if (current != null) current.kickStream(streamId);
    }

    public void stop() {
        healthMonitor.stop();
        ConnectionProvider current = activeProvider;
        activeProvider = null;
        if (current != null) {
            try { current.stop(); } catch (RuntimeException ignored) {}
        }
        sessionManager.clear();
    }
}
