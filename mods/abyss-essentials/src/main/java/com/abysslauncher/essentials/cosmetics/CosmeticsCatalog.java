package com.abysslauncher.essentials.cosmetics;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Built-in catalog of 30 original, 100% FREE 3D voxel cosmetics across 8 slots,
 * plus 6 tintable color variants and 5 quick-swap outfit presets.
 * Zero paid coins, zero VIP locks, zero external assets required.
 */
public final class CosmeticsCatalog {
    public record ColorVariant(String id, String name, int primaryArgb, int accentArgb) {}

    public record CosmeticDef(
            String id,
            String name,
            String slot,       // cape | wings | hat | head | face | back | pets | particles
            String category,   // display group matching Wardrobe sidebar
            String rarity,     // common | rare | epic | legendary | mythic
            int defaultPrimary,
            int defaultAccent,
            boolean supportsTint,
            String tag         // "FREE" | "ANIM" | "3D"
    ) {}

    public record OutfitPreset(String id, String name, Map<String, String> equipped) {}

    public static final List<ColorVariant> TINTS = List.of(
            new ColorVariant("cyan",     "Abyss Cyan",  0xFF1E88E5, 0xFF38BDF8),
            new ColorVariant("emerald",  "Emerald",     0xFF1F9D55, 0xFF4ADE80),
            new ColorVariant("gold",     "Royal Gold",  0xFFD99A16, 0xFFFDE047),
            new ColorVariant("crimson",  "Crimson",     0xFFC62828, 0xFFFF5E5E),
            new ColorVariant("amethyst", "Amethyst",    0xFF7B3FE4, 0xFFC084FC),
            new ColorVariant("snow",     "Frost White", 0xFFD9E2EC, 0xFFFFFFFF)
    );

    public static final List<CosmeticDef> ITEMS = List.of(
            // --- HAT (7) ---
            new CosmeticDef("hat_abyss_cap",      "Abyss Cap",       "hat", "Hat", "common",    0xFF1E78D8, 0xFF38BDF8, true,  "FREE"),
            new CosmeticDef("hat_propeller",      "Propeller Hat",   "hat", "Hat", "rare",      0xFF2196F3, 0xFFFACC15, true,  "ANIM"),
            new CosmeticDef("hat_royal_crown",    "Royal Crown",     "hat", "Hat", "legendary", 0xFFF59E0B, 0xFFEF4444, true,  "3D"),
            new CosmeticDef("hat_grand_crown",    "Grand Monarch",   "hat", "Hat", "mythic",    0xFFD97706, 0xFFDC2626, true,  "3D"),
            new CosmeticDef("hat_plant_sprout",   "Leafy Sprout",    "hat", "Hat", "rare",      0xFF22C55E, 0xFF86EFAC, true,  "ANIM"),
            new CosmeticDef("hat_frog_hood",      "Frog Hood",       "hat", "Hat", "epic",      0xFF4ADE80, 0xFFFEF08A, true,  "3D"),
            new CosmeticDef("hat_wizard",         "Starlight Hat",   "hat", "Hat", "epic",      0xFF4F46E5, 0xFFFACC15, true,  "3D"),

            // --- HEAD / HALO / EARS (4) ---
            new CosmeticDef("head_angel_halo",    "Angel Halo",      "head", "Head", "legendary", 0xFFFACC15, 0xFFFFFFFF, true,  "ANIM"),
            new CosmeticDef("head_void_halo",     "Void Ring",       "head", "Head", "mythic",    0xFF7C3AED, 0xFF22D3EE, true,  "ANIM"),
            new CosmeticDef("head_cat_ears",      "Cyber Cat Ears",  "head", "Head", "rare",      0xFF262626, 0xFF38BDF8, true,  "3D"),
            new CosmeticDef("head_demon_horns",   "Ember Horns",     "head", "Head", "epic",      0xFF991B1B, 0xFFFF6B35, true,  "3D"),

            // --- FACE (3) ---
            new CosmeticDef("face_visor",         "Neo Visor",       "face", "Face", "rare",      0xFF0EA5E9, 0xFFBAE6FD, true,  "3D"),
            new CosmeticDef("face_shades",        "Pixel Shades",    "face", "Face", "common",    0xFF171717, 0xFF525252, true,  "FREE"),
            new CosmeticDef("face_kitsune_mask",  "Kitsune Mask",    "face", "Face", "epic",      0xFFF8FAFC, 0xFFEF4444, true,  "3D"),

            // --- WINGS (4) ---
            new CosmeticDef("wings_celestial",    "Celestial Wings", "wings", "Wings", "legendary", 0xFF38BDF8, 0xFFE0F2FE, true,  "ANIM"),
            new CosmeticDef("wings_cyber",        "Cyber Jet Wings", "wings", "Wings", "epic",      0xFF334155, 0xFF22D3EE, true,  "ANIM"),
            new CosmeticDef("wings_dragon",       "Shadow Dragon",   "wings", "Wings", "mythic",    0xFF1E1B2E, 0xFFA855F7, true,  "ANIM"),
            new CosmeticDef("wings_fairy",        "Crystal Fairy",   "wings", "Wings", "rare",      0xFFF472B6, 0xFFBAE6FD, true,  "ANIM"),

            // --- BACK (3) ---
            new CosmeticDef("back_backpack",      "Explorer Pack",   "back", "Back", "common",    0xFF92400E, 0xFFF59E0B, true,  "3D"),
            new CosmeticDef("back_katana",        "Twin Katanas",    "back", "Back", "legendary", 0xFF1F2937, 0xFFE2E8F0, true,  "3D"),
            new CosmeticDef("back_jetpack",       "Void Jetpack",    "back", "Back", "epic",      0xFF374151, 0xFF38BDF8, true,  "ANIM"),

            // --- CAPES (3) ---
            new CosmeticDef("cape_abyss_wave",    "Abyss Wave Cape", "cape", "Cape", "rare",      0xFF0F172A, 0xFF22D3EE, true,  "ANIM"),
            new CosmeticDef("cape_magma",         "Magma Core Cape", "cape", "Cape", "epic",      0xFF450A0A, 0xFFFF6B35, true,  "ANIM"),
            new CosmeticDef("cape_sakura",        "Sakura Dusk",     "cape", "Cape", "rare",      0xFF4C1D42, 0xFFF472B6, true,  "ANIM"),

            // --- PETS (3) ---
            new CosmeticDef("pet_star_drone",     "Star Drone",      "pets", "Pets", "legendary", 0xFF1E293B, 0xFF38BDF8, true,  "ANIM"),
            new CosmeticDef("pet_mini_chick",     "Mini Chick",      "pets", "Pets", "epic",      0xFFFACC15, 0xFFF97316, true,  "ANIM"),
            new CosmeticDef("pet_void_slime",     "Void Slime",      "pets", "Pets", "rare",      0xFF7E22CE, 0xFFE879F9, true,  "ANIM"),

            // --- PARTICLES / AURA (3) ---
            new CosmeticDef("fx_frost_orbit",     "Frost Sparkles",  "particles", "Particles", "rare",      0xFF38BDF8, 0xFFFFFFFF, false, "ANIM"),
            new CosmeticDef("fx_sakura_drift",    "Sakura Drift",    "particles", "Particles", "epic",      0xFFF472B6, 0xFFFCE7F3, false, "ANIM"),
            new CosmeticDef("fx_ember_ring",      "Ember Sparks",    "particles", "Particles", "legendary", 0xFFFF6B35, 0xFFFDE047, false, "ANIM")
    );

