package com.abysslauncher.essentials.world;

import com.abysslauncher.essentials.net.AddressValidator;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-JVM inbox for Free Tunnel / LAN world invites sent over Abyss Portal DMs.
 * Enforces:
 * - Friend-only authorization (rejects non-friends and self-invites)
 * - Strict address validation via AddressValidator (blocks injection/control chars)
 * - Invitation expiration (default 30 min, explicit [exp:epochSec] clamped 5 min..2 hr)
 * - Authorized revocation ([Abyss World Closed] — only original host can revoke)
 * - Duplicate suppression (messageId + 60s identical-invite cooldown)
 * - 3 permission scopes: INVITE_ONLY, FRIENDS_ONLY, PUBLIC_FRIENDS
 * - Configurable player limits (2..16, default 8)
 */
public final class WorldInviteInbox {
    public static final int MIN_PLAYERS = 2;
    public static final int DEFAULT_MAX_PLAYERS = 8;
    public static final int MAX_PLAYERS_HARD_CAP = 16;

    private static final int MAX_ENTRIES = 24;
    static final int MAX_REVOKED_IDS = 1024;
    static final int MAX_SEEN_IDS = 2048;
    public static final long DEFAULT_EXPIRY_MS = 30 * 60_000L;
    private static final long MIN_TTL_MS = 5 * 60_000L;
    private static final long MAX_TTL_MS = 2 * 60 * 60_000L;
    private static final long DEDUP_COOLDOWN_MS = 60_000L;

    public enum PermissionScope {
        INVITE_ONLY("invite-only", "Invite Only", "Invite", "INVITED"),
        FRIENDS_ONLY("friends-only", "Friends Only", "Friends", "FRIENDS"),
        PUBLIC_FRIENDS("public-friends", "Public Friends", "Public", "PUBLIC");

        public final String apiValue;
        public final String displayLabel;
        public final String messageTag;
        public final String badge;

        PermissionScope(String apiValue, String displayLabel, String messageTag, String badge) {
            this.apiValue = apiValue;
            this.displayLabel = displayLabel;
            this.messageTag = messageTag;
            this.badge = badge;
        }

        public boolean isSharedToFriends() { return this != INVITE_ONLY; }

        public static PermissionScope fromApiValue(String raw) {
            if ("friends-only".equalsIgnoreCase(raw) || "friends".equalsIgnoreCase(raw)) return FRIENDS_ONLY;
            if ("public-friends".equalsIgnoreCase(raw) || "public".equalsIgnoreCase(raw)) return PUBLIC_FRIENDS;
            return INVITE_ONLY;
        }

        public PermissionScope next() {
            return switch (this) {
                case INVITE_ONLY -> FRIENDS_ONLY;
                case FRIENDS_ONLY -> PUBLIC_FRIENDS;
                case PUBLIC_FRIENDS -> INVITE_ONLY;
            };
        }
    }

    private static final Pattern INVITE_PATTERN = Pattern.compile(
            "^\\[Abyss World (Invite|Friends|Public)]\\s+(.+?)\\s+[—-]\\s+(\\S+?)(?:\\s+\\(max\\s+(\\d+)\\))?(?:\\s+\\[exp:(\\d+)])?\\s*$"
    );
    private static final Pattern REVOKE_PATTERN = Pattern.compile(
            "^\\[Abyss World Closed]\\s+(.+?)\\s+[—-]\\s+(\\S+?)\\s*$"
    );

