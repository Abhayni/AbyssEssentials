package com.abysslauncher.essentials.cosmetics;

import com.abysslauncher.essentials.cosmetics.CosmeticModelData.AnimationClip;
import com.abysslauncher.essentials.cosmetics.CosmeticModelData.BoneAnim;
import com.abysslauncher.essentials.cosmetics.CosmeticModelData.BoneDef;
import com.abysslauncher.essentials.cosmetics.CosmeticModelData.CubeDef;
import com.abysslauncher.essentials.cosmetics.CosmeticModelData.FaceUv;
import com.abysslauncher.essentials.cosmetics.CosmeticModelData.GeometryDef;
import com.abysslauncher.essentials.cosmetics.CosmeticModelData.Keyframe;
import com.abysslauncher.essentials.cosmetics.CosmeticModelData.LoadedCosmetic;
import com.abysslauncher.essentials.cosmetics.CosmeticModelData.MaterialDef;
import com.abysslauncher.essentials.cosmetics.CosmeticModelData.Vec3;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Loads Blockbench/Bedrock-compatible .geo.json (1.12.0), .animation.json (1.8.0), and
 * .material.json files from mod classpath resources with strict bounds/NaN validation.
 * Zero AWT/Swing dependencies — fully compatible with PC and Android Java launchers.
 */
public final class CosmeticModelLoader {
    private static final float MAX_COORD = 64.0f;
    private static final float MAX_SIZE = 48.0f;

    private CosmeticModelLoader() {}

    public static LoadedCosmetic loadFromClasspath(String cosmeticId) {
        if (cosmeticId == null || !cosmeticId.matches("[a-z0-9_]+")) return null;
        String base = "/assets/abyss/";
        String modelJson = readResource(base + "models/cosmetics/" + cosmeticId + ".geo.json");
        if (modelJson == null) return null;
        GeometryDef geo = parseGeometry(modelJson);
        if (geo == null || geo.bones().isEmpty()) return null;

        String animJson = readResource(base + "animations/cosmetics/" + cosmeticId + ".animation.json");
        Map<String, AnimationClip> anims = animJson != null ? parseAnimations(animJson) : Map.of();

        String matJson = readResource(base + "materials/cosmetics/" + cosmeticId + ".material.json");
        MaterialDef mat = matJson != null ? parseMaterial(cosmeticId, matJson)
                : new MaterialDef(cosmeticId, "cutout_no_cull", true, 0.7f, 0.0f, "default", false, List.of("standard"));

        String texPath = "textures/cosmetics/" + cosmeticId + ".png";
        return new LoadedCosmetic(cosmeticId, geo, anims, mat, texPath);
    }

