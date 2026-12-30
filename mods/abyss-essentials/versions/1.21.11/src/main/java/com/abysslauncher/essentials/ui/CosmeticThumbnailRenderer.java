package com.abysslauncher.essentials.ui;

import com.abysslauncher.essentials.cosmetics.AbyssCosmeticsFeatureRenderer;
import com.abysslauncher.essentials.cosmetics.CosmeticCustomization;
import com.abysslauncher.essentials.cosmetics.CosmeticsCatalog;
import com.abysslauncher.essentials.cosmetics.CosmeticsManager;
import com.abysslauncher.essentials.cosmetics.PackCosmeticData;
import net.minecraft.client.gui.DrawContext;

/**
 * MC 1.21.11 real 3D textured Blockbench .geo.json & Drive Pack card preview renderer.
 * Powered by Software3DPreview (zero-AWT, Android-safe NativeImage Z-buffered rasterizer).
 */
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
        ctx.fill(cx - 18, cy - 14, cx + 18, cy + 12, (rarCol & 0x00FFFFFF) | 0x1A000000);
        ctx.fill(cx - 18, cy + 10, cx + 18, cy + 15, 0x66000000);
        ctx.fill(cx - 14, cy + 9, cx + 14, cy + 13, (rarCol & 0x00FFFFFF) | 0x33000000);
        ctx.fill(cx - 10, cy + 10, cx + 10, cy + 12, (rarCol & 0x00FFFFFF) | 0x5A000000);
        try {
            Software3DPreview.drawCosmeticCard(ctx, def, cc, cx, cy, yawDeg, targetPx);
        } catch (RuntimeException ignored) {
            int r = Math.max(8, Math.round(targetPx * 0.45f));
            ctx.fill(cx - r, cy - r + 2, cx + r, cy + r - 2, (def.defaultPrimary() & 0x00FFFFFF) | 0xDD000000);
        }
    }

    public static void drawPackCardPreview(DrawContext ctx, PackCosmeticData.PackItemDef def,
                                           int cx, int cy, float yawDeg, float targetPx) {
        if (def == null) return;
        int rarCol = def.rarityColor();
        ctx.fill(cx - 18, cy - 14, cx + 18, cy + 12, (rarCol & 0x00FFFFFF) | 0x1A000000);
        ctx.fill(cx - 18, cy + 10, cx + 18, cy + 15, 0x66000000);
        ctx.fill(cx - 12, cy + 9, cx + 12, cy + 12, (rarCol & 0x00FFFFFF) | 0x44000000);
        try {
            Software3DPreview.drawPackCard(ctx, def, cx, cy, yawDeg, targetPx);
        } catch (RuntimeException ignored) {
            int r = Math.max(8, Math.round(targetPx * 0.45f));
            ctx.fill(cx - r, cy - r + 2, cx + r, cy + r - 2, (rarCol & 0x00FFFFFF) | 0xDD000000);
        }
    }

    public static void clearCache() {
        Software3DPreview.clearCache();
        AbyssCosmeticsFeatureRenderer.releaseCaches();
    }
}