    private static final Map<String, InviteEntry> BY_HOST_AND_ADDR = new HashMap<>();
    private static final Map<String, RelayInvite> BY_RELAY_ID = new HashMap<>();
    private static final Set<String> SEEN_MESSAGE_IDS = java.util.Collections.newSetFromMap(
            new java.util.LinkedHashMap<>(128, 0.75f, false) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
                    return size() > MAX_SEEN_IDS;
                }
            });
    private static final Set<String> REVOKED_MESSAGE_IDS = java.util.Collections.newSetFromMap(
            new java.util.LinkedHashMap<>(128, 0.75f, false) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
                    return size() > MAX_REVOKED_IDS;
                }
            });

    private WorldInviteInbox() {}

    public static int clampMaxPlayers(int value) {
        if (value <= 0) return DEFAULT_MAX_PLAYERS;
        return Math.max(MIN_PLAYERS, Math.min(MAX_PLAYERS_HARD_CAP, value));
    }

    public static String sanitizeWorldName(String raw) {
        if (raw == null || raw.isBlank()) return "Survival World";
        String cleaned = raw.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ')
                .replace("[Abyss World", "World").replace("—", "-").trim();
        if (cleaned.isBlank()) return "Survival World";
        return cleaned.length() > 40 ? cleaned.substring(0, 40).trim() : cleaned;
    }

    public static String formatInviteMessage(String worldName, String address, PermissionScope scope, int maxPlayers, long nowMs) {
        String safeWorld = sanitizeWorldName(worldName);
        PermissionScope safeScope = scope == null ? PermissionScope.INVITE_ONLY : scope;
        int cap = clampMaxPlayers(maxPlayers);
        long expSec = (nowMs + DEFAULT_EXPIRY_MS) / 1000L;
        return "[Abyss World " + safeScope.messageTag + "] " + safeWorld + " — " + address.trim()
                + " (max " + cap + ") [exp:" + expSec + "]";
    }

    public static String formatRevokeMessage(String worldName, String address) {
        return "[Abyss World Closed] " + sanitizeWorldName(worldName) + " — " + address.trim();
    }

    public static ParsedInvite parseMessage(String body) {
        return parseMessage(body, System.currentTimeMillis());
    }

    public static ParsedInvite parseMessage(String body, long nowMs) {
        if (body == null || body.isBlank()) return null;
        String trimmed = body.trim();
        if (trimmed.contains("\n") || trimmed.contains("\r")) return null;
        Matcher m = INVITE_PATTERN.matcher(trimmed);
        if (!m.matches()) return null;
        PermissionScope scope = switch (m.group(1)) {
            case "Friends" -> PermissionScope.FRIENDS_ONLY;
            case "Public" -> PermissionScope.PUBLIC_FRIENDS;
            default -> PermissionScope.INVITE_ONLY;
        };
        String worldName = sanitizeWorldName(m.group(2));
        if (worldName.isBlank()) return null;
        AddressValidator.AddressInfo addrInfo = AddressValidator.analyze(m.group(3));
        if (!addrInfo.valid()) return null;

        int maxPlayers = DEFAULT_MAX_PLAYERS;
        if (m.group(4) != null) {
            try {
                maxPlayers = clampMaxPlayers(Integer.parseInt(m.group(4)));
            } catch (NumberFormatException ignored) {
                maxPlayers = DEFAULT_MAX_PLAYERS;
            }
        }

        long expiresAtMs = nowMs + DEFAULT_EXPIRY_MS;
        if (m.group(5) != null) {
            try {
                long parsedExpMs = Long.parseLong(m.group(5)) * 1000L;
                if (parsedExpMs <= nowMs) {
                    return null; // Already expired
                }
                long ttl = parsedExpMs - nowMs;
                expiresAtMs = nowMs + Math.max(MIN_TTL_MS, Math.min(MAX_TTL_MS, ttl));
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return new ParsedInvite(worldName, addrInfo.normalized(), scope, maxPlayers, expiresAtMs);
    }

    public static ParsedRevoke parseRevokeMessage(String body) {
        if (body == null || body.isBlank()) return null;
        String trimmed = body.trim();
        if (trimmed.contains("\n") || trimmed.contains("\r")) return null;
        Matcher m = REVOKE_PATTERN.matcher(trimmed);
        if (!m.matches()) return null;
        AddressValidator.AddressInfo addrInfo = AddressValidator.analyze(m.group(2));
        if (!addrInfo.valid()) return null;
        return new ParsedRevoke(sanitizeWorldName(m.group(1)), addrInfo.normalized());
    }

    public static synchronized InviteResult processFriendMessage(
            String messageId, String senderUid, String myUid, String senderName,
            JsonObject senderFriendObj, String body, boolean announceAllowed) {
        return processFriendMessage(messageId, senderUid, myUid, senderName, senderFriendObj, body, announceAllowed, System.currentTimeMillis());
    }

    public static synchronized InviteResult processFriendMessage(
            String messageId, String senderUid, String myUid, String senderName,
            JsonObject senderFriendObj, String body, boolean announceAllowed, long nowMs) {
        pruneExpired(nowMs);
        // Authorization: must be a verified friend and never self
        if (senderFriendObj == null || senderUid == null || senderUid.isBlank()) {
            return InviteResult.ignored();
        }
        if (myUid != null && !myUid.isBlank() && myUid.equals(senderUid)) {
            return InviteResult.ignored();
        }
        // Check revocation first (only the same host UID can revoke their own address)
        ParsedRevoke revoke = parseRevokeMessage(body);
        if (revoke != null) {
            String key = keyOf(senderUid, revoke.address());
            InviteEntry removed = BY_HOST_AND_ADDR.remove(key);
            if (removed != null) {
                rememberRevokedId(removed.id());
                return InviteResult.revoked(removed.id());
            }
            return InviteResult.ignored();
        }

        ParsedInvite parsed = parseMessage(body, nowMs);
        if (parsed == null) return InviteResult.ignored();

        if (messageId != null && !messageId.isBlank()) {
            if (REVOKED_MESSAGE_IDS.contains(messageId) || SEEN_MESSAGE_IDS.contains(messageId)) {
                return InviteResult.ignored();
            }
        }

        String key = keyOf(senderUid, parsed.address());
        InviteEntry existing = BY_HOST_AND_ADDR.get(key);
        // Suppress duplicate invite spam from the same host+address+scope within cooldown window
        if (existing != null && existing.scope() == parsed.scope() && (nowMs - existing.receivedAtMs()) < DEDUP_COOLDOWN_MS) {
            if (messageId != null && !messageId.isBlank()) SEEN_MESSAGE_IDS.add(messageId);
            return InviteResult.ignored();
        }

        String id = (messageId == null || messageId.isBlank()) ? (key + ":" + nowMs) : messageId;
        SEEN_MESSAGE_IDS.add(id);
        InviteEntry entry = new InviteEntry(
                id,
                senderUid,
                senderName == null || senderName.isBlank() ? "Friend" : senderName.trim(),
                senderFriendObj.deepCopy(),
                parsed.worldName(),
                parsed.address(),
                parsed.scope(),
                parsed.maxPlayers(),
                nowMs,
                parsed.expiresAtMs()
        );
        BY_HOST_AND_ADDR.put(key, entry);
        enforceCap();
        return announceAllowed ? InviteResult.added(entry) : InviteResult.silent();
    }

    public static Map<String, JsonObject> indexFriends(JsonObject bootstrap) {
        Map<String, JsonObject> map = new HashMap<>();
        if (bootstrap == null || !bootstrap.has("friends") || !bootstrap.get("friends").isJsonArray()) return map;
        JsonArray friends = bootstrap.getAsJsonArray("friends");
        for (JsonElement el : friends) {
            if (!el.isJsonObject()) continue;
            JsonObject f = el.getAsJsonObject();
            String id = string(f, "id");
            String uid = string(f, "uid");
            if (!id.isBlank()) map.put(id, f);
            if (!uid.isBlank()) map.put(uid, f);
        }
        return map;
    }

    public static synchronized List<InviteEntry> all() {
        return all(System.currentTimeMillis());
    }

    public static synchronized List<InviteEntry> all(long nowMs) {
        pruneExpired(nowMs);
        List<InviteEntry> list = new ArrayList<>(BY_HOST_AND_ADDR.values());
        list.sort(Comparator.comparingLong(InviteEntry::receivedAtMs).reversed());
        return list;
    }

    public static synchronized InviteEntry latest() {
        return latest(System.currentTimeMillis());
    }

    public static synchronized InviteEntry latest(long nowMs) {
        List<InviteEntry> list = all(nowMs);
        return list.isEmpty() ? null : list.get(0);
    }

    public static synchronized int count() {
        return count(System.currentTimeMillis());
    }

    public static synchronized int count(long nowMs) {
        pruneExpired(nowMs);
        return BY_HOST_AND_ADDR.size();
    }

    public static synchronized void dismiss(String id) {
        if (id == null || id.isBlank()) return;
        BY_HOST_AND_ADDR.entrySet().removeIf(e -> id.equals(e.getValue().id()));
        rememberRevokedId(id);
    }

    public static synchronized void updateRelayInvites(List<RelayInvite> invites, long nowMs) {
        BY_RELAY_ID.clear();
        if (invites == null) return;
        for (RelayInvite invite : invites) {
            if (invite == null || invite.id() == null || invite.id().isBlank()) continue;
            if (invite.expiresAtMs() > 0 && invite.expiresAtMs() <= nowMs) continue;
            if (REVOKED_MESSAGE_IDS.contains(invite.id())) continue;
            BY_RELAY_ID.put(invite.id(), invite);
        }
    }

    public static synchronized RelayInvite latestRelay(long nowMs) {
        pruneExpired(nowMs);
        return BY_RELAY_ID.values().stream()
                .max(Comparator.comparingLong(RelayInvite::receivedAtMs))
                .orElse(null);
    }

    public static synchronized int relayCount(long nowMs) {
        pruneExpired(nowMs);
        return BY_RELAY_ID.size();
    }

    public static synchronized int totalCount() {
        long now = System.currentTimeMillis();
        pruneExpired(now);
        return BY_HOST_AND_ADDR.size() + BY_RELAY_ID.size();
    }

    public static synchronized void removeRelayInvite(String id) {
        if (id == null || id.isBlank()) return;
        BY_RELAY_ID.remove(id);
        rememberRevokedId(id);
    }

    public static synchronized LatestJoinable latestAny() {
        long now = System.currentTimeMillis();
        InviteEntry dm = latest(now);
        RelayInvite relay = latestRelay(now);
        if (dm == null && relay == null) return null;
        if (dm != null && (relay == null || dm.receivedAtMs() >= relay.receivedAtMs())) {
            return new LatestJoinable(dm, null);
        }
        return new LatestJoinable(null, relay);
    }

    public static synchronized void clear() {
        BY_HOST_AND_ADDR.clear();
        BY_RELAY_ID.clear();
        SEEN_MESSAGE_IDS.clear();
        REVOKED_MESSAGE_IDS.clear();
    }

    private static String keyOf(String hostUid, String address) {
        return hostUid + "|" + address.toLowerCase(Locale.ROOT);
    }

    private static void rememberRevokedId(String id) {
        if (id == null || id.isBlank()) return;
        REVOKED_MESSAGE_IDS.add(id);
    }

    private static void pruneExpired(long nowMs) {
        BY_HOST_AND_ADDR.entrySet().removeIf(e -> e.getValue().expiresAtMs() <= nowMs);
        BY_RELAY_ID.entrySet().removeIf(e -> e.getValue().expiresAtMs() > 0 && e.getValue().expiresAtMs() <= nowMs);
    }

    private static void enforceCap() {
        if (BY_HOST_AND_ADDR.size() <= MAX_ENTRIES) return;
        List<Map.Entry<String, InviteEntry>> entries = new ArrayList<>(BY_HOST_AND_ADDR.entrySet());
        entries.sort(Comparator.comparingLong(e -> e.getValue().receivedAtMs()));
        int toRemove = BY_HOST_AND_ADDR.size() - MAX_ENTRIES;
        for (int i = 0; i < toRemove && i < entries.size(); i++) {
            BY_HOST_AND_ADDR.remove(entries.get(i).getKey());
        }
    }

    private static String string(JsonObject obj, String key) {
        try { return obj != null && obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsString().trim() : ""; }
        catch (RuntimeException ignored) { return ""; }
    }

    public record ParsedInvite(String worldName, String address, PermissionScope scope, int maxPlayers, long expiresAtMs) {}
    public record ParsedRevoke(String worldName, String address) {}
    public record InviteResult(InviteEntry addedEntry, String revokedId) {
        static InviteResult ignored() { return new InviteResult(null, null); }
        static InviteResult silent() { return new InviteResult(null, null); }
        static InviteResult added(InviteEntry entry) { return new InviteResult(entry, null); }
        static InviteResult revoked(String id) { return new InviteResult(null, id); }
    }
    public record RelayInvite(
            String id,
            String hostName,
            String worldName,
            String directAddress,
            int maxPlayers,
            long receivedAtMs,
            long expiresAtMs
    ) {}
    public record LatestJoinable(InviteEntry dmInvite, RelayInvite relayInvite) {}
    public record InviteEntry(
            String id,
            String hostUid,
            String hostName,
            JsonObject hostProfile,
            String worldName,
            String address,
            PermissionScope scope,
            int maxPlayers,
            long receivedAtMs,
            long expiresAtMs
    ) {
        public boolean publicToFriends() { return scope.isSharedToFriends(); }
        public boolean isExpired(long nowMs) { return expiresAtMs <= nowMs; }
    }
}
