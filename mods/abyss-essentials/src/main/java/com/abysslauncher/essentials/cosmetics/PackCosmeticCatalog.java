package com.abysslauncher.essentials.cosmetics;

import com.abysslauncher.essentials.cosmetics.PackCosmeticData.ArmorSetDef;
import com.abysslauncher.essentials.cosmetics.PackCosmeticData.FlipbookMeta;
import com.abysslauncher.essentials.cosmetics.PackCosmeticData.PackElement;
import com.abysslauncher.essentials.cosmetics.PackCosmeticData.PackFace;
import com.abysslauncher.essentials.cosmetics.PackCosmeticData.PackItemDef;
import com.abysslauncher.essentials.cosmetics.PackCosmeticData.PackModel;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Loads and caches the 54+ multi-texture animated Deluxe Pack cosmetics & 3 full armor layer sets
 * from /assets/abyss_packs/. Zero AWT/Swing, safe path validation, pure headless-testable Java 21.
 */
public final class PackCosmeticCatalog {
    public static final String BASE = "/assets/abyss_packs/";

    public static final List<PackItemDef> ITEMS;
    public static final List<ArmorSetDef> ARMOR_SETS;
    private static final Map<String, PackItemDef> BY_ID = new LinkedHashMap<>();
    private static final Map<String, ArmorSetDef> ARMOR_BY_ID = new LinkedHashMap<>();
    private static final Map<String, PackModel> MODEL_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, FlipbookMeta> META_CACHE = new ConcurrentHashMap<>();

    static {
        List<PackItemDef> items = new ArrayList<>();
        List<ArmorSetDef> armors = new ArrayList<>();
        String json = readResource(BASE + "pack_catalog.json");
        if (json != null) {
            try {
                JsonObject root = JsonParser.parseString(json).getAsJsonObject();
                if (root.has("items") && root.get("items").isJsonArray()) {
                    for (JsonElement el : root.getAsJsonArray("items")) {
                        if (!el.isJsonObject()) continue;
                        JsonObject o = el.getAsJsonObject();
                        float[] off = vec3(o.get("offset"), 0f, 0f, 0f);
                        float[] rot = vec3(o.get("rotation"), 0f, 0f, 0f);
                        PackItemDef def = new PackItemDef(
                                str(o, "id", ""),
                                str(o, "name", ""),
                                str(o, "pack", "abyss"),
                                str(o, "slot", "back"),
                                str(o, "attachment", "body"),
                                str(o, "rarity", "rare"),
                                o.has("animated") && o.get("animated").getAsBoolean(),
                                o.has("emissive") && o.get("emissive").getAsBoolean(),
                                intVal(o, "elementCount", 0),
                                intVal(o, "textureCount", 0),
                                str(o, "model", ""),
                                off[0], off[1], off[2],
                                rot[0], rot[1], rot[2],
                                floatVal(o, "scale", 1.0f)
                        );
                        if (!def.id().isBlank() && isSafeRelPath(def.modelPath())) {
                            items.add(def);
                            BY_ID.put(def.id(), def);
                        }
                    }
                }
                if (root.has("armorSets") && root.get("armorSets").isJsonArray()) {
                    for (JsonElement el : root.getAsJsonArray("armorSets")) {
                        if (!el.isJsonObject()) continue;
                        JsonObject o = el.getAsJsonObject();
                        ArmorSetDef a = new ArmorSetDef(
                                str(o, "id", ""),
                                str(o, "name", ""),
                                str(o, "pack", ""),
                                str(o, "layer1", ""),
                                str(o, "layer2", ""),
                                o.has("layer1Emissive") ? o.get("layer1Emissive").getAsString() : null,
                                o.has("layer2Emissive") ? o.get("layer2Emissive").getAsString() : null
                        );
                        if (!a.id().isBlank()) {
                            armors.add(a);
                            ARMOR_BY_ID.put(a.id(), a);
                        }
                    }
                }
            } catch (RuntimeException ignored) {}
        }
        ITEMS = List.copyOf(items);
        ARMOR_SETS = List.copyOf(armors);
    }

