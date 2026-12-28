package com.abysslauncher.essentials.ui;

import com.abysslauncher.essentials.cosmetics.CosmeticModelCache;
import com.abysslauncher.essentials.cosmetics.CosmeticModelData.BoneDef;
import com.abysslauncher.essentials.cosmetics.CosmeticModelData.CubeDef;
import com.abysslauncher.essentials.cosmetics.CosmeticModelData.LoadedCosmetic;
import com.abysslauncher.essentials.cosmetics.CosmeticsCatalog;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.gui.DrawContext;

/**
 * Renders live isometric 3D projections directly from each cosmetic's REAL .geo.json
 * bone/cube hierarchy inside every card of the 105-item Wardrobe grid — ZERO flat PNGs,
 * ZERO static screenshots, works identically on PC and Android Java launchers!
 */
public final class CosmeticThumbnailRenderer {
    private static final CosmeticModelCache PREVIEW_CACHE = new CosmeticModelCache(CosmeticModelCache.DEFAULT_MAX_MODELS);

    private CosmeticThumbnailRenderer() {}

    public static void drawCardPreview(DrawContext ctx, CosmeticsCatalog.CosmeticDef def,
                                       String tintId, int cx, int cy) {
        drawCardPreview(ctx, def, tintId, cx, cy, 0f);
    }

    public static void drawCardPreview(DrawContext ctx, CosmeticsCatalog.CosmeticDef def,
                                       String tintId, int cx, int cy, float yawDeg) {
        if (def == null) return;
        int p = CosmeticsCatalog.primaryColorFor(def, tintId);
        int a = CosmeticsCatalog.accentColorFor(def, tintId);
        int sec = darken(p, 0.55f);

        // Subtle pedestal disc under every 3D preview
        ctx.fill(cx - 14, cy + 12, cx + 14, cy + 14, 0x66000000);
        ctx.fill(cx - 11, cy + 11, cx + 11, cy + 12, 0x4438BDF8);

        LoadedCosmetic loaded = PREVIEW_CACHE.getOrLoad(def.id());
        if (loaded == null || loaded.geometry().bones().isEmpty()) {
            // Safe fallback silhouette when asset is missing
            drawIsoBox(ctx, cx, cy + 4, 9, 9, brighten(p, 1.15f), p, sec);
            return;
        }

        // Compute bounding box of the real 3D model so every cosmetic auto-frames nicely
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
        float midX = (minX + maxX) * 0.5f;
        float midY = (minY + maxY) * 0.5f;
        float midZ = (minZ + maxZ) * 0.5f;
        float span = Math.max(8f, Math.max(maxX - minX, Math.max(maxY - minY, maxZ - minZ)));
        float scale = 28.0f / span;

        double rad = Math.toRadians(yawDeg + ("wings".equals(def.slot()) || "back".equals(def.slot()) || "cape".equals(def.slot()) ? 158f : 28f));
        float cos = (float) Math.cos(rad);
        float sin = (float) Math.sin(rad);

        record ProjectedCube(float depth, int sx, int sy, int hw, int hh, int topCol, int frontCol, int sideCol) {}
        java.util.ArrayList<ProjectedCube> proj = new java.util.ArrayList<>(16);

        for (BoneDef b : loaded.geometry().bones()) {
            for (CubeDef c : b.cubes()) {
                float cx3 = (c.origin().x() + c.size().x() * 0.5f) - midX;
                float cy3 = (c.origin().y() + c.size().y() * 0.5f) - midY;
                float cz3 = (c.origin().z() + c.size().z() * 0.5f) - midZ;

                float rx = cx3 * cos - cz3 * sin;
                float rz = cx3 * sin + cz3 * cos;

                int sx = cx + Math.round(rx * scale);
                int sy = cy + Math.round((cy3 + rz * 0.14f) * scale);
                float projW = (Math.abs(c.size().x() * cos) + Math.abs(c.size().z() * sin)) * 0.5f * scale;
                int hw = Math.max(1, Math.round(projW));
                int hh = Math.max(1, Math.round(c.size().y() * 0.5f * scale));

                int baseCol = c.emissive() ? brighten(a, 1.25f)
                        : (c.north().u() >= 32f ? a
                        : (c.north().v() >= 32f ? sec : p));
                proj.add(new ProjectedCube(rz, sx, sy, hw, hh, brighten(baseCol, 1.18f), baseCol, darken(baseCol, 0.70f)));
            }
        }
        proj.sort(Comparator.comparingDouble(ProjectedCube::depth));
        for (ProjectedCube pc : proj) {
            int l = pc.sx - pc.hw, r = pc.sx + pc.hw;
            int t = pc.sy - pc.hh, bt = pc.sy + pc.hh;
            ctx.fill(l, t, r, Math.min(bt, t + 1), pc.topCol);
            ctx.fill(l, t, Math.max(l + 1, r - 1), bt, pc.frontCol);
            if (r - l >= 2) ctx.fill(r - 1, t, r, bt, pc.sideCol);
        }
    }

    public static void clearCache() {
        PREVIEW_CACHE.clear();
    }

    private static void drawIsoBox(DrawContext ctx, int cx, int cy, int halfW, int h, int top, int front, int side) {
        int left = cx - halfW, right = cx + halfW, topY = cy - h;
        ctx.fill(left, topY, right, topY + 2, top);
        ctx.fill(left, topY + 2, right - 2, cy, front);
        ctx.fill(right - 2, topY + 2, right, cy, side);
    }

    private static int darken(int argb, float f) {
        int r = Math.max(0, Math.round(((argb >> 16) & 0xFF) * f));
        int g = Math.max(0, Math.round(((argb >> 8) & 0xFF) * f));
        int b = Math.max(0, Math.round((argb & 0xFF) * f));
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private static int brighten(int argb, float f) {
        int r = Math.min(255, Math.round(((argb >> 16) & 0xFF) * f));
        int g = Math.min(255, Math.round(((argb >> 8) & 0xFF) * f));
        int b = Math.min(255, Math.round((argb & 0xFF) * f));
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }
}
