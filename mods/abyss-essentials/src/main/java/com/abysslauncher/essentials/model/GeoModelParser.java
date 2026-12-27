package com.abysslauncher.essentials.model;

import com.abysslauncher.essentials.config.PerformanceProfile;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Strictly validated pure-JVM parser for Blockbench Bedrock geometry (.geo.json 1.12.0+).
 * Security & performance gates (Phase 1 Audit):
 * - Max UTF-8 size 256 KB
 * - Max JSON nesting depth 12
 * - Acyclic bone hierarchy, max depth 8
 * - Bone/cube caps enforced against supplied PerformanceProfile (or HIGH hard caps)
 * - Rejects NaN, Infinity, and coordinates exceeding +-256 model units
 * - ZERO Molang, JavaScript, or dynamic expression evaluation
 */
public final class GeoModelParser {
    public static final int MAX_BYTES = 256 * 1024;
    public static final int MAX_JSON_DEPTH = 12;
    public static final int MAX_BONE_DEPTH = 8;
    public static final float MAX_COORD = 256.0f;
    public static final int MAX_TEX_DIM = 2048;

    private GeoModelParser() {}

    public static ParseResult parse(String jsonText, PerformanceProfile budget) {
        PerformanceProfile caps = budget == null ? PerformanceProfile.HIGH : budget;
        return parse(jsonText, caps.maxBones, caps.maxCubes);
    }

    public static ParseResult parse(String jsonText, int maxBones, int maxCubes) {
        if (jsonText == null || jsonText.isBlank()) {
            return ParseResult.error("Geometry JSON is empty.");
        }
        if (jsonText.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            return ParseResult.error("Geometry JSON exceeds 256 KB limit.");
        }
        if (exceedsJsonDepth(jsonText, MAX_JSON_DEPTH)) {
            return ParseResult.error("Geometry JSON nesting depth exceeds " + MAX_JSON_DEPTH + ".");
        }

        JsonObject root;
        try {
            JsonElement parsed = JsonParser.parseString(jsonText);
            if (!parsed.isJsonObject()) return ParseResult.error("Geometry root must be a JSON object.");
            root = parsed.getAsJsonObject();
        } catch (RuntimeException ex) {
            return ParseResult.error("Malformed geometry JSON.");
        }

        String formatVersion = stringOr(root, "format_version", "");
        if (!isSupportedFormat(formatVersion)) {
            return ParseResult.error("Unsupported format_version: " + formatVersion + " (expected 1.12+ Bedrock geometry).");
        }

        if (!root.has("minecraft:geometry") || !root.get("minecraft:geometry").isJsonArray()) {
            return ParseResult.error("Missing minecraft:geometry array.");
        }
        JsonArray geoArray = root.getAsJsonArray("minecraft:geometry");
        if (geoArray.isEmpty() || !geoArray.get(0).isJsonObject()) {
            return ParseResult.error("minecraft:geometry must contain at least one geometry object.");
        }
        JsonObject geo = geoArray.get(0).getAsJsonObject();
        JsonObject desc = geo.has("description") && geo.get("description").isJsonObject()
                ? geo.getAsJsonObject("description") : new JsonObject();

        String modelId = stringOr(desc, "identifier", "geometry.abyss_unknown");
        int texW = clampTexDim(intOr(desc, "texture_width", 64));
        int texH = clampTexDim(intOr(desc, "texture_height", 64));

        JsonArray bonesJson = geo.has("bones") && geo.get("bones").isJsonArray()
                ? geo.getAsJsonArray("bones") : new JsonArray();
        if (bonesJson.size() > maxBones) {
            return ParseResult.error("Model has " + bonesJson.size() + " bones (limit " + maxBones + ").");
        }

        try {
            List<RawBone> rawBones = new ArrayList<>(bonesJson.size());
            Map<String, Integer> nameToRawIdx = new HashMap<>();
            int totalCubes = 0;

            for (JsonElement el : bonesJson) {
                if (!el.isJsonObject()) throw new IllegalArgumentException("Bone entry must be an object.");
                JsonObject b = el.getAsJsonObject();
                String name = stringOr(b, "name", "").trim();
                if (name.isEmpty() || name.length() > 64) {
                    throw new IllegalArgumentException("Invalid bone name.");
                }
                if (nameToRawIdx.containsKey(name)) {
                    throw new IllegalArgumentException("Duplicate bone name: " + name);
                }
                String parent = stringOr(b, "parent", "").trim();
                float[] pivot = vec3Or(b, "pivot", 0f, 0f, 0f);
                float[] rot = vec3Or(b, "rotation", 0f, 0f, 0f);
                boolean boneMirror = boolOr(b, "mirror", false);

                List<GeoModel.BakedCube> cubes = new ArrayList<>();
                if (b.has("cubes") && b.get("cubes").isJsonArray()) {
                    JsonArray cubesArr = b.getAsJsonArray("cubes");
                    totalCubes += cubesArr.size();
                    if (totalCubes > maxCubes) {
                        return ParseResult.error("Model exceeds cube limit (" + maxCubes + ").");
                    }
                    for (JsonElement cubeEl : cubesArr) {
                        if (!cubeEl.isJsonObject()) {
                            throw new IllegalArgumentException("Cube entry must be an object.");
                        }
                        cubes.add(bakeCube(cubeEl.getAsJsonObject(), texW, texH, boneMirror));
                    }
                }
                nameToRawIdx.put(name, rawBones.size());
                rawBones.add(new RawBone(name, parent, pivot, rot, cubes));
            }

            List<GeoModel.Bone> ordered = topologicalSort(rawBones, nameToRawIdx);
            return ParseResult.ok(new GeoModel(modelId, texW, texH, ordered, totalCubes));
        } catch (IllegalArgumentException ex) {
            return ParseResult.error(ex.getMessage());
        }
    }

