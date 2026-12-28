package com.abysslauncher.essentials.cosmetics;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure Java catalog of 12 original, free Abyss player emotes organized into
 * Movement, Dances, Advanced, and Basic categories (matching the Wardrobe Emotes Studio UI).
 * Zero Minecraft/LWJGL/AWT imports — runs cleanly on Windows PC & Android Java launchers.
 */
public final class EmoteCatalog {
    public static final List<String> CATEGORIES = List.of("All", "Movement", "Dances", "Advanced", "Basic");

    public record EmoteDef(
            String id,
            String name,
            String category,
            String shortTag,
            float durationSec,
            boolean loop,
            boolean swingHand,
            int accentColor,
            String particleKey
    ) {}

    public static final List<EmoteDef> ALL = List.of(
            // Movement
            new EmoteDef("emote_void_backflip", "Void Backflip",  "Movement", "Flip",   1.1f, false, false, 0xFF9333EA, "reverse_portal"),
            new EmoteDef("emote_chill_sit",     "Chill Sit",      "Movement", "Loop",   2.0f, true,  false, 0xFF60A5FA, "end_rod"),
            new EmoteDef("emote_sleep_float",   "Float Rest",     "Movement", "Loop",   2.8f, true,  false, 0xFF818CF8, "cherry"),
            // Dances
            new EmoteDef("emote_star_dance",    "Star Dance",     "Dances",   "Loop",   1.6f, true,  false, 0xFFA855F7, "spark"),
            new EmoteDef("emote_victory_spark", "Victory Cheer",  "Dances",   "Loop",   1.4f, true,  true,  0xFF34D399, "happy"),
            new EmoteDef("emote_abyss_clap",    "Abyss Clap",     "Dances",   "Loop",   1.0f, true,  false, 0xFFFACC15, "spark"),
            // Advanced
            new EmoteDef("emote_magma_flex",    "Magma Flex",     "Advanced", "Flex",   2.0f, false, true,  0xFFFF6B35, "flame"),
            new EmoteDef("emote_soul_salute",   "Soul Salute",    "Advanced", "Salute", 2.0f, false, true,  0xFF22D3EE, "soul_flame"),
            new EmoteDef("emote_sakura_bow",    "Sakura Bow",     "Advanced", "Bow",    1.9f, false, false, 0xFFF472B6, "cherry"),
            // Basic
            new EmoteDef("emote_cosmic_wave",   "Cosmic Wave",    "Basic",    "Wave",   2.2f, false, true,  0xFF38BDF8, "end_rod"),
            new EmoteDef("emote_royal_point",   "Royal Point",    "Basic",    "Point",  1.8f, false, true,  0xFFF59E0B, "flame"),
            new EmoteDef("emote_shrug_it_off",  "Shrug",          "Basic",    "Shrug",  1.8f, false, false, 0xFF94A3B8, "happy")
    );

    private EmoteCatalog() {}

    public static EmoteDef findById(String id) {
        if (id != null) {
            for (EmoteDef e : ALL) {
                if (e.id().equals(id)) return e;
            }
        }
        return ALL.get(0);
    }

    public static List<EmoteDef> byCategory(String category) {
        if (category == null || "All".equalsIgnoreCase(category)) return ALL;
        List<EmoteDef> out = new ArrayList<>();
        for (EmoteDef e : ALL) {
            if (e.category().equalsIgnoreCase(category)) out.add(e);
        }
        return out;
    }

    public static boolean exists(String id) {
        if (id == null) return false;
        for (EmoteDef e : ALL) {
            if (e.id().equals(id)) return true;
        }
        return false;
    }
}
