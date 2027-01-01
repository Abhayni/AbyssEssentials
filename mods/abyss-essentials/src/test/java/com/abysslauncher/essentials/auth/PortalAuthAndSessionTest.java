package com.abysslauncher.essentials.auth;

import static org.junit.jupiter.api.Assertions.*;

import com.abysslauncher.essentials.api.PortalApi;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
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
        assertFalse(loaded.get().hasRefreshToken());
        assertEquals(0L, loaded.get().expiresAtEpochSec());

        // Rejects insecure / invalid entries
        assertFalse(PortalSession.saveTo(file, URI.create("http://evil.example.com"), "tok"));
        assertFalse(PortalSession.saveTo(file, URI.create("https://user:pass@evil.example.com"), "tok"));
        assertFalse(PortalSession.saveTo(file, portal, "   "));

        assertTrue(PortalSession.clearAt(file));
        assertTrue(PortalSession.readFrom(file).isEmpty());
    }

    @Test
    void persistsRefreshTokenAndNormalizesExpiry(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("abyss_essentials").resolve("session.json");
        URI portal = URI.create(PortalSession.DEFAULT_PORTAL_URL);
        long futureSec = (System.currentTimeMillis() / 1000L) + 3600L;
        long futureMs = futureSec * 1000L;

        PortalSession s = new PortalSession(portal, "acc-1", "ref-1", futureMs);
        assertEquals(futureSec, s.expiresAtEpochSec());
        assertTrue(s.hasRefreshToken());
        assertFalse(s.isExpiringSoon(90L));
        assertTrue(s.isExpiringSoon(3605L));

        assertTrue(PortalSession.saveTo(file, s));
        var loaded = PortalSession.readFrom(file);
        assertTrue(loaded.isPresent());
        assertEquals("acc-1", loaded.get().token());
        assertEquals("ref-1", loaded.get().refreshToken());
        assertEquals(futureSec, loaded.get().expiresAtEpochSec());

        // Legacy 2-field session.json stays readable
        Files.writeString(file, "{\"portalUrl\":\"" + PortalSession.DEFAULT_PORTAL_URL + "\",\"token\":\"legacy-tok\"}", StandardCharsets.UTF_8);
        var legacy = PortalSession.readFrom(file);
        assertTrue(legacy.isPresent());
        assertEquals("legacy-tok", legacy.get().token());
        assertFalse(legacy.get().hasRefreshToken());

        // Zero expiry is never considered expiring soon
        assertFalse(legacy.get().isExpiringSoon(90L));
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

        assertEquals("r1", PortalAuthClient.extractRefreshToken(JsonParser.parseString("{\"refreshToken\":\"r1\"}").getAsJsonObject()));
        assertEquals("r2", PortalAuthClient.extractRefreshToken(JsonParser.parseString("{\"refresh_token\":\"r2\"}").getAsJsonObject()));
        assertEquals("r3", PortalAuthClient.extractRefreshToken(JsonParser.parseString("{\"session\":{\"refresh_token\":\"r3\"}}").getAsJsonObject()));
        assertEquals("", PortalAuthClient.extractRefreshToken(JsonParser.parseString("{}").getAsJsonObject()));

        assertEquals(1800000000L, PortalAuthClient.extractExpiresAt(JsonParser.parseString("{\"expiresAt\":1800000000}").getAsJsonObject()));
        assertEquals(1800000000L, PortalAuthClient.extractExpiresAt(JsonParser.parseString("{\"expires_at\":1800000000000}").getAsJsonObject()));
        long nowSec = System.currentTimeMillis() / 1000L;
        long fromIn = PortalAuthClient.extractExpiresAt(JsonParser.parseString("{\"session\":{\"expires_in\":3600}}").getAsJsonObject());
        assertTrue(fromIn >= nowSec + 3590L && fromIn <= nowSec + 3610L);

        assertEquals("Steve", PortalAuthClient.extractUsername(
                JsonParser.parseString("{\"profile\":{\"username\":\"Steve\"}}").getAsJsonObject(), "fallback"));
        assertEquals("Bad pass", PortalAuthClient.friendlyError(401, "{\"error\":\"Bad pass\"}"));
        assertEquals("Incorrect ID/password or expired token.", PortalAuthClient.friendlyError(401, ""));
    }

    @Test
    void refreshesRotatingTokensAndDistinguishesRevokedFromTransientErrors() throws Exception {
        AtomicInteger status = new AtomicInteger(200);
        AtomicReference<String> body = new AtomicReference<>(
                "{\"token\":\"new-acc\",\"refreshToken\":\"new-ref\",\"expiresAt\":1800000000}");
        AtomicReference<String> receivedBody = new AtomicReference<>("");

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/launcher/refresh", exchange -> {
            receivedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] resp = body.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status.get(), resp.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(resp);
            }
        });
        server.start();
        try {
            int port = server.getAddress().getPort();
            URI refreshUri = URI.create("http://127.0.0.1:" + port + "/api/launcher/refresh");
            HttpClient client = HttpClient.newHttpClient();
            PortalSession current = new PortalSession(
                    URI.create(PortalSession.DEFAULT_PORTAL_URL), "old-acc", "old-ref", 100L);

            // 200 OK -> rotates token + refreshToken + expiresAt
            var okRes = PortalAuthClient.refreshWithEndpointSync(client, refreshUri, current, false);
            assertTrue(okRes.ok());
            assertFalse(okRes.revoked());
            assertTrue(receivedBody.get().contains("\"old-ref\""));
            assertEquals("new-acc", okRes.session().token());
            assertEquals("new-ref", okRes.session().refreshToken());
            assertEquals(1800000000L, okRes.session().expiresAtEpochSec());

            // 401 -> REVOKED_OR_CHANGED (password changed / signed out / revoked)
            status.set(401);
            body.set("{\"error\":\"Session revoked\"}");
            var revRes = PortalAuthClient.refreshWithEndpointSync(client, refreshUri, current, false);
            assertFalse(revRes.ok());
            assertTrue(revRes.revoked());
            assertEquals(PortalAuthClient.RefreshStatus.REVOKED_OR_CHANGED, revRes.status());

            // 503 -> TRANSIENT_FAILURE (never logs player out)
            status.set(503);
            body.set("{\"error\":\"Service unavailable\"}");
            var tmpRes = PortalAuthClient.refreshWithEndpointSync(client, refreshUri, current, false);
            assertFalse(tmpRes.ok());
            assertFalse(tmpRes.revoked());
            assertEquals(PortalAuthClient.RefreshStatus.TRANSIENT_FAILURE, tmpRes.status());

            // Missing refreshToken -> REVOKED_OR_CHANGED immediately
            PortalSession noRef = new PortalSession(URI.create(PortalSession.DEFAULT_PORTAL_URL), "old-acc");
            var noRefRes = PortalAuthClient.refreshWithEndpointSync(client, refreshUri, noRef, false);
            assertTrue(noRefRes.revoked());
        } finally {
            server.stop(0);
        }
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
