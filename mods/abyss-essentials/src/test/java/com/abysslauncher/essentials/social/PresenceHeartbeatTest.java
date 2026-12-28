package com.abysslauncher.essentials.social;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class PresenceHeartbeatTest {
    @Test
    void rateLimitsUnchangedStatusAndAllowsChangeAfterMinimumInterval() {
        PresenceHeartbeat hb = new PresenceHeartbeat();
        long t0 = 100_000L;
        assertTrue(hb.shouldSend("online", "1.21.4", t0));
        hb.markSent("online", "1.21.4", t0);

        // Unchanged status suppressed until HEARTBEAT_INTERVAL_MS (30s)
        assertFalse(hb.shouldSend("online", "1.21.4", t0 + 10_000L));
        assertTrue(hb.shouldSend("online", "1.21.4", t0 + PresenceHeartbeat.HEARTBEAT_INTERVAL_MS));

        // Status change suppressed within MIN_CHANGE_INTERVAL_MS (3s), allowed after
        assertFalse(hb.shouldSend("in_minecraft", "1.21.4", t0 + 1_000L));
        assertTrue(hb.shouldSend("in_minecraft", "1.21.4", t0 + PresenceHeartbeat.MIN_CHANGE_INTERVAL_MS));

        hb.reset();
        assertTrue(hb.shouldSend("in_minecraft", "1.21.4", t0 + 1_000L));
    }
}
