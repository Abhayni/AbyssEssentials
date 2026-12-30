package com.abysslauncher.essentials.ui;

import com.abysslauncher.essentials.cosmetics.AbyssCosmeticsFeatureRenderer;
import com.abysslauncher.essentials.cosmetics.CosmeticCustomization;
import com.abysslauncher.essentials.cosmetics.CosmeticModelData.BoneAnim;
import com.abysslauncher.essentials.cosmetics.CosmeticModelData.BoneDef;
import com.abysslauncher.essentials.cosmetics.CosmeticModelData.CubeDef;
import com.abysslauncher.essentials.cosmetics.CosmeticModelData.FaceUv;
import com.abysslauncher.essentials.cosmetics.CosmeticModelData.LoadedCosmetic;
import com.abysslauncher.essentials.cosmetics.CosmeticModelData.Vec3;
import com.abysslauncher.essentials.cosmetics.CosmeticsCatalog;
import com.abysslauncher.essentials.cosmetics.EmoteState;
import com.abysslauncher.essentials.cosmetics.LauncherSkinCapeManager;
import com.abysslauncher.essentials.cosmetics.LauncherWardrobeState;
import com.abysslauncher.essentials.cosmetics.PackCosmeticCatalog;
import com.abysslauncher.essentials.cosmetics.PackCosmeticData;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

/**
 * Zero-AWT, Android-safe pure-Minecraft 3D Z-buffered textured software rasterizer for MC 1.21.8 & 1.21.11
 * (where DrawContext switched from MatrixStack to Matrix3x2fStack and removed ctx.draw(vc -> ...)).
 *
 * Renders:
 * - Real Blockbench .geo.json 3D cosmetic cards (with UV-mapped PNG textures, bone rotations & shading)
 * - Real multi-texture animated Java Item Pack cards (with flipbook frames)
 * - Full animated 3D Title/Pause/Studio/Emote player with custom Launcher skin, outer layers,
 *   swaying cape, mouse-tracking head, walk cycle, live Emote poses & equipped 3D cosmetics!
 */
public final class Software3DPreview {
    private static final int CARD_RES = 56;
    private static final int PLAYER_W = 84;
    private static final int PLAYER_H = 112;
    private static final int EMOTE_RES = 56;
    private static final long CARD_REFRESH_MS = 85L;
    private static final long PLAYER_REFRESH_MS = 55L;
    private static final int MAX_CACHED_TEXTURES = 64;

