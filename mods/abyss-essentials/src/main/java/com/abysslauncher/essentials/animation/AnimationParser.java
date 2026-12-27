package com.abysslauncher.essentials.animation;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Strictly validated pure-JVM parser for a safe numeric subset of Blockbench Bedrock .animation.json.
 * Security gates (Phase 1 Audit):
 * - Max UTF-8 size 128 KB
 * - Max JSON nesting depth 12
 * - Max 32 clips, 48 bones/clip, 256 keyframes/channel
 * - Pure numeric values only (rejects Molang strings, scripts, NaN, Infinity)
 * - Clamps/validates rotations (<= +-720 deg), positions (<= +-128 units), scales [0.05..4.0]
 */
public final class AnimationParser {
    public static final int MAX_BYTES = 128 * 1024;
    public static final int MAX_JSON_DEPTH = 12;
    public static final int MAX_CLIPS = 32;
    public static final int MAX_BONES_PER_CLIP = 48;
    public static final int MAX_KEYFRAMES_PER_CHANNEL = 256;
    public static final float MAX_ROT_DEG = 720.0f;
    public static final float MAX_POS = 128.0f;
    public static final float MIN_SCALE = 0.05f;
    public static final float MAX_SCALE = 4.0f;

    private AnimationParser() {}

    public static ParseResult parse(String jsonText) {
        if (jsonText == null || jsonText.isBlank()) {
            return ParseResult.error("Animation JSON is empty.");
        }
        if (jsonText.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            return ParseResult.error("Animation JSON exceeds 128 KB limit.");
        }
        if (exceedsJsonDepth(jsonText, MAX_JSON_DEPTH)) {
            return ParseResult.error("Animation JSON nesting depth exceeds " + MAX_JSON_DEPTH + ".");
        }

        JsonObject root;
        try {
            JsonElement parsed = JsonParser.parseString(jsonText);
            if (!parsed.isJsonObject()) return ParseResult.error("Animation root must be a JSON object.");
            root = parsed.getAsJsonObject();
        } catch (RuntimeException ex) {
            return ParseResult.error("Malformed animation JSON.");
        }

        if (!root.has("animations") || !root.get("animations").isJsonObject()) {
            return ParseResult.error("Missing animations object.");
        }
        JsonObject anims = root.getAsJsonObject("animations");
        if (anims.size() > MAX_CLIPS) {
            return ParseResult.error("Too many animation clips (max " + MAX_CLIPS + ").");
        }

        Map<String, AnimationClip> out = new LinkedHashMap<>();
        try {
            for (Map.Entry<String, JsonElement> entry : anims.entrySet()) {
                String clipId = entry.getKey().trim();
                if (clipId.isEmpty() || clipId.length() > 80 || !entry.getValue().isJsonObject()) {
                    throw new IllegalArgumentException("Invalid animation clip entry.");
                }
                JsonObject clipObj = entry.getValue().getAsJsonObject();
                float lengthSec = parseLength(clipObj);
                AnimationClip.LoopMode loop = parseLoopMode(clipObj);

                Map<String, AnimationClip.BoneTrack> tracks = new LinkedHashMap<>();
                if (clipObj.has("bones") && clipObj.get("bones").isJsonObject()) {
                    JsonObject bonesObj = clipObj.getAsJsonObject("bones");
                    if (bonesObj.size() > MAX_BONES_PER_CLIP) {
                        throw new IllegalArgumentException("Clip '" + clipId + "' exceeds bone limit (" + MAX_BONES_PER_CLIP + ").");
                    }
                    for (Map.Entry<String, JsonElement> bEntry : bonesObj.entrySet()) {
                        String boneName = bEntry.getKey().trim();
                        if (boneName.isEmpty() || boneName.length() > 64 || !bEntry.getValue().isJsonObject()) {
                            throw new IllegalArgumentException("Invalid bone track in clip '" + clipId + "'.");
                        }
                        JsonObject bObj = bEntry.getValue().getAsJsonObject();
                        AnimationChannel pos = parseChannel(bObj.get("position"), ChannelKind.POSITION);
                        AnimationChannel rot = parseChannel(bObj.get("rotation"), ChannelKind.ROTATION);
                        AnimationChannel scale = parseChannel(bObj.get("scale"), ChannelKind.SCALE);
                        tracks.put(boneName, new AnimationClip.BoneTrack(pos, rot, scale));
                        lengthSec = Math.max(lengthSec, maxTrackTime(pos, rot, scale));
                    }
                }
                out.put(clipId, new AnimationClip(clipId, Math.max(0.01f, lengthSec), loop, Map.copyOf(tracks)));
            }
            return ParseResult.ok(Map.copyOf(out));
        } catch (IllegalArgumentException ex) {
            return ParseResult.error(ex.getMessage());
        }
    }

    private enum ChannelKind { POSITION, ROTATION, SCALE }

