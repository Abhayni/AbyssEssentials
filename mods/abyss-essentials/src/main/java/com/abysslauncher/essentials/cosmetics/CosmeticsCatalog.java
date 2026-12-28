package com.abysslauncher.essentials.cosmetics;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Built-in catalog of 105 original, 100% FREE 3D cosmetics loaded from
 * /assets/abyss/catalog/cosmetics_catalog.json across 10 categories/slots,
 * plus 6 tintable color variants and 4 quick-swap outfit presets.
 * Zero paid coins, zero VIP locks, zero external runtime downloads required.
 */
public final class CosmeticsCatalog {
    public static final String CATALOG_RESOURCE = "/assets/abyss/catalog/cosmetics_catalog.json";
    public static final String CATALOG_VERSION;

    public record ColorVariant(String id, String name, int primaryArgb, int accentArgb) {}

    public record CosmeticDef(
            String id,
            String name,
            String slot,          // hat | head | face | helmet | wings | back | cape | pets | companion | particles
            String category,      // hats_headwear | wings | back_accessories | shoulder_pets | masks_face | capes | auras_effects | fantasy_helmets | companions | special_accessories
            String rarity,        // common | rare | epic | legendary | mythic
            int defaultPrimary,
            int defaultAccent,
            boolean supportsTint,
            String tag,           // "FREE" | "ANIM" | "3D"
            String description,
            String attachment,    // head | body | shoulder_right | shoulder_left | body_orbit
            String animationType,
            boolean translucent,
            String version,
            String geometryHash,
            int cubeCount
    ) {
        /** Backwards-compatible 9-arg constructor matching the original 30-item catalog API. */
        public CosmeticDef(String id, String name, String slot, String category, String rarity,
                           int defaultPrimary, int defaultAccent, boolean supportsTint, String tag) {
            this(id, name, slot, category, rarity, defaultPrimary, defaultAccent, supportsTint, tag,
                    "", defaultAttachmentFor(slot), "static", false, "1.0.0", "", 0);
        }

        private static String defaultAttachmentFor(String s) {
            return switch (s == null ? "" : s) {
                case "wings", "back", "cape" -> "body";
                case "pets" -> "shoulder_right";
                case "companion" -> "shoulder_left";
                case "particles" -> "body_orbit";
                default -> "head";
            };
        }
    }

    public record OutfitPreset(String id, String name, Map<String, String> equipped) {}

    public static final List<ColorVariant> TINTS = List.of(
            new ColorVariant("cyan",     "Abyss Cyan",  0xFF1E88E5, 0xFF38BDF8),
            new ColorVariant("emerald",  "Emerald",     0xFF1F9D55, 0xFF4ADE80),
            new ColorVariant("gold",     "Royal Gold",  0xFFD99A16, 0xFFFDE047),
            new ColorVariant("crimson",  "Crimson",     0xFFC62828, 0xFFFF5E5E),
            new ColorVariant("amethyst", "Amethyst",    0xFF7B3FE4, 0xFFC084FC),
            new ColorVariant("snow",     "Frost White", 0xFFD9E2EC, 0xFFFFFFFF)
    );

    public static final List<String> RARITIES = List.of("all", "common", "rare", "epic", "legendary", "mythic");

