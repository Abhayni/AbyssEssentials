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
    public static final int MAX_FREE_P2P_PLAYERS = HostP2PMultiplexer.MAX_TOTAL_PLAYERS;
    public static final String NO_FREE_RELAY_MESSAGE =
            "Direct connection unavailable. No free relay fallback is configured.";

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

            ConnectionDiagnostics.FailureReason directFailure = ConnectionDiagnostics.FailureReason.PROBE_TIMEOUT;
            try {
                MinecraftTcpBridge bridge = directAttempt.connectDirect();
                if (bridge != null) {
                    this.activeBridge = bridge;
                    if (diagnostics.mode() == ConnectionDiagnostics.Mode.RELAY_CONNECTED) {
                        transition(State.RELAY_FALLBACK);
                        transition(State.CONNECTED);
                        diagnostics.setFailureReason(ConnectionDiagnostics.FailureReason.NONE);
                        diagnostics.setConnectTimeMs((System.nanoTime() - startNs) / 1_000_000L);
                        return new ConnectionResult(true, ConnectionDiagnostics.Mode.RELAY_CONNECTED,
                                bridge.localConnectAddress(), diagnostics.snapshot().fallbackReason());
                    }
                    transition(State.AUTHENTICATING_PEER);
                    transition(State.DIRECT_CONNECTED);
                    transition(State.CONNECTED);
                    diagnostics.setMode(ConnectionDiagnostics.Mode.DIRECT_P2P);
                    diagnostics.setFailureReason(ConnectionDiagnostics.FailureReason.NONE);
                    diagnostics.setConnectTimeMs((System.nanoTime() - startNs) / 1_000_000L);
                    return new ConnectionResult(true, ConnectionDiagnostics.Mode.DIRECT_P2P, bridge.localConnectAddress(), "");
                }
                directFailure = ConnectionDiagnostics.FailureReason.NO_CANDIDATES;
                diagnostics.recordRelayFallback("direct_unavailable");
            } catch (Exception directEx) {
                directFailure = classifyFailure(directEx);
                diagnostics.recordRelayFallback(directEx.getMessage() == null ? "direct_failed" : directEx.getMessage());
            }

            // Automatic fallback to existing authorized Go TCP relay
            if (relayCreds != null && relayCreds.isUsableForGuest()) {
                transition(State.RELAY_FALLBACK);
                ConnectionProvider.GuestEndpoint ep = relayFallback.startGuest(relayCreds);
                transition(State.CONNECTED);
                diagnostics.setMode(ConnectionDiagnostics.Mode.RELAY_CONNECTED);
                diagnostics.setFailureReason(ConnectionDiagnostics.FailureReason.NONE);
                diagnostics.setConnectTimeMs((System.nanoTime() - startNs) / 1_000_000L);
                return new ConnectionResult(true, ConnectionDiagnostics.Mode.RELAY_CONNECTED, ep.localConnectAddress(), diagnostics.snapshot().fallbackReason());
            }

            diagnostics.setMode(ConnectionDiagnostics.Mode.FAILED);
            diagnostics.setFailureReason(directFailure == ConnectionDiagnostics.FailureReason.NONE
                    ? ConnectionDiagnostics.FailureReason.RELAY_NOT_CONFIGURED : directFailure);
            diagnostics.setLastError(NO_FREE_RELAY_MESSAGE);
            transition(State.FAILED);
            return new ConnectionResult(false, ConnectionDiagnostics.Mode.FAILED, "", NO_FREE_RELAY_MESSAGE);
        } catch (Exception ex) {
            diagnostics.setMode(ConnectionDiagnostics.Mode.FAILED);
            diagnostics.setFailureReason(classifyFailure(ex));
            diagnostics.setLastError(ex.getMessage() == null ? "connection_error" : ex.getMessage());
            try { transition(State.FAILED); } catch (IllegalStateException ignored) {}
            return new ConnectionResult(false, ConnectionDiagnostics.Mode.FAILED, "", diagnostics.snapshot().lastError());
        }
    }

    public static ConnectionDiagnostics.FailureReason classifyFailure(Throwable ex) {
        String msg = ex == null || ex.getMessage() == null ? "" : ex.getMessage().toLowerCase(java.util.Locale.ROOT);
        if (msg.contains("symmetric")) return ConnectionDiagnostics.FailureReason.SYMMETRIC_NAT;
        if (msg.contains("no_candidate") || msg.contains("no candidate") || msg.contains("no_peer")) {
            return ConnectionDiagnostics.FailureReason.NO_CANDIDATES;
        }
        if (msg.contains("ticket") || msg.contains("invalid_key") || msg.contains("hmac") || msg.contains("replay") || msg.contains("auth")) {
            return ConnectionDiagnostics.FailureReason.TICKET_INVALID;
        }
        if (msg.contains("timeout") || msg.contains("probe")) return ConnectionDiagnostics.FailureReason.PROBE_TIMEOUT;
        return ConnectionDiagnostics.FailureReason.RELAY_NOT_CONFIGURED;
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
