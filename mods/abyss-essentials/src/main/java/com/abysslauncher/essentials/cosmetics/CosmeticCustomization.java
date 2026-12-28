package com.abysslauncher.essentials.cosmetics;

import com.google.gson.JsonObject;
import java.util.List;
import java.util.Locale;

/**
 * Per-cosmetic visual customization without creating duplicate cosmetic IDs.
 * Supports tint variant, material variation, animation preset, particle intensity, and safe scale.
 */
public record CosmeticCustomization(
        String tintId,
        String materialVariant,
        String animationPreset,
        int particlePercent,
        float scale
) {
    public static final float MIN_SCALE = 0.75f;
    public static final float MAX_SCALE = 1.25f;
    public static final List<String> MATERIALS = List.of("standard", "metallic", "emissive", "matte");
    public static final List<String> ANIMATIONS = List.of("idle", "special");

    public static final CosmeticCustomization DEFAULT = new CosmeticCustomization(
            null, "standard", "idle", 100, 1.0f
    );

    public CosmeticCustomization {
        tintId = (tintId == null || tintId.isBlank()) ? null : tintId.trim().toLowerCase(Locale.ROOT);
        materialVariant = normalizeChoice(materialVariant, MATERIALS, "standard");
        animationPreset = normalizeChoice(animationPreset, ANIMATIONS, "idle");
        particlePercent = Math.max(0, Math.min(100, particlePercent));
        scale = Float.isFinite(scale) ? Math.max(MIN_SCALE, Math.min(MAX_SCALE, scale)) : 1.0f;
    }

    public CosmeticCustomization withTint(String nextTint) {
        return new CosmeticCustomization(nextTint, materialVariant, animationPreset, particlePercent, scale);
    }

    public CosmeticCustomization withMaterial(String nextMat) {
        return new CosmeticCustomization(tintId, nextMat, animationPreset, particlePercent, scale);
    }

    public CosmeticCustomization withAnimation(String nextAnim) {
        return new CosmeticCustomization(tintId, materialVariant, nextAnim, particlePercent, scale);
    }

    public CosmeticCustomization withParticles(int nextPercent) {
        return new CosmeticCustomization(tintId, materialVariant, animationPreset, nextPercent, scale);
    }

    public CosmeticCustomization withScale(float nextScale) {
        return new CosmeticCustomization(tintId, materialVariant, animationPreset, particlePercent, nextScale);
    }

    public String nextMaterial() {
        int i = MATERIALS.indexOf(materialVariant);
        return MATERIALS.get((i + 1) % MATERIALS.size());
    }

    public String nextAnimation() {
        return "idle".equals(animationPreset) ? "special" : "idle";
    }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        if (tintId != null) o.addProperty("tint", tintId);
        o.addProperty("material", materialVariant);
        o.addProperty("anim", animationPreset);
        o.addProperty("particles", particlePercent);
        o.addProperty("scale", Math.round(scale * 100f) / 100f);
        return o;
    }

    public static CosmeticCustomization fromJson(JsonObject o) {
        if (o == null) return DEFAULT;
        String tint = o.has("tint") && o.get("tint").isJsonPrimitive() ? o.get("tint").getAsString() : null;
        String mat = o.has("material") && o.get("material").isJsonPrimitive() ? o.get("material").getAsString() : "standard";
        String anim = o.has("anim") && o.get("anim").isJsonPrimitive() ? o.get("anim").getAsString() : "idle";
        int particles = o.has("particles") && o.get("particles").isJsonPrimitive() ? o.get("particles").getAsInt() : 100;
        float sc = o.has("scale") && o.get("scale").isJsonPrimitive() ? o.get("scale").getAsFloat() : 1.0f;
        return new CosmeticCustomization(tint, mat, anim, particles, sc);
    }

    private static String normalizeChoice(String raw, List<String> allowed, String fallback) {
        if (raw == null) return fallback;
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        return allowed.contains(lower) ? lower : fallback;
    }
}
