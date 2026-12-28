package com.abysslauncher.essentials.notify;

import com.abysslauncher.essentials.AbyssEssentialsClient;
import com.abysslauncher.essentials.api.LauncherApi;
import com.abysslauncher.essentials.api.PortalApi;
import com.abysslauncher.essentials.auth.PortalSession;
import com.abysslauncher.essentials.world.WorldInviteInbox;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.client.rendering.v1.HudLayerRegistrationCallback;
import net.fabricmc.fabric.api.client.rendering.v1.IdentifiedLayer;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.util.Identifier;

public final class NotificationService {
    private static final Identifier HUD_LAYER_ID = Identifier.of("abyss_essentials", "notifications");
    private static final int MAX_SEEN_IDS = 1024;
    private static final long INVITE_POPUP_TTL_MS = 15_000;
    private static final ArrayDeque<Toast> TOASTS = new ArrayDeque<>();
    private static final ArrayDeque<InvitePopup> INVITE_POPUPS = new ArrayDeque<>();
    private static final Map<String, Boolean> ONLINE = new HashMap<>();
    private static final Set<String> REQUESTS = boundedSet();
    private static final Set<String> MESSAGES = boundedSet();
    private static final Set<String> PARTY_INVITES = boundedSet();
    private static final Set<String> WORLD_INVITES = boundedSet();
    private static long nextPoll;
    private static boolean pending;
    private static boolean primed;
    private static int errorBackoff = 1;
    private static volatile int unreadCount;

    private NotificationService() {}