    private static AnimationChannel parseChannel(JsonElement el, ChannelKind kind) {
        if (el == null || el.isJsonNull()) return null;
        List<AnimationChannel.Keyframe> kfs = new ArrayList<>();
        if (el.isJsonArray()) {
            // Static vector pose across entire clip
            float[] v = parseVec3(el.getAsJsonArray(), kind);
            kfs.add(new AnimationChannel.Keyframe(0f, v[0], v[1], v[2], Easing.LINEAR));
        } else if (el.isJsonObject()) {
            JsonObject obj = el.getAsJsonObject();
            if (obj.size() > MAX_KEYFRAMES_PER_CHANNEL) {
                throw new IllegalArgumentException("Channel exceeds max keyframes (" + MAX_KEYFRAMES_PER_CHANNEL + ").");
            }
            for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
                float time;
                try {
                    time = Float.parseFloat(entry.getKey().trim());
                } catch (NumberFormatException ex) {
                    throw new IllegalArgumentException("Invalid keyframe timestamp: " + entry.getKey());
                }
                if (!Float.isFinite(time) || time < 0f || time > 60f) {
                    throw new IllegalArgumentException("Keyframe timestamp out of bounds (0..60s).");
                }
                JsonElement val = entry.getValue();
                if (val.isJsonArray()) {
                    float[] v = parseVec3(val.getAsJsonArray(), kind);
                    kfs.add(new AnimationChannel.Keyframe(time, v[0], v[1], v[2], Easing.LINEAR));
                } else if (val.isJsonObject()) {
                    JsonObject kfObj = val.getAsJsonObject();
                    Easing easing = Easing.fromName(stringOr(kfObj, "lerp_mode", "linear"));
                    JsonElement vecEl = kfObj.has("post") ? kfObj.get("post") : kfObj.get("vector");
                    if (vecEl == null || !vecEl.isJsonArray()) {
                        throw new IllegalArgumentException("Keyframe object must contain numeric post/vector array.");
                    }
                    float[] v = parseVec3(vecEl.getAsJsonArray(), kind);
                    kfs.add(new AnimationChannel.Keyframe(time, v[0], v[1], v[2], easing));
                } else {
                    throw new IllegalArgumentException("Non-numeric/Molang keyframe expressions are disallowed.");
                }
            }
            kfs.sort(Comparator.comparingDouble(AnimationChannel.Keyframe::timeSec));
        } else {
            throw new IllegalArgumentException("Non-numeric/Molang animation expressions are disallowed.");
        }
        return new AnimationChannel(List.copyOf(kfs));
    }

    private static float[] parseVec3(JsonArray arr, ChannelKind kind) {
        if (arr.size() != 3) {
            throw new IllegalArgumentException("Animation vector must have exactly 3 numeric elements.");
        }
        float[] out = new float[3];
        for (int i = 0; i < 3; i++) {
            JsonElement el = arr.get(i);
            if (!el.isJsonPrimitive() || !el.getAsJsonPrimitive().isNumber()) {
                throw new IllegalArgumentException("Molang/string expressions are disallowed in keyframes.");
            }
            float v = el.getAsFloat();
            if (!Float.isFinite(v)) {
                throw new IllegalArgumentException("Non-finite keyframe value.");
            }
            switch (kind) {
                case ROTATION -> {
                    if (Math.abs(v) > MAX_ROT_DEG) {
                        throw new IllegalArgumentException("Rotation out of safe bounds (+-" + MAX_ROT_DEG + ").");
                    }
                }
                case POSITION -> {
                    if (Math.abs(v) > MAX_POS) {
                        throw new IllegalArgumentException("Position out of safe bounds (+-" + MAX_POS + ").");
                    }
                }
                case SCALE -> {
                    if (v < MIN_SCALE || v > MAX_SCALE) {
                        throw new IllegalArgumentException("Scale out of safe bounds (" + MIN_SCALE + ".." + MAX_SCALE + ").");
                    }
                }
            }
            out[i] = v;
        }
        return out;
    }

    private static float parseLength(JsonObject clipObj) {
        if (!clipObj.has("animation_length") || !clipObj.get("animation_length").isJsonPrimitive()) {
            return 0f;
        }
        if (!clipObj.getAsJsonPrimitive("animation_length").isNumber()) {
            throw new IllegalArgumentException("animation_length must be numeric.");
        }
        float len = clipObj.get("animation_length").getAsFloat();
        if (!Float.isFinite(len) || len < 0f || len > 60f) {
            throw new IllegalArgumentException("animation_length out of bounds (0..60s).");
        }
        return len;
    }

    private static AnimationClip.LoopMode parseLoopMode(JsonObject clipObj) {
        if (!clipObj.has("loop") || clipObj.get("loop").isJsonNull()) return AnimationClip.LoopMode.ONCE;
        JsonElement el = clipObj.get("loop");
        if (el.isJsonPrimitive() && el.getAsJsonPrimitive().isBoolean()) {
            return el.getAsBoolean() ? AnimationClip.LoopMode.LOOP : AnimationClip.LoopMode.ONCE;
        }
        String mode = el.isJsonPrimitive() ? el.getAsString().trim().toLowerCase() : "";
        return "hold_on_last_frame".equals(mode) ? AnimationClip.LoopMode.HOLD_ON_LAST : AnimationClip.LoopMode.ONCE;
    }

    private static float maxTrackTime(AnimationChannel... channels) {
        float max = 0f;
        for (AnimationChannel ch : channels) {
            if (ch != null && !ch.isEmpty()) {
                var kfs = ch.keyframes();
                max = Math.max(max, kfs.get(kfs.size() - 1).timeSec());
            }
        }
        return max;
    }

    private static boolean exceedsJsonDepth(String text, int maxDepth) {
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inString) {
                if (escaped) escaped = false;
                else if (c == '\\') escaped = true;
                else if (c == '"') inString = false;
                continue;
            }
            if (c == '"') inString = true;
            else if (c == '{' || c == '[') {
                depth++;
                if (depth > maxDepth) return true;
            } else if (c == '}' || c == ']') {
                depth = Math.max(0, depth - 1);
            }
        }
        return false;
    }

    private static String stringOr(JsonObject obj, String key, String fallback) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull() || !obj.get(key).isJsonPrimitive()) {
            return fallback;
        }
        return obj.get(key).getAsString();
    }

    public record ParseResult(boolean ok, Map<String, AnimationClip> clips, String error) {
        static ParseResult ok(Map<String, AnimationClip> clips) { return new ParseResult(true, clips, ""); }
        static ParseResult error(String msg) { return new ParseResult(false, Map.of(), msg); }
    }
}