    private static List<GeoModel.Bone> topologicalSort(List<RawBone> rawBones, Map<String, Integer> nameToRawIdx) {
        for (RawBone rb : rawBones) {
            if (!rb.parent.isEmpty() && !nameToRawIdx.containsKey(rb.parent)) {
                throw new IllegalArgumentException("Bone '" + rb.name + "' references unknown parent '" + rb.parent + "'.");
            }
        }
        // Detect cycles & verify max depth using iterative parent walk
        int[] depths = new int[rawBones.size()];
        for (int i = 0; i < rawBones.size(); i++) {
            Set<Integer> visiting = new HashSet<>();
            int cur = i;
            int depth = 0;
            while (!rawBones.get(cur).parent.isEmpty()) {
                if (!visiting.add(cur)) {
                    throw new IllegalArgumentException("Cyclic bone hierarchy detected at '" + rawBones.get(cur).name + "'.");
                }
                cur = nameToRawIdx.get(rawBones.get(cur).parent);
                depth++;
                if (depth > MAX_BONE_DEPTH) {
                    throw new IllegalArgumentException("Bone hierarchy exceeds max depth of " + MAX_BONE_DEPTH + ".");
                }
            }
            depths[i] = depth;
        }

        // Emit parent-first order via queue
        List<GeoModel.Bone> out = new ArrayList<>(rawBones.size());
        Map<String, Integer> finalIndex = new HashMap<>();
        Deque<Integer> pending = new ArrayDeque<>();
        for (int d = 0; d <= MAX_BONE_DEPTH; d++) {
            for (int i = 0; i < rawBones.size(); i++) {
                if (depths[i] == d) pending.add(i);
            }
        }
        while (!pending.isEmpty()) {
            RawBone rb = rawBones.get(pending.removeFirst());
            int parentIdx = rb.parent.isEmpty() ? -1 : finalIndex.getOrDefault(rb.parent, -1);
            finalIndex.put(rb.name, out.size());
            out.add(new GeoModel.Bone(
                    rb.name, parentIdx,
                    rb.pivot[0], rb.pivot[1], rb.pivot[2],
                    rb.rot[0], rb.rot[1], rb.rot[2],
                    List.copyOf(rb.cubes)
            ));
        }
        return List.copyOf(out);
    }

