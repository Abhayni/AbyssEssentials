package com.abysslauncher.secureauth.core;

/** Supported authentication sources / routes. */
public enum AuthSource {
    LAUNCHER("launcher"),
    MOD("mod"),
    WEBSITE("website"),
    OFFICIAL_MICROSOFT("official"),
    NONE("none");

    private final String wireName;

    AuthSource(String wireName) {
        this.wireName = wireName;
    }

    public String wireName() {
        return wireName;
    }

    public static AuthSource fromWire(String value) {
        if (value == null) return NONE;
        String clean = value.trim().toLowerCase();
        for (AuthSource s : values()) {
            if (s.wireName.equals(clean)) return s;
        }
        return NONE;
    }
}
