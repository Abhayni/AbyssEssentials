package com.abysslauncher.essentials.sync;

import java.util.Locale;

/**
 * Privacy and render visibility policy for abyss_sync_v1.
 * Enforces outbound sharing (who receives my visual state) and inbound rendering
 * (whose visuals my client draws), always honoring bidirectional blocklists.
 */
public final class VisibilityPolicy {
    private VisibilityPolicy() {}

    public enum Mode {
        ALL("ALL", "All Players"),
        FRIENDS_ONLY("FRIENDS_ONLY", "Friends Only"),
        SELF_ONLY("SELF_ONLY", "Self Only");

        public final String wireValue;
        public final String displayLabel;

        Mode(String wireValue, String displayLabel) {
            this.wireValue = wireValue;
            this.displayLabel = displayLabel;
        }

        public static Mode fromString(String raw) {
            if (raw == null || raw.isBlank()) return ALL;
            return switch (raw.trim().toUpperCase(Locale.ROOT)) {
                case "FRIENDS", "FRIENDS_ONLY" -> FRIENDS_ONLY;
                case "SELF", "SELF_ONLY", "PRIVATE", "NONE" -> SELF_ONLY;
                default -> ALL;
            };
        }

        public String protocolWireValue() {
            return switch (this) {
                case FRIENDS_ONLY -> "FRIENDS";
                case SELF_ONLY -> "SELF";
                case ALL -> "ALL";
            };
        }

        public Mode next() {
            return switch (this) {
                case ALL -> FRIENDS_ONLY;
                case FRIENDS_ONLY -> SELF_ONLY;
                case SELF_ONLY -> ALL;
            };
        }
    }

    public static boolean canShareWith(Mode outbound, boolean isFriend, boolean isBlocked, boolean isSelf) {
        if (isSelf) return true;
        if (isBlocked) return false;
        Mode safe = outbound == null ? Mode.ALL : outbound;
        return switch (safe) {
            case ALL -> true;
            case FRIENDS_ONLY -> isFriend;
            case SELF_ONLY -> false;
        };
    }

    public static boolean shouldRenderRemote(Mode inbound, boolean isFriend, boolean isBlocked) {
        if (isBlocked) return false;
        Mode safe = inbound == null ? Mode.ALL : inbound;
        return switch (safe) {
            case ALL -> true;
            case FRIENDS_ONLY -> isFriend;
            case SELF_ONLY -> false;
        };
    }
}
