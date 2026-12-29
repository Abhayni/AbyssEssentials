package com.abysslauncher.essentials.cosmetics;

import java.util.List;
import java.util.Map;

/**
 * Pure Java 21 immutable representation of a Blockbench/Bedrock-compatible 3D cosmetic model,
 * its keyframe animations, and material configuration. Zero Minecraft/LWJGL/AWT imports so it
 * can be unit-tested headlessly and shared safely on Windows PC and Android Java launchers.
 */
public final class CosmeticModelData {
    private CosmeticModelData() {}

    public record Vec3(float x, float y, float z) {
        public static final Vec3 ZERO = new Vec3(0f, 0f, 0f);
    }

    public record FaceUv(float u, float v, float uw, float vh) {}

    public record CubeDef(
            Vec3 origin,
            Vec3 size,
            Vec3 rotationDeg,
            Vec3 pivot,
            float inflate,
            FaceUv north,
            FaceUv south,
            FaceUv east,
            FaceUv west,
            FaceUv up,
            FaceUv down,
            boolean emissive
    ) {}

    public record BoneDef(
            String name,
            String parent,
            Vec3 pivot,
            Vec3 rotationDeg,
            List<CubeDef> cubes
    ) {}

    public record GeometryDef(
            String identifier,
            int textureWidth,
            int textureHeight,
            List<BoneDef> bones,
            Map<String, BoneDef> boneIndex
    ) {
        public GeometryDef(String identifier, int textureWidth, int textureHeight, List<BoneDef> bones) {
            this(identifier, textureWidth, textureHeight, List.copyOf(bones), buildBoneIndex(bones));
        }

        private static Map<String, BoneDef> buildBoneIndex(List<BoneDef> bones) {
            java.util.LinkedHashMap<String, BoneDef> map = new java.util.LinkedHashMap<>(Math.max(4, bones.size() * 2));
            for (BoneDef b : bones) {
                map.put(b.name(), b);
            }
            return Map.copyOf(map);
        }

        public int totalCubeCount() {
            int total = 0;
            for (BoneDef b : bones) total += b.cubes().size();
            return total;
        }
    }

    public record Keyframe(float timeSec, Vec3 value) {}

    public record BoneAnim(List<Keyframe> rotationDeg, List<Keyframe> position) {
        public Vec3 sampleRotation(float t, float length, boolean loop) {
            return sampleTrack(rotationDeg, t, length, loop);
        }

        public Vec3 samplePosition(float t, float length, boolean loop) {
            return sampleTrack(position, t, length, loop);
        }

        private static Vec3 sampleTrack(List<Keyframe> frames, float t, float length, boolean loop) {
            if (frames == null || frames.isEmpty()) return Vec3.ZERO;
            if (frames.size() == 1 || length <= 0f) return frames.get(0).value();
            float time = loop ? ((t % length) + length) % length : Math.max(0f, Math.min(length, t));
            Keyframe prev = frames.get(0);
            for (int i = 1; i < frames.size(); i++) {
                Keyframe cur = frames.get(i);
                if (time <= cur.timeSec()) {
                    float span = cur.timeSec() - prev.timeSec();
                    if (span <= 0.0001f) return cur.value();
                    float f = Math.max(0f, Math.min(1f, (time - prev.timeSec()) / span));
                    // Smooth cosine easing makes wing flaps, pet hops, and leg swings look organic
                    float eased = (float) (0.5 - 0.5 * Math.cos(Math.PI * f));
                    return new Vec3(
                            lerp(prev.value().x(), cur.value().x(), eased),
                            lerp(prev.value().y(), cur.value().y(), eased),
                            lerp(prev.value().z(), cur.value().z(), eased)
                    );
                }
                prev = cur;
            }
            return frames.get(frames.size() - 1).value();
        }

        private static float lerp(float a, float b, float f) {
            return a + (b - a) * f;
        }
    }

    public record AnimationClip(
            String name,
            boolean loop,
            float lengthSec,
            Map<String, BoneAnim> bones
    ) {}

    public record MaterialDef(
            String id,
            String shaderMode,
            boolean emissiveQuadrant,
            float roughness,
            float metallic,
            String pattern,
            boolean cullBackfaces,
            List<String> variants
    ) {
        public boolean isTranslucent() {
            return "translucent".equalsIgnoreCase(shaderMode);
        }
    }

    public record LoadedCosmetic(
            String id,
            GeometryDef geometry,
            Map<String, AnimationClip> animations,
            MaterialDef material,
            String textureResourcePath
    ) {
        public AnimationClip clipForPreset(String preset) {
            if (animations == null || animations.isEmpty()) return null;
            String wantSuffix;
            if ("special".equalsIgnoreCase(preset)) {
                wantSuffix = ".special";
            } else if ("walk".equalsIgnoreCase(preset)) {
                wantSuffix = ".walk";
            } else {
                wantSuffix = ".idle";
            }
            for (var e : animations.entrySet()) {
                if (e.getKey().endsWith(wantSuffix)) return e.getValue();
            }
            if (".walk".equals(wantSuffix)) {
                for (var e : animations.entrySet()) {
                    if (e.getKey().endsWith(".idle")) return e.getValue();
                }
            }
            return animations.values().iterator().next();
        }
    }
}
