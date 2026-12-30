package com.abysslauncher.essentials.ui;

import com.abysslauncher.essentials.cosmetics.AbyssCosmeticsFeatureRenderer;
import com.abysslauncher.essentials.cosmetics.CosmeticCustomization;
import com.abysslauncher.essentials.cosmetics.CosmeticsCatalog;
import com.abysslauncher.essentials.cosmetics.CosmeticsManager;
import com.abysslauncher.essentials.cosmetics.PackCosmeticData;
import net.minecraft.client.gui.DrawContext;

/** MC 1.21.8+ GUI card preview renderer (Matrix3x2fStack GUI). Full 3D models render live on the player via AbyssCosmeticsFeatureRenderer. */
public final class CosmeticThumbnailRenderer {
    private CosmeticThumbnailRenderer() {}

    public static void drawCardPreview(DrawContext ctx, CosmeticsCatalog.CosmeticDef def,
                                       String tintId, int cx, int cy) {
        drawCardPreview(ctx, def, tintId, cx, cy, 0f);
    }

    public static void drawCardPreview(DrawContext ctx, CosmeticsCatalog.CosmeticDef def,
                                       String tintId, int cx, int cy, float yawDeg) {
        drawCardPreview(ctx, def,
                AbyssCosmeticsFeatureRenderer.customizationFor(def != null ? def.id() : null).withTint(tintId),
                cx, cy, yawDeg, 26f);
    }

    public static void drawCardPreview(DrawContext ctx, CosmeticsCatalog.CosmeticDef def,
                                       CosmeticCustomization cc, int cx, int cy, float yawDeg, float targetPx) {
        if (def == null) return;
        int rarCol = CosmeticsManager.rarityColor(def.rarity());
        drawBadge(ctx, cx, cy, targetPx, def.defaultPrimary(), def.defaultAccent(), rarCol);
    }

    public static void drawPackCardPreview(DrawContext ctx, PackCosmeticData.PackItemDef def,
                                           int cx, int cy, float yawDeg, float targetPx) {
        if (def == null) return;
        int rarCol = def.rarityColor();
        drawBadge(ctx, cx, cy, targetPx, rarCol, 0xFF00E5FF, rarCol);
    }

    private static void drawBadge(DrawContext ctx, int cx, int cy, float targetPx, int primary, int accent, int rarCol) {
        int r = Math.max(8, Math.round(targetPx * 0.55f));
        ctx.fill(cx - 18, cy - 14, cx + 18, cy + 12, (rarCol & 0x00FFFFFF) | 0x1A000000);
        ctx.fill(cx - 14, cy + 8, cx + 14, cy + 13, (rarCol & 0x00FFFFFF) | 0x44000000);
        ctx.fill(cx - r, cy - r + 2, cx + r, cy + r - 2, (primary & 0x00FFFFFF) | 0xDD000000);
        ctx.fill(cx - r + 3, cy - r + 5, cx + r - 3, cy + r - 5, (accent & 0x00FFFFFF) | 0xAA000000);
        ctx.fill(cx - 3, cy - 3, cx + 3, cy + 3, 0xEEFFFFFF);
    }

    public static void clearCache() {
        AbyssCosmeticsFeatureRenderer.releaseCaches();
    }
}
