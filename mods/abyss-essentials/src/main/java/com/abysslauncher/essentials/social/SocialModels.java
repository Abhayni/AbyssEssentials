package com.abysslauncher.essentials.social;

import com.abysslauncher.essentials.ui.PlainText;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Pure-JVM typed request/response models and safe JSON parsers for Phase 8 Social APIs.
 * Every untrusted string is stripped of formatting/control chars via PlainText.sanitize.
 */
public final class SocialModels {
    private SocialModels() {}

    public enum SocialErrorCode {
        UNKNOWN, AUTH_REQUIRED, AUTH_EXPIRED, RATE_LIMITED, FORBIDDEN, USER_BLOCKED,
        PRIVACY_RESTRICTED, NOT_FRIENDS, USER_NOT_FOUND, DUPLICATE_REQUEST, SELF_REQUEST,
        ALREADY_FRIENDS, REQUEST_NOT_FOUND, REQUEST_EXPIRED, EMPTY_MESSAGE,
        CONVERSATION_NOT_FOUND, PARTY_FULL, INVITE_EXPIRED, INVALID_MEMBER, INVALID_INPUT,
        PAYLOAD_TOO_LARGE, NETWORK_OFFLINE, TIMEOUT, MALFORMED_RESPONSE, ENDPOINT_MISSING;

        public static SocialErrorCode fromWire(String code, int httpStatus) {
            if (code != null && !code.isBlank()) {
                try {
                    return SocialErrorCode.valueOf(code.trim().toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException ignored) {}
            }
            return switch (httpStatus) {
                case 401 -> AUTH_EXPIRED;
                case 403 -> FORBIDDEN;
                case 404, 405, 501 -> ENDPOINT_MISSING;
                case 409 -> DUPLICATE_REQUEST;
                case 413 -> PAYLOAD_TOO_LARGE;
                case 429 -> RATE_LIMITED;
                default -> UNKNOWN;
            };
        }

        public String userMessage(String fallback) {
            return switch (this) {
                case AUTH_REQUIRED, AUTH_EXPIRED -> "Your Abyss session expired. Sign in again in the launcher.";
                case RATE_LIMITED -> "Too many requests. Please wait a moment.";
                case USER_BLOCKED -> "This action is blocked for that player.";
                case PRIVACY_RESTRICTED -> "This player's privacy settings restrict that action.";
                case NOT_FRIENDS -> "You must be friends to do that.";
                case USER_NOT_FOUND -> "Player not found.";
                case DUPLICATE_REQUEST -> "A pending request or invite already exists.";
                case SELF_REQUEST -> "You cannot send a request to yourself.";
                case ALREADY_FRIENDS -> "You are already friends.";
                case REQUEST_EXPIRED, INVITE_EXPIRED -> "That request or invitation has expired.";
                case EMPTY_MESSAGE -> "Message cannot be empty.";
                case PARTY_FULL -> "That party is already full.";
                case NETWORK_OFFLINE -> "Abyss Portal is offline or unreachable.";
                case TIMEOUT -> "Portal request timed out.";
                case MALFORMED_RESPONSE -> "Portal returned invalid data.";
                default -> (fallback == null || fallback.isBlank()) ? "Action could not be completed." : PlainText.sanitize(fallback);
            };
        }
    }

    public record PrivacySettings(
            String friendRequests,
            String privateMessages,
            String partyInvites,
            boolean showOnlineStatus,
            boolean showLastSeen,
            String profileVisibility
    ) {
        public static PrivacySettings defaults() {
            return new PrivacySettings("all", "friends", "friends", true, true, "public");
        }
    }

    public record FriendEntry(
            String uid,
            String username,
            String displayName,
            String mcUuid,
            boolean online,
            boolean inGame,
            String presenceStatus,
            String statusText,
            String joinAddress,
            int unreadCount
    ) {
        public static FriendEntry fromJson(JsonObject o) {
            String uid = firstNonBlank(o, "id", "uid", "abyssId");
            String username = clean(str(o, "username", "Player"), 32);
            String displayName = clean(str(o, "displayName", username), 48);
            String mcUuid = clean(str(o, "mcUuid", ""), 64);
            boolean online = bool(o, "online") || bool(o, "inGame");
            boolean inGame = bool(o, "inGame");
            String presence = str(o, "presenceStatus", inGame ? "in_minecraft" : (online ? "online" : "offline"));
            String statusText = clean(str(o, "statusText", ""), 80);
            String joinAddr = firstNonBlank(o, "serverIp", "serverAddress", "joinAddress");
            int unread = Math.max(0, intVal(o, "unreadCount", 0));
            return new FriendEntry(uid, username, displayName, mcUuid, online, inGame, presence, statusText, joinAddr, unread);
        }
    }

    public record FriendRequestEntry(
            String id,
            String peerUid,
            String peerUsername,
            String status,
            boolean outgoing,
            String expiresAt
    ) {
        public static FriendRequestEntry fromJson(JsonObject o, boolean outgoing) {
            String id = firstNonBlank(o, "id", "requestId");
            String peerUid = outgoing ? firstNonBlank(o, "toUid", "recipientUid") : firstNonBlank(o, "fromUid", "senderUid");
            String peerName = clean(outgoing
                    ? firstNonBlank(o, "toUsername", "displayName", "username")
                    : firstNonBlank(o, "fromUsername", "displayName", "username"), 32);
            if (peerName.isBlank()) peerName = "Player";
            return new FriendRequestEntry(id, peerUid, peerName, str(o, "status", "pending"), outgoing, str(o, "expiresAt", ""));
        }
    }

