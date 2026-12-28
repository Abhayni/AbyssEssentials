package com.abysslauncher.essentials.connection;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Pure-JVM centralized lifecycle state machine for Abyss World Sharing (Phase 9).
 *
 * Guarantees:
 * - Enforces explicit valid transitions across all 13 lifecycle states.
 * - Prevents duplicate host session creation and duplicate guest join requests.
 * - Supports cancellation, timeout failure, bounded exponential backoff with jitter, and cleanup.
 * - Thread-safe for background network workers and Minecraft client UI reads.
 */
public final class WorldShareStateMachine {
    public enum State {
        IDLE,
        PREPARING,
        AUTHENTICATING,
        REQUESTING_RELAY,
        ALLOCATING_SESSION,
        CONNECTING,
        HOSTING,
        JOINING,
        CONNECTED,
        RECONNECTING,
        STOPPING,
        DISCONNECTED,
        FAILED
    }

    public record Snapshot(
            State state,
            String sessionId,
            String detail,
            String errorCode,
            String errorMessage,
            int reconnectAttempt,
            long sessionStartedAtMs,
            long lastTransitionAtMs
    ) {
        public long durationMs(long nowMs) {
            if (sessionStartedAtMs <= 0L) return 0L;
            return Math.max(0L, nowMs - sessionStartedAtMs);
        }
    }

    @FunctionalInterface
    public interface StateListener {
        void onTransition(State from, State to, Snapshot snapshot);
    }

    private static final Map<State, Set<State>> TRANSITIONS = buildTransitions();

    public static final int DEFAULT_MAX_RETRIES = 5;
    public static final long DEFAULT_BASE_BACKOFF_MS = 1_000L;
    public static final long DEFAULT_MAX_BACKOFF_MS = 20_000L;

    private final List<StateListener> listeners = new CopyOnWriteArrayList<>();
    private final int maxRetries;
    private final long baseBackoffMs;
    private final long maxBackoffMs;

    private State state = State.IDLE;
    private String sessionId = "";
    private String detail = "";
    private String errorCode = "";
    private String errorMessage = "";
    private int reconnectAttempt;
    private long sessionStartedAtMs;
    private long lastTransitionAtMs = System.currentTimeMillis();

    public WorldShareStateMachine() {
        this(DEFAULT_MAX_RETRIES, DEFAULT_BASE_BACKOFF_MS, DEFAULT_MAX_BACKOFF_MS);
    }

    public WorldShareStateMachine(int maxRetries, long baseBackoffMs, long maxBackoffMs) {
        this.maxRetries = Math.max(1, maxRetries);
        this.baseBackoffMs = Math.max(100L, baseBackoffMs);
        this.maxBackoffMs = Math.max(this.baseBackoffMs, maxBackoffMs);
    }

    private static Map<State, Set<State>> buildTransitions() {
        EnumMap<State, Set<State>> map = new EnumMap<>(State.class);
        map.put(State.IDLE, EnumSet.of(State.PREPARING, State.AUTHENTICATING, State.JOINING, State.STOPPING, State.FAILED));
        map.put(State.PREPARING, EnumSet.of(State.AUTHENTICATING, State.STOPPING, State.DISCONNECTED, State.FAILED, State.IDLE));
        map.put(State.AUTHENTICATING, EnumSet.of(State.REQUESTING_RELAY, State.JOINING, State.STOPPING, State.DISCONNECTED, State.FAILED));
        map.put(State.REQUESTING_RELAY, EnumSet.of(State.ALLOCATING_SESSION, State.CONNECTING, State.STOPPING, State.DISCONNECTED, State.FAILED));
        map.put(State.ALLOCATING_SESSION, EnumSet.of(State.CONNECTING, State.HOSTING, State.STOPPING, State.DISCONNECTED, State.FAILED));
        map.put(State.CONNECTING, EnumSet.of(State.HOSTING, State.CONNECTED, State.RECONNECTING, State.STOPPING, State.DISCONNECTED, State.FAILED));
        map.put(State.HOSTING, EnumSet.of(State.RECONNECTING, State.STOPPING, State.DISCONNECTED, State.FAILED));
        map.put(State.JOINING, EnumSet.of(State.AUTHENTICATING, State.CONNECTING, State.CONNECTED, State.RECONNECTING, State.STOPPING, State.DISCONNECTED, State.FAILED));
        map.put(State.CONNECTED, EnumSet.of(State.RECONNECTING, State.STOPPING, State.DISCONNECTED, State.FAILED));
        map.put(State.RECONNECTING, EnumSet.of(State.AUTHENTICATING, State.CONNECTING, State.HOSTING, State.CONNECTED, State.STOPPING, State.DISCONNECTED, State.FAILED));
        map.put(State.STOPPING, EnumSet.of(State.DISCONNECTED, State.IDLE, State.FAILED));
        map.put(State.DISCONNECTED, EnumSet.of(State.IDLE, State.PREPARING, State.AUTHENTICATING, State.JOINING));
        map.put(State.FAILED, EnumSet.of(State.IDLE, State.PREPARING, State.AUTHENTICATING, State.JOINING, State.STOPPING, State.DISCONNECTED));
        return Collections.unmodifiableMap(map);
    }

    public static boolean isTransitionAllowed(State from, State to) {
        if (from == null || to == null) return false;
        Set<State> allowed = TRANSITIONS.get(from);
        return allowed != null && allowed.contains(to);
    }

    public void addListener(StateListener listener) {
        if (listener != null) listeners.add(listener);
    }

    public void removeListener(StateListener listener) {
        if (listener != null) listeners.remove(listener);
    }

