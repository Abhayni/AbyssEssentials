package com.abysslauncher.essentials.cosmetics;

import java.util.Map;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.RotationAxis;

/**
 * Renders live animated flipbook magic-circle halos & glowing energy feather overlays
 * directly behind and across all 12 Abyss wings (using the imported .png.mcmeta flipbook
 * textures from assets/abyss_packs/) so EVERY wing matches the animated Dragonstone /
 * Cosmo / Galaxy visual quality at fullbright emissive glow on PC & Android.
 */
public final class AbyssWingsAnimatedRenderer {
    private static final int FULL_LIGHT = 0x00F000F0;

    public record WingFxStyle(String ringTex, String auraTex, int tintRgb, float ringRadiusBlocks, float spinDegPerSec) {}

    private static final Map<String, WingFxStyle> STYLES = Map.ofEntries(
            Map.entry("wings_celestial",       new WingFxStyle("textures/cosmo_pack/ring.png",             "textures/cosmo_pack/wings_animation.png",      0x7DD3FC, 0.78f,  28f)),
            Map.entry("wings_phoenix_plume",   new WingFxStyle("textures/dragonstone_guardians/magic_circle.png", "textures/dragonstone_guardians/fire.png", 0xFBBF24, 0.84f,  34f)),
            Map.entry("wings_dragon",          new WingFxStyle("textures/dragonstone_guardians/magic_circle.png", "textures/dragonstone_guardians/wings_flying.png", 0xC084FC, 0.88f, -26f)),
            Map.entry("wings_shadow_bat",      new WingFxStyle("textures/cosmo_pack/gravity_1.png",        "textures/darkwitherset/soul_animation_3.png",    0x818CF8, 0.76f, -32f)),
            Map.entry("wings_fairy",           new WingFxStyle("textures/cosmo_pack/ring.png",             "textures/galaxy_set/galaxy_ani_1.png",           0xF9A8D4, 0.72f,  30f)),
            Map.entry("wings_sakura_petal",    new WingFxStyle("textures/cosmo_pack/light_3.png",          "textures/galaxy_set/galaxy_ani_2.png",           0xFDA4AF, 0.74f,  22f)),
            Map.entry("wings_void_moth",       new WingFxStyle("textures/dragonstone_guardians/magic_circle.png", "textures/cosmo_pack/gravity_2.png",     0xA78BFA, 0.82f, -20f)),
            Map.entry("wings_ice_glass",       new WingFxStyle("textures/cosmo_pack/light.png",            "textures/cosmo_pack/lighting_small.png",       0xBAE6FD, 0.76f,  25f)),
            Map.entry("wings_crystal_seraph",  new WingFxStyle("textures/cosmo_pack/ring.png",             "textures/cosmo_pack/light_1.png",              0x67E8F9, 0.86f,  36f)),
            Map.entry("wings_cyber",           new WingFxStyle("textures/cosmo_pack/gravity_1.png",        "textures/cosmo_pack/lighting.png",             0x22D3EE, 0.80f,  46f)),
            Map.entry("wings_mech_blade",      new WingFxStyle("textures/cosmo_pack/ring.png",             "textures/cosmo_pack/lighting.png",             0x38BDF8, 0.82f, -42f)),
            Map.entry("wings_steampunk_brass", new WingFxStyle("textures/cosmo_pack/ring.png",             "textures/dragonstone_guardians/fire.png",        0xF59E0B, 0.78f,  18f))
    );

    private AbyssWingsAnimatedRenderer() {}

    public static boolean hasStyle(String cosmeticId) {
        return cosmeticId != null && STYLES.containsKey(cosmeticId);
    }

    public static WingFxStyle styleFor(String cosmeticId) {
        return cosmeticId == null ? null : STYLES.get(cosmeticId);
    }

    /** Draws the animated spinning rune halo + subtle energy shimmer behind any equipped Abyss wing. */
    public static void renderWingHalo(MatrixStack ms, VertexConsumerProvider vcProvider,
                                      String wingId, long timeMs, boolean cardPreview) {
        WingFxStyle st = styleFor(wingId);
        if (st == null) return;

        Identifier ringId = PackCosmeticRenderer.resolveTextureId(st.ringTex());
        int ringFrames = PackCosmeticRenderer.frameCountFor(st.ringTex());
        if (ringId != null) {
            int frame = PackCosmeticRenderer.frameIndexFor(st.ringTex(), timeMs);
            float spin = ((timeMs / 1000.0f) * st.spinDegPerSec()) % 360f;
            float r = st.ringRadiusBlocks() * (cardPreview ? 0.88f : 1.0f);
            float v1 = frame / (float) Math.max(1, ringFrames);
            float v2 = (frame + 1) / (float) Math.max(1, ringFrames);
            int rr = (st.tintRgb() >> 16) & 0xFF;
            int gg = (st.tintRgb() >> 8) & 0xFF;
            int bb = st.tintRgb() & 0xFF;

            ms.push();
            ms.translate(0f, 0.14f, 0.21f);
            ms.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(spin));
            VertexConsumer vc = vcProvider.getBuffer(RenderLayer.getEntityTranslucent(ringId));
            MatrixStack.Entry entry = ms.peek();
            emitDoubleQuad(vc, entry, -r, -r, r, r, 0f, v1, v2, rr, gg, bb, 195);
            ms.pop();
        }

