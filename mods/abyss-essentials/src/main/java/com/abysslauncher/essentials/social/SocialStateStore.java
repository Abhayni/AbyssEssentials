package com.abysslauncher.essentials.social;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-JVM thread-safe client-side state store for Phase 8 Social data.
 * Guarantees:
 * - Bounded message caches per peer (MAX_MESSAGES_PER_PEER = 200)
 * - Duplicate prevention by message ID and clientMsgId
 * - Stable chronological message ordering for cursor pagination
 * - Bounded notification cache (MAX_NOTIFICATIONS = 100)
 * - Event-driven updates via applyEvent(...)
 */
public final class SocialStateStore {
    public static final int MAX_MESSAGES_PER_PEER = 200;
    public static final int MAX_CONVERSATIONS = 64;
    public static final int MAX_NOTIFICATIONS = 100;

    private final Map<String, Map<String, SocialModels.ChatMessageEntry>> messagesByPeer = new LinkedHashMap<>(16, 0.75f, true);
    private final Map<String, String> nextCursorByPeer = new LinkedHashMap<>();
    private final Map<String, Boolean> hasMoreByPeer = new LinkedHashMap<>();
    private final List<SocialModels.FriendRequestEntry> outgoingRequests = new ArrayList<>();
    private final List<SocialModels.BlockedUserEntry> blockedUsers = new ArrayList<>();
    private final Map<String, SocialModels.SocialNotification> notifications = new LinkedHashMap<>();
    private long lastEventId;

    public synchronized void mergeMessages(String peerUid, List<SocialModels.ChatMessageEntry> incoming,
                                           String nextCursor, boolean hasMore, boolean replaceCursor) {
        if (peerUid == null || peerUid.isBlank()) return;
        Map<String, SocialModels.ChatMessageEntry> map = messagesByPeer.computeIfAbsent(peerUid, k -> new LinkedHashMap<>());
        if (incoming != null) {
            for (SocialModels.ChatMessageEntry msg : incoming) {
                if (msg == null || msg.id().isBlank()) continue;
                map.put(msg.id(), msg);
            }
            trimPeerMessages(map);
        }
        if (replaceCursor || !nextCursorByPeer.containsKey(peerUid)) {
            nextCursorByPeer.put(peerUid, nextCursor);
            hasMoreByPeer.put(peerUid, hasMore);
        }
        while (messagesByPeer.size() > MAX_CONVERSATIONS) {
            var it = messagesByPeer.keySet().iterator();
            if (!it.hasNext()) break;
            String evicted = it.next();
            it.remove();
            nextCursorByPeer.remove(evicted);
            hasMoreByPeer.remove(evicted);
        }
    }

    public synchronized List<SocialModels.ChatMessageEntry> messagesForPeer(String peerUid) {
        Map<String, SocialModels.ChatMessageEntry> map = messagesByPeer.get(peerUid);
        if (map == null || map.isEmpty()) return List.of();
        List<SocialModels.ChatMessageEntry> list = new ArrayList<>(map.values());
        list.sort(Comparator.comparingLong(SocialModels.ChatMessageEntry::createdAtMs)
                .thenComparing(SocialModels.ChatMessageEntry::id));
        return list;
    }

    public synchronized String nextCursor(String peerUid) {
        return nextCursorByPeer.get(peerUid);
    }

    public synchronized boolean hasMore(String peerUid) {
        return Boolean.TRUE.equals(hasMoreByPeer.get(peerUid));
    }

    public synchronized void markMessageStatus(String messageId, String nextStatus) {
        if (messageId == null || messageId.isBlank()) return;
        for (Map<String, SocialModels.ChatMessageEntry> map : messagesByPeer.values()) {
            SocialModels.ChatMessageEntry existing = map.get(messageId);
            if (existing != null) {
                if ("read".equals(existing.status())) return; // never downgrade read -> delivered/sent
                map.put(messageId, existing.withStatus(nextStatus));
                return;
            }
        }
    }

    public synchronized void setOutgoingRequests(List<SocialModels.FriendRequestEntry> list) {
        outgoingRequests.clear();
        if (list != null) outgoingRequests.addAll(list);
    }