    public static final List<OutfitPreset> DEFAULT_OUTFITS = List.of(
            new OutfitPreset("feeling_cute", "Feeling Cute", Map.of(
                    "hat", "hat_abyss_cap",
                    "wings", "wings_celestial",
                    "pets", "pet_mini_chick"
            )),
            new OutfitPreset("abyss_hero", "Abyss Hero", Map.of(
                    "head", "head_void_halo",
                    "face", "face_visor",
                    "wings", "wings_cyber",
                    "cape", "cape_abyss_wave",
                    "particles", "fx_frost_orbit"
            )),
            new OutfitPreset("shadow_ronin", "Shadow Ronin", Map.of(
                    "head", "head_demon_horns",
                    "face", "face_kitsune_mask",
                    "back", "back_katana",
                    "cape", "cape_magma",
                    "particles", "fx_ember_ring"
            )),
            new OutfitPreset("royal_sky", "Royal Sky", Map.of(
                    "hat", "hat_grand_crown",
                    "wings", "wings_dragon",
                    "pets", "pet_star_drone",
                    "particles", "fx_sakura_drift"
            ))
    );

    private static final Map<String, CosmeticDef> BY_ID = new LinkedHashMap<>();
    private static final Map<String, ColorVariant> TINT_BY_ID = new LinkedHashMap<>();

    static {
        for (CosmeticDef d : ITEMS) BY_ID.put(d.id(), d);
        for (ColorVariant c : TINTS) TINT_BY_ID.put(c.id(), c);
    }

    private CosmeticsCatalog() {}

    public static CosmeticDef findById(String id) {
        return id == null ? null : BY_ID.get(id);
    }

    public static ColorVariant findTint(String tintId) {
        return tintId == null ? null : TINT_BY_ID.get(tintId);
    }

    public static int primaryColorFor(CosmeticDef def, String tintId) {
        ColorVariant v = findTint(tintId);
        return v != null ? v.primaryArgb() : def.defaultPrimary();
    }

    public static int accentColorFor(CosmeticDef def, String tintId) {
        ColorVariant v = findTint(tintId);
        return v != null ? v.accentArgb() : def.defaultAccent();
    }

    public static List<CosmeticDef> filterByCategory(String category, String query) {
        String cat = category == null ? "all" : category.toLowerCase(Locale.ROOT);
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<CosmeticDef> out = new ArrayList<>();
        for (CosmeticDef d : ITEMS) {
            if (!"all".equals(cat) && !"favs".equals(cat)) {
                if (!d.slot().equalsIgnoreCase(cat) && !d.category().equalsIgnoreCase(cat)) continue;
            }
            if (!q.isEmpty() && !d.name().toLowerCase(Locale.ROOT).contains(q)
                    && !d.category().toLowerCase(Locale.ROOT).contains(q)) {
                continue;
            }
            out.add(d);
        }
        return out;
    }
}
