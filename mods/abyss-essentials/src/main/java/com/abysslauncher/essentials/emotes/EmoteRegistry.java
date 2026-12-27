package com.abysslauncher.essentials.emotes;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure-JVM registry of free built-in Abyss player emotes (matches existing CosmeticsManager IDs).
 */
public final class EmoteRegistry {
    private static final Map<String, EmoteDefinition> BY_ID = new LinkedHashMap<>();

    static {
        register("emote_cosmic_wave", "Cosmic Wave", "abyss:emote_wave", "end_rod", true, false, 2.5f, true, 0xFF38BDF8);
        register("emote_void_backflip", "Void Backflip", "abyss:emote_backflip", "reverse_portal", false, false, 1.8f, false, 0xFFA855F7);
        register("emote_magma_flex", "Magma Flex", "abyss:emote_flex", "flame", true, false, 2.2f, true, 0xFFFF6B35);
        register("emote_soul_salute", "Soul Salute", "abyss:emote_salute", "soul_fire_flame", true, false, 2.4f, true, 0xFF22D3EE);
        register("emote_sakura_bow", "Sakura Bow", "abyss:emote_bow", "cherry_leaves", false, false, 2.2f, false, 0xFFF472B6);
        register("emote_victory_spark", "Victory Spark", "abyss:emote_victory", "happy_villager", true, false, 3.0f, true, 0xFF34D399);
        register("emote_abyss_dance", "Abyss Groove", "abyss:emote_dance", "portal", false, true, 12.0f, false, 0xFFE879F9);
    }

    private EmoteRegistry() {}

    private static void register(String id, String name, String clipId, String particleKind,
                                 boolean swingHand, boolean loop, float durationSec,
                                 boolean allowMovement, int accentColor) {
        BY_ID.put(id, new EmoteDefinition(id, name, clipId, particleKind,
                swingHand, loop, durationSec, allowMovement, accentColor));
    }

    public static EmoteDefinition byId(String rawId) {
        if (rawId == null || rawId.isBlank()) return BY_ID.get("emote_cosmic_wave");
        EmoteDefinition found = BY_ID.get(rawId.trim().toLowerCase(Locale.ROOT));
        return found != null ? found : BY_ID.get("emote_cosmic_wave");
    }

    public static boolean exists(String rawId) {
        if (rawId == null || rawId.isBlank()) return false;
        return BY_ID.containsKey(rawId.trim().toLowerCase(Locale.ROOT));
    }

    public static List<EmoteDefinition> all() {
        return new ArrayList<>(BY_ID.values());
    }
}