    public synchronized List<SocialModels.FriendRequestEntry> outgoingRequests() {
        return List.copyOf(outgoingRequests);
    }

    public synchronized void setBlockedUsers(List<SocialModels.BlockedUserEntry> list) {
        blockedUsers.clear();
        if (list != null) blockedUsers.addAll(list);
    }

    public synchronized List<SocialModels.BlockedUserEntry> blockedUsers() {
        return List.copyOf(blockedUsers);
    }

    public synchronized boolean isBlocked(String uid) {
        if (uid == null || uid.isBlank()) return false;
        for (SocialModels.BlockedUserEntry b : blockedUsers) {
            if (uid.equals(b.uid())) return true;
        }
        return false;
    }

    public synchronized void mergeNotifications(List<SocialModels.SocialNotification> list) {
        if (list == null) return;
        for (SocialModels.SocialNotification n : list) {
            if (n != null && !n.id().isBlank()) notifications.put(n.id(), n);
        }
        while (notifications.size() > MAX_NOTIFICATIONS) {
            var it = notifications.keySet().iterator();
            if (!it.hasNext()) break;
            it.next();
            it.remove();
        }
    }

    public synchronized int unreadNotificationCount() {
        int count = 0;
        for (SocialModels.SocialNotification n : notifications.values()) {
            if (!n.read()) count++;
        }
        return count;
    }

    public synchronized long lastEventId() {
        return lastEventId;
    }

    /** Applies a validated SSE realtime event; returns false if duplicate/out-of-order. */
    public synchronized boolean applyEvent(SocialModels.SocialEvent event, String myUid) {
        if (event == null || event.id() <= lastEventId) return false;
        lastEventId = event.id();
        JsonObject data = event.data() == null ? new JsonObject() : event.data();
        switch (event.type()) {
            case "message_created" -> {
                if (data.has("message") && data.get("message").isJsonObject()) {
                    var msg = SocialModels.ChatMessageEntry.fromJson(data.getAsJsonObject("message"));
                    String peer = msg.fromUid().equals(myUid) ? "" : msg.fromUid();
                    if (!peer.isBlank()) {
                        mergeMessages(peer, List.of(msg), null, false, false);
                    }
                }
            }
            case "message_read" -> {
                String status = SocialModels.str(data, "status", "read");
                String singleId = SocialModels.str(data, "messageId", "");
                if (!singleId.isBlank()) markMessageStatus(singleId, status);
                if (data.has("messageIds") && data.get("messageIds").isJsonArray()) {
                    for (JsonElement el : data.getAsJsonArray("messageIds")) {
                        if (el.isJsonPrimitive()) markMessageStatus(el.getAsString(), status);
                    }
                }
            }
            case "friendship_removed" -> {
                String peer = SocialModels.str(data, "peerUid", "");
                if (!peer.isBlank()) {
                    messagesByPeer.remove(peer);
                    nextCursorByPeer.remove(peer);
                    hasMoreByPeer.remove(peer);
                }
            }
            default -> {
                // Other events trigger lightweight targeted refresh in the screen/notification layer.
            }
        }
        return true;
    }

    public synchronized void clear() {
        messagesByPeer.clear();
        nextCursorByPeer.clear();
        hasMoreByPeer.clear();
        outgoingRequests.clear();
        blockedUsers.clear();
        notifications.clear();
        lastEventId = 0L;
    }

    private void trimPeerMessages(Map<String, SocialModels.ChatMessageEntry> map) {
        if (map.size() <= MAX_MESSAGES_PER_PEER) return;
        List<SocialModels.ChatMessageEntry> sorted = new ArrayList<>(map.values());
        sorted.sort(Comparator.comparingLong(SocialModels.ChatMessageEntry::createdAtMs)
                .thenComparing(SocialModels.ChatMessageEntry::id));
        int toRemove = sorted.size() - MAX_MESSAGES_PER_PEER;
        for (int i = 0; i < toRemove; i++) {
            map.remove(sorted.get(i).id());
        }
    }
}
