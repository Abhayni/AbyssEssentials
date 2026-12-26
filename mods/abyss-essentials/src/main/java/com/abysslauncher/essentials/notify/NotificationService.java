package com.abysslauncher.essentials.notify;

import com.abysslauncher.essentials.api.LauncherApi;
import com.abysslauncher.essentials.api.PortalApi;
import com.abysslauncher.essentials.auth.PortalSession;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;

public final class NotificationService {
    private static final long POLL_INTERVAL_MS = 25_000;
    private static final ArrayDeque<Toast> TOASTS = new ArrayDeque<>();
    private static final Map<String, Boolean> ONLINE = new HashMap<>();
    private static final Set<String> REQUESTS = new HashSet<>();
    private static final Set<String> MESSAGES = new HashSet<>();
    private static long nextPoll;
    private static boolean pending;
    private static boolean primed;
    private static int errorBackoff = 1;

    private NotificationService() {}

    public static void registerHud() {
        HudRenderCallback.EVENT.register(NotificationService::render);
    }

    public static void tick(MinecraftClient client) {
        if (client.player == null || pending || System.currentTimeMillis() < nextPoll) return;
        if (!NotificationPrefs.hasEnabledCategory()) { nextPoll = System.currentTimeMillis() + POLL_INTERVAL_MS; return; }
        var optional = PortalSession.read();
        if (optional.isEmpty()) {
            primed = false;
            ONLINE.clear(); REQUESTS.clear(); MESSAGES.clear();
            nextPoll = System.currentTimeMillis() + POLL_INTERVAL_MS;
            return;
        }
        pending = true;
        PortalSession session = optional.get();
        new LauncherApi(new PortalApi(session)).bootstrap().whenComplete((data, failure) -> client.execute(() -> {
            pending = false;
            nextPoll = System.currentTimeMillis() + POLL_INTERVAL_MS;
            if (failure == null && data != null && data.isJsonObject()) {
                errorBackoff = 1;
                observe(data.getAsJsonObject());
            } else {
                errorBackoff = Math.min(errorBackoff * 2, 12);
                nextPoll = System.currentTimeMillis() + POLL_INTERVAL_MS * errorBackoff;
            }
        }));
    }

    private static void observe(JsonObject data) {
        JsonArray friends = array(data.get("friends"));
        for (JsonElement entry : friends) {
            if (!entry.isJsonObject()) continue;
            JsonObject f = entry.getAsJsonObject();
            String uid = string(f, "id");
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
        String myUid = string(data.has("profile") && data.get("profile").isJsonObject() ? data.getAsJsonObject("profile") : null, "uid");
        for (Map.Entry<String, JsonElement> peer : peers.entrySet()) {
            if (!peer.getValue().isJsonArray()) continue;
            for (JsonElement messageEl : peer.getValue().getAsJsonArray()) {
                if (!messageEl.isJsonObject()) continue;
                JsonObject message = messageEl.getAsJsonObject();
                String id = string(message, "id");
                boolean inbound = !string(message, "fromId").equals(myUid);
                if (primed && inbound && !id.isBlank() && MESSAGES.add(id) && !NotificationPrefs.isMuted(NotificationPrefs.Kind.MESSAGE)) {
                    push("New message", string(message, "body"), 0xFFFFA263);
                } else if (!id.isBlank()) MESSAGES.add(id);
            }
        }
        primed = true;
    }

    private static void push(String title, String message, int color) {
        TOASTS.addLast(new Toast(title, message.replace('\n', ' '), color, System.currentTimeMillis() + 4_500));
        while (TOASTS.size() > 3) TOASTS.removeFirst();
    }

    private static void render(DrawContext context, RenderTickCounter tickCounter) {
        long now = System.currentTimeMillis();
        TOASTS.removeIf(toast -> toast.until() < now);
        int y = 10;
        for (Toast toast : TOASTS) {
            int w = Math.min(260, Math.max(140, MinecraftClient.getInstance().getWindow().getScaledWidth() - 20));
            int x = MinecraftClient.getInstance().getWindow().getScaledWidth() - w - 10;
            context.fill(x, y, x + w, y + 38, 0xF0191415);
            context.fill(x, y, x + 3, y + 38, toast.color());
            context.drawTextWithShadow(MinecraftClient.getInstance().textRenderer, toast.title(), x + 10, y + 6, 0xFFFFC49A);
            context.drawTextWithShadow(MinecraftClient.getInstance().textRenderer, trim(toast.message(), Math.max(12, w / 6)), x + 10, y + 21, 0xFFF2E8E3);
            y += 44;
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
}
