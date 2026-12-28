package com.abysslauncher.essentials.social;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class SocialModelsAndStoreTest {
    @Test
    void sanitizesUntrustedFieldsAndParsesErrorCodes() {
        JsonObject f = new JsonObject();
        f.addProperty("id", "u-1");
        f.addProperty("username", "§cBob\n");
        f.addProperty("online", true);
        f.addProperty("unreadCount", -4);
        var entry = SocialModels.FriendEntry.fromJson(f);
        assertEquals("Bob", entry.username());
        assertTrue(entry.online());
        assertEquals(0, entry.unreadCount());

        assertEquals(SocialModels.SocialErrorCode.USER_BLOCKED,
                SocialModels.SocialErrorCode.fromWire("USER_BLOCKED", 403));
        assertEquals(SocialModels.SocialErrorCode.RATE_LIMITED,
                SocialModels.SocialErrorCode.fromWire("", 429));
        assertTrue(SocialModels.SocialErrorCode.AUTH_EXPIRED.userMessage("").contains("expired"));
    }

    @Test
    void deduplicatesMessagesEnforcesCapAndNeverDowngradesReadReceipt() {
        SocialStateStore store = new SocialStateStore();
        var m1 = new SocialModels.ChatMessageEntry("m1", "c1", "u-a", "Alice", "cid-1", "hi", false, "sent", "", 100L);
        var m1Dup = new SocialModels.ChatMessageEntry("m1", "c1", "u-a", "Alice", "cid-1", "hi", false, "sent", "", 100L);
        store.mergeMessages("u-a", List.of(m1, m1Dup), "cur1", true, true);
        assertEquals(1, store.messagesForPeer("u-a").size());
        assertTrue(store.hasMore("u-a"));
        assertEquals("cur1", store.nextCursor("u-a"));

        store.markMessageStatus("m1", "delivered");
        assertEquals("delivered", store.messagesForPeer("u-a").get(0).status());
        store.markMessageStatus("m1", "read");
        store.markMessageStatus("m1", "delivered"); // MUST NOT downgrade
        assertEquals("read", store.messagesForPeer("u-a").get(0).status());

        // Enforce per-peer cache bound
        var batch = new java.util.ArrayList<SocialModels.ChatMessageEntry>();
        for (int i = 0; i < SocialStateStore.MAX_MESSAGES_PER_PEER + 25; i++) {
            batch.add(new SocialModels.ChatMessageEntry("bm-" + i, "c1", "u-a", "Alice", "", "x", false, "sent", "", 200L + i));
        }
        store.mergeMessages("u-a", batch, null, false, false);
        assertEquals(SocialStateStore.MAX_MESSAGES_PER_PEER, store.messagesForPeer("u-a").size());
    }

    @Test
    void appliesRealtimeEventsInOrderAndIgnoresDuplicates() {
        SocialStateStore store = new SocialStateStore();
        JsonObject msgObj = new JsonObject();
        msgObj.addProperty("id", "m-rt-1");
        msgObj.addProperty("conversationId", "c1");
        msgObj.addProperty("fromUid", "u-bob");
        msgObj.addProperty("fromUsername", "Bob");
        msgObj.addProperty("body", "hello realtime");
        msgObj.addProperty("createdAtMs", 5000L);
        JsonObject d1 = new JsonObject();
        d1.add("message", msgObj);

        assertTrue(store.applyEvent(new SocialModels.SocialEvent(10L, "message_created", 5000L, d1), "u-me"));
        // Duplicate/older event ID rejected
        assertFalse(store.applyEvent(new SocialModels.SocialEvent(10L, "message_created", 5000L, d1), "u-me"));
        assertFalse(store.applyEvent(new SocialModels.SocialEvent(9L, "message_created", 5000L, d1), "u-me"));
        assertEquals(1, store.messagesForPeer("u-bob").size());

        JsonObject dRead = new JsonObject();
        JsonArray ids = new JsonArray();
        ids.add("m-rt-1");
        dRead.add("messageIds", ids);
        dRead.addProperty("status", "read");
        assertTrue(store.applyEvent(new SocialModels.SocialEvent(11L, "message_read", 5100L, dRead), "u-me"));
        assertEquals("read", store.messagesForPeer("u-bob").get(0).status());

        JsonObject dRem = new JsonObject();
        dRem.addProperty("peerUid", "u-bob");
        assertTrue(store.applyEvent(new SocialModels.SocialEvent(12L, "friendship_removed", 5200L, dRem), "u-me"));
        assertTrue(store.messagesForPeer("u-bob").isEmpty());
    }
}
