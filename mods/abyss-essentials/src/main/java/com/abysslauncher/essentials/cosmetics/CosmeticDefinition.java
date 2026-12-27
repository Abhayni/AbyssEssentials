package com.abysslauncher.essentials.cosmetics;

import com.abysslauncher.essentials.render.AttachmentAnchor;

/**
 * Pure-JVM definition for an Abyss Essentials 3D cosmetic item.
 * All player-facing Abyss cosmetics remain 100% free (priceCoins == 0 invariant).
 */
public record CosmeticDefinition(
        String id,
        String name,
        String slot,
        String category,
        String rarity,
        AttachmentAnchor anchor,
        String modelId,
        int primaryColor,
        int secondaryColor,
        int accentColor,
        boolean animated,
        boolean emissive,
        boolean translucent,
        float scale,
        int priceCoins
) {
    public boolean isFree() {
        return priceCoins == 0;
    }
}
