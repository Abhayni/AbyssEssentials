package com.abysslauncher.essentials.auth;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class AbyssServerAuthProtocolTest {
    @Test
    void parsesValidChallengeAndRejectsMalformed() {
        byte[] ok = "{\"v\":1,\"serverId\":\"abyss-srv-01\",\"nonce\":\"abcDEF_0123456789-xyz\",\"expiresAtMs\":1760000010000}"
                .getBytes(StandardCharsets.UTF_8);
        var ch = AbyssServerAuthProtocol.parseChallenge(ok);
        assertNotNull(ch);
        assertEquals("abyss-srv-01", ch.serverId());
        assertEquals("abcDEF_0123456789-xyz", ch.nonce());

        // Bad version
        assertNull(AbyssServerAuthProtocol.parseChallenge(
                "{\"v\":2,\"serverId\":\"abyss-srv-01\",\"nonce\":\"abcDEF_0123456789-xyz\"}".getBytes(StandardCharsets.UTF_8)));
        // Short nonce
        assertNull(AbyssServerAuthProtocol.parseChallenge(
                "{\"v\":1,\"serverId\":\"abyss-srv-01\",\"nonce\":\"short\"}".getBytes(StandardCharsets.UTF_8)));
        // Invalid serverId chars
        assertNull(AbyssServerAuthProtocol.parseChallenge(
                "{\"v\":1,\"serverId\":\"bad/server\",\"nonce\":\"abcDEF_0123456789-xyz\"}".getBytes(StandardCharsets.UTF_8)));
        // Oversized packet
        assertNull(AbyssServerAuthProtocol.parseChallenge(new byte[AbyssServerAuthProtocol.MAX_PACKET_BYTES + 1]));
    }

    @Test
    void encodesErrorAndTicketResponsesProperly() {
        byte[] errBytes = AbyssServerAuthProtocol.encodeError("NOT_SIGNED_IN");
        JsonObject errJson = JsonParser.parseString(new String(errBytes, StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals(1, errJson.get("v").getAsInt());
        assertEquals("NOT_SIGNED_IN", errJson.get("error").getAsString());

        JsonObject ticket = new JsonObject();
        ticket.addProperty("v", 1);
        ticket.addProperty("mcUsername", "Abhay");
        byte[] okBytes = AbyssServerAuthProtocol.encodeTicketResponse(ticket);
        JsonObject okJson = JsonParser.parseString(new String(okBytes, StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals(1, okJson.get("v").getAsInt());
        assertEquals("Abhay", okJson.getAsJsonObject("ticket").get("mcUsername").getAsString());
    }
}
