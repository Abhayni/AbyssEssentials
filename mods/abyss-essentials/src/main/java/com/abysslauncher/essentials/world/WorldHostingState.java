package com.abysslauncher.essentials.world;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;

/** Tracks active relay-backed world hosting session and incoming world invitations. */
public final class WorldHostingState {
    public enum BackendStatus { UNKNOWN, AVAILABLE, UNAVAILABLE }

    public BackendStatus backendStatus = BackendStatus.UNKNOWN;
    public JsonObject session;
    public String sessionId = "";
    public String worldName = "";
    public String joinAddress = "";
    public String inviteCode = "";
    public String expiresAt = "";
    public String privacy = WorldInviteInbox.PermissionScope.INVITE_ONLY.apiValue;
    public int maxPlayers = WorldInviteInbox.DEFAULT_MAX_PLAYERS;
    public boolean joinsPaused;
    public final List<JsonObject> guests = new ArrayList<>();
    public final List<JsonObject> incomingInvites = new ArrayList<>();

    public boolean hasActiveSession() {
        return session != null && !sessionId.isBlank();
    }

    public boolean isFull() {
        return guests.size() >= Math.max(1, maxPlayers - 1);
    }

    public void updateFromResponse(JsonObject response) {
        backendStatus = BackendStatus.AVAILABLE;
        session = null;
        sessionId = "";
        worldName = "";
        joinAddress = "";
        inviteCode = "";
        expiresAt = "";
        privacy = WorldInviteInbox.PermissionScope.INVITE_ONLY.apiValue;
        maxPlayers = WorldInviteInbox.DEFAULT_MAX_PLAYERS;
        joinsPaused = false;
        guests.clear();
        incomingInvites.clear();
        if (response == null) return;

        JsonObject s = object(response.get("session"));
        if (s != null) {
            session = s;
            sessionId = firstNonBlank(s, "id", "sessionId");
            worldName = string(s, "worldName");
            joinAddress = firstNonBlank(s, "joinAddress", "relayAddress");
            inviteCode = string(s, "inviteCode");
            expiresAt = string(s, "expiresAt");
            privacy = WorldInviteInbox.PermissionScope.fromApiValue(string(s, "privacy")).apiValue;
            maxPlayers = WorldInviteInbox.clampMaxPlayers(intVal(s, "maxPlayers", WorldInviteInbox.DEFAULT_MAX_PLAYERS));
            joinsPaused = boolVal(s, "joinsPaused");
            for (JsonElement el : array(s.get("guests"))) {
                if (el.isJsonObject()) guests.add(el.getAsJsonObject());
            }
        }
        JsonArray invites = array(response.get("invites"));
        if (invites.isEmpty()) invites = array(response.get("worldInvites"));
        for (JsonElement el : invites) {
            if (el.isJsonObject()) incomingInvites.add(el.getAsJsonObject());
        }
    }

    public void updateFromBootstrapIfPresent(JsonObject bootstrap) {
        if (bootstrap == null) return;
        if (!bootstrap.has("worldShare") && !bootstrap.has("worldInvites")) return;
        backendStatus = BackendStatus.AVAILABLE;
        JsonObject ws = object(bootstrap.get("worldShare"));
        if (ws != null) {
            updateFromResponse(ws);
        }
        if (bootstrap.has("worldInvites")) {
            incomingInvites.clear();
            for (JsonElement el : array(bootstrap.get("worldInvites"))) {
                if (el.isJsonObject()) incomingInvites.add(el.getAsJsonObject());
            }
        }
    }

    public void markUnavailable() {
        backendStatus = BackendStatus.UNAVAILABLE;
    }

    public static String inviteId(JsonObject invite) {
        return firstNonBlank(invite, "id", "inviteId");
    }

    public static String guestUid(JsonObject guest) {
        return firstNonBlank(guest, "uid", "id");
    }

    public static String inviteJoinAddress(JsonObject invite) {
        return firstNonBlank(invite, "joinAddress", "relayAddress", "serverIp");
    }

    private static String firstNonBlank(JsonObject obj, String... keys) {
        for (String key : keys) {
            String v = string(obj, key);
            if (!v.isBlank()) return v;
        }
        return "";
    }

    private static String string(JsonObject obj, String key) {
        try { return obj != null && obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsString().trim() : ""; }
        catch (RuntimeException ignored) { return ""; }
    }

    private static int intVal(JsonObject obj, String key, int fallback) {
        try { return obj != null && obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsInt() : fallback; }
        catch (RuntimeException ignored) { return fallback; }
    }

    private static boolean boolVal(JsonObject obj, String key) {
        try { return obj != null && obj.has(key) && !obj.get(key).isJsonNull() && obj.get(key).getAsBoolean(); }
        catch (RuntimeException ignored) { return false; }
    }

    private static JsonObject object(JsonElement el) {
        return el != null && el.isJsonObject() ? el.getAsJsonObject() : null;
    }

    private static JsonArray array(JsonElement el) {
        return el != null && el.isJsonArray() ? el.getAsJsonArray() : new JsonArray();
    }
}
