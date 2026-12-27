package com.abysslauncher.essentials.config;

import com.abysslauncher.essentials.connection.PlatformSupport;
import java.util.Locale;

/**
 * Pure-JVM performance & visual budget profiles for PC and Android Java launchers.
 * Enforces hard limits across future 3D models, TextureVault, pets, particles, and Studio previews.
 */
public enum PerformanceProfile {
    HIGH(
            "high",
            "High Quality",
            48,   // maxBones
            256,  // maxCubes
            512,  // maxCosmeticTexturePx
            64,   // maxCachedModels
            128,  // maxCachedTextures
            48,   // maxScreenshotThumbs
            16,   // maxVisiblePets
            48,   // renderDistanceBlocks
            16,   // fullRateAnimDistanceBlocks
            32,   // maxEmoteParticles
            1.0f, // particleMultiplier
            true, // emissivePassEnabled
            true, // translucentAuraEnabled
            1280, // previewMaxW
            720,  // previewMaxH
            60    // studioFpsCap
    ),
    BALANCED(
            "balanced",
            "Balanced",
            24,
            128,
            256,
            32,
            64,
            24,
            6,
            28,
            10,
            12,
            0.5f,
            true,
            true,
            854,
            480,
            30
    ),
    LOW_END(
            "low_end",
            "Low-End",
            12,
            64,
            128,
            16,
            32,
            12,
            1,
            14,
            8,
            4,
            0.25f,
            false,
            false,
            640,
            360,
            15
    );

    public final String id;
    public final String displayName;
    public final int maxBones;
    public final int maxCubes;
    public final int maxCosmeticTexturePx;
    public final int maxCachedModels;
    public final int maxCachedTextures;
    public final int maxScreenshotThumbs;
    public final int maxVisiblePets;
    public final int renderDistanceBlocks;
    public final int fullRateAnimDistanceBlocks;
    public final int maxEmoteParticles;
    public final float particleMultiplier;
    public final boolean emissivePassEnabled;
    public final boolean translucentAuraEnabled;
    public final int previewMaxW;
    public final int previewMaxH;
    public final int studioFpsCap;

    PerformanceProfile(
            String id,
            String displayName,
            int maxBones,
            int maxCubes,
            int maxCosmeticTexturePx,
            int maxCachedModels,
            int maxCachedTextures,
            int maxScreenshotThumbs,
            int maxVisiblePets,
            int renderDistanceBlocks,
            int fullRateAnimDistanceBlocks,
            int maxEmoteParticles,
            float particleMultiplier,
            boolean emissivePassEnabled,
            boolean translucentAuraEnabled,
            int previewMaxW,
            int previewMaxH,
            int studioFpsCap
    ) {
        this.id = id;
        this.displayName = displayName;
        this.maxBones = maxBones;
        this.maxCubes = maxCubes;
        this.maxCosmeticTexturePx = maxCosmeticTexturePx;
        this.maxCachedModels = maxCachedModels;
        this.maxCachedTextures = maxCachedTextures;
        this.maxScreenshotThumbs = maxScreenshotThumbs;
        this.maxVisiblePets = maxVisiblePets;
        this.renderDistanceBlocks = renderDistanceBlocks;
        this.fullRateAnimDistanceBlocks = fullRateAnimDistanceBlocks;
        this.maxEmoteParticles = maxEmoteParticles;
        this.particleMultiplier = particleMultiplier;
        this.emissivePassEnabled = emissivePassEnabled;
        this.translucentAuraEnabled = translucentAuraEnabled;
        this.previewMaxW = previewMaxW;
        this.previewMaxH = previewMaxH;
        this.studioFpsCap = studioFpsCap;
    }

    /** Recommends a safe default profile for the detected host platform. */
    public static PerformanceProfile defaultFor(PlatformSupport.Platform platform) {
        if (platform == PlatformSupport.Platform.ANDROID_JAVA) {
            return BALANCED;
        }
        return HIGH;
    }

    /** Resolves a persisted profile ID, falling back safely to the platform default on blank/unknown input. */
    public static PerformanceProfile fromId(String rawId, PlatformSupport.Platform platform) {
        if (rawId == null || rawId.isBlank() || "auto".equalsIgnoreCase(rawId.trim())) {
            return defaultFor(platform);
        }
        String normalized = rawId.trim().toLowerCase(Locale.ROOT);
        for (PerformanceProfile p : values()) {
            if (p.id.equals(normalized) || p.name().equalsIgnoreCase(normalized)) {
                return p;
            }
        }
        return defaultFor(platform);
    }

    public static PerformanceProfile active() {
        return fromId(EssentialsConfig.get().performanceProfile, PlatformSupport.detect());
    }

    public PerformanceProfile next() {
        PerformanceProfile[] vals = values();
        return vals[(ordinal() + 1) % vals.length];
    }

    public int scaleParticleCount(int requested) {
        if (requested <= 0 || particleMultiplier <= 0f) return 0;
        return Math.min(maxEmoteParticles, Math.max(1, Math.round(requested * particleMultiplier)));
    }
}
