package com.abysslauncher.essentials.ui;

import com.abysslauncher.essentials.cosmetics.CosmeticsCatalog;
import net.minecraft.client.gui.DrawContext;

/**
 * Renders crisp isometric 3D-style mannequin + voxel cosmetic previews inside every card
 * in the 3-column Wardrobe grid (matching the attached cosmetics UI reference image).
 */
public final class CosmeticThumbnailRenderer {
    private CosmeticThumbnailRenderer() {}

    public static void drawCardPreview(DrawContext ctx, CosmeticsCatalog.CosmeticDef def,
                                       String tintId, int cx, int cy) {
        int p = CosmeticsCatalog.primaryColorFor(def, tintId);
        int a = CosmeticsCatalog.accentColorFor(def, tintId);
        int pDark = darken(p, 0.65f);
        int pLight = brighten(p, 1.22f);

        // Dark mannequin bust pedestal (matching the reference photo's subtle head/shoulder silhouette!)
        drawIsoBox(ctx, cx, cy + 14, 14, 10, 0xFF3A3F47, 0xFF282C33, 0xFF202329);
        drawIsoBox(ctx, cx, cy + 4, 10, 9, 0xFF4B525C, 0xFF363C44, 0xFF2A2F36);

        switch (def.id()) {
            case "hat_abyss_cap" -> {
                drawIsoBox(ctx, cx, cy - 3, 12, 6, pLight, p, pDark);
                drawIsoBox(ctx, cx - 3, cy + 1, 10, 2, p, pDark, pDark);
                ctx.fill(cx - 2, cy - 5, cx + 2, cy - 2, a);
            }
            case "hat_propeller" -> {
                drawIsoBox(ctx, cx, cy - 3, 12, 6, pLight, p, pDark);
                ctx.fill(cx - 1, cy - 11, cx + 1, cy - 6, 0xFF9CA3AF);
                ctx.fill(cx - 10, cy - 12, cx + 10, cy - 10, a);
                ctx.fill(cx - 3, cy - 13, cx + 3, cy - 11, 0xFFFFFFFF);
            }
            case "hat_royal_crown" -> {
                drawIsoBox(ctx, cx, cy - 4, 13, 5, pLight, p, pDark);
                ctx.fill(cx - 10, cy - 12, cx - 6, cy - 6, pLight);
                ctx.fill(cx - 2, cy - 13, cx + 2, cy - 6, pLight);
                ctx.fill(cx + 6, cy - 12, cx + 10, cy - 6, pLight);
                ctx.fill(cx - 2, cy - 6, cx + 2, cy - 3, a);
            }
            case "hat_grand_crown" -> {
                drawIsoBox(ctx, cx, cy - 7, 11, 9, a, darken(a, 0.75f), darken(a, 0.55f));
                drawIsoBox(ctx, cx, cy - 3, 13, 4, pLight, p, pDark);
                ctx.fill(cx - 2, cy - 16, cx + 2, cy - 11, pLight);
                ctx.fill(cx - 1, cy - 18, cx + 1, cy - 15, 0xFFFFFFFF);
            }
            case "hat_plant_sprout" -> {
                ctx.fill(cx - 1, cy - 11, cx + 1, cy - 2, p);
                ctx.fill(cx - 9, cy - 13, cx - 1, cy - 9, a);
                ctx.fill(cx + 1, cy - 13, cx + 9, cy - 9, a);
                ctx.fill(cx - 7, cy - 14, cx - 3, cy - 12, pLight);
                ctx.fill(cx + 3, cy - 14, cx + 7, cy - 12, pLight);
            }
            case "hat_frog_hood" -> {
                drawIsoBox(ctx, cx, cy - 3, 13, 6, pLight, p, pDark);
                ctx.fill(cx - 9, cy - 12, cx - 3, cy - 6, pLight);
                ctx.fill(cx + 3, cy - 12, cx + 9, cy - 6, pLight);
                ctx.fill(cx - 7, cy - 10, cx - 5, cy - 8, 0xFF111111);
                ctx.fill(cx + 5, cy - 10, cx + 7, cy - 8, 0xFF111111);
                ctx.fill(cx - 9, cy - 3, cx - 6, cy - 1, a);
                ctx.fill(cx + 6, cy - 3, cx + 9, cy - 1, a);
            }
            case "hat_wizard" -> {
                drawIsoBox(ctx, cx, cy - 2, 16, 2, pLight, p, pDark);
                drawIsoBox(ctx, cx, cy - 6, 10, 6, pLight, p, pDark);
                ctx.fill(cx - 8, cy - 5, cx + 8, cy - 3, a);
                ctx.fill(cx - 4, cy - 14, cx + 4, cy - 8, p);
                ctx.fill(cx - 2, cy - 18, cx + 2, cy - 13, pLight);
            }
            case "head_angel_halo" -> {
                ctx.fill(cx - 10, cy - 12, cx + 10, cy - 9, pLight);
                ctx.fill(cx - 7, cy - 11, cx + 7, cy - 10, 0xFF181818);
                ctx.fill(cx - 10, cy - 10, cx + 10, cy - 8, p);
                ctx.fill(cx - 6, cy - 10, cx + 6, cy - 9, 0xFF181818);
            }
            case "head_void_halo" -> {
                ctx.fill(cx - 11, cy - 12, cx - 3, cy - 9, pLight);
                ctx.fill(cx + 3, cy - 12, cx + 11, cy - 9, a);
                ctx.fill(cx - 7, cy - 14, cx + 7, cy - 12, a);
                ctx.fill(cx - 7, cy - 8, cx + 7, cy - 6, p);
            }
            case "head_cat_ears" -> {
                ctx.fill(cx - 10, cy - 11, cx - 4, cy - 3, p);
                ctx.fill(cx + 4, cy - 11, cx + 10, cy - 3, p);
                ctx.fill(cx - 8, cy - 9, cx - 6, cy - 4, a);
                ctx.fill(cx + 6, cy - 9, cx + 8, cy - 4, a);
            }
            case "head_demon_horns" -> {
                ctx.fill(cx - 12, cy - 12, cx - 6, cy - 4, p);
                ctx.fill(cx - 14, cy - 14, cx - 10, cy - 9, a);
                ctx.fill(cx + 6, cy - 12, cx + 12, cy - 4, p);
                ctx.fill(cx + 10, cy - 14, cx + 14, cy - 9, a);
            }
            case "face_visor" -> {
                ctx.fill(cx - 10, cy - 2, cx + 10, cy + 3, p);
                ctx.fill(cx - 8, cy - 1, cx - 2, cy + 2, a);
            }
            case "face_shades" -> {
                ctx.fill(cx - 10, cy - 2, cx - 2, cy + 3, 0xFF111111);
                ctx.fill(cx + 2, cy - 2, cx + 10, cy + 3, 0xFF111111);
                ctx.fill(cx - 2, cy - 1, cx + 2, cy + 1, a);
                ctx.fill(cx - 8, cy - 1, cx - 6, cy + 1, 0xFF666666);
            }
            case "face_kitsune_mask" -> {
                drawIsoBox(ctx, cx, cy + 2, 11, 10, 0xFFF8FAFC, 0xFFE2E8F0, 0xFFCBD5E1);
                ctx.fill(cx - 7, cy - 2, cx - 2, cy, a);
                ctx.fill(cx + 2, cy - 2, cx + 7, cy, a);
                ctx.fill(cx - 8, cy - 9, cx - 4, cy - 5, a);
                ctx.fill(cx + 4, cy - 9, cx + 8, cy - 5, a);
            }
            case "wings_celestial", "wings_cyber", "wings_dragon", "wings_fairy" -> {
                // Wide layered spread wings!
                for (int s : new int[]{-1, 1}) {
                    ctx.fill(cx + s * 4, cy - 6, cx + s * 16, cy - 1, pLight);
                    ctx.fill(cx + s * 6, cy - 1, cx + s * 20, cy + 4, p);
                    ctx.fill(cx + s * 8, cy + 4, cx + s * 17, cy + 8, a);
                    ctx.fill(cx + s * 12, cy + 8, cx + s * 19, cy + 10, pDark);
                }
            }
            case "back_backpack" -> {
                drawIsoBox(ctx, cx, cy + 5, 13, 14, pLight, p, pDark);
                drawIsoBox(ctx, cx, cy + 8, 9, 6, a, darken(a, 0.8f), darken(a, 0.6f));
                ctx.fill(cx - 2, cy + 6, cx + 2, cy + 9, 0xFFFDE047);
            }
            case "back_katana" -> {
                for (int i = -9; i <= 9; i++) {
                    ctx.fill(cx + i - 1, cy + i - 1, cx + i + 2, cy + i + 2, p);
                    ctx.fill(cx - i - 1, cy + i - 1, cx - i + 2, cy + i + 2, a);
                }
                ctx.fill(cx - 10, cy - 10, cx - 6, cy - 6, 0xFFFACC15);
                ctx.fill(cx + 6, cy - 10, cx + 10, cy - 6, 0xFFFACC15);
            }
            case "back_jetpack" -> {
                drawIsoBox(ctx, cx - 6, cy + 4, 6, 14, pLight, p, pDark);
                drawIsoBox(ctx, cx + 6, cy + 4, 6, 14, pLight, p, pDark);
                ctx.fill(cx - 8, cy + 11, cx - 4, cy + 15, a);
                ctx.fill(cx + 4, cy + 11, cx + 8, cy + 15, a);
            }
            case "cape_abyss_wave", "cape_magma", "cape_sakura" -> {
                drawIsoBox(ctx, cx, cy + 4, 14, 18, pLight, p, pDark);
                ctx.fill(cx - 10, cy + 8, cx + 10, cy + 13, a);
                ctx.fill(cx - 3, cy - 2, cx + 3, cy + 6, 0xFFFFFFFF);
            }
            case "pet_star_drone", "pet_mini_chick", "pet_void_slime" -> {
                drawIsoBox(ctx, cx + 10, cy - 6, 9, 9, pLight, p, pDark);
                ctx.fill(cx + 7, cy - 8, cx + 13, cy - 5, a);
                ctx.fill(cx + 8, cy - 7, cx + 10, cy - 6, 0xFF111111);
            }
            default -> {
                // Orbiting particle aura sparkles
                long t = System.currentTimeMillis() / 160;
                for (int i = 0; i < 6; i++) {
                    double ang = (t * 0.4) + i * (Math.PI / 3.0);
                    int sx = cx + (int) Math.round(Math.cos(ang) * 14);
                    int sy = cy + (int) Math.round(Math.sin(ang) * 7);
                    ctx.fill(sx - 2, sy - 2, sx + 2, sy + 2, i % 2 == 0 ? pLight : a);
                }
            }
        }
    }

    private static void drawIsoBox(DrawContext ctx, int cx, int cy, int halfW, int h, int top, int front, int side) {
        int left = cx - halfW;
        int right = cx + halfW;
        int topY = cy - h;
        // Top highlight slab
        ctx.fill(left + 2, topY - 3, right - 2, topY + 1, top);
        ctx.fill(left, topY - 1, right, topY + 1, top);
        // Front face
        ctx.fill(left, topY + 1, right - 3, cy, front);
        // Right shaded side
        ctx.fill(right - 3, topY + 1, right, cy, side);
        // Crisp 1px dark rim bottom
        ctx.fill(left, cy - 1, right, cy, 0x55000000);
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