    private static GeoModel.BakedCube bakeCube(JsonObject c, int texW, int texH, boolean boneMirror) {
        float[] origin = vec3Or(c, "origin", 0f, 0f, 0f);
        float[] size = vec3Or(c, "size", 0f, 0f, 0f);
        if (size[0] < 0f || size[1] < 0f || size[2] < 0f) {
            throw new IllegalArgumentException("Cube size must be non-negative.");
        }
        float inflate = floatOr(c, "inflate", 0f);
        validateFinite(inflate, "inflate");
        if (Math.abs(inflate) > 64f) {
            throw new IllegalArgumentException("Cube inflate out of bounds.");
        }
        boolean mirror = c.has("mirror") ? boolOr(c, "mirror", false) : boneMirror;
        boolean hasPivot = c.has("pivot") || c.has("rotation");
        float[] pivot = vec3Or(c, "pivot", origin[0] + size[0] * 0.5f, origin[1] + size[1] * 0.5f, origin[2] + size[2] * 0.5f);
        float[] rot = vec3Or(c, "rotation", 0f, 0f, 0f);

        float x0 = origin[0] - inflate;
        float y0 = origin[1] - inflate;
        float z0 = origin[2] - inflate;
        float x1 = origin[0] + size[0] + inflate;
        float y1 = origin[1] + size[1] + inflate;
        float z1 = origin[2] + size[2] + inflate;

        List<GeoModel.Quad> quads = new ArrayList<>(6);
        JsonElement uvEl = c.get("uv");
        if (uvEl != null && uvEl.isJsonObject()) {
            JsonObject uvObj = uvEl.getAsJsonObject();
            addFaceUv(quads, uvObj, "north", texW, texH, x1, y1, z0, x0, y1, z0, x0, y0, z0, x1, y0, z0, 0f, 0f, -1f);
            addFaceUv(quads, uvObj, "south", texW, texH, x0, y1, z1, x1, y1, z1, x1, y0, z1, x0, y0, z1, 0f, 0f, 1f);
            addFaceUv(quads, uvObj, "west",  texW, texH, x0, y1, z0, x0, y1, z1, x0, y0, z1, x0, y0, z0, -1f, 0f, 0f);
            addFaceUv(quads, uvObj, "east",  texW, texH, x1, y1, z1, x1, y1, z0, x1, y0, z0, x1, y0, z1, 1f, 0f, 0f);
            addFaceUv(quads, uvObj, "up",    texW, texH, x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1, 0f, 1f, 0f);
            addFaceUv(quads, uvObj, "down",  texW, texH, x0, y0, z1, x1, y0, z1, x1, y0, z0, x0, y0, z0, 0f, -1f, 0f);
        } else {
            float u = 0f, v = 0f;
            if (uvEl != null && uvEl.isJsonArray()) {
                JsonArray arr = uvEl.getAsJsonArray();
                if (arr.size() >= 2) {
                    u = finiteFrom(arr.get(0), "uv.u");
                    v = finiteFrom(arr.get(1), "uv.v");
                }
            }
            float dx = size[0], dy = size[1], dz = size[2];
            addBoxFace(quads, u + dz, v + dz, dx, dy, texW, texH, mirror,
                    x1, y1, z0, x0, y1, z0, x0, y0, z0, x1, y0, z0, 0f, 0f, -1f); // north
            addBoxFace(quads, u + dz + dx + dz, v + dz, dx, dy, texW, texH, mirror,
                    x0, y1, z1, x1, y1, z1, x1, y0, z1, x0, y0, z1, 0f, 0f, 1f); // south
            addBoxFace(quads, u, v + dz, dz, dy, texW, texH, mirror,
                    x0, y1, z0, x0, y1, z1, x0, y0, z1, x0, y0, z0, -1f, 0f, 0f); // west
            addBoxFace(quads, u + dz + dx, v + dz, dz, dy, texW, texH, mirror,
                    x1, y1, z1, x1, y1, z0, x1, y0, z0, x1, y0, z1, 1f, 0f, 0f); // east
            addBoxFace(quads, u + dz, v, dx, dz, texW, texH, mirror,
                    x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1, 0f, 1f, 0f); // up
            addBoxFace(quads, u + dz + dx, v, dx, dz, texW, texH, mirror,
                    x0, y0, z1, x1, y0, z1, x1, y0, z0, x0, y0, z0, 0f, -1f, 0f); // down
        }

        return new GeoModel.BakedCube(hasPivot, pivot[0], pivot[1], pivot[2], rot[0], rot[1], rot[2], List.copyOf(quads));
    }

    private static void addFaceUv(List<GeoModel.Quad> out, JsonObject uvObj, String face,
                                  int texW, int texH,
                                  float x0, float y0, float z0,
                                  float x1, float y1, float z1,
                                  float x2, float y2, float z2,
                                  float x3, float y3, float z3,
                                  float nx, float ny, float nz) {
        if (!uvObj.has(face) || !uvObj.get(face).isJsonObject()) return;
        if (isZeroArea(x0, y0, z0, x1, y1, z1, x2, y2, z2)) return;
        JsonObject f = uvObj.getAsJsonObject(face);
        float[] uv = vec2Or(f, "uv", 0f, 0f);
        float[] sz = vec2Or(f, "uv_size", 0f, 0f);
        float u0 = uv[0] / texW;
        float v0 = uv[1] / texH;
        float u1 = (uv[0] + sz[0]) / texW;
        float v1 = (uv[1] + sz[1]) / texH;
        out.add(new GeoModel.Quad(
                x0, y0, z0, u0, v0,
                x1, y1, z1, u1, v0,
                x2, y2, z2, u1, v1,
                x3, y3, z3, u0, v1,
                nx, ny, nz
        ));
    }

