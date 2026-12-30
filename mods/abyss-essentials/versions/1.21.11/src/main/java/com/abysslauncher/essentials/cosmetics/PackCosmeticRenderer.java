package com.abysslauncher.essentials.cosmetics;

import com.abysslauncher.essentials.cosmetics.PackCosmeticData.ArmorSetDef;
import com.abysslauncher.essentials.cosmetics.PackCosmeticData.FlipbookMeta;
import com.abysslauncher.essentials.cosmetics.PackCosmeticData.PackElement;
import com.abysslauncher.essentials.cosmetics.PackCosmeticData.PackFace;
import com.abysslauncher.essentials.cosmetics.PackCosmeticData.PackItemDef;
import com.abysslauncher.essentials.cosmetics.PackCosmeticData.PackModel;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.RotationAxis;

/**
 * Native Fabric 1.21.4 renderer for multi-texture animated Blockbench Java Item JSON cosmetics
 * (Dark Wither, Cosmo Pack, Dragonstone Guardians, Galaxy Set):
 *   - Multi-texture per-element UV mapping (0..16 coordinate space)
 *   - Real-time .png.mcmeta flipbook strip animation (frametime + smooth interpolation blend!)
 *   - Automatic fullbright *_e.png emissive glow overlay pass (0x00F000F0)
 *   - Full-body custom armor layer skins (layer_1 / layer_2 + *_e.png emissive)
 *   - Clean GPU texture caching & disposal; ZERO AWT/Swing — works on PC & Android!
 */
public final class PackCosmeticRenderer {
    private static final int FULL_LIGHT = 0x00F000F0;

    private record LoadedTex(Identifier id, int width, int height, FlipbookMeta meta, Identifier emissiveId) {}

    private static final Map<String, LoadedTex> TEX_CACHE = new ConcurrentHashMap<>();
    private static final Set<String> MISSING = ConcurrentHashMap.newKeySet();

    private PackCosmeticRenderer() {}

