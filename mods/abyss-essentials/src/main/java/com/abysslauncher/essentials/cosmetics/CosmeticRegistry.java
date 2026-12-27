package com.abysslauncher.essentials.cosmetics;

import com.abysslauncher.essentials.render.AttachmentAnchor;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure-JVM registry of original, 100% free built-in 3D Abyss cosmetics.
 * Aligned with IDs in src/lib/localAbyssCatalog.js so launcher equips render natively in-mod.
 */
public final class CosmeticRegistry {
    private static final Map<String, CosmeticDefinition> BY_ID = new LinkedHashMap<>();

    static {
        // WINGS
        register("wings_magma_inferno", "Inferno Dragon Wings", "wings", "dragon_wings", "epic", AttachmentAnchor.BACK, "wings", 0xFF220908, 0xFFFF5722, 0xFFFBBF24, true, true, false, 1.0f);
        register("wings_dragon_abyss", "Abyss Dragon Wings", "wings", "dragon_wings", "mythic", AttachmentAnchor.BACK, "wings", 0xFF0F0720, 0xFF9333EA, 0xFF00E5FF, true, true, false, 1.0f);
        register("wings_angel_seraph", "Celestial Angel Wings", "wings", "angel_wings", "legendary", AttachmentAnchor.BACK, "wings", 0xFFE0F2FE, 0xFF38BDF8, 0xFFC084FC, true, true, true, 1.0f);
        register("wings_demon_void", "Void Demon Wings", "wings", "demon_wings", "epic", AttachmentAnchor.BACK, "wings", 0xFF1A0618, 0xFFE11D48, 0xFFA855F7, true, true, false, 1.0f);
        register("wings_cyber_valkyrie", "Cyber Valkyrie Wings", "wings", "cyber_wings", "legendary", AttachmentAnchor.BACK, "wings", 0xFF0C192C, 0xFFF97316, 0xFFFDE047, true, true, false, 1.0f);
        register("wings_phoenix_flare", "Phoenix Flare Wings", "wings", "dragon_wings", "mythic", AttachmentAnchor.BACK, "wings", 0xFF3B0D0A, 0xFFFB923C, 0xFFFEF08A, true, true, false, 1.05f);
        register("wings_shadow_eclipse", "Shadow Eclipse Wings", "wings", "demon_wings", "legendary", AttachmentAnchor.BACK, "wings", 0xFF090612, 0xFF312E81, 0xFFA855F7, true, true, false, 1.0f);
        register("wings_ice_frostbite", "Ice Frostbite Wings", "wings", "angel_wings", "epic", AttachmentAnchor.BACK, "wings", 0xFF0C2238, 0xFF38BDF8, 0xFFE0F2FE, true, true, true, 1.0f);
        register("wings_galaxy_rift", "Galaxy Rift Wings", "wings", "dragon_wings", "mythic", AttachmentAnchor.BACK, "wings", 0xFF120A2A, 0xFF7C3AED, 0xFF38BDF8, true, true, true, 1.0f);
        register("wings_sakura_blossom", "Sakura Blossom Wings", "wings", "angel_wings", "legendary", AttachmentAnchor.BACK, "wings", 0xFF3B0D24, 0xFFF472B6, 0xFFFCE7F3, true, false, true, 0.95f);
        register("wings_toxic_venom", "Toxic Venom Wings", "wings", "demon_wings", "epic", AttachmentAnchor.BACK, "wings", 0xFF061A0E, 0xFF22C55E, 0xFFBEF264, true, true, false, 1.0f);
        register("wings_blood_moon", "Blood Moon Bat Wings", "wings", "demon_wings", "mythic", AttachmentAnchor.BACK, "wings", 0xFF1A0408, 0xFFE11D48, 0xFFFDA4AF, true, true, false, 1.0f);
        register("wings_butterfly_aurora", "Aurora Butterfly Wings", "wings", "angel_wings", "mythic", AttachmentAnchor.BACK, "wings", 0xFF0B1D2E, 0xFF0D9488, 0xFFFDE68A, true, true, true, 0.95f);

        // HEAD & FACE
        register("hat_solar_halo", "Magma Halo Aura", "head", "hat", "legendary", AttachmentAnchor.HEAD, "halo", 0xFF2B1305, 0xFFF97316, 0xFFFDE047, true, true, false, 1.0f);
        register("hat_angel_halo", "Celestial Angel Halo", "head", "hat", "epic", AttachmentAnchor.HEAD, "halo", 0xFF1E1B2E, 0xFFFDE047, 0xFFFFFFFF, true, true, false, 1.0f);
        register("hat_magma_horns", "Shadow Horns", "head", "hat", "epic", AttachmentAnchor.HEAD, "horns", 0xFF170908, 0xFF463856, 0xFF7C3AED, false, true, false, 1.0f);
        register("hat_nether_horns", "Nether Lord Horns", "head", "hat", "mythic", AttachmentAnchor.HEAD, "horns", 0xFF1E0707, 0xFFEF4444, 0xFFFDE047, false, true, false, 1.05f);
        register("hat_cyber_crown", "Cyber Sovereign Crown", "head", "hat", "legendary", AttachmentAnchor.HEAD, "crown", 0xFF1C140A, 0xFFFBBF24, 0xFF00E5FF, true, true, false, 1.0f);
        register("hat_ice_crown", "Glacier Ice Crown", "head", "hat", "legendary", AttachmentAnchor.HEAD, "crown", 0xFF0C2238, 0xFF38BDF8, 0xFFFFFFFF, true, true, true, 1.0f);
        register("mask_void_kitsune", "Void Kitsune Mask", "face", "mask", "epic", AttachmentAnchor.HEAD, "mask", 0xFF1A0B1E, 0xFFEC4899, 0xFF00E5FF, false, true, false, 1.0f);
        register("mask_oni_demon", "Crimson Oni Demon Mask", "face", "mask", "mythic", AttachmentAnchor.HEAD, "mask", 0xFF1F070C, 0xFFDC2626, 0xFFFDE047, false, true, false, 1.0f);
        register("visor_cyber_neo", "Neon Cyber Visor", "face", "mask", "legendary", AttachmentAnchor.HEAD, "mask", 0xFF0F172A, 0xFF00E5FF, 0xFFA855F7, true, true, true, 0.98f);

        // BACK GEAR
        register("back_dragon_pack", "Abyss Dragon Backpack", "back", "pack", "epic", AttachmentAnchor.BACK, "back_pack", 0xFF18101C, 0xFFF97316, 0xFFFBBF24, true, true, false, 1.0f);
        register("back_inferno_jetpack", "Inferno Thruster Jetpack", "back", "pack", "legendary", AttachmentAnchor.BACK, "back_pack", 0xFF1E293B, 0xFFF97316, 0xFFFEF08A, true, true, false, 1.0f);
        register("back_void_katana", "Void Rift Twin Katana", "back", "katana", "mythic", AttachmentAnchor.BACK, "back_pack", 0xFF14090C, 0xFFEF4444, 0xFFFBBF24, true, true, false, 0.95f);
        register("back_abyss_scythe", "Crimson Abyss Scythe", "back", "katana", "mythic", AttachmentAnchor.BACK, "back_pack", 0xFF1E1B2E, 0xFFE11D48, 0xFFFDE047, true, true, false, 1.05f);
    }