    private static void addBoxFace(List<GeoModel.Quad> out, float u, float v, float uw, float vh,
                                   int texW, int texH, boolean mirror,
                                   float x0, float y0, float z0,
                                   float x1, float y1, float z1,
                                   float x2, float y2, float z2,
                                   float x3, float y3, float z3,
                                   float nx, float ny, float nz) {
        if (uw <= 0f && vh <= 0f) return;
        if (isZeroArea(x0, y0, z0, x1, y1, z1, x2, y2, z2)) return;
        float u0 = u / texW;
        float v0 = v / texH;
        float u1 = (u + uw) / texW;
        float v1 = (v + vh) / texH;
        if (mirror) {
            float tmp = u0;
            u0 = u1;
            u1 = tmp;
        }
        out.add(new GeoModel.Quad(
                x0, y0, z0, u0, v0,
                x1, y1, z1, u1, v0,
                x2, y2, z2, u1, v1,
                x3, y3, z3, u0, v1,
                nx, ny, nz
        ));
    }

    private static boolean isZeroArea(float x0, float y0, float z0,
                                      float x1, float y1, float z1,
                                      float x2, float y2, float z2) {
        float ax = x1 - x0, ay = y1 - y0, az = z1 - z0;
        float bx = x2 - x0, by = y2 - y0, bz = z2 - z0;
        float cx = ay * bz - az * by;
        float cy = az * bx - ax * bz;
        float cz = ax * by - ay * bx;
        return (cx * cx + cy * cy + cz * cz) < 1e-8f;
    }

    private static boolean isSupportedFormat(String version) {
        return version.startsWith("1.12.") || version.startsWith("1.16.") || version.startsWith("1.21.");
    }

    private static int clampTexDim(int value) {
        if (value <= 0 || value > MAX_TEX_DIM) {
            throw new IllegalArgumentException("Texture dimension out of bounds (1.." + MAX_TEX_DIM + ").");
        }
        return value;
    }

    private static boolean exceedsJsonDepth(String text, int maxDepth) {
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
            } else if (c == '{' || c == '[') {
                depth++;
                if (depth > maxDepth) return true;
            } else if (c == '}' || c == ']') {
                depth = Math.max(0, depth - 1);
            }
        }
        return false;
    }

    private static float[] vec3Or(JsonObject obj, String key, float dx, float dy, float dz) {
        if (!obj.has(key) || !obj.get(key).isJsonArray()) return new float[]{dx, dy, dz};
        JsonArray arr = obj.getAsJsonArray(key);
        if (arr.size() < 3) throw new IllegalArgumentException("Field '" + key + "' must have 3 numbers.");
        float x = finiteFrom(arr.get(0), key + "[0]");
        float y = finiteFrom(arr.get(1), key + "[1]");
        float z = finiteFrom(arr.get(2), key + "[2]");
        return new float[]{x, y, z};
    }

    private static float[] vec2Or(JsonObject obj, String key, float dx, float dy) {
        if (!obj.has(key) || !obj.get(key).isJsonArray()) return new float[]{dx, dy};
        JsonArray arr = obj.getAsJsonArray(key);
        if (arr.size() < 2) throw new IllegalArgumentException("Field '" + key + "' must have 2 numbers.");
        return new float[]{finiteFrom(arr.get(0), key + "[0]"), finiteFrom(arr.get(1), key + "[1]")};
    }

    private static float finiteFrom(JsonElement el, String label) {
        if (el == null || !el.isJsonPrimitive() || !el.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException("Field '" + label + "' must be numeric.");
        }
        float v = el.getAsFloat();
        validateFinite(v, label);
        return v;
    }

    private static void validateFinite(float v, String label) {
        if (!Float.isFinite(v) || Math.abs(v) > MAX_COORD) {
            throw new IllegalArgumentException("Field '" + label + "' out of safe bounds.");
        }
    }

    private static String stringOr(JsonObject obj, String key, String fallback) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull() || !obj.get(key).isJsonPrimitive()) {
            return fallback;
        }
        return obj.get(key).getAsString();
    }

    private static int intOr(JsonObject obj, String key, int fallback) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull() || !obj.get(key).isJsonPrimitive()) {
            return fallback;
        }
        return obj.get(key).getAsInt();
    }

    private static float floatOr(JsonObject obj, String key, float fallback) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull() || !obj.get(key).isJsonPrimitive()) {
            return fallback;
        }
        return obj.get(key).getAsFloat();
    }

    private static boolean boolOr(JsonObject obj, String key, boolean fallback) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull() || !obj.get(key).isJsonPrimitive()) {
            return fallback;
        }
        return obj.get(key).getAsBoolean();
    }

    private record RawBone(String name, String parent, float[] pivot, float[] rot, List<GeoModel.BakedCube> cubes) {}

    public record ParseResult(boolean ok, GeoModel model, String error) {
        static ParseResult ok(GeoModel model) { return new ParseResult(true, model, ""); }
        static ParseResult error(String message) { return new ParseResult(false, null, message); }
    }
}
