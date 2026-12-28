package com.abysslauncher.essentials.social;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class SocialRealtimeClientTest {
    @Test
    void parsesSseEventBlocksAndDeduplicatesByLastEventId() {
        SocialRealtimeClient client = new SocialRealtimeClient();
        String json = "{\"id\":42,\"type\":\"message_created\",\"ts\":1766853000000,\"data\":{\"message\":{\"id\":\"m1\"}}}";
        var evt = client.parseEventBlock("42", "message_created", json);
        assertNotNull(evt);
        assertEquals(42L, evt.id());
        assertEquals("message_created", evt.type());
        assertEquals(42L, client.lastEventId());

        // Duplicate and older event IDs MUST be rejected
        assertNull(client.parseEventBlock("42", "message_created", json));
        String older = "{\"id\":41,\"type\":\"message_created\",\"ts\":1766853000000,\"data\":{}}";
        assertNull(client.parseEventBlock("41", "message_created", older));

        // Malformed payload rejected cleanly without throwing
        assertNull(client.parseEventBlock("43", "message_created", "{not json"));
    }

    @Test
    void reportsAdaptiveFallbackPollInterval() {
        SocialRealtimeClient client = new SocialRealtimeClient();
        assertEquals(SocialRealtimeClient.State.DISCONNECTED, client.state());
        assertEquals(18_000L, client.recommendedPollIntervalMs());
    }
}