    private CosmeticRegistry() {}

    private static void register(String id, String name, String slot, String category, String rarity,
                                 AttachmentAnchor anchor, String modelId,
                                 int primary, int secondary, int accent,
                                 boolean animated, boolean emissive, boolean translucent, float scale) {
        BY_ID.put(id, new CosmeticDefinition(
                id, name, slot, category, rarity, anchor, modelId,
                primary, secondary, accent, animated, emissive, translucent, scale, 0
        ));
    }

    public static CosmeticDefinition byId(String rawId) {
        if (rawId == null || rawId.isBlank()) return null;
        return BY_ID.get(rawId.trim().toLowerCase(Locale.ROOT));
    }

    /** Returns an explicit definition if registered, or a safe slot-based fallback definition for remote catalog items. */
    public static CosmeticDefinition resolveOrFallback(String slot, String id) {
        CosmeticDefinition exact = byId(id);
        if (exact != null) return exact;
        if (id == null || id.isBlank() || slot == null) return null;
        String s = slot.trim().toLowerCase(Locale.ROOT);
        return switch (s) {
            case "wings" -> new CosmeticDefinition(id, id, "wings", "wings", "rare",
                    AttachmentAnchor.BACK, "wings", 0xFF1A1024, 0xFFA855F7, 0xFF38BDF8, true, true, false, 1.0f, 0);
            case "head" -> new CosmeticDefinition(id, id, "head", "hat", "rare",
                    AttachmentAnchor.HEAD, "halo", 0xFF211A1B, 0xFFFF5B24, 0xFFFDE047, true, true, false, 1.0f, 0);
            case "face" -> new CosmeticDefinition(id, id, "face", "mask", "rare",
                    AttachmentAnchor.HEAD, "mask", 0xFF18141E, 0xFF22D3EE, 0xFFA855F7, false, true, false, 1.0f, 0);
            case "back" -> new CosmeticDefinition(id, id, "back", "pack", "rare",
                    AttachmentAnchor.BACK, "back_pack", 0xFF18141E, 0xFFFF5B24, 0xFFFBBF24, false, true, false, 1.0f, 0);
            default -> null;
        };
    }

    public static List<CosmeticDefinition> all() {
        return new ArrayList<>(BY_ID.values());
    }
}