    public synchronized State state() {
        return state;
    }

    public synchronized Snapshot snapshot() {
        return new Snapshot(state, sessionId, detail, errorCode, errorMessage, reconnectAttempt, sessionStartedAtMs, lastTransitionAtMs);
    }

    public synchronized boolean isActiveHostFlow() {
        return state == State.PREPARING
                || state == State.AUTHENTICATING
                || state == State.REQUESTING_RELAY
                || state == State.ALLOCATING_SESSION
                || state == State.CONNECTING
                || state == State.HOSTING
                || state == State.RECONNECTING;
    }

    public synchronized boolean isActiveGuestFlow() {
        return state == State.JOINING
                || state == State.CONNECTING
                || state == State.CONNECTED
                || state == State.RECONNECTING;
    }

    public synchronized boolean tryBeginHostSession(String detailText) {
        if (isActiveHostFlow()) return false;
        if (state == State.FAILED || state == State.DISCONNECTED) {
            forceReset();
        }
        return transition(State.PREPARING, detailText);
    }

    public synchronized boolean tryBeginGuestJoin(String detailText) {
        if (isActiveGuestFlow() || state == State.HOSTING) return false;
        if (state == State.FAILED || state == State.DISCONNECTED) {
            forceReset();
        }
        return transition(State.JOINING, detailText);
    }

    public synchronized void setSessionId(String sid) {
        this.sessionId = sid == null ? "" : sid.trim();
    }

    public synchronized boolean transition(State target, String detailText) {
        if (target == null) return false;
        if (target == state) {
            this.detail = detailText == null ? "" : detailText;
            return true;
        }
        if (!isTransitionAllowed(state, target)) {
            return false;
        }
        State prev = state;
        long now = System.currentTimeMillis();
        state = target;
        detail = detailText == null ? "" : detailText;
        lastTransitionAtMs = now;

        if (target == State.HOSTING || target == State.CONNECTED) {
            reconnectAttempt = 0;
            errorCode = "";
            errorMessage = "";
            if (sessionStartedAtMs == 0L) sessionStartedAtMs = now;
        } else if (target == State.IDLE || target == State.DISCONNECTED) {
            sessionId = "";
            sessionStartedAtMs = 0L;
            reconnectAttempt = 0;
            if (target == State.IDLE) {
                errorCode = "";
                errorMessage = "";
            }
        }
        Snapshot snap = snapshot();
        notifyListeners(prev, target, snap);
        return true;
    }

    public synchronized boolean fail(String code, String message) {
        if (state == State.FAILED) {
            this.errorCode = safe(code);
            this.errorMessage = safe(message);
            return true;
        }
        if (!isTransitionAllowed(state, State.FAILED)) {
            return false;
        }
        State prev = state;
        state = State.FAILED;
        errorCode = safe(code);
        errorMessage = safe(message);
        detail = errorMessage;
        lastTransitionAtMs = System.currentTimeMillis();
        Snapshot snap = snapshot();
        notifyListeners(prev, State.FAILED, snap);
        return true;
    }

    public synchronized boolean cancel() {
        if (state == State.IDLE || state == State.DISCONNECTED) return true;
        if (state == State.STOPPING) return transition(State.DISCONNECTED, "Cancelled");
        if (isTransitionAllowed(state, State.STOPPING)) {
            transition(State.STOPPING, "Cancelling...");
            return transition(State.DISCONNECTED, "Cancelled");
        }
        return false;
    }

    public synchronized void forceReset() {
        State prev = state;
        state = State.IDLE;
        sessionId = "";
        detail = "";
        errorCode = "";
        errorMessage = "";
        reconnectAttempt = 0;
        sessionStartedAtMs = 0L;
        lastTransitionAtMs = System.currentTimeMillis();
        if (prev != State.IDLE) {
            notifyListeners(prev, State.IDLE, snapshot());
        }
    }

    /** Records a reconnect attempt and returns bounded exponential backoff with jitter, or -1 if exhausted. */
    public synchronized long nextReconnectDelayMs() {
        if (reconnectAttempt >= maxRetries) {
            return -1L;
        }
        int exp = Math.min(reconnectAttempt, 6);
        reconnectAttempt++;
        long raw = Math.min(maxBackoffMs, baseBackoffMs * (1L << exp));
        long jitter = Math.max(50L, raw / 4L);
        return Math.min(maxBackoffMs, raw + ThreadLocalRandom.current().nextLong(jitter));
    }

    public synchronized boolean hasTimedOut(long timeoutMs, long nowMs) {
        if (timeoutMs <= 0L) return false;
        if (state == State.IDLE || state == State.HOSTING || state == State.CONNECTED || state == State.DISCONNECTED || state == State.FAILED) {
            return false;
        }
        return (nowMs - lastTransitionAtMs) >= timeoutMs;
    }

    public static String formatDuration(long durationMs) {
        long totalSec = Math.max(0L, durationMs / 1000L);
        long hours = totalSec / 3600L;
        long mins = (totalSec % 3600L) / 60L;
        long secs = totalSec % 60L;
        if (hours > 0L) return String.format("%d:%02d:%02d", hours, mins, secs);
        return String.format("%02d:%02d", mins, secs);
    }

    private void notifyListeners(State from, State to, Snapshot snap) {
        for (StateListener l : listeners) {
            try {
                l.onTransition(from, to, snap);
            } catch (RuntimeException ignored) {
                // Keep state machine resilient against UI listener exceptions.
            }
        }
    }

    private static String safe(String s) {
        return s == null ? "" : s.trim();
    }
}
