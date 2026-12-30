package com.abysslauncher.essentials.cosmetics;

import com.abysslauncher.essentials.cosmetics.PackCosmeticData.FlipbookMeta;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.RotationAxis;

/**
 * 3-Layer live animated HD flipbook wing FX renderer for ALL 24 Abyss wings (12 upgraded classic
 * + 12 new Mythic Articulated Wings), powered by dedicated 256x2048 8-frame RGBA flipbook sheets
 * under /assets/abyss/textures/wing_fx/:
 *   Layer 1: Inner ornate spinning magic-circle rune halo (clockwise)
 *   Layer 2: Outer counter-rotating arcane sigil halo (counter-clockwise)
 *   Layer 3: Flap-synchronized left & right animated elemental wing-energy auras
 *
 * Uses lazy per-equipped-wing GPU texture caching + clean releaseCaches() disposal so PC and
 * Android Java launchers stay fast with zero upfront GPU RAM spikes.
 */
public final class AbyssWingsAnimatedRenderer {
    private static final int FULL_LIGHT = 0x00F000F0;
    private static final String FX_BASE = "/assets/abyss/textures/wing_fx/";

    private record LoadedFx(Identifier id, FlipbookMeta meta) {}

    public record WingFxStyle(String theme, String ringTex, String outerRingTex, String auraTex,
                              int tintRgb, float ringRadiusBlocks, float spinDegPerSec) {
        public WingFxStyle(String theme, int tintRgb, float ringRadiusBlocks, float spinDegPerSec) {
            this(theme,
                    "ring_" + theme + ".png",
                    "ring_outer_" + theme + ".png",
                    "aura_" + theme + ".png",
                    tintRgb, ringRadiusBlocks, spinDegPerSec);
        }
    }

    private static final Map<String, LoadedFx> FX_CACHE = new ConcurrentHashMap<>();
    private static final Set<String> FX_MISSING = ConcurrentHashMap.newKeySet();

    private static final Map<String, WingFxStyle> STYLES = Map.ofEntries(
            // Original 12 Abyss Wings (upgraded v5 geometry + dedicated HD 3-layer flipbooks!)
            Map.entry("wings_celestial",        new WingFxStyle("celestial", 0x7DD3FC, 0.80f,  28f)),
            Map.entry("wings_phoenix_plume",    new WingFxStyle("phoenix",   0xFBBF24, 0.84f,  34f)),
            Map.entry("wings_dragon",           new WingFxStyle("dragon",    0xC084FC, 0.88f, -26f)),
            Map.entry("wings_shadow_bat",       new WingFxStyle("shadow",    0x818CF8, 0.78f, -32f)),
            Map.entry("wings_fairy",            new WingFxStyle("sakura",    0xF9A8D4, 0.74f,  30f)),
            Map.entry("wings_sakura_petal",     new WingFxStyle("sakura",    0xFDA4AF, 0.76f,  22f)),
            Map.entry("wings_void_moth",        new WingFxStyle("nebula",    0xA78BFA, 0.82f, -20f)),
            Map.entry("wings_ice_glass",        new WingFxStyle("frost",     0xBAE6FD, 0.78f,  25f)),
            Map.entry("wings_crystal_seraph",   new WingFxStyle("celestial", 0x67E8F9, 0.86f,  36f)),
            Map.entry("wings_cyber",            new WingFxStyle("cyber",     0x22D3EE, 0.80f,  46f)),
            Map.entry("wings_mech_blade",       new WingFxStyle("cyber",     0x38BDF8, 0.82f, -42f)),
            Map.entry("wings_steampunk_brass",  new WingFxStyle("solar",     0xF59E0B, 0.78f,  18f)),

            // 12 BRAND-NEW Mythic Articulated Wings (v5.0.0)
            Map.entry("wings_archangel_seraph", new WingFxStyle("solar",     0xFEF08A, 0.94f,  30f)),
            Map.entry("wings_abyss_leviathan",  new WingFxStyle("cyber",     0x22D3EE, 0.92f, -24f)),
            Map.entry("wings_crimson_valkyrie", new WingFxStyle("crimson",   0xF87171, 0.92f,  34f)),
            Map.entry("wings_emerald_wyrm",     new WingFxStyle("emerald",   0x34D399, 0.92f, -26f)),
            Map.entry("wings_frost_monarch",    new WingFxStyle("frost",     0xE0F2FE, 0.90f,  22f)),
            Map.entry("wings_obsidian_bone",    new WingFxStyle("phoenix",   0xF97316, 0.90f, -28f)),
            Map.entry("wings_tempest_storm",    new WingFxStyle("celestial", 0x93C5FD, 0.94f,  44f)),
            Map.entry("wings_astral_butterfly", new WingFxStyle("nebula",    0xE879F9, 0.92f,  24f)),
            Map.entry("wings_solar_emperor",    new WingFxStyle("solar",     0xFDE047, 0.96f,  28f)),
            Map.entry("wings_nebula_reaper",    new WingFxStyle("nebula",    0xC084FC, 0.94f, -34f)),
            Map.entry("wings_phantom_wraith",   new WingFxStyle("phantom",   0x2DD4BF, 0.88f, -22f)),
            Map.entry("wings_gilded_cherub",    new WingFxStyle("sakura",    0xFBCFE8, 0.86f,  20f))
    );

