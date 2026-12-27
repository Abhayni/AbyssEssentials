package com.abysslauncher.essentials.sync;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class VisualSyncProtocolTest {
    @Test
    void worldScopeHashIsDailySaltedHexAndDoesNotLeakServerIp() {
        String day1 = VisualSyncProtocol.computeWorldScopeHash("192.168.1.42:25565", LocalDate.of(2026, 12, 27));
        String day1Again = VisualSyncProtocol.computeWorldScopeHash(" 192.168.1.42:25565 ", LocalDate.of(2026, 12, 27));
        String day2 = VisualSyncProtocol.computeWorldScopeHash("192.168.1.42:25565", LocalDate.of(2026, 12, 28));

        assertEquals(day1, day1Again);
        assertNotEquals(day1, day2);
        assertTrue(VisualSyncProtocol.isValidScopeHash(day1));
        assertFalse(day1.contains("192"));
    }

    @Test
    void encodesAndValidatesStatePatchAndEmoteStart() {
        long now = 1_766_853_348_000L;
        String scope = VisualSyncProtocol.computeWorldScopeHash("play.example.test", LocalDate.of(2026, 12, 27));
        String frame = VisualSyncProtocol.encodeStatePatch(
                7L, now, scope,
                Map.of("wings", "abyss_void_wings", "bad_slot", "evil_id", "head", "https://evil.test/x.png"),
                new VisualSyncProtocol.PetState("pet_obsidian_dragon", "§cSparky\n", "FLY", 9.0f),
                new VisualSyncProtocol.AnimState("DANCE", "emote_abyss_dance", now, 0.1f)
        );
        var res = VisualSyncProtocol.parseAndValidate(frame, now, true);
        assertTrue(res.ok(), res.errorMsg());
        assertEquals("state_patch", res.envelope().t());

        Map<String, String> eq = VisualSyncProtocol.extractEquipped(res.envelope().p());
        assertEquals(Map.of("wings", "abyss_void_wings"), eq);

        VisualSyncProtocol.PetState pet = VisualSyncProtocol.extractPet(res.envelope().p());
        assertNotNull(pet);
        assertEquals("pet_obsidian_dragon", pet.id());
        assertEquals("Sparky", pet.nickname());
        assertEquals(VisualSyncProtocol.MAX_PET_SCALE, pet.scale(), 0.0001f);

        VisualSyncProtocol.AnimState anim = VisualSyncProtocol.extractAnim(res.envelope().p());
        assertNotNull(anim);
        assertEquals(VisualSyncProtocol.MIN_ANIM_SPEED, anim.speed(), 0.0001f);

        String emote = VisualSyncProtocol.encodeEmoteStart(8L, now, scope, "emote_cosmic_wave", now, false);
        assertTrue(VisualSyncProtocol.parseAndValidate(emote, now, true).ok());
    }

    @Test
    void rejectsOversizedBadVersionClockSkewUrlsAndExcessPeers() {
        long now = 1_766_853_348_000L;
        assertFalse(VisualSyncProtocol.parseAndValidate("x".repeat(VisualSyncProtocol.MAX_FRAME_BYTES + 1), now, true).ok());

        String badVer = "{\"v\":2,\"t\":\"ping\",\"seq\":1,\"ts\":" + now + ",\"p\":{}}";
        assertEquals("VERSION_MISMATCH", VisualSyncProtocol.parseAndValidate(badVer, now, true).errorCode());

        String badSkew = "{\"v\":1,\"t\":\"ping\",\"seq\":1,\"ts\":" + (now - 60_000L) + ",\"p\":{}}";
        assertFalse(VisualSyncProtocol.parseAndValidate(badSkew, now, true).ok());

        String urlInject = "{\"v\":1,\"t\":\"state_patch\",\"seq\":1,\"ts\":" + now
                + ",\"p\":{\"equipped\":{\"cape\":\"https://evil.test/c.png\"}}}";
        assertFalse(VisualSyncProtocol.parseAndValidate(urlInject, now, true).ok());

        String sectionNick = "{\"v\":1,\"t\":\"state_patch\",\"seq\":1,\"ts\":" + now
                + ",\"p\":{\"pet\":{\"id\":\"pet_phoenix\",\"nickname\":\"§cBad\",\"state\":\"IDLE\",\"scale\":1.0}}}";
        assertFalse(VisualSyncProtocol.parseAndValidate(sectionNick, now, true).ok());

        List<String> tooMany = new ArrayList<>();
        for (int i = 0; i < 40; i++) tooMany.add("peer_" + i);
        String encoded = VisualSyncProtocol.encodeSnapshotReq(1L, now, "0123456789abcdef", tooMany);
        var parsed = VisualSyncProtocol.parseAndValidate(encoded, now, true);
        assertTrue(parsed.ok());
        assertEquals(VisualSyncProtocol.MAX_PEERS_PER_SNAPSHOT_REQ, VisualSyncProtocol.extractPeerUuids(parsed.envelope().p()).size());
    }

    @Test
    void syncRateLimiterMatchesSpecBudgets() {
        SyncRateLimiter limiter = new SyncRateLimiter();
        long t0 = 10_000L;
        // state_patch: burst 3, refill 1/2s
        assertTrue(limiter.tryAcquire("u1", "state_patch", t0));
        assertTrue(limiter.tryAcquire("u1", "state_patch", t0));
        assertTrue(limiter.tryAcquire("u1", "state_patch", t0));
        assertFalse(limiter.tryAcquire("u1", "state_patch", t0 + 500L));
        assertTrue(limiter.tryAcquire("u1", "state_patch", t0 + 2_000L));

        // emote_start: burst 1, cooldown 1.5s
        assertTrue(limiter.tryAcquire("u1", "emote_start", t0));
        assertFalse(limiter.tryAcquire("u1", "emote_start", t0 + 1_000L));
        assertTrue(limiter.tryAcquire("u1", "emote_start", t0 + 1_500L));

        // snapshot_req: burst 1, cooldown 5s
        assertTrue(limiter.tryAcquire("u1", "snapshot_req", t0));
        assertFalse(limiter.tryAcquire("u1", "snapshot_req", t0 + 3_000L));
        assertTrue(limiter.tryAcquire("u1", "snapshot_req", t0 + 5_000L));
    }
}