    public static GeometryDef parseGeometry(String rawJson) {
        try {
            JsonObject root = JsonParser.parseString(rawJson).getAsJsonObject();
            JsonArray geos = root.getAsJsonArray("minecraft:geometry");
            if (geos == null || geos.isEmpty()) return null;
            JsonObject g = geos.get(0).getAsJsonObject();
            JsonObject desc = g.has("description") ? g.getAsJsonObject("description") : new JsonObject();
            String identifier = str(desc, "identifier", "geometry.abyss.unknown");
            int tw = clampInt(num(desc, "texture_width", 64), 1, 2048);
            int th = clampInt(num(desc, "texture_height", 64), 1, 2048);

            List<BoneDef> bones = new ArrayList<>();
            JsonArray boneArr = g.getAsJsonArray("bones");
            if (boneArr != null) {
                for (JsonElement be : boneArr) {
                    if (!be.isJsonObject()) continue;
                    JsonObject bo = be.getAsJsonObject();
                    String bName = str(bo, "name", "root");
                    String parent = bo.has("parent") && bo.get("parent").isJsonPrimitive() ? bo.get("parent").getAsString() : null;
                    Vec3 pivot = vec3(bo.get("pivot"), Vec3.ZERO);
                    Vec3 rot = vec3(bo.get("rotation"), Vec3.ZERO);

                    List<CubeDef> cubes = new ArrayList<>();
                    JsonArray cubeArr = bo.getAsJsonArray("cubes");
                    if (cubeArr != null) {
                        for (JsonElement ce : cubeArr) {
                            if (!ce.isJsonObject()) continue;
                            CubeDef c = parseCube(ce.getAsJsonObject(), tw, th);
                            if (c != null) cubes.add(c);
                        }
                    }
                    bones.add(new BoneDef(bName, parent, pivot, rot, List.copyOf(cubes)));
                }
            }
            return new GeometryDef(identifier, tw, th, List.copyOf(bones));
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static CubeDef parseCube(JsonObject co, int tw, int th) {
        Vec3 origin = vec3(co.get("origin"), Vec3.ZERO);
        Vec3 size = vec3(co.get("size"), new Vec3(1, 1, 1));
        if (!finite(origin) || !finite(size)) return null;
        origin = clampVec(origin, -MAX_COORD, MAX_COORD);
        size = new Vec3(
                Math.max(0.05f, Math.min(MAX_SIZE, Math.abs(size.x()))),
                Math.max(0.05f, Math.min(MAX_SIZE, Math.abs(size.y()))),
                Math.max(0.05f, Math.min(MAX_SIZE, Math.abs(size.z())))
        );
        Vec3 rot = vec3(co.get("rotation"), Vec3.ZERO);
        Vec3 defaultPivot = new Vec3(origin.x() + size.x() / 2f, origin.y() + size.y() / 2f, origin.z() + size.z() / 2f);
        Vec3 pivot = co.has("pivot") ? vec3(co.get("pivot"), defaultPivot) : defaultPivot;
        float inflate = clampFloat(co.has("inflate") ? co.get("inflate").getAsFloat() : 0f, -4f, 4f);

        float halfW = tw * 0.5f;
        float halfH = th * 0.5f;
        FaceUv defUv = new FaceUv(4, 4, Math.max(8, halfW - 8), Math.max(8, halfH - 8));
        boolean emissive = false;
        FaceUv north = defUv, south = defUv, east = defUv, west = defUv, up = defUv, down = defUv;
        if (co.has("uv") && co.get("uv").isJsonObject()) {
            JsonObject uvo = co.getAsJsonObject("uv");
            north = faceUv(uvo.get("north"), defUv);
            south = faceUv(uvo.get("south"), north);
            east = faceUv(uvo.get("east"), north);
            west = faceUv(uvo.get("west"), north);
            up = faceUv(uvo.get("up"), north);
            down = faceUv(uvo.get("down"), north);
            // Emissive quadrant occupies the bottom-right quarter (u >= tw/2, v >= th/2)
            emissive = north.u() >= halfW && north.v() >= halfH;
        }
        return new CubeDef(origin, size, rot, pivot, inflate, north, south, east, west, up, down, emissive);
    }

    public static Map<String, AnimationClip> parseAnimations(String rawJson) {
        Map<String, AnimationClip> out = new LinkedHashMap<>();
        try {
            JsonObject root = JsonParser.parseString(rawJson).getAsJsonObject();
            JsonObject anims = root.getAsJsonObject("animations");
            if (anims == null) return Map.of();
            for (var e : anims.entrySet()) {
                if (!e.getValue().isJsonObject()) continue;
                JsonObject ao = e.getValue().getAsJsonObject();
                boolean loop = ao.has("loop") && ao.get("loop").isJsonPrimitive() && ao.get("loop").getAsBoolean();
                float length = Math.max(0.05f, clampFloat(ao.has("animation_length") ? ao.get("animation_length").getAsFloat() : 1f, 0.05f, 30f));
                Map<String, BoneAnim> bones = new LinkedHashMap<>();
                JsonObject bo = ao.getAsJsonObject("bones");
                if (bo != null) {
                    for (var be : bo.entrySet()) {
                        if (!be.getValue().isJsonObject()) continue;
                        JsonObject tracks = be.getValue().getAsJsonObject();
                        List<Keyframe> rot = parseTrack(tracks.get("rotation"));
                        List<Keyframe> pos = parseTrack(tracks.get("position"));
                        bones.put(be.getKey(), new BoneAnim(rot, pos));
                    }
                }
                out.put(e.getKey(), new AnimationClip(e.getKey(), loop, length, Map.copyOf(bones)));
            }
        } catch (RuntimeException ignored) {
            return Map.of();
        }
        return Map.copyOf(out);
    }

    private static List<Keyframe> parseTrack(JsonElement el) {
        if (el == null || !el.isJsonObject()) return List.of();
        List<Keyframe> frames = new ArrayList<>();
        for (var e : el.getAsJsonObject().entrySet()) {
            try {
                float t = Float.parseFloat(e.getKey());
                if (!Float.isFinite(t) || t < 0f) continue;
                frames.add(new Keyframe(t, vec3(e.getValue(), Vec3.ZERO)));
            } catch (NumberFormatException ignored) {}
        }
        frames.sort(Comparator.comparingDouble(Keyframe::timeSec));
        return List.copyOf(frames);
    }

    public static MaterialDef parseMaterial(String fallbackId, String rawJson) {
        try {
            JsonObject o = JsonParser.parseString(rawJson).getAsJsonObject();
            List<String> variants = new ArrayList<>();
            if (o.has("variants") && o.get("variants").isJsonArray()) {
                for (JsonElement v : o.getAsJsonArray("variants")) {
                    if (v.isJsonPrimitive()) variants.add(v.getAsString());
                }
            }
            if (variants.isEmpty()) variants.add("standard");
            return new MaterialDef(
                    str(o, "id", fallbackId),
                    str(o, "shaderMode", "cutout_no_cull"),
                    !o.has("emissiveQuadrant") || o.get("emissiveQuadrant").getAsBoolean(),
                    clampFloat(o.has("roughness") ? o.get("roughness").getAsFloat() : 0.7f, 0f, 1f),
                    clampFloat(o.has("metallic") ? o.get("metallic").getAsFloat() : 0.0f, 0f, 1f),
                    str(o, "pattern", "default"),
                    o.has("cullBackfaces") && o.get("cullBackfaces").getAsBoolean(),
                    List.copyOf(variants)
            );
        } catch (RuntimeException ex) {
            return new MaterialDef(fallbackId, "cutout_no_cull", true, 0.7f, 0.0f, "default", false, List.of("standard"));
        }
    }

    private static String readResource(String path) {
        try (InputStream in = CosmeticModelLoader.class.getResourceAsStream(path)) {
            if (in == null) return null;
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            return null;
        }
    }

    private static FaceUv faceUv(JsonElement el, FaceUv fallback) {
        if (el == null || !el.isJsonObject()) return fallback;
        JsonObject o = el.getAsJsonObject();
        JsonArray uv = o.getAsJsonArray("uv");
        JsonArray sz = o.getAsJsonArray("uv_size");
        if (uv == null || uv.size() < 2) return fallback;
        float u = uv.get(0).getAsFloat();
        float v = uv.get(1).getAsFloat();
        float uw = (sz != null && sz.size() >= 2) ? sz.get(0).getAsFloat() : 28f;
        float vh = (sz != null && sz.size() >= 2) ? sz.get(1).getAsFloat() : 28f;
        return new FaceUv(u, v, uw, vh);
    }

    private static Vec3 vec3(JsonElement el, Vec3 fallback) {
        if (el == null || !el.isJsonArray()) return fallback;
        JsonArray a = el.getAsJsonArray();
        if (a.size() < 3) return fallback;
        return new Vec3(a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat());
    }

    private static boolean finite(Vec3 v) {
        return Float.isFinite(v.x()) && Float.isFinite(v.y()) && Float.isFinite(v.z());
    }

    private static Vec3 clampVec(Vec3 v, float min, float max) {
        return new Vec3(clampFloat(v.x(), min, max), clampFloat(v.y(), min, max), clampFloat(v.z(), min, max));
    }

    private static float clampFloat(float v, float min, float max) {
        if (!Float.isFinite(v)) return min;
        return Math.max(min, Math.min(max, v));
    }

    private static int clampInt(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private static int num(JsonObject o, String key, int fallback) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsInt() : fallback;
    }

    private static String str(JsonObject o, String key, String fallback) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : fallback;
    }
}
