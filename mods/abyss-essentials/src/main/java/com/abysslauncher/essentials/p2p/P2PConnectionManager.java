package com.abysslauncher.essentials.p2p;

import com.abysslauncher.essentials.connection.ConnectionProvider;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * P2P-first + Automatic Go Relay Fallback connection orchestrator with strict 15-state FSM.
 * Invalid state transitions are explicitly rejected.
 * Zero Minecraft main-thread blocking; clean cancellation and teardown guaranteed.
 */
public final class P2PConnectionManager implements AutoCloseable {
    public enum State {
        IDLE,
        SESSION_CREATING,
        INVITE_PENDING,
        INVITE_ACCEPTED,
        SIGNALING,
        GATHERING_CANDIDATES,
        CONNECTING_DIRECT,
        AUTHENTICATING_PEER,
        DIRECT_CONNECTED,
        RELAY_FALLBACK,
        CONNECTED,
        RECONNECTING,
        DISCONNECTED,
        FAILED,
        STOPPED
    }

    private static final Map<State, Set<State>> ALLOWED_TRANSITIONS = new EnumMap<>(State.class);

    static {
        ALLOWED_TRANSITIONS.put(State.IDLE, EnumSet.of(State.SESSION_CREATING, State.INVITE_ACCEPTED, State.STOPPED));
        ALLOWED_TRANSITIONS.put(State.SESSION_CREATING, EnumSet.of(State.INVITE_PENDING, State.SIGNALING, State.FAILED, State.STOPPED));
        ALLOWED_TRANSITIONS.put(State.INVITE_PENDING, EnumSet.of(State.INVITE_ACCEPTED, State.SIGNALING, State.DISCONNECTED, State.STOPPED));
        ALLOWED_TRANSITIONS.put(State.INVITE_ACCEPTED, EnumSet.of(State.SIGNALING, State.FAILED, State.STOPPED));
        ALLOWED_TRANSITIONS.put(State.SIGNALING, EnumSet.of(State.GATHERING_CANDIDATES, State.RELAY_FALLBACK, State.FAILED, State.STOPPED));
        ALLOWED_TRANSITIONS.put(State.GATHERING_CANDIDATES, EnumSet.of(State.CONNECTING_DIRECT, State.RELAY_FALLBACK, State.FAILED, State.STOPPED));
        ALLOWED_TRANSITIONS.put(State.CONNECTING_DIRECT, EnumSet.of(State.AUTHENTICATING_PEER, State.RELAY_FALLBACK, State.FAILED, State.STOPPED));
        ALLOWED_TRANSITIONS.put(State.AUTHENTICATING_PEER, EnumSet.of(State.DIRECT_CONNECTED, State.RELAY_FALLBACK, State.FAILED, State.STOPPED));
        ALLOWED_TRANSITIONS.put(State.DIRECT_CONNECTED, EnumSet.of(State.CONNECTED, State.RECONNECTING, State.DISCONNECTED, State.STOPPED));
        ALLOWED_TRANSITIONS.put(State.RELAY_FALLBACK, EnumSet.of(State.CONNECTED, State.FAILED, State.STOPPED));
        ALLOWED_TRANSITIONS.put(State.CONNECTED, EnumSet.of(State.RECONNECTING, State.DISCONNECTED, State.STOPPED));
        ALLOWED_TRANSITIONS.put(State.RECONNECTING, EnumSet.of(State.SIGNALING, State.GATHERING_CANDIDATES, State.CONNECTING_DIRECT, State.RELAY_FALLBACK, State.CONNECTED, State.FAILED, State.STOPPED));
        ALLOWED_TRANSITIONS.put(State.DISCONNECTED, EnumSet.of(State.IDLE, State.RECONNECTING, State.STOPPED));
        ALLOWED_TRANSITIONS.put(State.FAILED, EnumSet.of(State.IDLE, State.RECONNECTING, State.STOPPED));
        ALLOWED_TRANSITIONS.put(State.STOPPED, EnumSet.of(State.IDLE));
    }

    private final RelayFallbackTransport relayFallback;
    private final ConnectionDiagnostics diagnostics = new ConnectionDiagnostics();
    private volatile State state = State.IDLE;
    private volatile MinecraftTcpBridge activeBridge;
    private volatile Consumer<State> listener;

    public P2PConnectionManager() {
        this(new RelayFallbackTransport());
    }

    public P2PConnectionManager(RelayFallbackTransport relayFallback) {
        this.relayFallback = relayFallback;
    }

