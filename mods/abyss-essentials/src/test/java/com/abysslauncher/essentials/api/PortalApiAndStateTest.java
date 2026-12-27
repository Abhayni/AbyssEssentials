package com.abysslauncher.essentials.api;

import static org.junit.jupiter.api.Assertions.*;

import com.abysslauncher.essentials.world.WorldHostingState;
import com.google.gson.JsonParser;
import java.net.URI;
import org.junit.jupiter.api.Test;

class PortalApiAndStateTest {

    @Test
    void validatesHttpsSameHostApiPaths() {
        URI base = URI.create("https://abyss-launcher.cloud.run");
        assertEquals("https://abyss-launcher.cloud.run/api/world-share",
                PortalApi.validateAndResolve(base, "/api/world-share").toString());

        assertThrows(IllegalArgumentException.class, () -> PortalApi.validateAndResolve(base, "//evil.com/api/x"));
        assertThrows(IllegalArgumentException.class, () -> PortalApi.validateAndResolve(base, "/admin/secret"));
        assertThrows(IllegalArgumentException.class, () -> PortalApi.validateAndResolve(base, "/api/x\r\nHost:evil"));
        assertThrows(IllegalArgumentException.class, () -> PortalApi.validateAndResolve(URI.create("http://abyss-launcher.cloud.run"), "/api/world-share"));
    }

    @Test
    void classifiesStatusCodesAndRetryAfter() {
        assertTrue(PortalApi.isEndpointMissing(new PortalApi.PortalException(404, "not found")));
        assertTrue(PortalApi.isEndpointMissing(new PortalApi.PortalException(405, "method not allowed")));
        assertTrue(PortalApi.isEndpointMissing(new PortalApi.PortalException(501, "not implemented")));
        assertFalse(PortalApi.isEndpointMissing(new PortalApi.PortalException(401, "unauth")));
        assertFalse(PortalApi.isEndpointMissing(new PortalApi.PortalException(500, "err")));
        assertTrue(PortalApi.isAuthFailure(new PortalApi.PortalException(401, "expired")));

        assertEquals(500L, PortalApi.parseRetryAfterMs("0"));
        assertEquals(3000L, PortalApi.parseRetryAfterMs("3"));
        assertEquals(10_000L, PortalApi.parseRetryAfterMs("999"));
        assertEquals(1_200L, PortalApi.parseRetryAfterMs("invalid"));
    }

    @Test
    void parsesWorldHostingStateLimitsPauseAndPermissions() {
        String json = """
                {
                  "session": {
                    "id": "sess-1",
                    "worldName": "SMP",
                    "privacy": "public-friends",
                    "maxPlayers": 4,
                    "joinsPaused": true,
                    "guests": [
                      {"uid": "u1", "username": "Alice"},
                      {"uid": "u2", "username": "Bob"},
                      {"uid": "u3", "username": "Charlie"}
                    ]
                  },
                  "invites": []
                }
                """;
        WorldHostingState state = new WorldHostingState();
        state.updateFromResponse(JsonParser.parseString(json).getAsJsonObject());
        assertTrue(state.hasActiveSession());
        assertEquals("public-friends", state.privacy);
        assertEquals(4, state.maxPlayers);
        assertTrue(state.joinsPaused);
        assertEquals(3, state.guests.size());
        assertTrue(state.isFull()); // 3 guests + 1 host == 4 maxPlayers
    }
}