    public static final List<CosmeticDef> ITEMS;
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
                    "helmet", "helm_valkyrie",
                    "wings", "wings_phoenix_plume",
                    "companion", "comp_astral_compass",
                    "pets", "pet_baby_dragon",
                    "particles", "fx_solar_corona"
            ))
    );

    private static final Map<String, CosmeticDef> BY_ID = new LinkedHashMap<>();
    private static final Map<String, ColorVariant> TINT_BY_ID = new LinkedHashMap<>();
    private static final Map<String, Integer> CATEGORY_COUNTS = new LinkedHashMap<>();

    static {
        LoadedCatalog loaded = loadCatalogResource();
        CATALOG_VERSION = loaded.version();
        ITEMS = Collections.unmodifiableList(loaded.items());
        for (CosmeticDef d : ITEMS) {
            BY_ID.put(d.id(), d);
            CATEGORY_COUNTS.merge(d.category(), 1, Integer::sum);
        }
        for (ColorVariant c : TINTS) TINT_BY_ID.put(c.id(), c);
    }

    private record LoadedCatalog(String version, List<CosmeticDef> items) {}

    private static LoadedCatalog loadCatalogResource() {
        List<CosmeticDef> parsed = new ArrayList<>();
        String version = "1.0.0";
        try (InputStream in = CosmeticsCatalog.class.getResourceAsStream(CATALOG_RESOURCE)) {
            if (in != null) {
                String raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                JsonObject root = JsonParser.parseString(raw).getAsJsonObject();
                if (root.has("catalogVersion") && root.get("catalogVersion").isJsonPrimitive()) {
                    version = root.get("catalogVersion").getAsString();
                }
                JsonArray arr = root.getAsJsonArray("items");
                if (arr != null) {
                    for (JsonElement el : arr) {
                        if (!el.isJsonObject()) continue;
                        JsonObject o = el.getAsJsonObject();
                        JsonObject integ = o.has("integrity") && o.get("integrity").isJsonObject()
                                ? o.getAsJsonObject("integrity") : new JsonObject();
                        String id = str(o, "id", "");
                        if (id.isBlank()) continue;
                        parsed.add(new CosmeticDef(
                                id,
                                str(o, "name", id),
                                str(o, "slot", "hat"),
                                str(o, "category", "hats_headwear"),
                                str(o, "rarity", "common"),
                                parseHex(str(o, "defaultPrimary", "#38BDF8"), 0xFF38BDF8),
                                parseHex(str(o, "defaultAccent", "#E0F2FE"), 0xFFE0F2FE),
                                !o.has("supportsTint") || o.get("supportsTint").getAsBoolean(),
                                str(o, "tag", "3D"),
                                str(o, "description", ""),
                                str(o, "attachment", "head"),
                                str(o, "animationType", "static"),
                                o.has("translucent") && o.get("translucent").getAsBoolean(),
                                str(o, "version", "1.0.0"),
                                str(integ, "geometryHash", ""),
                                integ.has("cubeCount") ? integ.get("cubeCount").getAsInt() : 0
                        ));
                    }
                }
            }
        } catch (IOException | RuntimeException ignored) {}
        return new LoadedCatalog(version, parsed);
    }

    private CosmeticsCatalog() {}

    public static CosmeticDef findById(String id) {
        return id == null ? null : BY_ID.get(id);
    }

    public static ColorVariant findTint(String tintId) {
        return tintId == null ? null : TINT_BY_ID.get(tintId);
    }

    public static Map<String, Integer> categoryCounts() {
        return Collections.unmodifiableMap(CATEGORY_COUNTS);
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
        return filterByCategoryAndRarity(category, "all", query);
    }

    public static List<CosmeticDef> filterByCategoryAndRarity(String category, String rarity, String query) {
        String cat = category == null ? "all" : category.toLowerCase(Locale.ROOT);
        String rar = rarity == null ? "all" : rarity.toLowerCase(Locale.ROOT);
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<CosmeticDef> out = new ArrayList<>();
        for (CosmeticDef d : ITEMS) {
            if (!"all".equals(cat) && !"favs".equals(cat)) {
                if (!d.slot().equalsIgnoreCase(cat) && !d.category().equalsIgnoreCase(cat)) continue;
            }
            if (!"all".equals(rar) && !d.rarity().equalsIgnoreCase(rar)) {
                continue;
            }
            if (!q.isEmpty()
                    && !d.name().toLowerCase(Locale.ROOT).contains(q)
                    && !d.category().toLowerCase(Locale.ROOT).contains(q)
                    && !d.description().toLowerCase(Locale.ROOT).contains(q)
                    && !d.id().toLowerCase(Locale.ROOT).contains(q)) {
                continue;
            }
            out.add(d);
        }
        return out;
    }

    private static String str(JsonObject o, String key, String fallback) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : fallback;
    }

    private static int parseHex(String hex, int fallback) {
        if (hex == null) return fallback;
        String clean = hex.trim();
        if (clean.startsWith("#")) clean = clean.substring(1);
        if (clean.length() != 6) return fallback;
        try {
            return 0xFF000000 | Integer.parseInt(clean, 16);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }
}
