package com.abysslauncher.essentials.net;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AddressValidatorTest {

    @Test
    void classifiesFreeTunnelsAndLanCorrectly() {
        var playit = AddressValidator.analyze("abc-xyz.joinmc.link:25565");
        assertTrue(playit.valid());
        assertEquals(AddressValidator.AddressKind.PLAYIT, playit.kind());
        assertEquals("abc-xyz.joinmc.link:25565", playit.normalized());

        var tailscaleIp = AddressValidator.analyze("100.88.12.34:55123");
        assertTrue(tailscaleIp.valid());
        assertEquals(AddressValidator.AddressKind.TAILSCALE, tailscaleIp.kind());

        var tailscaleHost = AddressValidator.analyze("my-pc.tail1234.ts.net");
        assertTrue(tailscaleHost.valid());
        assertEquals(AddressValidator.AddressKind.TAILSCALE, tailscaleHost.kind());

        var zeroTier = AddressValidator.analyze("node1.zerotier.example:25565");
        assertTrue(zeroTier.valid());
        assertEquals(AddressValidator.AddressKind.ZEROTIER, zeroTier.kind());

        var lan = AddressValidator.analyze("192.168.1.42:54321");
        assertTrue(lan.valid());
        assertEquals(AddressValidator.AddressKind.LAN, lan.kind());

        var local = AddressValidator.analyze("127.0.0.1:25565");
        assertTrue(local.valid());
        assertEquals(AddressValidator.AddressKind.LOCALHOST, local.kind());

        var pub = AddressValidator.analyze("play.example.org");
        assertTrue(pub.valid());
        assertEquals(AddressValidator.AddressKind.PUBLIC, pub.kind());
    }

    @Test
    void acceptsBracketedIpv6() {
        var info = AddressValidator.analyze("[::1]:25565");
        assertTrue(info.valid());
        assertEquals("[::1]:25565", info.normalized());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "   ",
            "http://evil.com:25565",
            "https://play.example.com",
            "play.example.com/admin",
            "play.example.com\\path",
            "user@play.example.com",
            "play.example.com;id",
            "play.example.com|sh",
            "play.example.com$(whoami)",
            "play.example.com' OR '1'='1",
            "play.example.com\"test",
            "play.example.com?foo=bar",
            "play.example.com#frag",
            "play.example.com\r\nInjected",
            "play.example.com:0",
            "play.example.com:65536",
            "play.example.com:abc",
            "play.example.com:-1",
            "999.999.999.999",
            "-leading.example.com",
            "trailing-.example.com",
            "bad..example.com",
            "evil.com — spoof",
            "has space.com"
    })
    void rejectsInjectionAndMalformedAddresses(String raw) {
        assertFalse(AddressValidator.isValid(raw), "Should reject: " + raw);
    }

    @Test
    void rejectsOverlongAddress() {
        String longAddr = "a".repeat(254) + ".com";
        assertFalse(AddressValidator.isValid(longAddr));
    }
}
