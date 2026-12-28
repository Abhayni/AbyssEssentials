package com.abysslauncher.essentials.world;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

final class WorldHostingApiPhase9Test {
    @Test
    void parsesRelayCredentialsAndRejectsMissingFields() {
        JsonObject ok = new JsonObject();
        JsonObject relay = new JsonObject();
        relay.addProperty("host", "relay.abyss.example");
        relay.addProperty("hostPort", 25569);
        relay.addProperty("guestPort", 25570);
        relay.addProperty("useTls", true);
        relay.addProperty("hostToken", "signed.token");
        ok.add("relay", relay);

        var creds = WorldHostingApi.parseRelayCredentials(ok, "sess-9", "hostToken");
        assertNotNull(creds);
        assertEquals("relay.abyss.example", creds.relayHost());
        assertEquals(25569, creds.hostPort());
        assertEquals(25570, creds.guestPort());
        assertTrue(creds.useTls());
        assertEquals("signed.token", creds.token());
        assertEquals("sess-9", creds.sessionId());

        assertNull(WorldHostingApi.parseRelayCredentials(ok, "sess-9", "guestToken"));
        assertNull(WorldHostingApi.parseRelayCredentials(new JsonObject(), "sess-9", "hostToken"));
    }
}
