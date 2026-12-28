package com.abysslauncher.essentials.connection;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

final class RelayControlProtocolTest {
    @Test
    void encodesAndDecodesValidV1Envelopes() {
        var hostReg = RelayControlProtocol.Envelope.hostRegister("sess-1", "req-1", "tok.abc");
        String encoded = RelayControlProtocol.encode(hostReg);
        var decoded = RelayControlProtocol.decode(encoded);
        assertEquals(RelayControlProtocol.VERSION, decoded.version());
        assertEquals(RelayControlProtocol.MSG_HOST_REGISTER, decoded.type());
        assertEquals("sess-1", decoded.sessionId());
        assertEquals("req-1", decoded.requestId());
        assertEquals("tok.abc", decoded.auth());

        var hb = RelayControlProtocol.Envelope.heartbeat("hb-1");
        assertEquals(RelayControlProtocol.MSG_HEARTBEAT, RelayControlProtocol.decode(RelayControlProtocol.encode(hb)).type());
    }

    @Test
    void rejectsWrongVersionUnknownTypeDestinationInjectionAndOversizedPayloads() {
        assertThrows(IllegalArgumentException.class,
                () -> RelayControlProtocol.decode("{\"v\":2,\"type\":\"HEARTBEAT\"}"));
        assertThrows(IllegalArgumentException.class,
                () -> RelayControlProtocol.decode("{\"v\":1,\"type\":\"OPEN_PROXY\"}"));
        assertThrows(IllegalArgumentException.class,
                () -> RelayControlProtocol.decode("{\"v\":1,\"type\":\"GUEST_REQUEST\",\"dest\":\"10.0.0.1:22\"}"));
        assertThrows(IllegalArgumentException.class,
                () -> RelayControlProtocol.decode("{\"v\":1,\"type\":\"HEARTBEAT\",\"message\":\"" + "x".repeat(4200) + "\"}"));
        assertThrows(IllegalArgumentException.class,
                () -> RelayControlProtocol.decode("not-json"));
    }
}