    private PackCosmeticCatalog() {}

    public static PackItemDef findById(String id) {
        return id == null ? null : BY_ID.get(id);
    }

    public static ArmorSetDef findArmorById(String id) {
        return id == null ? null : ARMOR_BY_ID.get(id);
    }

    public static List<PackItemDef> filter(String packFilter, String query) {
        String q = query == null ? "" : query.trim().toLowerCase();
        List<PackItemDef> out = new ArrayList<>();
        for (PackItemDef d : ITEMS) {
            if (packFilter != null && !"all".equalsIgnoreCase(packFilter) && !d.pack().equalsIgnoreCase(packFilter)) {
                continue;
            }
            if (!q.isEmpty() && !d.name().toLowerCase().contains(q)
                    && !d.packDisplayName().toLowerCase().contains(q)
                    && !d.slot().toLowerCase().contains(q)) {
                continue;
            }
            out.add(d);
        }
        return out;
    }

    public static PackModel getOrLoadModel(String id) {
        PackItemDef def = findById(id);
        if (def == null) return null;
        return MODEL_CACHE.computeIfAbsent(id, k -> loadModel(def));
    }

    public static FlipbookMeta loadFlipbookMeta(String relTexturePath, int texWidth, int texHeight) {
        if (relTexturePath == null || texWidth <= 0) return FlipbookMeta.STATIC;
        String key = relTexturePath + "|" + texWidth + "x" + texHeight;
        return META_CACHE.computeIfAbsent(key, k -> {
            int autoFrames = (texHeight >= texWidth * 2 && texHeight % texWidth == 0) ? (texHeight / texWidth) : 1;
            String mcText = readResource(BASE + relTexturePath + ".mcmeta");
            if (mcText == null) {
                return autoFrames > 1 ? new FlipbookMeta(autoFrames, 2, true) : FlipbookMeta.STATIC;
            }
            try {
                JsonObject root = JsonParser.parseString(mcText).getAsJsonObject();
                JsonObject anim = root.has("animation") && root.get("animation").isJsonObject()
                        ? root.getAsJsonObject("animation") : new JsonObject();
                int ft = Math.max(1, Math.min(40, intVal(anim, "frametime", 2)));
                boolean interp = anim.has("interpolate") && anim.get("interpolate").getAsBoolean();
                return new FlipbookMeta(Math.max(1, autoFrames), ft, interp);
            } catch (RuntimeException ex) {
                return autoFrames > 1 ? new FlipbookMeta(autoFrames, 2, true) : FlipbookMeta.STATIC;
            }
        });
    }

    public static void clearModelCache() {
        MODEL_CACHE.clear();
        META_CACHE.clear();
    }

