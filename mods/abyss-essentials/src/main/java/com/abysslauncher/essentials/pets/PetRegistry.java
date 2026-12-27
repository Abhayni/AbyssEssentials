package com.abysslauncher.essentials.pets;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure-JVM registry of 100% free built-in Abyss animated pets aligned with localAbyssCatalog.js IDs.
 */
public final class PetRegistry {
    private static final Map<String, PetDefinition> BY_ID = new LinkedHashMap<>();

    static {
        register("pet_mini_phoenix", "Ember Phoenix Pet", "phoenix", "pet_winged", PetDefinition.AnchorMode.SHOULDER, 0xFF260A08, 0xFFFF6B2B, 0xFFFDE047, 0.72f, 0.15f, true);
        register("pet_shadow_wolf", "Abyss Shadow Wolf", "wolf", "pet_spirit", PetDefinition.AnchorMode.SHOULDER, 0xFF0E0D16, 0xFF7C3AED, 0xFF22D3EE, 0.68f, 0.10f, true);
        register("pet_shoulder_dragon", "Mini Ender Dragon", "dragon", "pet_winged", PetDefinition.AnchorMode.SHOULDER, 0xFF09090B, 0xFFA855F7, 0xFFEC4899, 0.74f, 0.18f, true);
        register("pet_floating_wisp", "Abyss Star Wisp", "wisp", "pet_spirit", PetDefinition.AnchorMode.FOLLOWER, 0xFF101C30, 0xFF00E5FF, 0xFFFFFFFF, 0.75f, 1.55f, true);
        register("pet_mini_spirit", "Floating Abyss Spirit", "spirit", "pet_spirit", PetDefinition.AnchorMode.FOLLOWER, 0xFF0C1C30, 0xFF38BDF8, 0xFFE0F2FE, 0.72f, 1.45f, true);
        register("pet_mini_bee", "Golden Ember Bee", "bee", "pet_winged", PetDefinition.AnchorMode.FOLLOWER, 0xFF291808, 0xFFF59E0B, 0xFFFEF08A, 0.65f, 1.60f, true);
        register("pet_cyber_robot", "Mini Cyber Drone Bot", "drone", "pet_spirit", PetDefinition.AnchorMode.FOLLOWER, 0xFF1E293B, 0xFF38BDF8, 0xFFF97316, 0.78f, 1.50f, true);
        register("pet_baby_slime", "Glowing Baby Slime", "slime", "pet_spirit", PetDefinition.AnchorMode.SHOULDER, 0xFF14532D, 0xFF4ADE80, 0xFFDCFCE7, 0.62f, 0.08f, true);
        register("pet_mini_bat", "Vampire Shadow Bat", "bat", "pet_winged", PetDefinition.AnchorMode.FOLLOWER, 0xFF181024, 0xFFA855F7, 0xFFF43F5E, 0.66f, 1.65f, true);
        register("pet_magical_fox", "Ember Spirit Fox", "fox", "pet_spirit", PetDefinition.AnchorMode.SHOULDER, 0xFF9A3412, 0xFFFB923C, 0xFFFFF7ED, 0.70f, 0.12f, true);
    }

    private PetRegistry() {}

    private static void register(String id, String name, String species, String modelId,
                                 PetDefinition.AnchorMode mode, int primary, int secondary, int accent,
                                 float scale, float hoverHeight, boolean emissive) {
        BY_ID.put(id, new PetDefinition(id, name, species, modelId, mode,
                primary, secondary, accent, scale, hoverHeight, emissive, 0));
    }

    public static PetDefinition byId(String rawId) {
        if (rawId == null || rawId.isBlank()) return null;
        return BY_ID.get(rawId.trim().toLowerCase(Locale.ROOT));
    }

    public static PetDefinition resolveOrFallback(String slot, String id) {
        PetDefinition exact = byId(id);
        if (exact != null) return exact;
        if (id == null || id.isBlank() || slot == null) return null;
        String s = slot.trim().toLowerCase(Locale.ROOT);
        if ("shoulder_pet".equals(s)) {
            return new PetDefinition(id, id, "companion", "pet_winged",
                    PetDefinition.AnchorMode.SHOULDER, 0xFF1A1024, 0xFFA855F7, 0xFF38BDF8, 0.7f, 0.12f, true, 0);
        }
        if ("floating_pet".equals(s) || "pet".equals(s)) {
            return new PetDefinition(id, id, "spirit", "pet_spirit",
                    PetDefinition.AnchorMode.FOLLOWER, 0xFF101C30, 0xFF22D3EE, 0xFFFFFFFF, 0.72f, 1.5f, true, 0);
        }
        return null;
    }

    public static List<PetDefinition> all() {
        return new ArrayList<>(BY_ID.values());
    }
}