        // Subtle wing-swept animated energy aura wisps left & right
        Identifier auraId = PackCosmeticRenderer.resolveTextureId(st.auraTex());
        int auraFrames = PackCosmeticRenderer.frameCountFor(st.auraTex());
        if (auraId != null) {
            int frame = PackCosmeticRenderer.frameIndexFor(st.auraTex(), timeMs + 180L);
            float v1 = frame / (float) Math.max(1, auraFrames);
            float v2 = (frame + 1) / (float) Math.max(1, auraFrames);
            float flap = (float) Math.sin(timeMs * 0.0046) * 8.5f;
            int rr = (st.tintRgb() >> 16) & 0xFF;
            int gg = (st.tintRgb() >> 8) & 0xFF;
            int bb = st.tintRgb() & 0xFF;
            float w = 0.88f * (cardPreview ? 0.86f : 1.0f);
            float h = 0.62f * (cardPreview ? 0.86f : 1.0f);

            // Left wing animated energy overlay
            ms.push();
            ms.translate(-0.14f, 0.16f, 0.20f);
            ms.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-14f + flap));
            ms.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-8f));
            VertexConsumer lvc = vcProvider.getBuffer(RenderLayer.getEntityTranslucent(auraId));
            emitDoubleQuad(lvc, ms.peek(), -w, -h * 0.55f, 0f, h * 0.55f, 0f, v1, v2, rr, gg, bb, 165);
            ms.pop();

            // Right wing mirrored animated energy overlay
            ms.push();
            ms.translate(0.14f, 0.16f, 0.20f);
            ms.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(14f - flap));
            ms.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(8f));
            VertexConsumer rvc = vcProvider.getBuffer(RenderLayer.getEntityTranslucent(auraId));
            emitDoubleQuadMirrored(rvc, ms.peek(), 0f, -h * 0.55f, w, h * 0.55f, 0f, v1, v2, rr, gg, bb, 165);
            ms.pop();
        }
    }

    private static void emitDoubleQuad(VertexConsumer vc, MatrixStack.Entry entry,
                                       float x1, float y1, float x2, float y2, float z,
                                       float v1, float v2, int r, int g, int b, int a) {
        vc.vertex(entry, x1, y2, z).color(r, g, b, a).texture(0f, v2).overlay(OverlayTexture.DEFAULT_UV).light(FULL_LIGHT).normal(entry, 0, 0, 1);
        vc.vertex(entry, x2, y2, z).color(r, g, b, a).texture(1f, v2).overlay(OverlayTexture.DEFAULT_UV).light(FULL_LIGHT).normal(entry, 0, 0, 1);
        vc.vertex(entry, x2, y1, z).color(r, g, b, a).texture(1f, v1).overlay(OverlayTexture.DEFAULT_UV).light(FULL_LIGHT).normal(entry, 0, 0, 1);
        vc.vertex(entry, x1, y1, z).color(r, g, b, a).texture(0f, v1).overlay(OverlayTexture.DEFAULT_UV).light(FULL_LIGHT).normal(entry, 0, 0, 1);
    }

    private static void emitDoubleQuadMirrored(VertexConsumer vc, MatrixStack.Entry entry,
                                               float x1, float y1, float x2, float y2, float z,
                                               float v1, float v2, int r, int g, int b, int a) {
        vc.vertex(entry, x1, y2, z).color(r, g, b, a).texture(1f, v2).overlay(OverlayTexture.DEFAULT_UV).light(FULL_LIGHT).normal(entry, 0, 0, 1);
        vc.vertex(entry, x2, y2, z).color(r, g, b, a).texture(0f, v2).overlay(OverlayTexture.DEFAULT_UV).light(FULL_LIGHT).normal(entry, 0, 0, 1);
        vc.vertex(entry, x2, y1, z).color(r, g, b, a).texture(0f, v1).overlay(OverlayTexture.DEFAULT_UV).light(FULL_LIGHT).normal(entry, 0, 0, 1);
        vc.vertex(entry, x1, y1, z).color(r, g, b, a).texture(1f, v1).overlay(OverlayTexture.DEFAULT_UV).light(FULL_LIGHT).normal(entry, 0, 0, 1);
    }
}