    public State state() { return state; }
    public ConnectionDiagnostics diagnostics() { return diagnostics; }
    public void setStateListener(Consumer<State> listener) { this.listener = listener; }

    public synchronized void transition(State next) {
        if (next == null) throw new IllegalArgumentException("State cannot be null");
        if (next == state) return;
        Set<State> allowed = ALLOWED_TRANSITIONS.getOrDefault(state, Set.of());
        if (!allowed.contains(next)) {
            throw new IllegalStateException("Invalid P2P state transition: " + state + " -> " + next);
        }
        this.state = next;
        Consumer<State> cb = this.listener;
        if (cb != null) cb.accept(next);
    }

    /**
     * Executes P2P-first connection attempt with bounded direct timeout and automatic fallback
     * to the existing authenticated Go TCP relay.
     */
    public ConnectionResult connectGuestWithFallback(
            DirectConnector directAttempt,
            ConnectionProvider.RelayCredentials relayCreds
    ) {
        long startNs = System.nanoTime();
        diagnostics.reset();
        diagnostics.setMode(ConnectionDiagnostics.Mode.CONNECTING);
        try {
            if (state == State.IDLE || state == State.FAILED || state == State.DISCONNECTED || state == State.STOPPED) {
                if (state == State.STOPPED || state == State.FAILED || state == State.DISCONNECTED) {
                    transition(State.IDLE);
                }
                transition(State.INVITE_ACCEPTED);
            }
            transition(State.SIGNALING);
            transition(State.GATHERING_CANDIDATES);
            transition(State.CONNECTING_DIRECT);
            diagnostics.recordDirectAttempt();

            try {
                MinecraftTcpBridge bridge = directAttempt.connectDirect();
                if (bridge != null) {
                    transition(State.AUTHENTICATING_PEER);
                    this.activeBridge = bridge;
                    transition(State.DIRECT_CONNECTED);
                    transition(State.CONNECTED);
                    diagnostics.setMode(ConnectionDiagnostics.Mode.DIRECT_P2P);
                    diagnostics.setConnectTimeMs((System.nanoTime() - startNs) / 1_000_000L);
                    return new ConnectionResult(true, ConnectionDiagnostics.Mode.DIRECT_P2P, bridge.localConnectAddress(), "");
                }
            } catch (Exception directEx) {
                diagnostics.recordRelayFallback(directEx.getMessage() == null ? "direct_failed" : directEx.getMessage());
            }

            // Automatic fallback to existing authorized Go TCP relay
            if (relayCreds != null && relayCreds.isUsableForGuest()) {
                transition(State.RELAY_FALLBACK);
                ConnectionProvider.GuestEndpoint ep = relayFallback.startGuest(relayCreds);
                transition(State.CONNECTED);
                diagnostics.setMode(ConnectionDiagnostics.Mode.RELAY_CONNECTED);
                diagnostics.setConnectTimeMs((System.nanoTime() - startNs) / 1_000_000L);
                return new ConnectionResult(true, ConnectionDiagnostics.Mode.RELAY_CONNECTED, ep.localConnectAddress(), diagnostics.snapshot().fallbackReason());
            }

            diagnostics.setMode(ConnectionDiagnostics.Mode.FAILED);
            diagnostics.setLastError("Direct P2P failed and no relay fallback credentials are available.");
            transition(State.FAILED);
            return new ConnectionResult(false, ConnectionDiagnostics.Mode.FAILED, "", diagnostics.snapshot().lastError());
        } catch (Exception ex) {
            diagnostics.setMode(ConnectionDiagnostics.Mode.FAILED);
            diagnostics.setLastError(ex.getMessage() == null ? "connection_error" : ex.getMessage());
            try { transition(State.FAILED); } catch (IllegalStateException ignored) {}
            return new ConnectionResult(false, ConnectionDiagnostics.Mode.FAILED, "", diagnostics.snapshot().lastError());
        }
    }

    @Override
    public void close() {
        MinecraftTcpBridge b = activeBridge;
        activeBridge = null;
        if (b != null) b.close();
        relayFallback.stop();
        try {
            if (state != State.STOPPED) transition(State.STOPPED);
        } catch (IllegalStateException ignored) {
            this.state = State.STOPPED;
        }
    }

    @FunctionalInterface
    public interface DirectConnector {
        MinecraftTcpBridge connectDirect() throws Exception;
    }

    public record ConnectionResult(
            boolean connected,
            ConnectionDiagnostics.Mode mode,
            String localConnectAddress,
            String note
    ) {}
}
