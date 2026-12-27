package com.abysslauncher.essentials.notify;

import com.abysslauncher.essentials.config.EssentialsConfig;

public final class NotificationPrefs {
    private NotificationPrefs() {}
    public static boolean isMuted(Kind kind) {
        var prefs = EssentialsConfig.get();
        return prefs.doNotDisturb || switch (kind) {
            case FRIEND_ONLINE -> prefs.muteFriendOnline;
            case FRIEND_REQUEST -> prefs.muteFriendRequest;
            case MESSAGE -> prefs.muteMessage;
            case PARTY_INVITE -> prefs.mutePartyInvite;
            case WORLD_INVITE -> prefs.muteWorldInvite;
        };
    }
    public static boolean hasEnabledCategory() {
        var prefs = EssentialsConfig.get();
        return !prefs.doNotDisturb && (!prefs.muteFriendOnline || !prefs.muteFriendRequest || !prefs.muteMessage || !prefs.mutePartyInvite || !prefs.muteWorldInvite);
    }
    public enum Kind { FRIEND_ONLINE, FRIEND_REQUEST, MESSAGE, PARTY_INVITE, WORLD_INVITE }
}