    private static PackModel loadModel(PackItemDef def) {
        String raw = readResource(BASE + def.modelPath());
        if (raw == null) return null;
        try {
            JsonObject root = JsonParser.parseString(raw).getAsJsonObject();
            Map<String, String> textures = new LinkedHashMap<>();
            if (root.has("textures") && root.get("textures").isJsonObject()) {
                for (var e : root.getAsJsonObject("textures").entrySet()) {
                    if (e.getValue().isJsonPrimitive()) {
                        String p = e.getValue().getAsString();
                        if (isSafeRelPath(p)) {
                            textures.put(e.getKey(), p);
                        }
                    }
                }
            }
            List<PackElement> elements = new ArrayList<>();
            if (root.has("elements") && root.get("elements").isJsonArray()) {
                for (JsonElement ee : root.getAsJsonArray("elements")) {
                    if (!ee.isJsonObject()) continue;
                    JsonObject eo = ee.getAsJsonObject();
                    float[] from = vec3(eo.get("from"), 0f, 0f, 0f);
                    float[] to = vec3(eo.get("to"), 16f, 16f, 16f);
                    float ox = 8f, oy = 8f, oz = 8f, angle = 0f;
                    char axis = 'y';
                    if (eo.has("rotation") && eo.get("rotation").isJsonObject()) {
                        JsonObject ro = eo.getAsJsonObject("rotation");
                        float[] orig = vec3(ro.get("origin"), 8f, 8f, 8f);
                        ox = orig[0]; oy = orig[1]; oz = orig[2];
                        angle = floatVal(ro, "angle", 0f);
                        String ax = str(ro, "axis", "y");
                        axis = ax.isEmpty() ? 'y' : ax.charAt(0);
                    }
                    List<PackFace> faces = new ArrayList<>();
                    if (eo.has("faces") && eo.get("faces").isJsonObject()) {
                        for (var fe : eo.getAsJsonObject("faces").entrySet()) {
                            if (!fe.getValue().isJsonObject()) continue;
                            JsonObject fo = fe.getValue().getAsJsonObject();
                            String tkey = str(fo, "texture", "");
                            if (tkey.startsWith("#")) tkey = tkey.substring(1);
                            if (!textures.containsKey(tkey)) continue;
                            float[] uv = vec4(fo.get("uv"), 0f, 0f, 16f, 16f);
                            int frot = intVal(fo, "rotation", 0);
                            faces.add(new PackFace(fe.getKey(), uv[0], uv[1], uv[2], uv[3], tkey, frot));
                        }
                    }
                    if (!faces.isEmpty()) {
                        elements.add(new PackElement(from[0], from[1], from[2], to[0], to[1], to[2], ox, oy, oz, axis, angle, List.copyOf(faces)));
                    }
                }
            }
            if (elements.isEmpty()) return null;
            return new PackModel(def.id(), def.pack(), Map.copyOf(textures), List.copyOf(elements));
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static boolean isSafeRelPath(String p) {
        return p != null && !p.isBlank() && !p.contains("..") && !p.startsWith("/") && p.matches("[a-zA-Z0-9_./\\-]+");
    }

    private static String str(JsonObject o, String k, String def) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : def;
    }

    private static int intVal(JsonObject o, String k, int def) {
        try {
            return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsInt() : def;
        } catch (RuntimeException ex) {
            return def;
        }
    }

    private static float floatVal(JsonObject o, String k, float def) {
        try {
            float v = o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsFloat() : def;
            return Float.isFinite(v) ? v : def;
        } catch (RuntimeException ex) {
            return def;
        }
    }

    private static float[] vec3(JsonElement el, float dx, float dy, float dz) {
        if (el == null || !el.isJsonArray()) return new float[]{dx, dy, dz};
        JsonArray a = el.getAsJsonArray();
        if (a.size() < 3) return new float[]{dx, dy, dz};
        float x = safeF(a.get(0), dx);
        float y = safeF(a.get(1), dy);
        float z = safeF(a.get(2), dz);
        return new float[]{x, y, z};
    }

    private static float[] vec4(JsonElement el, float a, float b, float c, float d) {
        if (el == null || !el.isJsonArray()) return new float[]{a, b, c, d};
        JsonArray arr = el.getAsJsonArray();
        if (arr.size() < 4) return new float[]{a, b, c, d};
        return new float[]{safeF(arr.get(0), a), safeF(arr.get(1), b), safeF(arr.get(2), c), safeF(arr.get(3), d)};
    }

    private static float safeF(JsonElement e, float def) {
        try {
            float v = e.getAsFloat();
            return Float.isFinite(v) ? v : def;
        } catch (RuntimeException ex) {
            return def;
        }
    }

    static String readResource(String path) {
        try (InputStream in = PackCosmeticCatalog.class.getResourceAsStream(path)) {
            if (in == null) return null;
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            return null;
        }
    }
}
