package com.abysslauncher.essentials.auth;

import static org.junit.jupiter.api.Assertions.*;

import com.abysslauncher.essentials.api.PortalApi;
import com.google.gson.JsonParser;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PortalAuthAndSessionTest {

    @Test
    void savesReadsAndClearsSessionWithoutPasswords(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("abyss_essentials").resolve("session.json");
        URI portal = URI.create("https://abyss-launcher.cloud.run/");
        assertTrue(PortalSession.saveTo(file, portal, "tok-abc-123"));

        String raw = Files.readString(file);
        assertFalse(raw.toLowerCase().contains("password"));

        var loaded = PortalSession.readFrom(file);
        assertTrue(loaded.isPresent());
        assertEquals("https://abyss-launcher.cloud.run", loaded.get().portalUri().toString());
        assertEquals("tok-abc-123", loaded.get().token());

        // Rejects insecure / invalid entries
        assertFalse(PortalSession.saveTo(file, URI.create("http://evil.example.com"), "tok"));
        assertFalse(PortalSession.saveTo(file, URI.create("https://user:pass@evil.example.com"), "tok"));
        assertFalse(PortalSession.saveTo(file, portal, "   "));

        assertTrue(PortalSession.clearAt(file));
        assertTrue(PortalSession.readFrom(file).isEmpty());
    }

    @Test
    void preservesSupabaseEdgeFunctionBasePathAndRejectsTraversal() {
        URI fnBase = URI.create("https://pxevwfkhrlesfsllsoqm.supabase.co/functions/v1/abyss-api");
        assertEquals(
                "https://pxevwfkhrlesfsllsoqm.supabase.co/functions/v1/abyss-api/api/launcher/bootstrap",
                PortalApi.validateAndResolve(fnBase, "/api/launcher/bootstrap").toString()
        );
        assertThrows(IllegalArgumentException.class, () -> PortalApi.validateAndResolve(fnBase, "/api/../secret"));
        assertThrows(IllegalArgumentException.class, () -> PortalApi.validateAndResolve(
                URI.create("http://pxevwfkhrlesfsllsoqm.supabase.co/functions/v1/abyss-api"), "/api/health"));
    }

    @Test
    void extractsTokensAndFriendlyErrorsAcrossResponseFormats() {
        assertEquals("t1", PortalAuthClient.extractToken(JsonParser.parseString("{\"token\":\"t1\"}").getAsJsonObject()));
        assertEquals("t2", PortalAuthClient.extractToken(JsonParser.parseString("{\"access_token\":\"t2\"}").getAsJsonObject()));
        assertEquals("t3", PortalAuthClient.extractToken(JsonParser.parseString("{\"session\":{\"access_token\":\"t3\"}}").getAsJsonObject()));
        assertNull(PortalAuthClient.extractToken(JsonParser.parseString("{}").getAsJsonObject()));

        assertEquals("Steve", PortalAuthClient.extractUsername(
                JsonParser.parseString("{\"profile\":{\"username\":\"Steve\"}}").getAsJsonObject(), "fallback"));
        assertEquals("Bad pass", PortalAuthClient.friendlyError(401, "{\"error\":\"Bad pass\"}"));
        assertEquals("Incorrect ID/password or expired token.", PortalAuthClient.friendlyError(401, ""));
    }

    @Test
    void detectsDefaultPortalAndOptionalSupabaseFunctionUrl() {
        URI defaultPortal = URI.create(PortalSession.DEFAULT_PORTAL_URL);
        assertEquals("https://pxevwfkhrlesfsllsoqm.supabase.co/functions/v1/abyss-api", defaultPortal.toString());
        assertTrue(PortalAuthClient.isSupabaseFunctionUrl(defaultPortal));

        URI sbFn = URI.create(PortalSession.DEFAULT_SUPABASE_URL + "/functions/v1/abyss-api");
        assertTrue(PortalAuthClient.isSupabaseFunctionUrl(sbFn));
        assertEquals(
                "https://pxevwfkhrlesfsllsoqm.supabase.co/auth/v1/token?grant_type=password",
                PortalAuthClient.supabaseAuthTokenUri(sbFn).toString()
        );

        PortalSession custom = new PortalSession(URI.create("https://staging-xyz.supabase.co/functions/v1/abyss-api"), "tok");
        assertEquals("https://staging-xyz.supabase.co", custom.supabaseBaseUrl());
        PortalSession portalSession = new PortalSession(defaultPortal, "tok");
        assertEquals(PortalSession.DEFAULT_SUPABASE_URL, portalSession.supabaseBaseUrl());
    }
}
