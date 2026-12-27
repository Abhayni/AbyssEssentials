package com.abysslauncher.essentials.sync;

import java.net.URI;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class VisualSyncClientTest {
    @Test
    void enforcesStrictWssEndpointUnlessLoopbackTestMode() {
        assertTrue(VisualSyncClient.isSecureEndpoint(URI.create("wss://sync.example.com/ws"), false));
        assertFalse(VisualSyncClient.isSecureEndpoint(URI.create("ws://sync.example.com/ws"), false));
        assertFalse(VisualSyncClient.isSecureEndpoint(URI.create("ws://127.0.0.1:8080/ws"), false));
        assertTrue(VisualSyncClient.isSecureEndpoint(URI.create("ws://127.0.0.1:8080/ws"), true));
        assertFalse(VisualSyncClient.isSecureEndpoint(URI.create("http://sync.example.com"), true));

        VisualSyncClient client = new VisualSyncClient(false);
        client.connect("ws://evil.example.com/ws", "tok", "uuid123", "srv", VisibilityPolicy.Mode.ALL);
        assertEquals(VisualSyncClient.Phase.DISCONNECTED, client.phase());
        assertTrue(client.lastError().contains("wss://"));
    }

    @Test
    void handlesWelcomeClockOffsetEmoteFramesAndAuthExpiryDisconnect() {
        VisualSyncClient client = new VisualSyncClient(true);
        long now = 1_766_853_348_000L;

        String welcome = "{\"v\":1,\"t\":\"welcome\",\"seq\":1,\"ts\":" + now + ",\"p\":{\"serverTs\":" + (now + 2_500L) + "}}";
        assertTrue(client.handleIncomingFrame(welcome, now));
        assertEquals(VisualSyncClient.Phase.ACTIVE, client.phase());
        assertEquals(2_500L, client.serverClockOffsetMs());

        String emoteStart = "{\"v\":1,\"t\":\"emote_start\",\"seq\":2,\"ts\":" + now + ",\"from\":\"peer_42\",\"p\":{\"emoteId\":\"emote_cosmic_wave\",\"startedAt\":" + now + ",\"loop\":false}}";
        assertTrue(client.handleIncomingFrame(emoteStart, now));
        assertEquals("emote_cosmic_wave", client.remoteStore().get("peer_42", now).activeEmoteId());

        String emoteStop = "{\"v\":1,\"t\":\"emote_stop\",\"seq\":3,\"ts\":" + now + ",\"from\":\"peer_42\",\"p\":{\"reason\":\"moved\"}}";
        assertTrue(client.handleIncomingFrame(emoteStop, now));
        assertEquals("", client.remoteStore().get("peer_42", now).activeEmoteId());

        String authExpired = "{\"v\":1,\"t\":\"error\",\"seq\":4,\"ts\":" + now + ",\"p\":{\"code\":\"AUTH_EXPIRED\",\"msg\":\"Token expired\"}}";
        assertTrue(client.handleIncomingFrame(authExpired, now));
        assertEquals(VisualSyncClient.Phase.DISCONNECTED, client.phase());
        assertTrue(client.lastError().contains("AUTH_EXPIRED"));
    }
}
