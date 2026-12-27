package com.abysslauncher.essentials.world;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WorldInviteInboxTest {
    private static final long T0 = 1_760_000_000_000L;
    private static final String MY_UID = "user-me";
    private static final String FRIEND_A = "user-a";
    private static final String FRIEND_B = "user-b";

    private JsonObject friendObj(String uid, String name) {
        JsonObject o = new JsonObject();
        o.addProperty("uid", uid);
        o.addProperty("username", name);
        return o;
    }

    @BeforeEach
    void resetInbox() {
        WorldInviteInbox.clear();
    }

    @Test
    void formatsAndParsesAllThreePermissionScopes() {
        for (var scope : WorldInviteInbox.PermissionScope.values()) {
            String msg = WorldInviteInbox.formatInviteMessage("Survival Base", "test.joinmc.link:25565", scope, 12, T0);
            var parsed = WorldInviteInbox.parseMessage(msg, T0);
            assertNotNull(parsed, "Failed to parse scope: " + scope);
            assertEquals("Survival Base", parsed.worldName());
            assertEquals("test.joinmc.link:25565", parsed.address());
            assertEquals(scope, parsed.scope());
            assertEquals(12, parsed.maxPlayers());
            assertTrue(parsed.expiresAtMs() > T0);
        }
    }

    @Test
    void parsesLegacyFormatWithoutExpiryForCompatibility() {
        String legacy = "[Abyss World Invite] Old World — 100.88.1.2:25565";
        var parsed = WorldInviteInbox.parseMessage(legacy, T0);
        assertNotNull(parsed);
        assertEquals("Old World", parsed.worldName());
        assertEquals("100.88.1.2:25565", parsed.address());
        assertEquals(8, parsed.maxPlayers());
        assertEquals(WorldInviteInbox.PermissionScope.INVITE_ONLY, parsed.scope());
    }

    @Test
    void rejectsUnauthorizedNonFriendsAndSelfInvites() {
        String msg = WorldInviteInbox.formatInviteMessage("Base", "a.joinmc.link:25565",
                WorldInviteInbox.PermissionScope.INVITE_ONLY, 8, T0);

        // Non-friend (null friend object)
        var nonFriend = WorldInviteInbox.processFriendMessage("m1", "stranger", MY_UID, "Evil", null, msg, true, T0);
        assertNull(nonFriend.addedEntry());
        assertEquals(0, WorldInviteInbox.count(T0));

        // Self-invite
        var self = WorldInviteInbox.processFriendMessage("m2", MY_UID, MY_UID, "Me", friendObj(MY_UID, "Me"), msg, true, T0);
        assertNull(self.addedEntry());
        assertEquals(0, WorldInviteInbox.count(T0));
    }

    @Test
    void rejectsExpiredInvitesAndPrunesAfterTtl() {
        long pastExpSec = (T0 - 60_000L) / 1000L;
        String expiredMsg = "[Abyss World Invite] Old — a.joinmc.link:25565 (max 8) [exp:" + pastExpSec + "]";
        assertNull(WorldInviteInbox.parseMessage(expiredMsg, T0));

        String validMsg = WorldInviteInbox.formatInviteMessage("Live", "a.joinmc.link:25565",
                WorldInviteInbox.PermissionScope.INVITE_ONLY, 8, T0);
        var added = WorldInviteInbox.processFriendMessage("m3", FRIEND_A, MY_UID, "Alex", friendObj(FRIEND_A, "Alex"), validMsg, true, T0);
        assertNotNull(added.addedEntry());
        assertEquals(1, WorldInviteInbox.count(T0));

        // After 31 minutes, expired entry is pruned automatically
        assertEquals(0, WorldInviteInbox.count(T0 + 31 * 60_000L));
    }

    @Test
    void enforcesAuthorizedRevocationOnlyByOriginalHost() {
        String msg = WorldInviteInbox.formatInviteMessage("Base", "a.joinmc.link:25565",
                WorldInviteInbox.PermissionScope.FRIENDS_ONLY, 8, T0);
        var added = WorldInviteInbox.processFriendMessage("m10", FRIEND_A, MY_UID, "Alex", friendObj(FRIEND_A, "Alex"), msg, true, T0);
        assertNotNull(added.addedEntry());

        // Friend B tries to revoke Friend A's invite -> must NOT remove Friend A's invite
        String revoke = WorldInviteInbox.formatRevokeMessage("Base", "a.joinmc.link:25565");
        var spoofRevoke = WorldInviteInbox.processFriendMessage("m11", FRIEND_B, MY_UID, "Bob", friendObj(FRIEND_B, "Bob"), revoke, true, T0 + 1000);
        assertNull(spoofRevoke.revokedId());
        assertEquals(1, WorldInviteInbox.count(T0 + 1000));

        // Friend A revokes own invite -> removed & messageId blocked from replay
        var realRevoke = WorldInviteInbox.processFriendMessage("m12", FRIEND_A, MY_UID, "Alex", friendObj(FRIEND_A, "Alex"), revoke, true, T0 + 2000);
        assertEquals("m10", realRevoke.revokedId());
        assertEquals(0, WorldInviteInbox.count(T0 + 2000));

        var replay = WorldInviteInbox.processFriendMessage("m10", FRIEND_A, MY_UID, "Alex", friendObj(FRIEND_A, "Alex"), msg, true, T0 + 3000);
        assertNull(replay.addedEntry());
        assertEquals(0, WorldInviteInbox.count(T0 + 3000));
    }

    @Test
    void suppressesDuplicateMessageIdsAndSpamWithinCooldown() {
        String msg = WorldInviteInbox.formatInviteMessage("Base", "a.joinmc.link:25565",
                WorldInviteInbox.PermissionScope.INVITE_ONLY, 8, T0);
        var first = WorldInviteInbox.processFriendMessage("dup1", FRIEND_A, MY_UID, "Alex", friendObj(FRIEND_A, "Alex"), msg, true, T0);
        assertNotNull(first.addedEntry());

        // Same messageId
        var sameId = WorldInviteInbox.processFriendMessage("dup1", FRIEND_A, MY_UID, "Alex", friendObj(FRIEND_A, "Alex"), msg, true, T0 + 5_000);
        assertNull(sameId.addedEntry());

        // Different messageId, same host+addr+scope inside 60s cooldown
        var spam = WorldInviteInbox.processFriendMessage("dup2", FRIEND_A, MY_UID, "Alex", friendObj(FRIEND_A, "Alex"), msg, true, T0 + 10_000);
        assertNull(spam.addedEntry());

        // After cooldown expires (>60s), refresh is accepted
        var refreshed = WorldInviteInbox.processFriendMessage("dup3", FRIEND_A, MY_UID, "Alex", friendObj(FRIEND_A, "Alex"), msg, true, T0 + 65_000);
        assertNotNull(refreshed.addedEntry());
    }

    @Test
    void blocksAddressInjectionInsideInviteBodyAndClampsPlayerLimit() {
        assertNull(WorldInviteInbox.parseMessage("[Abyss World Invite] Base — http://evil.com (max 8)", T0));
        assertNull(WorldInviteInbox.parseMessage("[Abyss World Invite] Base — evil.com;id (max 8)", T0));
        assertNull(WorldInviteInbox.parseMessage("[Abyss World Invite] Base — a.joinmc.link:25565\nInjected", T0));

        assertEquals(8, WorldInviteInbox.clampMaxPlayers(0));
        assertEquals(2, WorldInviteInbox.clampMaxPlayers(1));
        assertEquals(8, WorldInviteInbox.clampMaxPlayers(8));
        assertEquals(16, WorldInviteInbox.clampMaxPlayers(16));
        assertEquals(16, WorldInviteInbox.clampMaxPlayers(999));

        String sanitized = WorldInviteInbox.sanitizeWorldName("[Abyss World Public] My\nWorld");
        assertFalse(sanitized.contains("\n"));
        assertFalse(sanitized.startsWith("[Abyss World"));
    }

    @Test
    void clampsExcessiveFutureExpiryToMaxTwoHours() {
        long tenHoursAheadSec = (T0 + 10 * 60 * 60_000L) / 1000L;
        String msg = "[Abyss World Invite] Base — a.joinmc.link:25565 (max 8) [exp:" + tenHoursAheadSec + "]";
        var parsed = WorldInviteInbox.parseMessage(msg, T0);
        assertNotNull(parsed);
        assertEquals(T0 + 2 * 60 * 60_000L, parsed.expiresAtMs());
    }

    @Test
    void tracksRelayInvitesAndSelectsNewestInLatestAny() {
        WorldInviteInbox.clear();
        var relayOld = new WorldInviteInbox.RelayInvite("r-1", "Alex", "SMP", "", 8, T0, T0 + 60_000L);
        var relayNew = new WorldInviteInbox.RelayInvite("r-2", "Sam", "Creative", "", 6, T0 + 10_000L, T0 + 60_000L);
        var relayExpired = new WorldInviteInbox.RelayInvite("r-3", "Old", "Gone", "", 4, T0 + 20_000L, T0 - 1_000L);
        WorldInviteInbox.updateRelayInvites(java.util.List.of(relayOld, relayNew, relayExpired), T0);

        assertEquals(2, WorldInviteInbox.relayCount(T0));
        assertEquals("r-2", WorldInviteInbox.latestRelay(T0).id());

        var latest = WorldInviteInbox.latestAny();
        // latestAny() uses wall clock, so test with future expiry:
        long now = System.currentTimeMillis();
        var liveRelay = new WorldInviteInbox.RelayInvite("r-live", "Maya", "LiveWorld", "", 8, now + 5_000L, now + 60_000L);
        WorldInviteInbox.updateRelayInvites(java.util.List.of(liveRelay), now);
        assertEquals(1, WorldInviteInbox.totalCount());
        latest = WorldInviteInbox.latestAny();
        assertNotNull(latest);
        assertNotNull(latest.relayInvite());
        assertEquals("r-live", latest.relayInvite().id());

        WorldInviteInbox.removeRelayInvite("r-live");
        assertEquals(0, WorldInviteInbox.totalCount());
        // Removed ID cannot be re-added (revocation memory)
        WorldInviteInbox.updateRelayInvites(java.util.List.of(liveRelay), now);
        assertEquals(0, WorldInviteInbox.totalCount());
    }

    @Test
    void revokedIdsUseBoundedFifoEvictionInsteadOfFullClear() {
        WorldInviteInbox.clear();
        long now = System.currentTimeMillis();
        // Exceed the old 128 clear threshold and also exceed MAX_REVOKED_IDS by 2
        for (int i = 0; i < WorldInviteInbox.MAX_REVOKED_IDS + 2; i++) {
            WorldInviteInbox.removeRelayInvite("rev-" + i);
        }
        // Recent revoked IDs must remain blocked (no cliff clear!)
        var recent = new WorldInviteInbox.RelayInvite(
                "rev-" + (WorldInviteInbox.MAX_REVOKED_IDS + 1), "Host", "W", "", 8, now, now + 60_000L);
        var mid = new WorldInviteInbox.RelayInvite("rev-500", "Host", "W", "", 8, now, now + 60_000L);
        WorldInviteInbox.updateRelayInvites(java.util.List.of(recent, mid), now);
        assertEquals(0, WorldInviteInbox.relayCount(now));

        // Oldest entries (evicted FIFO) may be accepted again once pushed past MAX_REVOKED_IDS
        var oldest = new WorldInviteInbox.RelayInvite("rev-0", "Host", "W", "", 8, now, now + 60_000L);
        WorldInviteInbox.updateRelayInvites(java.util.List.of(oldest), now);
        assertEquals(1, WorldInviteInbox.relayCount(now));
    }
}