    public static void releaseCaches() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc != null) {
            for (LoadedTex lt : TEX_CACHE.values()) {
                try { mc.getTextureManager().destroyTexture(lt.id()); } catch (RuntimeException ignored) {}
                if (lt.emissiveId() != null) {
                    try { mc.getTextureManager().destroyTexture(lt.emissiveId()); } catch (RuntimeException ignored) {}
                }
            }
        }
        TEX_CACHE.clear();
        MISSING.clear();
        PackCosmeticCatalog.clearModelCache();
    }

    private static LoadedTex resolveTex(String relPath) {
        if (relPath == null || relPath.isBlank()) return null;
        LoadedTex cached = TEX_CACHE.get(relPath);
        if (cached != null) return cached;
        if (MISSING.contains(relPath)) return null;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null) return null;

        try (InputStream in = PackCosmeticRenderer.class.getResourceAsStream(PackCosmeticCatalog.BASE + relPath)) {
            if (in == null) {
                MISSING.add(relPath);
                return null;
            }
            NativeImage img = NativeImage.read(in);
            int w = img.getWidth();
            int h = img.getHeight();
            Identifier id = Identifier.of("abyss_packs", safeId(relPath));
            mc.getTextureManager().registerTexture(id, new NativeImageBackedTexture(() -> "abyss_tex", img));
            FlipbookMeta meta = PackCosmeticCatalog.loadFlipbookMeta(relPath, w, h);

            Identifier emId = null;
            if (relPath.endsWith(".png")) {
                String emRel = relPath.substring(0, relPath.length() - 4) + "_e.png";
                try (InputStream emIn = PackCosmeticRenderer.class.getResourceAsStream(PackCosmeticCatalog.BASE + emRel)) {
                    if (emIn != null) {
                        NativeImage emImg = NativeImage.read(emIn);
                        emId = Identifier.of("abyss_packs", safeId(emRel));
                        mc.getTextureManager().registerTexture(emId, new NativeImageBackedTexture(() -> "abyss_tex", emImg));
                    }
                } catch (IOException | RuntimeException ignored) {}
            }
            LoadedTex lt = new LoadedTex(id, w, h, meta, emId);
            TEX_CACHE.put(relPath, lt);
            return lt;
        } catch (IOException | RuntimeException ex) {
            MISSING.add(relPath);
            return null;
        }
    }

    public static Identifier resolveTextureId(String relPath) {
        LoadedTex lt = resolveTex(relPath);
        return lt != null ? lt.id() : null;
    }

    public static int frameCountFor(String relPath) {
        LoadedTex lt = resolveTex(relPath);
        return lt != null ? lt.meta().frameCount() : 1;
    }

    public static int frameIndexFor(String relPath, long timeMs) {
        LoadedTex lt = resolveTex(relPath);
        return lt != null ? lt.meta().currentFrame(timeMs) : 0;
    }

    private static String safeId(String rel) {
        return rel.toLowerCase().replaceAll("[^a-z0-9/._-]", "_");
    }

    /** Renders an equipped Pack item attached cleanly to the player model skeleton. */
    public static void renderOnPlayer(MatrixStack ms, VertexConsumerProvider vcProvider, int light,
                                      PlayerEntityModel model, String packItemId, long timeMs) {
        PackItemDef def = PackCosmeticCatalog.findById(packItemId);
        if (def == null) return;
        PackModel pm = PackCosmeticCatalog.getOrLoadModel(packItemId);
        if (pm == null) return;

        ms.push();
        if (model != null) {
            if ("head".equals(def.attachment())) {
                model.head.applyTransform(ms);
            } else {
                model.body.applyTransform(ms);
            }
        }
        // Position relative to player bone origin in 1/16th block units
        ms.translate(def.offX() / 16f, def.offY() / 16f, def.offZ() / 16f);
        // Subtle alive wing-flutter or floating cape sway!
        float sway = 0f;
        if ("wings".equals(def.slot())) {
            sway = (float) Math.sin(timeMs * 0.0042) * 3.5f;
        } else if ("cape".equals(def.slot())) {
            sway = (float) Math.sin(timeMs * 0.0032) * 4.0f;
        }
        if (Math.abs(def.rotX() + sway) > 0.01f) ms.multiply(RotationAxis.POSITIVE_X.rotationDegrees(def.rotX() + sway));
        if (Math.abs(def.rotY()) > 0.01f) ms.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(def.rotY()));
        if (Math.abs(def.rotZ()) > 0.01f) ms.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(def.rotZ()));
        float sc = def.scale();
        // Flip Y from Blockbench +Y-up (0..16) to Minecraft PlayerModel +Y-down
        ms.scale(sc, -sc, sc);
        ms.translate(-0.5f, -0.5f, -0.5f);

        renderModelElements(ms, vcProvider, light, pm, timeMs);
        ms.pop();
    }

    /** Renders a standalone live-animated Pack item for Wardrobe Studio preview cards. */
    public static void renderCardPreview(MatrixStack ms, VertexConsumerProvider vcProvider,
                                         String packItemId, long timeMs) {
        PackModel pm = PackCosmeticCatalog.getOrLoadModel(packItemId);
        if (pm == null) return;
        ms.push();
        ms.scale(1f, -1f, 1f);
        ms.translate(-0.5f, -0.5f, -0.5f);
        renderModelElements(ms, vcProvider, FULL_LIGHT, pm, timeMs);
        ms.pop();
    }

    private static void renderModelElements(MatrixStack ms, VertexConsumerProvider vcProvider, int light,
                                            PackModel pm, long timeMs) {
        // Resolve every referenced texture once per model draw
        Map<String, LoadedTex> resolved = new HashMap<>(pm.textures().size() * 2);
        for (var e : pm.textures().entrySet()) {
            LoadedTex lt = resolveTex(e.getValue());
            if (lt != null) resolved.put(e.getKey(), lt);
        }
        if (resolved.isEmpty()) return;

        for (PackElement el : pm.elements()) {
            ms.push();
            if (Math.abs(el.rotAngleDeg()) > 0.01f) {
                float px = el.ox() / 16f, py = el.oy() / 16f, pz = el.oz() / 16f;
                ms.translate(px, py, pz);
                switch (el.rotAxis()) {
                    case 'x' -> ms.multiply(RotationAxis.POSITIVE_X.rotationDegrees(el.rotAngleDeg()));
                    case 'z' -> ms.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(el.rotAngleDeg()));
                    default -> ms.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(el.rotAngleDeg()));
                }
                ms.translate(-px, -py, -pz);
            }
            float x1 = el.x1() / 16f, y1 = el.y1() / 16f, z1 = el.z1() / 16f;
            float x2 = el.x2() / 16f, y2 = el.y2() / 16f, z2 = el.z2() / 16f;
            MatrixStack.Entry entry = ms.peek();

            for (PackFace f : el.faces()) {
                LoadedTex lt = resolved.get(f.textureKey());
                if (lt == null) continue;
                int frames = lt.meta().frameCount();
                int frame = lt.meta().currentFrame(timeMs);
                float nextBlend = 0f;
                int nextFrame = frame;
                if (lt.meta().interpolate() && frames > 1) {
                    float prog = lt.meta().frameProgress(timeMs);
                    frame = (int) Math.floor(prog) % frames;
                    nextFrame = (frame + 1) % frames;
                    nextBlend = prog - (float) Math.floor(prog);
                }

                // Base pass (animated flipbook UV slice!)
                VertexConsumer vc = vcProvider.getBuffer(net.minecraft.client.render.RenderLayers.entityCutoutNoCull(lt.id()));
                emitFace(vc, entry, light, f, x1, y1, z1, x2, y2, z2, frame, frames, 255);

                // Smooth flipbook interpolation crossfade pass (only when active & interpolated)
                if (nextBlend > 0.08f && nextFrame != frame) {
                    int blendAlpha = Math.max(20, Math.min(235, Math.round(nextBlend * 255f)));
                    VertexConsumer bvc = vcProvider.getBuffer(net.minecraft.client.render.RenderLayers.entityTranslucent(lt.id()));
                    emitFace(bvc, entry, light, f, x1, y1, z1, x2, y2, z2, nextFrame, frames, blendAlpha);
                }

                // Paired fullbright *_e.png emissive glow overlay!
                if (lt.emissiveId() != null) {
                    VertexConsumer evc = vcProvider.getBuffer(net.minecraft.client.render.RenderLayers.entityCutoutNoCull(lt.emissiveId()));
                    emitFace(evc, entry, FULL_LIGHT, f, x1, y1, z1, x2, y2, z2, frame, frames, 255);
                }
            }
            ms.pop();
        }
    }

    private static void emitFace(VertexConsumer vc, MatrixStack.Entry entry, int light, PackFace f,
                                 float x1, float y1, float z1, float x2, float y2, float z2,
                                 int frame, int frames, int alpha) {
        float u1 = f.u1() / 16f;
        float u2 = f.u2() / 16f;
        float v1 = (frame + f.v1() / 16f) / Math.max(1, frames);
        float v2 = (frame + f.v2() / 16f) / Math.max(1, frames);

        // Rotate UV corners if face specifies 90/180/270 UV rotation
        float[] us = {u1, u2, u2, u1};
        float[] vs = {v1, v1, v2, v2};
        int shift = ((f.rotationDeg() / 90) % 4 + 4) % 4;

        switch (f.faceName()) {
            case "north" -> quad(vc, entry, light, x2, y2, z1, x1, y2, z1, x1, y1, z1, x2, y1, z1, us, vs, shift, 0, 0, -1, 240, alpha);
            case "south" -> quad(vc, entry, light, x1, y2, z2, x2, y2, z2, x2, y1, z2, x1, y1, z2, us, vs, shift, 0, 0, 1, 222, alpha);
            case "west"  -> quad(vc, entry, light, x1, y2, z1, x1, y2, z2, x1, y1, z2, x1, y1, z1, us, vs, shift, -1, 0, 0, 198, alpha);
            case "east"  -> quad(vc, entry, light, x2, y2, z2, x2, y2, z1, x2, y1, z1, x2, y1, z2, us, vs, shift, 1, 0, 0, 215, alpha);
            case "up"    -> quad(vc, entry, light, x1, y2, z1, x2, y2, z1, x2, y2, z2, x1, y2, z2, us, vs, shift, 0, 1, 0, 255, alpha);
            case "down"  -> quad(vc, entry, light, x1, y1, z2, x2, y1, z2, x2, y1, z1, x1, y1, z1, us, vs, shift, 0, -1, 0, 165, alpha);
            default -> {}
        }
    }

    private static void quad(VertexConsumer vc, MatrixStack.Entry entry, int light,
                             float x1, float y1, float z1, float x2, float y2, float z2,
                             float x3, float y3, float z3, float x4, float y4, float z4,
                             float[] us, float[] vs, int s, float nx, float ny, float nz, int shade, int alpha) {
        vc.vertex(entry, x1, y1, z1).color(shade, shade, shade, alpha).texture(us[s], vs[s]).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, nx, ny, nz);
        vc.vertex(entry, x2, y2, z2).color(shade, shade, shade, alpha).texture(us[(s + 1) & 3], vs[(s + 1) & 3]).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, nx, ny, nz);
        vc.vertex(entry, x3, y3, z3).color(shade, shade, shade, alpha).texture(us[(s + 2) & 3], vs[(s + 2) & 3]).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, nx, ny, nz);
        vc.vertex(entry, x4, y4, z4).color(shade, shade, shade, alpha).texture(us[(s + 3) & 3], vs[(s + 3) & 3]).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, nx, ny, nz);
    }

    /** Renders full-body pack armor skin layer (Dark Wither, Cosmo, Dragonstone) onto the PlayerEntityModel! */
    public static void renderArmorSetOnPlayer(MatrixStack ms, VertexConsumerProvider vcProvider, int light,
                                              PlayerEntityModel model, String armorSetId) {
        if (model == null || armorSetId == null || armorSetId.isBlank()) return;
        ArmorSetDef def = PackCosmeticCatalog.findArmorById(armorSetId);
        if (def == null) return;
        LoadedTex l1 = resolveTex(def.layer1());
        if (l1 != null) {
            VertexConsumer vc = vcProvider.getBuffer(net.minecraft.client.render.RenderLayers.entityCutoutNoCull(l1.id()));
            // Render outer armor shell (helmet, chestplate, shoulder pauldrons, boots)
            model.head.render(ms, vc, light, OverlayTexture.DEFAULT_UV, 0xFFFFFFFF);
            model.body.render(ms, vc, light, OverlayTexture.DEFAULT_UV, 0xFFFFFFFF);
            model.leftArm.render(ms, vc, light, OverlayTexture.DEFAULT_UV, 0xFFFFFFFF);
            model.rightArm.render(ms, vc, light, OverlayTexture.DEFAULT_UV, 0xFFFFFFFF);
            if (l1.emissiveId() != null) {
                VertexConsumer evc = vcProvider.getBuffer(net.minecraft.client.render.RenderLayers.entityCutoutNoCull(l1.emissiveId()));
                model.head.render(ms, evc, FULL_LIGHT, OverlayTexture.DEFAULT_UV, 0xFFFFFFFF);
                model.body.render(ms, evc, FULL_LIGHT, OverlayTexture.DEFAULT_UV, 0xFFFFFFFF);
                model.leftArm.render(ms, evc, FULL_LIGHT, OverlayTexture.DEFAULT_UV, 0xFFFFFFFF);
                model.rightArm.render(ms, evc, FULL_LIGHT, OverlayTexture.DEFAULT_UV, 0xFFFFFFFF);
            }
        }
        LoadedTex l2 = resolveTex(def.layer2());
        if (l2 != null) {
            VertexConsumer vc2 = vcProvider.getBuffer(net.minecraft.client.render.RenderLayers.entityCutoutNoCull(l2.id()));
            model.leftLeg.render(ms, vc2, light, OverlayTexture.DEFAULT_UV, 0xFFFFFFFF);
            model.rightLeg.render(ms, vc2, light, OverlayTexture.DEFAULT_UV, 0xFFFFFFFF);
            if (l2.emissiveId() != null) {
                VertexConsumer evc2 = vcProvider.getBuffer(net.minecraft.client.render.RenderLayers.entityCutoutNoCull(l2.emissiveId()));
                model.leftLeg.render(ms, evc2, FULL_LIGHT, OverlayTexture.DEFAULT_UV, 0xFFFFFFFF);
                model.rightLeg.render(ms, evc2, FULL_LIGHT, OverlayTexture.DEFAULT_UV, 0xFFFFFFFF);
            }
        }
    }
}
