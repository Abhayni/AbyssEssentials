package com.abysslauncher.essentials.ui;

import com.abysslauncher.essentials.cosmetics.AbyssCosmeticsFeatureRenderer;
import com.abysslauncher.essentials.cosmetics.CosmeticCustomization;
import com.abysslauncher.essentials.cosmetics.CosmeticModelData.BoneDef;
import com.abysslauncher.essentials.cosmetics.CosmeticModelData.CubeDef;
import com.abysslauncher.essentials.cosmetics.CosmeticModelData.LoadedCosmetic;
import com.abysslauncher.essentials.cosmetics.CosmeticsCatalog;
import com.abysslauncher.essentials.cosmetics.CosmeticsManager;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.DiffuseLighting;
import net.minecraft.util.math.RotationAxis;

/**
 * Renders TRUE 3D lit, textured, animated Blockbench .geo.json cosmetic models directly
 * inside every card of the 105-item Wardrobe Studio grid using DrawContext.draw() +
 * MatrixStack + real 64x64 painterly PNG textures!
 * Includes a subtle rarity-tinted pedestal glow ring and automatic bounding-box framing.
 */
public final class CosmeticThumbnailRenderer {
    private static final int FULL_LIGHT = 0x00F000F0;

    private CosmeticThumbnailRenderer() {}

    public static void drawCardPreview(DrawContext ctx, CosmeticsCatalog.CosmeticDef def,
                                       String tintId, int cx, int cy) {
        drawCardPreview(ctx, def, tintId, cx, cy, 0f);
    }

    public static void drawCardPreview(DrawContext ctx, CosmeticsCatalog.CosmeticDef def,
                                       String tintId, int cx, int cy, float yawDeg) {
        drawCardPreview(ctx, def, AbyssCosmeticsFeatureRenderer.customizationFor(def != null ? def.id() : null).withTint(tintId),
                cx, cy, yawDeg, 26f);
    }

