package com.abysslauncher.essentials.connection;

import static org.junit.jupiter.api.Assertions.*;

import com.abysslauncher.essentials.connection.WorldShareStateMachine.State;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

final class WorldShareStateMachineTest {
    @Test
    void hostLifecycleAndAll13StatesValidateProperly() {
        assertEquals(13, State.values().length);
        WorldShareStateMachine sm = new WorldShareStateMachine(3, 100L, 500L);
        List<State> seen = new ArrayList<>();
        sm.addListener((from, to, snap) -> seen.add(to));

        assertTrue(sm.tryBeginHostSession("Inspecting world"));
        assertFalse(sm.tryBeginHostSession("Duplicate host attempt must fail"));
        assertTrue(sm.transition(State.AUTHENTICATING, "Checking session"));
        assertTrue(sm.transition(State.REQUESTING_RELAY, "Probing relay"));
        assertTrue(sm.transition(State.ALLOCATING_SESSION, "Creating session"));
        sm.setSessionId("sess-123");
        assertTrue(sm.transition(State.CONNECTING, "Opening TLS tunnel"));
        assertTrue(sm.transition(State.HOSTING, "Hosting live"));
        assertEquals("sess-123", sm.snapshot().sessionId());
        assertFalse(sm.transition(State.JOINING, "HOSTING cannot jump directly to JOINING"));
        assertTrue(sm.cancel());
        assertEquals(State.DISCONNECTED, sm.state());
        assertEquals("", sm.snapshot().sessionId());
        assertTrue(seen.contains(State.HOSTING));
        assertTrue(seen.contains(State.STOPPING));
    }

    @Test
    void guestDuplicateGuardReconnectBackoffAndTimeoutWork() {
        WorldShareStateMachine sm = new WorldShareStateMachine(2, 100L, 250L);
        assertTrue(sm.tryBeginGuestJoin("Validating invite"));
        assertFalse(sm.tryBeginGuestJoin("Duplicate join rejected"));
        assertTrue(sm.transition(State.CONNECTING, "Connecting"));
        assertTrue(sm.hasTimedOut(500L, sm.snapshot().lastTransitionAtMs() + 1_000L));
        assertTrue(sm.transition(State.CONNECTED, "In world"));
        assertTrue(sm.transition(State.RECONNECTING, "Dropped"));

        long d1 = sm.nextReconnectDelayMs();
        long d2 = sm.nextReconnectDelayMs();
        long d3 = sm.nextReconnectDelayMs();
        assertTrue(d1 >= 100L && d1 <= 250L);
        assertTrue(d2 >= 100L && d2 <= 250L);
        assertEquals(-1L, d3, "Reconnect must cap after maxRetries");

        assertTrue(sm.fail("RECONNECT_EXHAUSTED", "Could not reconnect."));
        assertEquals(State.FAILED, sm.state());
        assertEquals("RECONNECT_EXHAUSTED", sm.snapshot().errorCode());
        assertEquals("01:05", WorldShareStateMachine.formatDuration(65_000L));
        assertEquals("1:01:01", WorldShareStateMachine.formatDuration(3_661_000L));
    }
}
