package com.abysslauncher.essentials.pets;

/**
 * Pure-JVM definition for an Abyss Essentials animated companion pet.
 * All Abyss pets are 100% free (priceCoins == 0 invariant).
 */
public record PetDefinition(
        String id,
        String name,
        String species,
        String modelId,
        AnchorMode anchorMode,
        int primaryColor,
        int secondaryColor,
        int accentColor,
        float defaultScale,
        float hoverHeight,
        boolean emissive,
        int priceCoins
) {
    public enum AnchorMode { SHOULDER, FOLLOWER }

    public boolean isFree() {
        return priceCoins == 0;
    }
}