    public static void drawCardPreview(DrawContext ctx, CosmeticsCatalog.CosmeticDef def,
                                       CosmeticCustomization cc, int cx, int cy, float yawDeg, float targetPx) {
        if (def == null) return;
        int rarCol = CosmeticsManager.rarityColor(def.rarity());
        int glowOuter = (rarCol & 0x00FFFFFF) | 0x1A000000;
        int glowDim = (rarCol & 0x00FFFFFF) | 0x33000000;
        int glowMid = (rarCol & 0x00FFFFFF) | 0x5A000000;

        // Ambient rarity aura behind model + crisp grounded showcase pedestal floor
        ctx.fill(cx - 18, cy - 14, cx + 18, cy + 12, glowOuter);
        ctx.fill(cx - 18, cy + 10, cx + 18, cy + 15, 0x66000000);
        ctx.fill(cx - 14, cy + 9, cx + 14, cy + 13, glowDim);
        ctx.fill(cx - 10, cy + 10, cx + 10, cy + 12, glowMid);

        LoadedCosmetic loaded = AbyssCosmeticsFeatureRenderer.getLoadedModel(def.id());
        if (loaded == null || loaded.geometry().bones().isEmpty()) return;

        // Auto-frame exact 3D bounding box so every hat, sword, wing pair, pet & aura fills its card sharply
        float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE;
        float minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        float minZ = Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
        for (BoneDef b : loaded.geometry().bones()) {
            for (CubeDef c : b.cubes()) {
                minX = Math.min(minX, c.origin().x());
                maxX = Math.max(maxX, c.origin().x() + c.size().x());
                minY = Math.min(minY, c.origin().y());
                maxY = Math.max(maxY, c.origin().y() + c.size().y());
                minZ = Math.min(minZ, c.origin().z());
                maxZ = Math.max(maxZ, c.origin().z() + c.size().z());
            }
        }
        final boolean showMannequin = !"pets".equals(def.slot()) && !"companion".equals(def.slot());
        if (showMannequin) {
            if ("hat".equals(def.slot()) || "helmet".equals(def.slot()) || "face".equals(def.slot()) || "head".equals(def.slot())) {
                minX = Math.min(minX, -4.5f); maxX = Math.max(maxX, 4.5f);
                minY = Math.min(minY, -13.5f); maxY = Math.max(maxY, 2.5f);
            } else {
                minX = Math.min(minX, -6.0f); maxX = Math.max(maxX, 6.0f);
                minY = Math.min(minY, -8.0f); maxY = Math.max(maxY, 12.0f);
            }
        }
        float midX = (minX + maxX) * 0.5f / 16f;
        float midY = (minY + maxY) * 0.5f / 16f;
        float midZ = (minZ + maxZ) * 0.5f / 16f;
        float span = Math.max(6.5f, Math.max(maxX - minX, Math.max(maxY - minY, maxZ - minZ)));
        float scale = (targetPx * 1.15f * 16f) / span;
        float baseYaw = ("wings".equals(def.slot()) || "back".equals(def.slot()) || "cape".equals(def.slot()))
                ? 24f : 154f;
        float t = (System.currentTimeMillis() % 100_000L) / 1000.0f;
        float floatBob = (float) Math.sin(t * 2.4f + def.id().hashCode() * 0.3f) * 1.2f;

        try {
            ctx.draw();
            DiffuseLighting.disableGuiDepthLighting();
            var ms = ctx.getMatrices();
            ms.push();
            ms.translate(cx, cy + floatBob, 115f);
            ms.scale(scale, scale, scale);
            ms.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-14f));
            ms.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(baseYaw + yawDeg));
            ms.translate(-midX, -midY, -midZ);
            final CosmeticCustomization previewCc = (cc != null ? cc : CosmeticCustomization.DEFAULT).withScale(1.0f);
            ctx.draw(vertexConsumers -> {
                if (showMannequin) {
                    AbyssCosmeticsFeatureRenderer.renderMannequinSilhouette(ms, vertexConsumers, FULL_LIGHT);
                }
                AbyssCosmeticsFeatureRenderer.renderSingleCosmeticPreview(
                        ms, vertexConsumers, def.id(), previewCc, FULL_LIGHT, t);
            });
            ctx.draw();
            ms.pop();
            DiffuseLighting.enableGuiDepthLighting();
        } catch (RuntimeException ignored) {
            // Safe no-crash fallback if GUI 3D context is unavailable
        }
    }

    /** Renders a live animated multi-texture Blockbench Java Item pack model inside a Studio card. */
    public static void drawPackCardPreview(DrawContext ctx, com.abysslauncher.essentials.cosmetics.PackCosmeticData.PackItemDef def,
                                           int cx, int cy, float yawDeg, float targetPx) {
        if (def == null) return;
        int rarCol = def.rarityColor();
        ctx.fill(cx - 18, cy - 14, cx + 18, cy + 12, (rarCol & 0x00FFFFFF) | 0x1A000000);
        ctx.fill(cx - 18, cy + 10, cx + 18, cy + 15, 0x66000000);
        ctx.fill(cx - 12, cy + 9, cx + 12, cy + 12, (rarCol & 0x00FFFFFF) | 0x44000000);

        var pm = com.abysslauncher.essentials.cosmetics.PackCosmeticCatalog.getOrLoadModel(def.id());
        if (pm == null || pm.elements().isEmpty()) return;
        float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE;
        float minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        float minZ = Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
        for (var el : pm.elements()) {
            minX = Math.min(minX, Math.min(el.x1(), el.x2()));
            maxX = Math.max(maxX, Math.max(el.x1(), el.x2()));
            minY = Math.min(minY, Math.min(el.y1(), el.y2()));
            maxY = Math.max(maxY, Math.max(el.y1(), el.y2()));
            minZ = Math.min(minZ, Math.min(el.z1(), el.z2()));
            maxZ = Math.max(maxZ, Math.max(el.z1(), el.z2()));
        }
        float midX = (minX + maxX) * 0.5f / 16f - 0.5f;
        float midY = -((minY + maxY) * 0.5f / 16f - 0.5f);
        float midZ = (minZ + maxZ) * 0.5f / 16f - 0.5f;
        float span = Math.max(6f, Math.max(maxX - minX, Math.max(maxY - minY, maxZ - minZ)));
        float scale = (targetPx * 1.15f * 16f) / span;
        long nowMs = System.currentTimeMillis();
        float bob = (float) Math.sin(nowMs * 0.0028 + def.id().hashCode() * 0.4) * 1.1f;

        try {
            ctx.draw();
            DiffuseLighting.disableGuiDepthLighting();
            var ms = ctx.getMatrices();
            ms.push();
            ms.translate(cx, cy + bob, 115f);
            ms.scale(scale, scale, scale);
            ms.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-12f));
            ms.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(("wings".equals(def.slot()) || "cape".equals(def.slot()) ? 162f : 24f) + yawDeg));
            ms.translate(-midX, -midY, -midZ);
            ctx.draw(vc -> com.abysslauncher.essentials.cosmetics.PackCosmeticRenderer.renderCardPreview(ms, vc, def.id(), nowMs));
            ctx.draw();
            ms.pop();
            DiffuseLighting.enableGuiDepthLighting();
        } catch (RuntimeException ignored) {}
    }

    public static void clearCache() {
        AbyssCosmeticsFeatureRenderer.releaseCaches();
    }
}
