package com.abysslauncher.essentials.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.abysslauncher.essentials.connection.PlatformSupport;
import org.junit.jupiter.api.Test;

class PerformanceProfileTest {
    @Test
    void recommendsSafePlatformDefaults() {
        assertEquals(PerformanceProfile.HIGH, PerformanceProfile.defaultFor(PlatformSupport.Platform.WINDOWS));
        assertEquals(PerformanceProfile.HIGH, PerformanceProfile.defaultFor(PlatformSupport.Platform.LINUX));
        assertEquals(PerformanceProfile.BALANCED, PerformanceProfile.defaultFor(PlatformSupport.Platform.ANDROID_JAVA));
    }

    @Test
    void resolvesPersistedIdsAndFallsBackOnInvalid() {
        assertEquals(PerformanceProfile.LOW_END, PerformanceProfile.fromId("low_end", PlatformSupport.Platform.WINDOWS));
        assertEquals(PerformanceProfile.BALANCED, PerformanceProfile.fromId("BALANCED", PlatformSupport.Platform.WINDOWS));
        assertEquals(PerformanceProfile.BALANCED, PerformanceProfile.fromId("auto", PlatformSupport.Platform.ANDROID_JAVA));
        assertEquals(PerformanceProfile.HIGH, PerformanceProfile.fromId("unknown_xyz", PlatformSupport.Platform.WINDOWS));
        assertEquals(PerformanceProfile.BALANCED, PerformanceProfile.fromId("", PlatformSupport.Platform.ANDROID_JAVA));
    }

    @Test
    void enforcesMonotonicResourceBudgetsAcrossTiers() {
        assertTrue(PerformanceProfile.HIGH.maxBones > PerformanceProfile.BALANCED.maxBones);
        assertTrue(PerformanceProfile.BALANCED.maxBones > PerformanceProfile.LOW_END.maxBones);
        assertTrue(PerformanceProfile.HIGH.maxCachedTextures > PerformanceProfile.LOW_END.maxCachedTextures);
        assertTrue(PerformanceProfile.HIGH.maxVisiblePets > PerformanceProfile.LOW_END.maxVisiblePets);
        assertTrue(PerformanceProfile.HIGH.emissivePassEnabled);
        assertFalse(PerformanceProfile.LOW_END.emissivePassEnabled);
        assertFalse(PerformanceProfile.LOW_END.translucentAuraEnabled);

        assertEquals(20, PerformanceProfile.HIGH.scaleParticleCount(20));
        assertEquals(10, PerformanceProfile.BALANCED.scaleParticleCount(20));
        assertEquals(4, PerformanceProfile.LOW_END.scaleParticleCount(20));
    }
}