    private AbyssWingsAnimatedRenderer() {}

    public static boolean hasStyle(String cosmeticId) {
        return cosmeticId != null && STYLES.containsKey(cosmeticId);
    }

    public static WingFxStyle styleFor(String cosmeticId) {
        return cosmeticId == null ? null : STYLES.get(cosmeticId);
    }

    public static String resourcePathFor(String fileName) {
        return FX_BASE + fileName;
    }

    public static int styleCount() {
        return STYLES.size();
    }

    /** Releases lazily cached wing FX GPU textures on resource reload or shutdown. */
    public static void releaseCaches() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc != null) {
            for (LoadedFx fx : FX_CACHE.values()) {
                try { mc.getTextureManager().destroyTexture(fx.id()); } catch (RuntimeException ignored) {}
            }
        }
        FX_CACHE.clear();
        FX_MISSING.clear();
    }

    private static LoadedFx resolveFx(String fileName) {
        if (fileName == null || fileName.isBlank()) return null;
        LoadedFx cached = FX_CACHE.get(fileName);
        if (cached != null) return cached;
        if (FX_MISSING.contains(fileName)) return null;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null) return null;
        try (InputStream in = AbyssWingsAnimatedRenderer.class.getResourceAsStream(FX_BASE + fileName)) {
            if (in == null) {
                FX_MISSING.add(fileName);
                return null;
            }
            NativeImage img = NativeImage.read(in);
            int w = img.getWidth();
            int h = img.getHeight();
            int frames = (w > 0 && h >= w * 2 && h % w == 0) ? (h / w) : 1;
            Identifier id = new Identifier("abyss", "wing_fx/" + fileName.toLowerCase().replaceAll("[^a-z0-9._-]", "_"));
            mc.getTextureManager().registerTexture(id, new NativeImageBackedTexture(img));
            LoadedFx fx = new LoadedFx(id, new FlipbookMeta(frames, 2, true));
            FX_CACHE.put(fileName, fx);
            return fx;
        } catch (IOException | RuntimeException ex) {
            FX_MISSING.add(fileName);
            return null;
        }
    }

    /** Draws the 3-layer animated HD rune halo + outer counter-rotating sigil + energy feather aura behind any equipped Abyss wing. */
    public static void renderWingHalo(MatrixStack ms, VertexConsumerProvider vcProvider,
                                      String wingId, long timeMs, boolean cardPreview) {
        WingFxStyle st = styleFor(wingId);
        if (st == null) return;
        int rr = (st.tintRgb() >> 16) & 0xFF;
        int gg = (st.tintRgb() >> 8) & 0xFF;
        int bb = st.tintRgb() & 0xFF;

        // Layer 1: Inner ornate spinning magic-circle halo
        LoadedFx ring = resolveFx(st.ringTex());
        if (ring != null) {
            int frames = Math.max(1, ring.meta().frameCount());
            int frame = ring.meta().currentFrame(timeMs);
            float spin = ((timeMs / 1000.0f) * st.spinDegPerSec()) % 360f;
            float r = st.ringRadiusBlocks() * (cardPreview ? 0.86f : 1.0f);
            float v1 = frame / (float) frames;
            float v2 = (frame + 1) / (float) frames;

            ms.push();
            ms.translate(0f, 0.14f, 0.22f);
            ms.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(spin));
            VertexConsumer vc = vcProvider.getBuffer(RenderLayer.getEntityTranslucent(ring.id()));
            emitDoubleQuad(vc, ms.peek(), -r, -r, r, r, 0f, v1, v2, rr, gg, bb, 210);
            ms.pop();
        }

        // Layer 2: Outer counter-rotating arcane sigil compass ring (skipped in tiny studio cards for clarity)
        if (!cardPreview) {
            LoadedFx outer = resolveFx(st.outerRingTex());
            if (outer != null) {
                int frames = Math.max(1, outer.meta().frameCount());
                int frame = outer.meta().currentFrame(timeMs + 240L);
                float spin = -((timeMs / 1000.0f) * st.spinDegPerSec() * 0.62f) % 360f;
                float r = st.ringRadiusBlocks() * 1.24f;
                float v1 = frame / (float) frames;
                float v2 = (frame + 1) / (float) frames;

                ms.push();
                ms.translate(0f, 0.14f, 0.25f);
                ms.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(spin));
                VertexConsumer vc = vcProvider.getBuffer(RenderLayer.getEntityTranslucent(outer.id()));
                emitDoubleQuad(vc, ms.peek(), -r, -r, r, r, 0f, v1, v2, rr, gg, bb, 185);
                ms.pop();
            }
        }

        // Layer 3: Wing-swept animated elemental energy auras synchronized to wing flap
        LoadedFx aura = resolveFx(st.auraTex());
        if (aura != null) {
            int frames = Math.max(1, aura.meta().frameCount());
            int frame = aura.meta().currentFrame(timeMs + 140L);
            float v1 = frame / (float) frames;
            float v2 = (frame + 1) / (float) frames;
            float flap = (float) Math.sin(timeMs * 0.0046) * 9.5f;
            float w = 0.96f * (cardPreview ? 0.85f : 1.0f);
            float h = 0.68f * (cardPreview ? 0.85f : 1.0f);

            // Left wing animated energy overlay
            ms.push();
            ms.translate(-0.14f, 0.16f, 0.20f);
            ms.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-14f + flap));
            ms.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-8f));
            VertexConsumer lvc = vcProvider.getBuffer(RenderLayer.getEntityTranslucent(aura.id()));
            emitDoubleQuad(lvc, ms.peek(), -w, -h * 0.55f, 0f, h * 0.55f, 0f, v1, v2, rr, gg, bb, 180);
            ms.pop();

            // Right wing mirrored animated energy overlay
            ms.push();
            ms.translate(0.14f, 0.16f, 0.20f);
            ms.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(14f - flap));
            ms.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(8f));
            VertexConsumer rvc = vcProvider.getBuffer(RenderLayer.getEntityTranslucent(aura.id()));
            emitDoubleQuadMirrored(rvc, ms.peek(), 0f, -h * 0.55f, w, h * 0.55f, 0f, v1, v2, rr, gg, bb, 180);
            ms.pop();
        }
    }

    private static void emitDoubleQuad(VertexConsumer vc, MatrixStack.Entry entry,
                                       float x1, float y1, float x2, float y2, float z,
                                       float v1, float v2, int r, int g, int b, int a) {
        vc.vertex(entry.getPositionMatrix(), x1, y2, z).color(r, g, b, a).texture(0f, v2).overlay(OverlayTexture.DEFAULT_UV).light(FULL_LIGHT).normal(entry.getNormalMatrix(), 0, 0, 1).next();
        vc.vertex(entry.getPositionMatrix(), x2, y2, z).color(r, g, b, a).texture(1f, v2).overlay(OverlayTexture.DEFAULT_UV).light(FULL_LIGHT).normal(entry.getNormalMatrix(), 0, 0, 1).next();
        vc.vertex(entry.getPositionMatrix(), x2, y1, z).color(r, g, b, a).texture(1f, v1).overlay(OverlayTexture.DEFAULT_UV).light(FULL_LIGHT).normal(entry.getNormalMatrix(), 0, 0, 1).next();
        vc.vertex(entry.getPositionMatrix(), x1, y1, z).color(r, g, b, a).texture(0f, v1).overlay(OverlayTexture.DEFAULT_UV).light(FULL_LIGHT).normal(entry.getNormalMatrix(), 0, 0, 1).next();
    }

    private static void emitDoubleQuadMirrored(VertexConsumer vc, MatrixStack.Entry entry,
                                               float x1, float y1, float x2, float y2, float z,
                                               float v1, float v2, int r, int g, int b, int a) {
        vc.vertex(entry.getPositionMatrix(), x1, y2, z).color(r, g, b, a).texture(1f, v2).overlay(OverlayTexture.DEFAULT_UV).light(FULL_LIGHT).normal(entry.getNormalMatrix(), 0, 0, 1).next();
        vc.vertex(entry.getPositionMatrix(), x2, y2, z).color(r, g, b, a).texture(0f, v2).overlay(OverlayTexture.DEFAULT_UV).light(FULL_LIGHT).normal(entry.getNormalMatrix(), 0, 0, 1).next();
        vc.vertex(entry.getPositionMatrix(), x2, y1, z).color(r, g, b, a).texture(0f, v1).overlay(OverlayTexture.DEFAULT_UV).light(FULL_LIGHT).normal(entry.getNormalMatrix(), 0, 0, 1).next();
        vc.vertex(entry.getPositionMatrix(), x1, y1, z).color(r, g, b, a).texture(1f, v1).overlay(OverlayTexture.DEFAULT_UV).light(FULL_LIGHT).normal(entry.getNormalMatrix(), 0, 0, 1).next();
    }
}
