package com.abysslauncher.essentials.party;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;

/** Parsed view of the player's current party and incoming party invitations. */
public final class PartyState {
    public enum BackendStatus { UNKNOWN, AVAILABLE, UNAVAILABLE }

    public BackendStatus backendStatus = BackendStatus.UNKNOWN;
    public JsonObject party;
    public final List<JsonObject> members = new ArrayList<>();
    public final List<JsonObject> incomingInvites = new ArrayList<>();
    public final List<JsonObject> outgoingInvites = new ArrayList<>();
    public String partyId = "";
    public String leaderUid = "";
    public String serverIp = "";
    public String expiresAt = "";
    public String status = "active";
    public int maxMembers = 8;

    public boolean inParty() {
        return party != null && !partyId.isBlank();
    }

    public boolean isLeader(String myUid) {
        return inParty() && myUid != null && !myUid.isBlank() && myUid.equals(leaderUid);
    }

    public boolean hasMember(String uid) {
        if (uid == null || uid.isBlank()) return false;
        for (JsonObject m : members) {
            if (uid.equals(memberUid(m))) return true;
        }
        return false;
    }

    public void updateFromResponse(JsonObject response) {
        backendStatus = BackendStatus.AVAILABLE;
        party = null;
        members.clear();
        incomingInvites.clear();
        outgoingInvites.clear();
        partyId = "";
        leaderUid = "";
        serverIp = "";
        expiresAt = "";
        status = "active";
        maxMembers = 8;
        if (response == null) return;

        JsonObject p = object(response.get("party"));
        if (p != null) {
            party = p;
            partyId = firstNonBlank(p, "id", "partyId");
            leaderUid = firstNonBlank(p, "leaderUid", "leaderId");
            serverIp = firstNonBlank(p, "serverIp", "serverAddress");
            expiresAt = string(p, "expiresAt");
            String st = string(p, "status");
            if (!st.isBlank()) status = st.toLowerCase();
            try {
                if (p.has("maxMembers") && p.get("maxMembers").isJsonPrimitive()) {
                    maxMembers = Math.max(2, Math.min(16, p.get("maxMembers").getAsInt()));
                }
            } catch (RuntimeException ignored) {}
            JsonArray arr = array(p.get("members"));
            for (JsonElement el : arr) {
                if (el.isJsonObject()) members.add(el.getAsJsonObject());
            }
        }
        JsonArray invites = array(response.get("invites"));
        if (invites.isEmpty()) invites = array(response.get("partyInvites"));
        for (JsonElement el : invites) {
            if (el.isJsonObject()) incomingInvites.add(el.getAsJsonObject());
        }
        JsonArray outgoing = array(response.get("outgoingInvites"));
        for (JsonElement el : outgoing) {
            if (el.isJsonObject()) outgoingInvites.add(el.getAsJsonObject());
        }
    }

    public void updateFromBootstrapIfPresent(JsonObject bootstrap) {
        if (bootstrap == null) return;
        boolean hasPartyKey = bootstrap.has("party") || bootstrap.has("partyInvites");
        if (!hasPartyKey) return;
        updateFromResponse(bootstrap);
    }

    public void markUnavailable() {
        backendStatus = BackendStatus.UNAVAILABLE;
    }

    public static String memberUid(JsonObject member) {
        return firstNonBlank(member, "uid", "id");
    }

    public static String inviteId(JsonObject invite) {
        return firstNonBlank(invite, "id", "inviteId");
    }

    private static String firstNonBlank(JsonObject obj, String... keys) {
        for (String key : keys) {
            String v = string(obj, key);
            if (!v.isBlank()) return v;
        }
        return "";
    }

    private static String string(JsonObject obj, String key) {
        try {
            return obj != null && obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsString().trim() : "";
        } catch (RuntimeException ignored) {
            return "";
        }
    }

    private static JsonObject object(JsonElement el) {
        return el != null && el.isJsonObject() ? el.getAsJsonObject() : null;
    }

    private static JsonArray array(JsonElement el) {
        return el != null && el.isJsonArray() ? el.getAsJsonArray() : new JsonArray();
    }
}
