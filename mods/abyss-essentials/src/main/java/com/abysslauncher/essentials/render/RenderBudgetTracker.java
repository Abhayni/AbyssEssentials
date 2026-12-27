package com.abysslauncher.essentials.render;

import com.abysslauncher.essentials.config.PerformanceProfile;

/**
 * Pure-JVM per-frame budget guard enforcing active PerformanceProfile caps
 * across cosmetics, pets, emissive passes, and translucent aura layers.
 */
public final class RenderBudgetTracker {
    private static final RenderBudgetTracker SHARED = new RenderBudgetTracker();

    private int renderedPets;
    private int renderedCosmetics;

    public static RenderBudgetTracker shared() {
        return SHARED;
    }

    public void beginFrame() {
        renderedPets = 0;
        renderedCosmetics = 0;
    }

    public boolean withinDistance(double distanceSq, PerformanceProfile profile) {
        double max = profile.renderDistanceBlocks;
        return distanceSq <= (max * max);
    }

    public boolean tryClaimPetSlot(PerformanceProfile profile) {
        if (renderedPets >= profile.maxVisiblePets) return false;
        renderedPets++;
        return true;
    }

    public boolean allowEmissivePass(PerformanceProfile profile) {
        return profile.emissivePassEnabled;
    }

    public boolean allowTranslucentAura(PerformanceProfile profile) {
        return profile.translucentAuraEnabled;
    }

    public void recordCosmeticRendered() {
        renderedCosmetics++;
    }

    public int renderedPets() {
        return renderedPets;
    }

    public int renderedCosmetics() {
        return renderedCosmetics;
    }
}
