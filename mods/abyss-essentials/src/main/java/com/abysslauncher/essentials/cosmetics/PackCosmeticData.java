package com.abysslauncher.essentials.cosmetics;

import java.util.List;
import java.util.Map;

/**
 * Pure Java 21 immutable data model for multi-texture animated Blockbench Java Item JSON
 * cosmetics (supports Dark Wither, Cosmo Pack, Dragonstone Guardians, Galaxy Set & custom packs).
 * Zero Minecraft/LWJGL/AWT imports so it can be unit-tested headlessly.
 */
public final class PackCosmeticData {
    private PackCosmeticData() {}

    public record FlipbookMeta(int frameCount, int frameTimeTicks, boolean interpolate) {
        public static final FlipbookMeta STATIC = new FlipbookMeta(1, 2, false);

        public float frameProgress(long timeMs) {
            if (frameCount <= 1) return 0f;
            long frameMs = Math.max(50L, frameTimeTicks * 50L);
            float total = (timeMs % (frameMs * frameCount)) / (float) frameMs;
            return Math.max(0f, Math.min(frameCount - 0.0001f, total));
        }

        public int currentFrame(long timeMs) {
            if (frameCount <= 1) return 0;
            return ((int) Math.floor(frameProgress(timeMs))) % frameCount;
        }
    }

    public record PackFace(
            String faceName,
            float u1,
            float v1,
            float u2,
            float v2,
            String textureKey,
            int rotationDeg
    ) {}

    public record PackElement(
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float ox, float oy, float oz,
            char rotAxis,
            float rotAngleDeg,
            List<PackFace> faces
    ) {}

    public record PackModel(
            String id,
            String pack,
            Map<String, String> textures,
            List<PackElement> elements
    ) {}

    public record PackItemDef(
            String id,
            String name,
            String pack,
            String slot,
            String attachment,
            String rarity,
            boolean animated,
            boolean emissive,
            int elementCount,
            int textureCount,
            String modelPath,
            float offX, float offY, float offZ,
            float rotX, float rotY, float rotZ,
            float scale
    ) {
        public String packDisplayName() {
            return switch (pack) {
                case "darkwitherset" -> "Dark Wither";
                case "cosmo_pack" -> "Cosmo";
                case "dragonstone_guardians" -> "Dragonstone";
                case "galaxy_set" -> "Galaxy";
                case "classic_assets" -> "Classic Hats & Elytra";
                default -> pack;
            };
        }

        public int rarityColor() {
            return switch (rarity) {
                case "mythic" -> 0xFFF43F5E;
                case "legendary" -> 0xFFF59E0B;
                case "epic" -> 0xFFA855F7;
                case "rare" -> 0xFF38BDF8;
                default -> 0xFF94A3B8;
            };
        }
    }

    public record ArmorSetDef(
            String id,
            String name,
            String pack,
            String layer1,
            String layer2,
            String layer1Emissive,
            String layer2Emissive
    ) {
        public String packDisplayName() {
            return switch (pack) {
                case "darkwitherset" -> "Dark Wither";
                case "cosmo_pack" -> "Cosmo";
                case "dragonstone_guardians" -> "Dragonstone";
                default -> pack;
            };
        }
    }
}