    private static final Map<String, PixelTex> RAW_TEX_CACHE = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, PixelTex> eldest) {
            return size() > 160;
        }
    };
    private static final Map<String, CachedSlot> SLOT_CACHE = new LinkedHashMap<>(32, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, CachedSlot> eldest) {
            if (size() > MAX_CACHED_TEXTURES) {
                destroySlot(eldest.getValue());
                return true;
            }
            return false;
        }
    };

    private static volatile long lastSkinCheckMs;
    private static volatile String lastSkinHash = "";
    private static volatile PixelTex cachedLauncherSkin;
    private static volatile String lastCapeHash = "";
    private static volatile PixelTex cachedLauncherCape;

    private Software3DPreview() {}

    private record PixelTex(int w, int h, int[] argb) {
        int sample(float uPx, float vPx) {
            int ix = Math.floorMod((int) Math.floor(uPx), w);
            int iy = Math.floorMod((int) Math.floor(vPx), h);
            return argb[iy * w + ix];
        }
    }

    private static final class CachedSlot {
        final Identifier id;
        final int w, h;
        final NativeImage image;
        final NativeImageBackedTexture texture;
        final float[] zbuf;
        final int[] pixels;
        long lastRenderMs;
        String key;

        CachedSlot(Identifier id, int w, int h) {
            this.id = id;
            this.w = w;
            this.h = h;
            this.image = new NativeImage(w, h, true);
            this.texture = new NativeImageBackedTexture(() -> "abyss_sw3d", this.image);
            this.zbuf = new float[w * h];
            this.pixels = new int[w * h];
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc != null && mc.getTextureManager() != null) {
                mc.getTextureManager().registerTexture(id, texture);
            }
        }

        void clear() {
            Arrays.fill(zbuf, Float.NEGATIVE_INFINITY);
            Arrays.fill(pixels, 0);
        }

        void flush() {
            for (int y = 0; y < h; y++) {
                int row = y * w;
                for (int x = 0; x < w; x++) {
                    image.setColorArgb(x, y, pixels[row + x]);
                }
            }
            texture.upload();
        }

        void close() {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc != null && mc.getTextureManager() != null) {
                try { mc.getTextureManager().destroyTexture(id); } catch (RuntimeException ignored) {}
            }
            try { texture.close(); } catch (RuntimeException ignored) {}
        }
    }

    public static void clearCache() {
        for (CachedSlot slot : SLOT_CACHE.values()) destroySlot(slot);
        SLOT_CACHE.clear();
        RAW_TEX_CACHE.clear();
    }

    private static void destroySlot(CachedSlot slot) {
        if (slot != null) slot.close();
    }

    private static CachedSlot getSlot(String slotKey, int w, int h) {
        CachedSlot existing = SLOT_CACHE.get(slotKey);
        if (existing != null && existing.w == w && existing.h == h) return existing;
        if (existing != null) destroySlot(existing);
        String safe = slotKey.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9_/-]", "_");
        Identifier id = Identifier.of("abyss_sw3d", "preview/" + safe);
        CachedSlot created = new CachedSlot(id, w, h);
        SLOT_CACHE.put(slotKey, created);
        return created;
    }

    private static void drawSlot(DrawContext ctx, CachedSlot slot, int cx, int cy, int drawW, int drawH) {
        ctx.drawTexture(net.minecraft.client.gl.RenderPipelines.GUI_TEXTURED,
                slot.id, cx - drawW / 2, cy - drawH / 2, 0f, 0f, drawW, drawH, drawW, drawH);
    }

    // -------------------------------------------------------------------------
    // Public API: Cosmetic Card / Pack Card / Full 3D Player / Emote Card
    // -------------------------------------------------------------------------

    public static void drawCosmeticCard(DrawContext ctx, CosmeticsCatalog.CosmeticDef def,
                                        CosmeticCustomization cc, int cx, int cy, float yawDeg, float targetPx) {
        if (def == null) return;
        LoadedCosmetic loaded = AbyssCosmeticsFeatureRenderer.getLoadedModel(def.id());
        if (loaded == null || loaded.geometry().bones().isEmpty()) return;
        PixelTex tex = loadCosmeticTexture(def.id());
        if (tex == null) return;

        long now = System.currentTimeMillis();
        String slotKey = "c_" + def.id();
        CachedSlot slot = getSlot(slotKey, CARD_RES, CARD_RES);
        String frameKey = def.id() + "|" + Math.round(yawDeg) + "|" + (cc != null ? cc.tintId() : "");
        if (now - slot.lastRenderMs >= CARD_REFRESH_MS || !frameKey.equals(slot.key)) {
            slot.clear();
            float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE;
            float minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
            float minZ = Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
            for (BoneDef b : loaded.geometry().bones()) {
                for (CubeDef c : b.cubes()) {
                    minX = Math.min(minX, c.origin().x()); maxX = Math.max(maxX, c.origin().x() + c.size().x());
                    minY = Math.min(minY, c.origin().y()); maxY = Math.max(maxY, c.origin().y() + c.size().y());
                    minZ = Math.min(minZ, c.origin().z()); maxZ = Math.max(maxZ, c.origin().z() + c.size().z());
                }
            }
            float midX = (minX + maxX) * 0.5f;
            float midY = (minY + maxY) * 0.5f;
            float midZ = (minZ + maxZ) * 0.5f;
            float span = Math.max(6.5f, Math.max(maxX - minX, Math.max(maxY - minY, maxZ - minZ)));
            float pxScale = (CARD_RES * 0.72f) / span;
            float t = (now % 100_000L) / 1000.0f;
            float baseYaw = ("wings".equals(def.slot()) || "back".equals(def.slot()) || "cape".equals(def.slot())) ? 24f : 154f;

            Mat4 view = Mat4.identity()
                    .translate(CARD_RES * 0.5f, CARD_RES * 0.5f, 0f)
                    .scale(pxScale, -pxScale, pxScale)
                    .rotateX(-14f)
                    .rotateY(baseYaw + yawDeg)
                    .translate(-midX, -midY, -midZ);

            // Render subtle mannequin silhouette for wearables
            boolean showMannequin = !"pets".equals(def.slot()) && !"companion".equals(def.slot());
            if (showMannequin) {
                PixelTex sil = solidTex(0x55363E4A);
                drawBox(slot, view, sil, -4, 0, -2, 8, 12, 4, 0, 0, 1, 1, 0xFFFFFFFF);
                drawBox(slot, view, sil, -4, -8, -4, 8, 8, 8, 0, 0, 1, 1, 0xFFFFFFFF);
            }

            int tint = resolveTintColor(cc);
            int tw = Math.max(1, loaded.geometry().textureWidth());
            int th = Math.max(1, loaded.geometry().textureHeight());
            renderGeoCosmetic(slot, view, loaded, tex, tw, th, t, tint);

            slot.flush();
            slot.lastRenderMs = now;
            slot.key = frameKey;
        }
        int drawSize = Math.max(24, Math.round(targetPx * 1.48f));
        float bob = (float) Math.sin((now % 100_000L) * 0.0024 + def.id().hashCode() * 0.3) * 1.0f;
        drawSlot(ctx, slot, cx, Math.round(cy + bob), drawSize, drawSize);
    }

    public static void drawPackCard(DrawContext ctx, PackCosmeticData.PackItemDef def,
                                    int cx, int cy, float yawDeg, float targetPx) {
        if (def == null) return;
        var pm = PackCosmeticCatalog.getOrLoadModel(def.id());
        if (pm == null || pm.elements().isEmpty()) return;

        long now = System.currentTimeMillis();
        String slotKey = "p_" + def.id();
        CachedSlot slot = getSlot(slotKey, CARD_RES, CARD_RES);
        String frameKey = def.id() + "|" + Math.round(yawDeg) + "|" + (now / 150L);
        if (now - slot.lastRenderMs >= CARD_REFRESH_MS || !frameKey.equals(slot.key)) {
            slot.clear();
            float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE;
            float minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
            float minZ = Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
            for (var el : pm.elements()) {
                minX = Math.min(minX, Math.min(el.x1(), el.x2())); maxX = Math.max(maxX, Math.max(el.x1(), el.x2()));
                minY = Math.min(minY, Math.min(el.y1(), el.y2())); maxY = Math.max(maxY, Math.max(el.y1(), el.y2()));
                minZ = Math.min(minZ, Math.min(el.z1(), el.z2())); maxZ = Math.max(maxZ, Math.max(el.z1(), el.z2()));
            }
            float midX = (minX + maxX) * 0.5f;
            float midY = (minY + maxY) * 0.5f;
            float midZ = (minZ + maxZ) * 0.5f;
            float span = Math.max(6f, Math.max(maxX - minX, Math.max(maxY - minY, maxZ - minZ)));
            float pxScale = (CARD_RES * 0.72f) / span;
            float baseYaw = ("wings".equals(def.slot()) || "cape".equals(def.slot())) ? 162f : 24f;

            Mat4 view = Mat4.identity()
                    .translate(CARD_RES * 0.5f, CARD_RES * 0.5f, 0f)
                    .scale(pxScale, -pxScale, pxScale)
                    .rotateX(-12f)
                    .rotateY(baseYaw + yawDeg)
                    .translate(-midX, -midY, -midZ);

            for (var el : pm.elements()) {
                Mat4 em = view.copy();
                if (Math.abs(el.rotAngleDeg()) > 0.01f) {
                    em = em.translate(el.ox(), el.oy(), el.oz());
                    if (el.rotAxis() == 'x') em = em.rotateX(el.rotAngleDeg());
                    else if (el.rotAxis() == 'y') em = em.rotateY(el.rotAngleDeg());
                    else if (el.rotAxis() == 'z') em = em.rotateZ(el.rotAngleDeg());
                    em = em.translate(-el.ox(), -el.oy(), -el.oz());
                }
                for (var face : el.faces()) {
                    String relTex = pm.textures().getOrDefault(face.textureKey(), face.textureKey());
                    PixelTex pt = loadPackTexture(relTex);
                    if (pt == null) continue;
                    var meta = PackCosmeticCatalog.loadFlipbookMeta(relTex, pt.w, pt.h);
                    int frame = meta.currentFrame(now);
                    int frameH = meta.frameCount() > 1 ? Math.max(1, pt.h / meta.frameCount()) : pt.h;
                    float vBase = frame * frameH;
                    float su = pt.w / 16f;
                    float sv = frameH / 16f;
                    drawElementFace(slot, em, pt, el, face, face.u1() * su, vBase + face.v1() * sv,
                            face.u2() * su, vBase + face.v2() * sv);
                }
            }
            slot.flush();
            slot.lastRenderMs = now;
            slot.key = frameKey;
        }
        int drawSize = Math.max(24, Math.round(targetPx * 1.48f));
        float bob = (float) Math.sin((now % 100_000L) * 0.0028 + def.id().hashCode() * 0.4) * 1.0f;
        drawSlot(ctx, slot, cx, Math.round(cy + bob), drawSize, drawSize);
    }

    public static void drawPlayer3D(DrawContext ctx, int centerX, int bottomY, int scale,
                                    double mouseX, double mouseY, float overrideYawDeg,
                                    boolean slimFallback) {
        refreshLauncherTextures();
        long now = System.currentTimeMillis();
        CachedSlot slot = getSlot("main_player_3d", PLAYER_W, PLAYER_H);
        if (now - slot.lastRenderMs >= PLAYER_REFRESH_MS) {
            slot.clear();
            float t = (now % 100_000L) / 1000.0f;
            float swayYaw = (float) Math.sin(t * 0.9f) * 14f;
            float relX = (float) Math.max(-1.0, Math.min(1.0, (mouseX - centerX) / 90.0));
            float relY = (float) Math.max(-1.0, Math.min(1.0, (mouseY - (bottomY - scale * 1.6)) / 90.0));
            float bodyYaw = Float.isNaN(overrideYawDeg) ? (swayYaw + relX * 18f) : overrideYawDeg;
            boolean walking = AbyssCosmeticsFeatureRenderer.PREVIEW_WALK_MODE;

            float pxScale = 2.45f;
            Mat4 root = Mat4.identity()
                    .translate(PLAYER_W * 0.5f, PLAYER_H * 0.56f, 0f)
                    .scale(pxScale, -pxScale, pxScale)
                    .rotateX(6f)
                    .rotateY(bodyYaw)
                    .translate(0f, -12f, 0f); // center torso vertically in player canvas

            PixelTex skin = cachedLauncherSkin != null ? cachedLauncherSkin : defaultSteveSkin();
            boolean slim = cachedLauncherSkin != null ? LauncherSkinCapeManager.isSlimModel() : slimFallback;

            EmoteState.EmotePose ep = EmoteState.sampleLocal(now);
            Pose pose = buildPose(t, walking, relX, relY, !Float.isNaN(overrideYawDeg), ep);
            renderPlayerRig(slot, root, skin, cachedLauncherCape, slim, pose, t, walking, true);

            slot.flush();
            slot.lastRenderMs = now;
        }
        // Soft ground shadow oval
        int shadowW = Math.max(20, Math.round(scale * 1.25f));
        ctx.fill(centerX - shadowW / 2, bottomY - 2, centerX + shadowW / 2, bottomY + 2, 0x55000000);
        int drawH = Math.max(48, Math.round(scale * 3.1f));
        int drawW = Math.max(36, Math.round(drawH * (PLAYER_W / (float) PLAYER_H)));
        ctx.drawTexture(net.minecraft.client.gl.RenderPipelines.GUI_TEXTURED,
                slot.id, centerX - drawW / 2, bottomY - drawH + Math.round(scale * 0.25f),
                0f, 0f, drawW, drawH, drawW, drawH);
    }

    public static void drawEmotePlayer3D(DrawContext ctx, String emoteId, int centerX, int centerY,
                                         int scale, float yawDeg, boolean slimFallback) {
        if (emoteId == null || emoteId.isBlank()) return;
        refreshLauncherTextures();
        long now = System.currentTimeMillis();
        CachedSlot slot = getSlot("em_" + emoteId, EMOTE_RES, EMOTE_RES);
        if (now - slot.lastRenderMs >= 75L) {
            slot.clear();
            float t = (now % 100_000L) / 1000.0f;
            float pxScale = 1.48f;
            Mat4 root = Mat4.identity()
                    .translate(EMOTE_RES * 0.5f, EMOTE_RES * 0.56f, 0f)
                    .scale(pxScale, -pxScale, pxScale)
                    .rotateX(8f)
                    .rotateY(yawDeg)
                    .translate(0f, -12f, 0f);
            PixelTex skin = cachedLauncherSkin != null ? cachedLauncherSkin : defaultSteveSkin();
            boolean slim = cachedLauncherSkin != null ? LauncherSkinCapeManager.isSlimModel() : slimFallback;
            EmoteState.EmotePose ep = EmoteState.sampleEmotePreview(emoteId, now);
            Pose pose = buildPose(t, false, 0f, 0f, true, ep);
            renderPlayerRig(slot, root, skin, null, slim, pose, t, false, false);
            slot.flush();
            slot.lastRenderMs = now;
        }
        int drawSize = Math.max(24, Math.round(scale * 2.4f));
        drawSlot(ctx, slot, centerX, centerY, drawSize, drawSize);
    }

    // -------------------------------------------------------------------------
    // Player Rig + Cosmetics + Cape
    // -------------------------------------------------------------------------

    private static final class Pose {
        float headYaw, headPitch, headRoll;
        float bodyYaw, bodyPitch, bodyRoll;
        float rArmPitch, rArmYaw, rArmRoll;
        float lArmPitch, lArmYaw, lArmRoll;
        float rLegPitch, rLegRoll, lLegPitch, lLegRoll;
        float dy;
    }

    private static Pose buildPose(float t, boolean walking, float relX, float relY, boolean fixedYaw, EmoteState.EmotePose ep) {
        Pose p = new Pose();
        if (walking) {
            float s = (float) Math.sin(t * 6.8f) * 0.65f;
            p.bodyPitch = 0.06f;
            p.rArmPitch = -s * 0.85f; p.rArmRoll = 0.06f;
            p.lArmPitch = s * 0.85f;  p.lArmRoll = -0.06f;
            p.rLegPitch = s; p.lLegPitch = -s;
        } else {
            p.headYaw = fixedYaw ? 0f : (relX * 0.35f);
            p.headPitch = fixedYaw ? 0f : (relY * 0.22f);
            float swing = (float) Math.sin(t * 1.6f) * 0.06f;
            p.rArmPitch = swing; p.lArmPitch = -swing;
            p.rArmRoll = 0.05f;  p.lArmRoll = -0.05f;
        }
        if (ep != null && ep.weight() > 0.001f) {
            float w = ep.weight();
            p.headPitch = EmoteState.lerp(p.headPitch, ep.headPitch(), w);
            p.headYaw = EmoteState.lerp(p.headYaw, ep.headYaw(), w);
            p.headRoll = EmoteState.lerp(p.headRoll, ep.headRoll(), w);
            p.bodyPitch = EmoteState.lerp(p.bodyPitch, ep.bodyPitch(), w);
            p.bodyYaw = EmoteState.lerp(p.bodyYaw, ep.bodyYaw(), w);
            p.bodyRoll = EmoteState.lerp(p.bodyRoll, ep.bodyRoll(), w);
            p.rArmPitch = EmoteState.lerp(p.rArmPitch, ep.rArmPitch(), w);
            p.rArmYaw = EmoteState.lerp(p.rArmYaw, ep.rArmYaw(), w);
            p.rArmRoll = EmoteState.lerp(p.rArmRoll, ep.rArmRoll(), w);
            p.lArmPitch = EmoteState.lerp(p.lArmPitch, ep.lArmPitch(), w);
            p.lArmYaw = EmoteState.lerp(p.lArmYaw, ep.lArmYaw(), w);
            p.lArmRoll = EmoteState.lerp(p.lArmRoll, ep.lArmRoll(), w);
            p.rLegPitch = EmoteState.lerp(p.rLegPitch, ep.rLegPitch(), w);
            p.rLegRoll = EmoteState.lerp(p.rLegRoll, ep.rLegRoll(), w);
            p.lLegPitch = EmoteState.lerp(p.lLegPitch, ep.lLegPitch(), w);
            p.lLegRoll = EmoteState.lerp(p.lLegRoll, ep.lLegRoll(), w);
            p.dy = ep.bodyOffsetY() * w;
        }
        return p;
    }

    private static void renderPlayerRig(CachedSlot slot, Mat4 root, PixelTex skin, PixelTex cape,
                                        boolean slim, Pose p, float t, boolean walking, boolean withCosmetics) {
        final float rad = 57.2957795f;
        float armW = slim ? 3f : 4f;
        float armOx = slim ? -1f : -2f;

        // Player local Y runs +24 (head top) down to 0 (feet bottom) — wait: in our root scale +Y is UP!
        // So head sits around Y=24..32, body Y=12..24, legs Y=0..12.
        Mat4 headM = root.copy().translate(0f, 24f - p.dy, 0f)
                .rotateY(-p.headYaw * rad).rotateX(-p.headPitch * rad).rotateZ(p.headRoll * rad);
        Mat4 bodyM = root.copy().translate(0f, 24f - p.dy, 0f)
                .rotateY(-p.bodyYaw * rad).rotateX(-p.bodyPitch * rad).rotateZ(p.bodyRoll * rad);
        Mat4 rArmM = root.copy().translate(-(4f + armW * 0.5f), 22f - p.dy, 0f)
                .rotateY(-p.rArmYaw * rad).rotateX(-p.rArmPitch * rad).rotateZ(-p.rArmRoll * rad);
        Mat4 lArmM = root.copy().translate(4f + armW * 0.5f, 22f - p.dy, 0f)
                .rotateY(-p.lArmYaw * rad).rotateX(-p.lArmPitch * rad).rotateZ(-p.lArmRoll * rad);
        Mat4 rLegM = root.copy().translate(-2f, 12f - p.dy, 0f)
                .rotateX(-p.rLegPitch * rad).rotateZ(-p.rLegRoll * rad);
        Mat4 lLegM = root.copy().translate(2f, 12f - p.dy, 0f)
                .rotateX(-p.lLegPitch * rad).rotateZ(-p.lLegRoll * rad);

        // Inner skin cubes (standard Minecraft 64x64 UV layout)
        drawSkinBox(slot, headM, skin, -4, 0, -4, 8, 8, 8, 0, 0, 0);
        drawSkinBox(slot, bodyM, skin, -4, -12, -2, 8, 12, 4, 16, 16, 0);
        drawSkinBox(slot, rArmM, skin, armOx, -10, -2, armW, 12, 4, 40, 16, 0);
        drawSkinBox(slot, lArmM, skin, -armW - armOx, -10, -2, armW, 12, 4, 32, 48, 0);
        drawSkinBox(slot, rLegM, skin, -2, -12, -2, 4, 12, 4, 0, 16, 0);
        drawSkinBox(slot, lLegM, skin, -2, -12, -2, 4, 12, 4, 16, 48, 0);

        // Outer layers (hat, jacket, sleeves, pants) slightly inflated — NO double offsets!
        if (skin.h >= 64) {
            drawSkinBox(slot, headM, skin, -4.45f, -0.45f, -4.45f, 8.9f, 8.9f, 8.9f, 32, 0, 0);
            drawSkinBox(slot, bodyM, skin, -4.25f, -12.25f, -2.25f, 8.5f, 12.5f, 4.5f, 16, 32, 0);
            drawSkinBox(slot, rArmM, skin, armOx - 0.25f, -10.25f, -2.25f, armW + 0.5f, 12.5f, 4.5f, 40, 32, 0);
            drawSkinBox(slot, lArmM, skin, -armW - armOx - 0.25f, -10.25f, -2.25f, armW + 0.5f, 12.5f, 4.5f, 48, 48, 0);
            drawSkinBox(slot, rLegM, skin, -2.25f, -12.25f, -2.25f, 4.5f, 12.5f, 4.5f, 0, 32, 0);
            drawSkinBox(slot, lLegM, skin, -2.25f, -12.25f, -2.25f, 4.5f, 12.5f, 4.5f, 0, 48, 0);
        }

        // Swaying Launcher Cape (unless a 3D cape cosmetic is equipped)
        if (cape != null && AbyssCosmeticsFeatureRenderer.ACTIVE_EQUIPPED.get("cape") == null) {
            float sway = walking ? (26f + (float) Math.sin(t * 8f) * 9f) : (9f + (float) Math.sin(t * 1.9f) * 3.5f);
            Mat4 capeM = bodyM.copy().translate(0f, 0f, -2.2f).rotateX(-sway);
            drawBox(slot, capeM, cape, -5, -16, -1, 10, 16, 1, 1, 1, 10, 16, 0xFFFFFFFF);
        }

        // Equipped 3D .geo.json cosmetics attached to player bones!
        if (withCosmetics) {
            for (var entry : AbyssCosmeticsFeatureRenderer.ACTIVE_EQUIPPED.entrySet()) {
                String cosId = entry.getValue();
                if (cosId == null || cosId.isBlank()) continue;
                var def = CosmeticsCatalog.findById(cosId);
                var loaded = AbyssCosmeticsFeatureRenderer.getLoadedModel(cosId);
                PixelTex ctex = loadCosmeticTexture(cosId);
                if (def == null || loaded == null || ctex == null) continue;
                Mat4 attach = "head".equals(def.attachment()) ? headM : bodyM;
                // Convert Bedrock Y-down coordinates to our Y-up rig space cleanly
                Mat4 cm = attach.copy().scale(1f, -1f, -1f);
                if ("head".equals(def.attachment())) cm = cm.translate(0f, 0f, 0f);
                var cc = AbyssCosmeticsFeatureRenderer.customizationFor(cosId);
                renderGeoCosmetic(slot, cm, loaded, ctex,
                        Math.max(1, loaded.geometry().textureWidth()),
                        Math.max(1, loaded.geometry().textureHeight()),
                        t, resolveTintColor(cc));
            }
        }
    }

    private static int resolveTintColor(CosmeticCustomization cc) {
        if (cc == null || cc.tintId() == null || cc.tintId().isBlank()) return 0xFFFFFFFF;
        CosmeticsCatalog.ColorVariant cv = CosmeticsCatalog.findTint(cc.tintId());
        return cv != null ? cv.primaryArgb() : 0xFFFFFFFF;
    }

    private static void renderGeoCosmetic(CachedSlot slot, Mat4 base, LoadedCosmetic loaded, PixelTex tex,
                                          int tw, int th, float t, int tint) {
        String animName = loaded.animations().containsKey("idle") ? "idle"
                : loaded.animations().keySet().stream().findFirst().orElse(null);
        var clip = animName != null ? loaded.animations().get(animName) : null;
        for (BoneDef bone : loaded.geometry().bones()) {
            Mat4 bm = base.copy();
            Vec3 animRot = Vec3.ZERO;
            Vec3 animPos = Vec3.ZERO;
            if (clip != null) {
                BoneAnim ba = clip.bones().get(bone.name());
                if (ba != null) {
                    animRot = ba.sampleRotation(t, clip.lengthSec(), clip.loop());
                    animPos = ba.samplePosition(t, clip.lengthSec(), clip.loop());
                }
            }
            bm = bm.translate(bone.pivot().x() + animPos.x(), bone.pivot().y() + animPos.y(), bone.pivot().z() + animPos.z());
            bm = bm.rotateZ(bone.rotationDeg().z() + animRot.z())
                   .rotateY(bone.rotationDeg().y() + animRot.y())
                   .rotateX(bone.rotationDeg().x() + animRot.x());
            bm = bm.translate(-bone.pivot().x(), -bone.pivot().y(), -bone.pivot().z());

            for (CubeDef cube : bone.cubes()) {
                Mat4 cm = bm.copy();
                if (cube.rotationDeg().x() != 0f || cube.rotationDeg().y() != 0f || cube.rotationDeg().z() != 0f) {
                    cm = cm.translate(cube.pivot().x(), cube.pivot().y(), cube.pivot().z())
                           .rotateZ(cube.rotationDeg().z())
                           .rotateY(cube.rotationDeg().y())
                           .rotateX(cube.rotationDeg().x())
                           .translate(-cube.pivot().x(), -cube.pivot().y(), -cube.pivot().z());
                }
                float inf = cube.inflate();
                float x1 = cube.origin().x() - inf, y1 = cube.origin().y() - inf, z1 = cube.origin().z() - inf;
                float w = cube.size().x() + inf * 2f, h = cube.size().y() + inf * 2f, d = cube.size().z() + inf * 2f;
                drawFaceIfPresent(slot, cm, tex, cube.north(), x1, y1, z1, x1 + w, y1, z1, x1 + w, y1 + h, z1, x1, y1 + h, z1, 0.96f, tint);
                drawFaceIfPresent(slot, cm, tex, cube.south(), x1 + w, y1, z1 + d, x1, y1, z1 + d, x1, y1 + h, z1 + d, x1 + w, y1 + h, z1 + d, 0.86f, tint);
                drawFaceIfPresent(slot, cm, tex, cube.east(), x1 + w, y1, z1, x1 + w, y1, z1 + d, x1 + w, y1 + h, z1 + d, x1 + w, y1 + h, z1, 0.82f, tint);
                drawFaceIfPresent(slot, cm, tex, cube.west(), x1, y1, z1 + d, x1, y1, z1, x1, y1 + h, z1, x1, y1 + h, z1 + d, 0.88f, tint);
                drawFaceIfPresent(slot, cm, tex, cube.up(), x1, y1 + h, z1, x1 + w, y1 + h, z1, x1 + w, y1 + h, z1 + d, x1, y1 + h, z1 + d, 1.0f, tint);
                drawFaceIfPresent(slot, cm, tex, cube.down(), x1, y1, z1 + d, x1 + w, y1, z1 + d, x1 + w, y1, z1, x1, y1, z1, 0.72f, tint);
            }
        }
    }

    private static void drawFaceIfPresent(CachedSlot slot, Mat4 m, PixelTex tex, FaceUv uv,
                                          float x1, float y1, float z1, float x2, float y2, float z2,
                                          float x3, float y3, float z3, float x4, float y4, float z4,
                                          float shade, int tint) {
        if (uv == null) return;
        float u1 = uv.u(), v1 = uv.v(), u2 = uv.u() + uv.uw(), v2 = uv.v() + uv.vh();
        drawQuad(slot, m, tex, x1, y1, z1, x2, y2, z2, x3, y3, z3, x4, y4, z4, u1, v1, u2, v2, shade, tint);
    }

    private static void drawElementFace(CachedSlot slot, Mat4 m, PixelTex tex,
                                        PackCosmeticData.PackElement el, PackCosmeticData.PackFace face,
                                        float u1, float v1, float u2, float v2) {
        float x1 = el.x1(), y1 = el.y1(), z1 = el.z1(), x2 = el.x2(), y2 = el.y2(), z2 = el.z2();
        switch (face.faceName()) {
            case "north" -> drawQuad(slot, m, tex, x2, y2, z1, x1, y2, z1, x1, y1, z1, x2, y1, z1, u1, v1, u2, v2, 0.96f, 0xFFFFFFFF);
            case "south" -> drawQuad(slot, m, tex, x1, y2, z2, x2, y2, z2, x2, y1, z2, x1, y1, z2, u1, v1, u2, v2, 0.88f, 0xFFFFFFFF);
            case "east"  -> drawQuad(slot, m, tex, x2, y2, z2, x2, y2, z1, x2, y1, z1, x2, y1, z2, u1, v1, u2, v2, 0.84f, 0xFFFFFFFF);
            case "west"  -> drawQuad(slot, m, tex, x1, y2, z1, x1, y2, z2, x1, y1, z2, x1, y1, z1, u1, v1, u2, v2, 0.84f, 0xFFFFFFFF);
            case "up"    -> drawQuad(slot, m, tex, x1, y2, z1, x2, y2, z1, x2, y2, z2, x1, y2, z2, u1, v1, u2, v2, 1.00f, 0xFFFFFFFF);
            case "down"  -> drawQuad(slot, m, tex, x1, y1, z2, x2, y1, z2, x2, y1, z1, x1, y1, z1, u1, v1, u2, v2, 0.72f, 0xFFFFFFFF);
            default -> {}
        }
    }

    private static void drawSkinBox(CachedSlot slot, Mat4 m, PixelTex tex,
                                    float x, float y, float z, float w, float h, float d,
                                    float u, float v, int pad) {
        // Standard Mojang box unwrap: front/south faces +Z towards viewer
        drawBoxFace(slot, m, tex, x, y + h, z + d, x + w, y + h, z + d, x + w, y, z + d, x, y, z + d, u + d, v + d, u + d + w, v + d + h, 0.98f);
        drawBoxFace(slot, m, tex, x + w, y + h, z, x, y + h, z, x, y, z, x + w, y, z, u + d * 2 + w, v + d, u + d * 2 + w * 2, v + d + h, 0.84f);
        drawBoxFace(slot, m, tex, x + w, y + h, z + d, x + w, y + h, z, x + w, y, z, x + w, y, z + d, u + d + w, v + d, u + d * 2 + w, v + d + h, 0.86f);
        drawBoxFace(slot, m, tex, x, y + h, z, x, y + h, z + d, x, y, z + d, x, y, z, u, v + d, u + d, v + d + h, 0.86f);
        drawBoxFace(slot, m, tex, x, y + h, z, x + w, y + h, z, x + w, y + h, z + d, x, y + h, z + d, u + d, v, u + d + w, v + d, 1.00f);
        drawBoxFace(slot, m, tex, x, y, z + d, x + w, y, z + d, x + w, y, z, x, y, z, u + d + w, v, u + d + w * 2, v + d, 0.72f);
    }

    private static void drawBoxFace(CachedSlot slot, Mat4 m, PixelTex tex,
                                    float x1, float y1, float z1, float x2, float y2, float z2,
                                    float x3, float y3, float z3, float x4, float y4, float z4,
                                    float u1, float v1, float u2, float v2, float shade) {
        drawQuad(slot, m, tex, x1, y1, z1, x2, y2, z2, x3, y3, z3, x4, y4, z4, u1, v1, u2, v2, shade, 0xFFFFFFFF);
    }

    private static void drawBox(CachedSlot slot, Mat4 m, PixelTex tex,
                                float x, float y, float z, float w, float h, float d,
                                float u, float v, float uw, float vh, int tint) {
        drawQuad(slot, m, tex, x, y + h, z + d, x + w, y + h, z + d, x + w, y, z + d, x, y, z + d, u, v, u + uw, v + vh, 0.96f, tint);
        drawQuad(slot, m, tex, x + w, y + h, z, x, y + h, z, x, y, z, x + w, y, z, u, v, u + uw, v + vh, 0.85f, tint);
        drawQuad(slot, m, tex, x + w, y + h, z + d, x + w, y + h, z, x + w, y, z, x + w, y, z + d, u, v, u + uw, v + vh, 0.82f, tint);
        drawQuad(slot, m, tex, x, y + h, z, x, y + h, z + d, x, y, z + d, x, y, z, u, v, u + uw, v + vh, 0.86f, tint);
        drawQuad(slot, m, tex, x, y + h, z, x + w, y + h, z, x + w, y + h, z + d, x, y + h, z + d, u, v, u + uw, v + vh, 1.0f, tint);
        drawQuad(slot, m, tex, x, y, z + d, x + w, y, z + d, x + w, y, z, x, y, z, u, v, u + uw, v + vh, 0.72f, tint);
    }

    private static void drawQuad(CachedSlot slot, Mat4 m, PixelTex tex,
                                 float x1, float y1, float z1, float x2, float y2, float z2,
                                 float x3, float y3, float z3, float x4, float y4, float z4,
                                 float u1, float v1, float u2, float v2, float shade, int tint) {
        float ax = m.tx(x1, y1, z1), ay = m.ty(x1, y1, z1), az = m.tz(x1, y1, z1);
        float bx = m.tx(x2, y2, z2), by = m.ty(x2, y2, z2), bz = m.tz(x2, y2, z2);
        float cx = m.tx(x3, y3, z3), cy = m.ty(x3, y3, z3), cz = m.tz(x3, y3, z3);
        float dx = m.tx(x4, y4, z4), dy = m.ty(x4, y4, z4), dz = m.tz(x4, y4, z4);
        rasterTri(slot, tex, ax, ay, az, u1, v1, bx, by, bz, u2, v1, cx, cy, cz, u2, v2, shade, tint);
        rasterTri(slot, tex, ax, ay, az, u1, v1, cx, cy, cz, u2, v2, dx, dy, dz, u1, v2, shade, tint);
    }

    private static void rasterTri(CachedSlot slot, PixelTex tex,
                                  float x0, float y0, float z0, float u0, float v0,
                                  float x1, float y1, float z1, float u1, float v1,
                                  float x2, float y2, float z2, float u2, float v2,
                                  float shade, int tint) {
        int minX = Math.max(0, (int) Math.floor(Math.min(x0, Math.min(x1, x2))));
        int maxX = Math.min(slot.w - 1, (int) Math.ceil(Math.max(x0, Math.max(x1, x2))));
        int minY = Math.max(0, (int) Math.floor(Math.min(y0, Math.min(y1, y2))));
        int maxY = Math.min(slot.h - 1, (int) Math.ceil(Math.max(y0, Math.max(y1, y2))));
        float denom = (y1 - y2) * (x0 - x2) + (x2 - x1) * (y0 - y2);
        if (Math.abs(denom) < 0.0001f) return;
        float inv = 1.0f / denom;
        float tr = ((tint >>> 16) & 0xFF) / 255f;
        float tg = ((tint >>> 8) & 0xFF) / 255f;
        float tb = (tint & 0xFF) / 255f;

        for (int py = minY; py <= maxY; py++) {
            float fy = py + 0.5f;
            int row = py * slot.w;
            for (int px = minX; px <= maxX; px++) {
                float fx = px + 0.5f;
                float w0 = ((y1 - y2) * (fx - x2) + (x2 - x1) * (fy - y2)) * inv;
                float w1 = ((y2 - y0) * (fx - x2) + (x0 - x2) * (fy - y2)) * inv;
                float w2 = 1.0f - w0 - w1;
                if (w0 < -0.001f || w1 < -0.001f || w2 < -0.001f) continue;
                float z = w0 * z0 + w1 * z1 + w2 * z2;
                int idx = row + px;
                if (z <= slot.zbuf[idx]) continue;
                float u = w0 * u0 + w1 * u1 + w2 * u2;
                float v = w0 * v0 + w1 * v1 + w2 * v2;
                int c = tex.sample(u, v);
                int a = (c >>> 24) & 0xFF;
                if (a < 16) continue;
                int r = Math.min(255, Math.round(((c >>> 16) & 0xFF) * shade * tr));
                int g = Math.min(255, Math.round(((c >>> 8) & 0xFF) * shade * tg));
                int b = Math.min(255, Math.round((c & 0xFF) * shade * tb));
                slot.zbuf[idx] = z;
                slot.pixels[idx] = (a << 24) | (r << 16) | (g << 8) | b;
            }
        }
    }

    // -------------------------------------------------------------------------
    // Texture Loading (NativeImage — ZERO AWT, Android-safe!)
    // -------------------------------------------------------------------------

    private static PixelTex solidTex(int argb) {
        return new PixelTex(1, 1, new int[]{argb});
    }

    private static PixelTex loadCosmeticTexture(String id) {
        String key = "cos:" + id;
        PixelTex cached = RAW_TEX_CACHE.get(key);
        if (cached != null) return cached;
        return loadFromClasspath(key, "/assets/abyss/textures/cosmetics/" + id + ".png");
    }

    private static PixelTex loadPackTexture(String relPath) {
        if (relPath == null || relPath.isBlank()) return null;
        String clean = relPath.startsWith("/") ? relPath.substring(1) : relPath;
        if (!clean.endsWith(".png")) clean += ".png";
        String key = "pack:" + clean;
        PixelTex cached = RAW_TEX_CACHE.get(key);
        if (cached != null) return cached;
        PixelTex loaded = loadFromClasspath(key, "/assets/abyss_packs/textures/" + clean);
        return loaded != null ? loaded : loadFromClasspath(key, "/assets/abyss_packs/" + clean);
    }

    private static PixelTex loadFromClasspath(String cacheKey, String path) {
        try (InputStream in = Software3DPreview.class.getResourceAsStream(path)) {
            if (in == null) return null;
            return decodeNativeImage(cacheKey, in);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static PixelTex decodeNativeImage(String cacheKey, InputStream in) {
        try (NativeImage img = NativeImage.read(in)) {
            int w = img.getWidth(), h = img.getHeight();
            int[] arr = new int[w * h];
            for (int y = 0; y < h; y++) {
                int row = y * w;
                for (int x = 0; x < w; x++) arr[row + x] = img.getColorArgb(x, y);
            }
            PixelTex pt = new PixelTex(w, h, arr);
            if (cacheKey != null) RAW_TEX_CACHE.put(cacheKey, pt);
            return pt;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static void refreshLauncherTextures() {
        long now = System.currentTimeMillis();
        if (now - lastSkinCheckMs < 1200L) return;
        lastSkinCheckMs = now;
        try {
            Path gameDir = FabricLoader.getInstance().getGameDir();
            byte[] skinBytes = LauncherWardrobeState.readValidatedSkinBytes(LauncherWardrobeState.skinFile(gameDir));
            if (skinBytes != null) {
                String hash = LauncherWardrobeState.sha256Hex(skinBytes);
                if (!hash.equals(lastSkinHash)) {
                    lastSkinHash = hash;
                    cachedLauncherSkin = decodeNativeImage(null, new ByteArrayInputStream(skinBytes));
                }
            } else {
                lastSkinHash = "";
                cachedLauncherSkin = null;
            }
            byte[] capeBytes = LauncherWardrobeState.readValidatedCapeBytes(LauncherWardrobeState.capeFile(gameDir));
            if (capeBytes != null) {
                String hash = LauncherWardrobeState.sha256Hex(capeBytes);
                if (!hash.equals(lastCapeHash)) {
                    lastCapeHash = hash;
                    cachedLauncherCape = decodeNativeImage(null, new ByteArrayInputStream(capeBytes));
                }
            } else {
                lastCapeHash = "";
                cachedLauncherCape = null;
            }
        } catch (RuntimeException ignored) {}
    }

    private static PixelTex defaultSteveSkin() {
        PixelTex cached = RAW_TEX_CACHE.get("_default_steve");
        if (cached != null) return cached;
        int w = 64, h = 64;
        int[] p = new int[w * h];
        // Clean default Steve palette (head skin, hair, teal shirt, indigo pants)
        fillRect(p, w, 0, 0, 32, 16, 0xFFB88868);
        fillRect(p, w, 8, 0, 8, 8, 0xFF3E2B1E);
        fillRect(p, w, 8, 8, 8, 2, 0xFF3E2B1E);
        fillRect(p, w, 9, 12, 2, 1, 0xFF3B2C52); // eyes
        fillRect(p, w, 13, 12, 2, 1, 0xFF3B2C52);
        fillRect(p, w, 16, 16, 24, 16, 0xFF00999E); // torso
        fillRect(p, w, 40, 16, 16, 16, 0xFF008B90); // right arm
        fillRect(p, w, 40, 22, 16, 10, 0xFFB88868);
        fillRect(p, w, 32, 48, 16, 16, 0xFF008B90); // left arm
        fillRect(p, w, 32, 54, 16, 10, 0xFFB88868);
        fillRect(p, w, 0, 16, 16, 16, 0xFF3E3B75); // right leg
        fillRect(p, w, 16, 48, 16, 16, 0xFF3E3B75); // left leg
        PixelTex pt = new PixelTex(w, h, p);
        RAW_TEX_CACHE.put("_default_steve", pt);
        return pt;
    }

    private static void fillRect(int[] buf, int stride, int x0, int y0, int rw, int rh, int argb) {
        for (int y = y0; y < y0 + rh && y < 64; y++) {
            int row = y * stride;
            for (int x = x0; x < x0 + rw && x < 64; x++) buf[row + x] = argb;
        }
    }

    // Minimal 4x4 affine matrix helper
    private static final class Mat4 {
        final float[] m = new float[16];
        static Mat4 identity() {
            Mat4 r = new Mat4();
            r.m[0] = r.m[5] = r.m[10] = r.m[15] = 1f;
            return r;
        }
        Mat4 copy() { Mat4 r = new Mat4(); System.arraycopy(m, 0, r.m, 0, 16); return r; }
        Mat4 mul(Mat4 b) {
            Mat4 r = new Mat4();
            for (int row = 0; row < 4; row++) {
                for (int col = 0; col < 4; col++) {
                    r.m[row * 4 + col] =
                            m[row * 4] * b.m[col]
                          + m[row * 4 + 1] * b.m[4 + col]
                          + m[row * 4 + 2] * b.m[8 + col]
                          + m[row * 4 + 3] * b.m[12 + col];
                }
            }
            return r;
        }
        Mat4 translate(float x, float y, float z) {
            Mat4 t = identity(); t.m[3] = x; t.m[7] = y; t.m[11] = z; return mul(t);
        }
        Mat4 scale(float x, float y, float z) {
            Mat4 s = identity(); s.m[0] = x; s.m[5] = y; s.m[10] = z; return mul(s);
        }
        Mat4 rotateX(float deg) {
            if (deg == 0f) return this;
            float r = (float) Math.toRadians(deg), c = (float) Math.cos(r), s = (float) Math.sin(r);
            Mat4 rx = identity(); rx.m[5] = c; rx.m[6] = -s; rx.m[9] = s; rx.m[10] = c; return mul(rx);
        }
        Mat4 rotateY(float deg) {
            if (deg == 0f) return this;
            float r = (float) Math.toRadians(deg), c = (float) Math.cos(r), s = (float) Math.sin(r);
            Mat4 ry = identity(); ry.m[0] = c; ry.m[2] = s; ry.m[8] = -s; ry.m[10] = c; return mul(ry);
        }
        Mat4 rotateZ(float deg) {
            if (deg == 0f) return this;
            float r = (float) Math.toRadians(deg), c = (float) Math.cos(r), s = (float) Math.sin(r);
            Mat4 rz = identity(); rz.m[0] = c; rz.m[1] = -s; rz.m[4] = s; rz.m[5] = c; return mul(rz);
        }
        float tx(float x, float y, float z) { return m[0] * x + m[1] * y + m[2] * z + m[3]; }
        float ty(float x, float y, float z) { return m[4] * x + m[5] * y + m[6] * z + m[7]; }
        float tz(float x, float y, float z) { return m[8] * x + m[9] * y + m[10] * z + m[11]; }
    }
}
