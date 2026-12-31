package com.abysslauncher.essentials.auth;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class AbyssServerAuthProtocolTest {
    @Test
    void parsesValidV1AndV2ChallengesAndRejectsMalformed() {
        byte[] v1 = "{\"v\":1,\"serverId\":\"abyss-srv-01\",\"nonce\":\"abcDEF_0123456789-xyz\",\"expiresAtMs\":1760000010000}"
                .getBytes(StandardCharsets.UTF_8);
        var ch1 = AbyssServerAuthProtocol.parseChallenge(v1);
        assertNotNull(ch1);
        assertEquals(1, ch1.version());
        assertEquals("abyss-srv-01", ch1.serverId());
        assertEquals("abcDEF_0123456789-xyz", ch1.nonce());

        byte[] v2 = "{\"v\":2,\"serverId\":\"abyss-proxy-main\",\"connectionId\":\"conn_0123456789abcdef\",\"expiresAtMs\":1760000010000}"
                .getBytes(StandardCharsets.UTF_8);
        var ch2 = AbyssServerAuthProtocol.parseChallenge(v2);
        assertNotNull(ch2);
        assertEquals(2, ch2.version());
        assertEquals("abyss-proxy-main", ch2.serverId());
        assertEquals("conn_0123456789abcdef", ch2.nonce());

        assertNull(AbyssServerAuthProtocol.parseChallenge(
                "{\"v\":9,\"serverId\":\"abyss-srv-01\",\"nonce\":\"abcDEF_0123456789-xyz\"}".getBytes(StandardCharsets.UTF_8)));
        assertNull(AbyssServerAuthProtocol.parseChallenge(
                "{\"v\":1,\"serverId\":\"abyss-srv-01\",\"nonce\":\"short\"}".getBytes(StandardCharsets.UTF_8)));
        assertNull(AbyssServerAuthProtocol.parseChallenge(
                "{\"v\":1,\"serverId\":\"bad/server\",\"nonce\":\"abcDEF_0123456789-xyz\"}".getBytes(StandardCharsets.UTF_8)));
        assertNull(AbyssServerAuthProtocol.parseChallenge(new byte[AbyssServerAuthProtocol.MAX_PACKET_BYTES + 1]));
    }

    @Test
    void encodesV1AndV2ResponsesProperly() {
        byte[] errBytes = AbyssServerAuthProtocol.encodeError("NOT_SIGNED_IN", 2);
        JsonObject errJson = JsonParser.parseString(new String(errBytes, StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals(2, errJson.get("v").getAsInt());
        assertEquals("NOT_SIGNED_IN", errJson.get("error").getAsString());

        JsonObject cred = new JsonObject();
        cred.addProperty("v", 2);
        cred.addProperty("method", "launcher");
        byte[] v2Bytes = AbyssServerAuthProtocol.encodeCredentialResponse(cred);
        JsonObject v2Json = JsonParser.parseString(new String(v2Bytes, StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals(2, v2Json.get("v").getAsInt());
        assertEquals("launcher", v2Json.getAsJsonObject("credential").get("method").getAsString());
    }
}
