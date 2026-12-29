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

    @Test
    void parsesP2pTicketAndRejectsIncomplete() {
        JsonObject ok = new JsonObject();
        JsonObject p2p = new JsonObject();
        p2p.addProperty("sessionId", "ws_abc123");
        p2p.addProperty("ticketJti", "jti_xyz");
        p2p.addProperty("ticketSig", "sig_hmac");
        p2p.addProperty("ticketAlg", "HS256");
        p2p.addProperty("hostUid", "host1");
        p2p.addProperty("guestUid", "guest1");
        p2p.addProperty("sessionKeyB64", "dGVzdGtleQ==");
        p2p.addProperty("maxPlayers", 5);
        p2p.addProperty("realtimeChannel", "abyss-p2p:ws_abc123");
        p2p.addProperty("expiresAt", 1799999999000L);
        var stuns = new com.google.gson.JsonArray();
        stuns.add("stun.l.google.com:19302");
        stuns.add("stun.cloudflare.com:3478");
        p2p.add("stunServers", stuns);
        ok.add("p2p", p2p);

        var ticket = WorldHostingApi.parseP2pTicket(ok);
        assertNotNull(ticket);
        assertEquals("ws_abc123", ticket.sessionId());
        assertEquals("HS256", ticket.ticketAlg());
        assertEquals(5, ticket.maxPlayers());
        assertEquals(2, ticket.stunServers().size());
        assertEquals("stun.l.google.com:19302", ticket.stunServers().get(0));

        assertNull(WorldHostingApi.parseP2pTicket(new JsonObject()));
        p2p.remove("sessionKeyB64");
        assertNull(WorldHostingApi.parseP2pTicket(ok));
    }
}