    private static Set<String> boundedSet() {
        return java.util.Collections.synchronizedSet(java.util.Collections.newSetFromMap(
                new java.util.LinkedHashMap<>(64, 0.75f, false) {
                    @Override
                    protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
                        return size() > MAX_SEEN_IDS;
                    }
                }));
    }

    public static int unreadCount() { return unreadCount; }

    public static void clearUnread() { unreadCount = 0; }

    public static void registerHud() {
        HudLayerRegistrationCallback.EVENT.register(drawer ->
                drawer.attachLayerAfter(IdentifiedLayer.SUBTITLES, HUD_LAYER_ID, NotificationService::render));
    }

    public static void onRealtimeEvent(com.abysslauncher.essentials.social.SocialModels.SocialEvent evt) {
        if (evt == null) return;
        JsonObject d = evt.data() == null ? new JsonObject() : evt.data();
        switch (evt.type()) {
            case "friend_request_received" -> {
                if (!NotificationPrefs.isMuted(NotificationPrefs.Kind.FRIEND_REQUEST)) {
                    JsonObject req = d.has("request") && d.get("request").isJsonObject() ? d.getAsJsonObject("request") : d;
                    push("Friend request", string(req, "fromUsername") + " sent a request", 0xFFFF6E57);
                    unreadCount++;
                }
            }
            case "friendship_created" -> {
                push("Friend added", "You have a new friend!", 0xFF34D399);
                unreadCount++;
            }
            case "message_created" -> {
                if (!NotificationPrefs.isMuted(NotificationPrefs.Kind.MESSAGE)) {
                    JsonObject msg = d.has("message") && d.get("message").isJsonObject() ? d.getAsJsonObject("message") : d;
                    String id = string(msg, "id");
                    if (id.isBlank() || MESSAGES.add(id)) {
                        push("New message", string(msg, "body"), 0xFFFFA263);
                        unreadCount++;
                    }
                }
            }
            case "party_invitation_received" -> {
                if (!NotificationPrefs.isMuted(NotificationPrefs.Kind.PARTY_INVITE)) {
                    String fromName = string(d, "fromUsername");
                    if (fromName.isBlank()) fromName = "A friend";
                    push("Party invite", fromName + " invited you to a party", 0xFF22D3EE);
                    unreadCount++;
                }
            }
            case "party_member_joined" -> {
                String name = string(d, "username");
                push("Party update", (name.isBlank() ? "A player" : name) + " joined the party", 0xFF34D399);
            }
            case "party_leader_changed" -> push("Party leader", "Party leadership was transferred", 0xFFFBBF24);
            case "party_disbanded" -> push("Party closed", "The party was disbanded", 0xFFF87171);
            default -> {}
        }
    }

    public static void tick(MinecraftClient client) {
        boolean activeContext = client.player != null || client.currentScreen instanceof MultiplayerScreen;
        long pollInterval = com.abysslauncher.essentials.social.SocialRealtimeClient.shared().recommendedPollIntervalMs();
        if (!activeContext || pending || System.currentTimeMillis() < nextPoll) return;
        if (!NotificationPrefs.hasEnabledCategory()) { nextPoll = System.currentTimeMillis() + pollInterval; return; }
        var optional = PortalSession.read();
        if (optional.isEmpty()) {
            primed = false;
            ONLINE.clear(); REQUESTS.clear(); MESSAGES.clear(); PARTY_INVITES.clear(); WORLD_INVITES.clear();
            INVITE_POPUPS.clear();
            WorldInviteInbox.clear();
            unreadCount = 0;
            com.abysslauncher.essentials.social.SocialRealtimeClient.shared().stop();
            nextPoll = System.currentTimeMillis() + pollInterval;
            return;
        }
        PortalSession session = optional.get();
        if (com.abysslauncher.essentials.social.SocialRealtimeClient.shared().state()
                == com.abysslauncher.essentials.social.SocialRealtimeClient.State.DISCONNECTED && !PortalApi.isAuthExpired()) {
            com.abysslauncher.essentials.social.SocialRealtimeClient.shared().start(session,
                    evt -> client.execute(() -> onRealtimeEvent(evt)));
        }
        pending = true;
        new LauncherApi(new PortalApi(session)).bootstrap().whenComplete((data, failure) -> client.execute(() -> {
            pending = false;
            long nextInterval = com.abysslauncher.essentials.social.SocialRealtimeClient.shared().recommendedPollIntervalMs();
            nextPoll = System.currentTimeMillis() + nextInterval;
            if (failure == null && data != null && data.isJsonObject()) {
                errorBackoff = 1;
                observe(data.getAsJsonObject());
            } else if (PortalApi.isAuthFailure(failure)) {
                errorBackoff = 12;
                nextPoll = System.currentTimeMillis() + nextInterval * errorBackoff;
                com.abysslauncher.essentials.social.SocialRealtimeClient.shared().stop();
                push("Abyss session expired", "Sign in again in Abyss Launcher", 0xFFF87171);
            } else {
                errorBackoff = Math.min(errorBackoff * 2, 12);
                nextPoll = System.currentTimeMillis() + nextInterval * errorBackoff;
            }
        }));
    }

    public static void observeSnapshot(JsonObject data) {
        if (data != null) observe(data);
    }

    private static void observe(JsonObject data) {
        Map<String, JsonObject> friendsByUid = WorldInviteInbox.indexFriends(data);
        JsonArray friends = array(data.get("friends"));
        for (JsonElement entry : friends) {
            if (!entry.isJsonObject()) continue;
            JsonObject f = entry.getAsJsonObject();
            String uid = string(f, "id");
            if (uid.isBlank()) uid = string(f, "uid");
            boolean online = bool(f, "online") || bool(f, "inGame");
            boolean previous = ONLINE.getOrDefault(uid, false);
            if (primed && !uid.isBlank() && online && !previous && !NotificationPrefs.isMuted(NotificationPrefs.Kind.FRIEND_ONLINE)) {
                push("Friend online", string(f, "username") + " is online", 0xFFFF8D4D);
            }
            ONLINE.put(uid, online);
        }

        JsonArray incoming = array(data.get("incoming"));
        for (JsonElement entry : incoming) {
            if (!entry.isJsonObject()) continue;
            JsonObject request = entry.getAsJsonObject();
            String id = string(request, "id");
            if (primed && !id.isBlank() && REQUESTS.add(id) && !NotificationPrefs.isMuted(NotificationPrefs.Kind.FRIEND_REQUEST)) {
                push("Friend request", string(request, "fromUsername") + " sent a request", 0xFFFF6E57);
            } else if (!id.isBlank()) REQUESTS.add(id);
        }

        JsonObject peers = data.has("messagesByPeer") && data.get("messagesByPeer").isJsonObject()
                ? data.getAsJsonObject("messagesByPeer") : new JsonObject();
        JsonObject profile = data.has("profile") && data.get("profile").isJsonObject() ? data.getAsJsonObject("profile") : null;
        String myUid = string(profile, "uid");
        if (myUid.isBlank()) myUid = string(profile, "id");
        for (Map.Entry<String, JsonElement> peer : peers.entrySet()) {
            if (!peer.getValue().isJsonArray()) continue;
            for (JsonElement messageEl : peer.getValue().getAsJsonArray()) {
                if (!messageEl.isJsonObject()) continue;
                JsonObject message = messageEl.getAsJsonObject();
                String id = string(message, "id");
                String sender = string(message, "fromId");
                if (sender.isBlank()) sender = string(message, "fromUid");
                String body = string(message, "body");
                boolean inbound = !myUid.isBlank() && !sender.isBlank() && !sender.equals(myUid);
                if (inbound) {
                    JsonObject friendObj = friendsByUid.get(sender);
                    if (friendObj != null) {
                        String friendName = string(friendObj, "username");
                        var result = WorldInviteInbox.processFriendMessage(
                                id, sender, myUid, friendName, friendObj, body, primed);
                        if (result.revokedId() != null) {
                            INVITE_POPUPS.removeIf(p -> p.inviteId().equals(result.revokedId()));
                            if (!id.isBlank()) MESSAGES.add(id);
                            continue;
                        }
                        if (result.addedEntry() != null && !NotificationPrefs.isMuted(NotificationPrefs.Kind.WORLD_INVITE)) {
                            pushInvitePopup(result.addedEntry());
                            if (!id.isBlank()) MESSAGES.add(id);
                            continue;
                        }
                    }
                }
                if (primed && inbound && !id.isBlank() && MESSAGES.add(id) && !NotificationPrefs.isMuted(NotificationPrefs.Kind.MESSAGE)) {
                    push("New message", body, 0xFFFFA263);
                } else if (!id.isBlank()) MESSAGES.add(id);
            }
        }
        JsonArray partyInvites = array(data.get("partyInvites"));
        for (JsonElement entry : partyInvites) {
            if (!entry.isJsonObject()) continue;
            JsonObject invite = entry.getAsJsonObject();
            String id = string(invite, "id");
            if (id.isBlank()) id = string(invite, "inviteId");
            String fromName = string(invite, "fromUsername");
            if (fromName.isBlank()) fromName = "A friend";
            if (primed && !id.isBlank() && PARTY_INVITES.add(id) && !NotificationPrefs.isMuted(NotificationPrefs.Kind.PARTY_INVITE)) {
                push("Party invite", fromName + " invited you to a party", 0xFF22D3EE);
            } else if (!id.isBlank()) PARTY_INVITES.add(id);
        }
        JsonArray worldInvites = array(data.get("worldInvites"));
        long nowMs = System.currentTimeMillis();
        java.util.List<WorldInviteInbox.RelayInvite> parsedRelay = new java.util.ArrayList<>();
        Set<String> activeRelayIds = new HashSet<>();
        for (JsonElement entry : worldInvites) {
            if (!entry.isJsonObject()) continue;
            JsonObject invite = entry.getAsJsonObject();
            String id = string(invite, "id");
            if (id.isBlank()) id = string(invite, "inviteId");
            if (id.isBlank()) continue;
            String fromName = string(invite, "fromUsername");
            if (fromName.isBlank()) fromName = "A friend";
            String worldName = string(invite, "worldName");
            if (worldName.isBlank()) worldName = "Friend's World";
            String directAddr = string(invite, "joinAddress");
            if (directAddr.isBlank()) directAddr = string(invite, "relayAddress");
            int maxP = WorldInviteInbox.DEFAULT_MAX_PLAYERS;
            try {
                if (invite.has("maxPlayers") && !invite.get("maxPlayers").isJsonNull()) {
                    maxP = WorldInviteInbox.clampMaxPlayers(invite.get("maxPlayers").getAsInt());
                }
            } catch (RuntimeException ignored) {}
            long expMs = nowMs + WorldInviteInbox.DEFAULT_EXPIRY_MS;
            String expIso = string(invite, "expiresAt");
            if (!expIso.isBlank()) {
                try { expMs = java.time.Instant.parse(expIso).toEpochMilli(); }
                catch (RuntimeException ignored) {}
            }
            if (expMs <= nowMs) continue;
            activeRelayIds.add(id);
            WorldInviteInbox.RelayInvite relayEntry = new WorldInviteInbox.RelayInvite(
                    id, fromName, worldName, directAddr, maxP, nowMs, expMs);
            parsedRelay.add(relayEntry);
            if (primed && WORLD_INVITES.add(id) && !NotificationPrefs.isMuted(NotificationPrefs.Kind.WORLD_INVITE)) {
                pushRelayPopup(relayEntry);
            } else {
                WORLD_INVITES.add(id);
            }
        }
        WorldInviteInbox.updateRelayInvites(parsedRelay, nowMs);
        INVITE_POPUPS.removeIf(p -> p.relay() && !activeRelayIds.contains(p.inviteId()));
        primed = true;
    }

    private static void push(String title, String message, int color) {
        String safeTitle = com.abysslauncher.essentials.ui.PlainText.sanitize(title);
        String safeMsg = com.abysslauncher.essentials.ui.PlainText.sanitize(message);
        TOASTS.addLast(new Toast(safeTitle, safeMsg, color, System.currentTimeMillis() + 4_500));
        while (TOASTS.size() > 3) TOASTS.removeFirst();
    }

    private static void pushInvitePopup(WorldInviteInbox.InviteEntry entry) {
        long now = System.currentTimeMillis();
        INVITE_POPUPS.removeIf(p -> p.inviteId().equals(entry.id()));
        String title = entry.publicToFriends() ? "Friend World Open!" : "World Invite!";
        String detail = com.abysslauncher.essentials.ui.PlainText.sanitize(
                entry.hostName() + " • " + entry.worldName() + " (max " + entry.maxPlayers() + ")");
        int accent = entry.publicToFriends() ? 0xFF22D3EE : 0xFF34D399;
        INVITE_POPUPS.addLast(new InvitePopup(entry.id(), title, detail, accent, now, now + INVITE_POPUP_TTL_MS, false));
        while (INVITE_POPUPS.size() > 2) INVITE_POPUPS.removeFirst();
    }

    private static void pushRelayPopup(WorldInviteInbox.RelayInvite entry) {
        long now = System.currentTimeMillis();
        INVITE_POPUPS.removeIf(p -> p.inviteId().equals(entry.id()));
        String detail = com.abysslauncher.essentials.ui.PlainText.sanitize(
                entry.hostName() + " • " + entry.worldName() + " (max " + entry.maxPlayers() + ")");
        INVITE_POPUPS.addLast(new InvitePopup(entry.id(), "Abyss Relay Invite!", detail, 0xFF22D3EE, now, now + INVITE_POPUP_TTL_MS, true));
        while (INVITE_POPUPS.size() > 2) INVITE_POPUPS.removeFirst();
    }

    private static void render(DrawContext context, RenderTickCounter tickCounter) {
        MinecraftClient mc = MinecraftClient.getInstance();
        int sw = mc.getWindow().getScaledWidth();
        int sh = mc.getWindow().getScaledHeight();
        long now = System.currentTimeMillis();

        // Standard toasts (top-right)
        TOASTS.removeIf(toast -> toast.until() < now);
        int y = 10;
        for (Toast toast : TOASTS) {
            int w = Math.min(260, Math.max(140, sw - 20));
            int x = sw - w - 10;
            context.fill(x, y, x + w, y + 38, 0xF0191415);
            context.fill(x, y, x + 3, y + 38, toast.color());
            context.drawTextWithShadow(mc.textRenderer, toast.title(), x + 10, y + 6, 0xFFFFC49A);
            context.drawTextWithShadow(mc.textRenderer, trim(toast.message(), Math.max(12, w / 6)), x + 10, y + 21, 0xFFF2E8E3);
            y += 44;
        }

        // Actionable world invite popups (bottom-right)
        INVITE_POPUPS.removeIf(popup -> popup.until() < now);
        int py = sh - 58;
        String joinKey = AbyssEssentialsClient.joinInviteKeyLabel();
        for (InvitePopup popup : INVITE_POPUPS) {
            int w = Math.min(248, Math.max(168, sw - 20));
            int x = sw - w - 10;
            context.fill(x, py, x + w, py + 48, 0xF5141012);
            context.fill(x, py, x + 4, py + 48, popup.color());
            context.fill(x, py, x + w, py + 1, popup.color());
            context.drawTextWithShadow(mc.textRenderer, popup.title(), x + 10, py + 6, popup.color());
            context.drawTextWithShadow(mc.textRenderer, trim(popup.detail(), Math.max(14, (w - 14) / 6)), x + 10, py + 19, 0xFFF5ECE8);
            context.drawTextWithShadow(mc.textRenderer, "Press [" + joinKey + "] to Join (1-click)", x + 10, py + 32, 0xFF86EFAC);

            // Live countdown bar
            float remain = Math.max(0f, Math.min(1f, (popup.until() - now) / (float) Math.max(1L, popup.until() - popup.createdAt())));
            int barW = Math.round((w - 4) * remain);
            context.fill(x + 4, py + 45, x + 4 + barW, py + 48, popup.color());
            py -= 54;
        }
    }

    private static JsonArray array(JsonElement value) { return value != null && value.isJsonArray() ? value.getAsJsonArray() : new JsonArray(); }
    private static String string(JsonObject object, String key) {
        try { return object != null && object.has(key) && !object.get(key).isJsonNull() ? object.get(key).getAsString() : ""; }
        catch (RuntimeException ignored) { return ""; }
    }
    private static boolean bool(JsonObject object, String key) {
        try { return object != null && object.has(key) && object.get(key).getAsBoolean(); } catch (RuntimeException ignored) { return false; }
    }
    private static String trim(String value, int max) { return value.length() <= max ? value : value.substring(0, Math.max(1, max - 1)) + "…"; }
    private record Toast(String title, String message, int color, long until) {}
    private record InvitePopup(String inviteId, String title, String detail, int color, long createdAt, long until, boolean relay) {}
}