    public record BlockedUserEntry(String uid, String username, String reason, String blockedAt) {
        public static BlockedUserEntry fromJson(JsonObject o) {
            return new BlockedUserEntry(
                    firstNonBlank(o, "uid", "id"),
                    clean(str(o, "username", "Player"), 32),
                    clean(str(o, "reason", ""), 120),
                    str(o, "blockedAt", "")
            );
        }
    }

    public record ChatMessageEntry(
            String id,
            String conversationId,
            String fromUid,
            String fromUsername,
            String clientMsgId,
            String body,
            boolean deleted,
            String status, // sent | delivered | read
            String createdAt,
            long createdAtMs
    ) {
        public static ChatMessageEntry fromJson(JsonObject o) {
            String id = str(o, "id", "");
            String convId = str(o, "conversationId", "");
            String fromUid = firstNonBlank(o, "fromUid", "fromId", "senderId");
            String fromName = clean(str(o, "fromUsername", "Player"), 32);
            String clientId = str(o, "clientMsgId", "");
            boolean deleted = bool(o, "deleted");
            String body = deleted ? "[Message deleted]" : clean(str(o, "body", ""), 2000);
            String status = str(o, "status", "sent").toLowerCase(Locale.ROOT);
            if (!status.equals("delivered") && !status.equals("read")) status = "sent";
            String createdAt = str(o, "createdAt", "");
            long createdAtMs = longVal(o, "createdAtMs", 0L);
            if (createdAtMs <= 0L && !createdAt.isBlank()) {
                try { createdAtMs = java.time.Instant.parse(createdAt).toEpochMilli(); }
                catch (RuntimeException ignored) {}
            }
            return new ChatMessageEntry(id, convId, fromUid, fromName, clientId, body, deleted, status, createdAt, createdAtMs);
        }

        public ChatMessageEntry withStatus(String nextStatus) {
            return new ChatMessageEntry(id, conversationId, fromUid, fromUsername, clientMsgId, body, deleted, nextStatus, createdAt, createdAtMs);
        }
    }

    public record SocialNotification(
            String id,
            String kind,
            String actorId,
            String entityId,
            String title,
            String body,
            boolean read,
            String createdAt
    ) {
        public static SocialNotification fromJson(JsonObject o) {
            return new SocialNotification(
                    str(o, "id", ""),
                    str(o, "kind", ""),
                    str(o, "actorId", ""),
                    str(o, "entityId", ""),
                    clean(str(o, "title", "Abyss Essentials"), 80),
                    clean(str(o, "body", ""), 240),
                    bool(o, "read"),
                    str(o, "createdAt", "")
            );
        }
    }

    public record PresenceEntry(String status, boolean online, boolean inGame, String mcVersion, String activity, String lastSeenAt) {
        public static PresenceEntry fromJson(JsonObject o) {
            String st = str(o, "status", "offline").toLowerCase(Locale.ROOT);
            return new PresenceEntry(st, bool(o, "online"), bool(o, "inGame"),
                    clean(str(o, "mcVersion", ""), 32), clean(str(o, "activity", ""), 64), str(o, "lastSeenAt", ""));
        }
    }

    public record SocialEvent(long id, String type, long ts, JsonObject data) {}

    public record CursorPage<T>(List<T> items, String nextCursor, boolean hasMore) {
        public static <T> CursorPage<T> empty() {
            return new CursorPage<>(List.of(), null, false);
        }
    }

    public static List<JsonObject> objects(JsonElement el) {
        if (el == null || !el.isJsonArray()) return Collections.emptyList();
        List<JsonObject> out = new ArrayList<>();
        for (JsonElement item : el.getAsJsonArray()) {
            if (item != null && item.isJsonObject()) out.add(item.getAsJsonObject());
        }
        return out;
    }

    public static String clean(String raw, int max) {
        String s = PlainText.sanitize(raw);
        return s.length() <= max ? s : s.substring(0, max);
    }

    public static String str(JsonObject o, String key, String fallback) {
        try {
            return o != null && o.has(key) && !o.get(key).isJsonNull() && o.get(key).isJsonPrimitive()
                    ? o.get(key).getAsString() : fallback;
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    public static String firstNonBlank(JsonObject o, String... keys) {
        for (String k : keys) {
            String v = str(o, k, "").trim();
            if (!v.isBlank()) return v;
        }
        return "";
    }

    public static boolean bool(JsonObject o, String key) {
        try {
            return o != null && o.has(key) && o.get(key).isJsonPrimitive() && o.get(key).getAsBoolean();
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    public static int intVal(JsonObject o, String key, int fallback) {
        try {
            return o != null && o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsInt() : fallback;
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    public static long longVal(JsonObject o, String key, long fallback) {
        try {
            return o != null && o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsLong() : fallback;
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    public static JsonArray array(JsonObject o, String key) {
        return o != null && o.has(key) && o.get(key).isJsonArray() ? o.getAsJsonArray(key) : new JsonArray();
    }
}
