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
        if (directProvider instanceof DirectConnectionProvider d) {
            d.setOnUnexpectedDisconnect(callback);
        }
    }

    /**
     * Phase 4 automatic host flow:
     * 1. Attempts real STUN + UDP hole-punched P2P (bounded timeout) when P2P config is provided.
     * 2. Only reports HOSTING_DIRECT once mutual encrypted peer communication is verified.
     * 3. On P2P failure, automatically falls back to RelayConnectionProvider if valid relay creds exist.
     * 4. Terminates cleanly and reports accurate error if both fail.
     */
    public ConnectionProvider.HostEndpoint startHostAuto(
            int localLanPort,
            NatTraversalEngine.P2pSessionConfig p2pConfig,
            NatTraversalEngine.SignalTransport signal,
            ConnectionProvider.RelayCredentials relayCreds,
            Runnable onHeartbeatTick,
            Runnable onNetworkSwitch
    ) throws Exception {
        stop();
        String directErr = null;
        if (p2pConfig != null && directProvider instanceof DirectConnectionProvider dp) {
            sessionManager.transition(ConnectionSessionManager.Phase.CONNECTING_DIRECT, "Attempting P2P NAT traversal...");
            try {
                ConnectionProvider.HostEndpoint ep = dp.startP2pHost(localLanPort, p2pConfig, signal);
                activeProvider = dp;
                sessionManager.setHostSession(p2pConfig.sessionId(), dp.name(), ep.publicAddress(), localLanPort, false, null);
                sessionManager.transition(ConnectionSessionManager.Phase.HOSTING_DIRECT, dp.statusMessage());
                healthMonitor.recordSuccess();
                healthMonitor.start(15, onHeartbeatTick, () -> {
                    sessionManager.transition(ConnectionSessionManager.Phase.RECONNECTING, "Network change detected");
                    if (onNetworkSwitch != null) onNetworkSwitch.run();
                });
                return ep;
            } catch (Exception ex) {
                directErr = ex.getMessage();
                healthMonitor.recordFailureAndBackoffMs();
                dp.stop();
            }
        }
        if (relayCreds != null && relayCreds.isUsableForHost()) {
            sessionManager.transition(ConnectionSessionManager.Phase.CONNECTING_RELAY,
                    directErr != null ? "Direct P2P failed; falling back to Abyss Relay..." : "Connecting to Abyss Relay...");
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
            } catch (Exception relayEx) {
                stop();
                String msg = directErr != null
                        ? "Direct P2P failed (" + directErr + ") and Relay fallback failed (" + relayEx.getMessage() + ")."
                        : "Relay unavailable: " + relayEx.getMessage();
                sessionManager.fail(msg);
                throw new Exception(msg, relayEx);
            }
        }
        stop();
        String msg = directErr != null
                ? "Direct P2P failed (" + directErr + ") and no relay fallback is available."
                : "No valid P2P ticket or relay credentials provided.";
        sessionManager.fail(msg);
        throw new Exception(msg);
    }

    /**
     * Phase 4 automatic guest flow:
     * 1. Attempts real STUN + UDP hole-punched P2P (bounded timeout) when P2P config is provided.
     * 2. Validates actual bidirectional encrypted communication before exposing local loopback.
     * 3. Automatically falls back to RelayConnectionProvider if direct P2P fails and relay creds exist.
     */
    public ConnectionProvider.GuestEndpoint startGuestAuto(
            NatTraversalEngine.P2pSessionConfig p2pConfig,
            NatTraversalEngine.SignalTransport signal,
            ConnectionProvider.RelayCredentials relayCreds
    ) throws Exception {
        stop();
        String directErr = null;
        if (p2pConfig != null && directProvider instanceof DirectConnectionProvider dp) {
            sessionManager.transition(ConnectionSessionManager.Phase.CONNECTING_DIRECT, "Attempting direct P2P connection...");
            try {
                ConnectionProvider.GuestEndpoint ep = dp.startP2pGuest(p2pConfig, signal);
                activeProvider = dp;
                sessionManager.setGuestSession(p2pConfig.sessionId(), dp.name(), ep.localConnectAddress(), false, null);
                sessionManager.transition(ConnectionSessionManager.Phase.CONNECTED, dp.statusMessage());
                healthMonitor.recordSuccess();
                return ep;
            } catch (Exception ex) {
                directErr = ex.getMessage();
                healthMonitor.recordFailureAndBackoffMs();
                dp.stop();
            }
        }
        if (relayCreds != null && relayCreds.isUsableForGuest()) {
            sessionManager.transition(ConnectionSessionManager.Phase.CONNECTING_RELAY,
                    directErr != null ? "Direct P2P failed; falling back to Abyss Relay..." : "Connecting to Abyss Relay...");
            try {
                ConnectionProvider.GuestEndpoint ep = relayProvider.startGuest(relayCreds);
                activeProvider = relayProvider;
                sessionManager.setGuestSession(relayCreds.sessionId(), relayProvider.name(), ep.localConnectAddress(), true, relayCreds);
                sessionManager.transition(ConnectionSessionManager.Phase.CONNECTED, "Connected via Abyss Relay");
                healthMonitor.recordSuccess();
                return ep;
            } catch (Exception relayEx) {
                stop();
                String msg = directErr != null
                        ? "Direct P2P failed (" + directErr + ") and Relay fallback failed (" + relayEx.getMessage() + ")."
                        : "Could not connect to relay: " + relayEx.getMessage();
                sessionManager.fail(msg);
                throw new Exception(msg, relayEx);
            }
        }
        stop();
        String msg = directErr != null
                ? "Direct P2P failed (" + directErr + ") and no relay fallback is available."
                : "No valid P2P ticket or relay credentials provided.";
        sessionManager.fail(msg);
        throw new Exception(msg);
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
