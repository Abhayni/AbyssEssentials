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
import com.abysslauncher.essentials.cosmetics.PetMotionController;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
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
 * Fixes vs v0.8.0:
 * - Scales Blockbench .geo.json UVs by (tex.w / geo.textureWidth, tex.h / geo.textureHeight)
 *   (all 117 cosmetics use 128x128 UVs on 512x512 4-quadrant atlases!).
 * - Fixes upside-down cosmetic cards (Bedrock Y-down space uses +Y scale and -Z scale).
 * - Fixes swapped up/down faces on .geo.json cubes (in Bedrock Y-down, up=y1, down=y1+h).
 * - Fixes skin outer-layer UV bleed (separates inflated box size from exact integer UV size).
 * - Adds UV rect clamping (prevents floorMod edge wrapping across neighboring skin/atlas regions).
 * - Adds true src-over alpha blending with opaque-first two-pass rendering (fixes solid grey/opaque
 *   translucent hat/glasses/mask layers and prevents mannequin silhouette from punching Z-buffer holes).
 * - Fixes 110/117 cosmetic PNGs with baked checkerboard alpha (65..175) on cutout cosmetics:
 *   matches real GPU RenderLayers.entityCutoutNoCull (a>=26 => opaque 255 + full Z-buffer write)
 *   so overlapping wing feathers, pets, crowns, and masks never smear back faces over front faces.
 * - Area-average box-filters 512x512 / 1024x1024 cosmetic atlases to 128x128 on load (zero Moire
 *   diagonal-stripe static, 16x-64x lower RAM on Android, alpha-weighted RGB to avoid dark halos).
 * - Renders at 2x supersampling (SSAA) via a single shared scratch buffer (~688 KB total) and
 *   premultiplied-alpha-safe 2x2 box downscale to final NativeImage resolution.
 * - Scales skin UVs for HD skins (128x128 / 256x256) and legacy 64x32 skins, and HD capes.
 */
public final class Software3DPreview {
    // Native crisp resolution with SSAA=1 (zero 2x2 box-filter blur!) — same 256x336 scratch RAM, 4x sharper pixels.
    private static final int SSAA = 1;
    private static final int CARD_RES = 128;
    private static final int PLAYER_W = 256;
    private static final int PLAYER_H = 336;
    private static final int EMOTE_RES = 128;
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

    // Single reusable scratch surface (max 256x336 => ~688 KB total across ALL slots)
    private static float[] ssaaZbuf = new float[PLAYER_W * SSAA * PLAYER_H * SSAA];
    private static int[] ssaaPixels = new int[PLAYER_W * SSAA * PLAYER_H * SSAA];

    private static volatile long lastSkinCheckMs;
    private static volatile LauncherWardrobeState.SnapshotFingerprint lastWardrobeFp =
            LauncherWardrobeState.SnapshotFingerprint.EMPTY;
    private static volatile String lastSkinHash = "";
    private static volatile PixelTex cachedLauncherSkin;
    private static volatile boolean cachedSkinSlim;
    private static volatile String lastCapeHash = "";
    private static volatile PixelTex cachedLauncherCape;

    private Software3DPreview() {}

    private record PixelTex(int w, int h, int[] argb) {
        int sampleClamped(float uPx, float vPx, int minU, int minV, int maxU, int maxV) {
            int ix = (int) Math.floor(uPx);
            int iy = (int) Math.floor(vPx);
            if (ix < minU) ix = minU;
            else if (ix > maxU) ix = maxU;
            if (iy < minV) iy = minV;
            else if (iy > maxV) iy = maxV;
            if (ix < 0) ix = 0;
            else if (ix >= w) ix = w - 1;
            if (iy < 0) iy = 0;
            else if (iy >= h) iy = h - 1;
            return argb[iy * w + ix];
        }
    }

    private static final class RenderTarget {
        final int w, h;
        final float[] zbuf;
        final int[] pixels;

        RenderTarget(int w, int h, float[] zbuf, int[] pixels) {
            this.w = w;
            this.h = h;
            this.zbuf = zbuf;
            this.pixels = pixels;
        }

        void clear() {
            int n = w * h;
            Arrays.fill(zbuf, 0, n, Float.NEGATIVE_INFINITY);
            Arrays.fill(pixels, 0, n, 0);
        }
    }

    private static RenderTarget beginSsaa(int outW, int outH) {
        int sw = outW * SSAA;
        int sh = outH * SSAA;
        int needed = sw * sh;
        if (ssaaZbuf.length < needed) {
            ssaaZbuf = new float[needed];
            ssaaPixels = new int[needed];
        }
        RenderTarget rt = new RenderTarget(sw, sh, ssaaZbuf, ssaaPixels);
        rt.clear();
        return rt;
    }

    private static final class CachedSlot {
        final Identifier id;
        final int w, h;
        final NativeImage image;
        final NativeImageBackedTexture texture;
        long lastRenderMs;
        String key;

        CachedSlot(Identifier id, int w, int h) {
            this.id = id;
            this.w = w;
            this.h = h;
            this.image = new NativeImage(w, h, true);
            this.texture = new NativeImageBackedTexture(() -> "abyss_sw3d", this.image);
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc != null && mc.getTextureManager() != null) {
                mc.getTextureManager().registerTexture(id, texture);
            }
        }

        /** Direct crisp pixel copy into NativeImage (SSAA=1 avoids blurry 2x2 averaging on Minecraft skins!). */
        void flushFromSsaa(RenderTarget rt) {
            int[] sp = rt.pixels;
            if (SSAA == 1 && rt.w == w && rt.h == h) {
                for (int y = 0; y < h; y++) {
                    int row = y * w;
                    for (int x = 0; x < w; x++) {
                        image.setColorArgb(x, y, sp[row + x]);
                    }
                }
                texture.upload();
                return;
            }
            int sw = rt.w;
            for (int y = 0; y < h; y++) {
                int sy0 = y * SSAA;
                for (int x = 0; x < w; x++) {
                    int sx0 = x * SSAA;
                    int sumA = 0, sumR = 0, sumG = 0, sumB = 0;
                    for (int dy = 0; dy < SSAA; dy++) {
                        int row = (sy0 + dy) * sw;
                        for (int dx = 0; dx < SSAA; dx++) {
                            int c = sp[row + sx0 + dx];
                            int a = (c >>> 24) & 0xFF;
                            if (a > 0) {
                                sumA += a;
                                sumR += ((c >>> 16) & 0xFF) * a;
                                sumG += ((c >>> 8) & 0xFF) * a;
                                sumB += (c & 0xFF) * a;
                            }
                        }
                    }
                    int argb;
                    if (sumA == 0) {
                        argb = 0;
                    } else {
                        int outA = sumA / (SSAA * SSAA);
                        int outR = Math.min(255, sumR / sumA);
                        int outG = Math.min(255, sumG / sumA);
                        int outB = Math.min(255, sumB / sumA);
                        argb = (outA << 24) | (outR << 16) | (outG << 8) | outB;
                    }
                    image.setColorArgb(x, y, argb);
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
        lastWardrobeFp = LauncherWardrobeState.SnapshotFingerprint.EMPTY;
        lastSkinCheckMs = 0L;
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
        String tintId = cc != null && cc.tintId() != null ? cc.tintId() : "";
        String matMode = cc != null && cc.materialVariant() != null ? cc.materialVariant() : "";
        String frameKey = def.id() + "|" + Math.round(yawDeg) + "|" + tintId + "|" + matMode;
        if (now - slot.lastRenderMs >= CARD_REFRESH_MS || !frameKey.equals(slot.key)) {
            RenderTarget rt = beginSsaa(CARD_RES, CARD_RES);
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
            if (minX > maxX) {
                minX = -4f; maxX = 4f; minY = -4f; maxY = 4f; minZ = -4f; maxZ = 4f;
            }
            float midX = (minX + maxX) * 0.5f;
            float midY = (minY + maxY) * 0.5f;
            float midZ = (minZ + maxZ) * 0.5f;
            float span = Math.max(6.5f, Math.max(maxX - minX, Math.max(maxY - minY, maxZ - minZ)));
            float pxScale = (rt.w * 0.72f) / span;
            float t = (now % 100_000L) / 1000.0f;
            // Bedrock .geo.json is Y-DOWN with front facing -Z.
            // Scaling (pxScale, +pxScale, -pxScale) keeps top UP on screen and front (-Z) closest (+Z depth)!
            float baseYaw = ("wings".equals(def.slot()) || "back".equals(def.slot()) || "cape".equals(def.slot())) ? 162f : 24f;

            Mat4 view = Mat4.identity()
                    .translate(rt.w * 0.5f, rt.h * 0.5f, 0f)
                    .scale(pxScale, pxScale, -pxScale)
                    .rotateX(-14f)
                    .rotateY(baseYaw + yawDeg)
                    .translate(-midX, -midY, -midZ);

            // Subtle mannequin silhouette drawn WITHOUT writing Z-buffer so it never clips cosmetics
            boolean showMannequin = !"pets".equals(def.slot()) && !"companion".equals(def.slot());
            if (showMannequin) {
                PixelTex sil = solidTex(0x3E3B4352);
                drawBox(rt, view, sil, -4, 0, -2, 8, 12, 4, 0, 0, 1, 1, 0xFFFFFFFF, true, false);
                drawBox(rt, view, sil, -4, -8, -4, 8, 8, 8, 0, 0, 1, 1, 0xFFFFFFFF, true, false);
            }

            int tint = resolveTintColor(def, cc);
            int tw = Math.max(1, loaded.geometry().textureWidth());
            int th = Math.max(1, loaded.geometry().textureHeight());
            float shadeScale = resolveShadeScale(cc);
            boolean translucent = def.translucent() || loaded.material().isTranslucent();
            boolean cutoutMode = !translucent;

            renderGeoCosmetic(rt, view, loaded, tex, tw, th, t, tint, shadeScale, 255, false, true, cutoutMode);
            if (translucent) {
                renderGeoCosmetic(rt, view, loaded, tex, tw, th, t, tint, shadeScale, 255, true, true, false);
            }

            slot.flushFromSsaa(rt);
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
            RenderTarget rt = beginSsaa(CARD_RES, CARD_RES);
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
            float pxScale = (rt.w * 0.72f) / span;
            float baseYaw = ("wings".equals(def.slot()) || "cape".equals(def.slot())) ? 162f : 24f;

            // Java Item JSON models are Y-UP with front facing +Z
            Mat4 view = Mat4.identity()
                    .translate(rt.w * 0.5f, rt.h * 0.5f, 0f)
                    .scale(pxScale, -pxScale, pxScale)
                    .rotateX(-12f)
                    .rotateY(baseYaw + yawDeg)
                    .translate(-midX, -midY, -midZ);

            renderPackModel(rt, view, pm, now, false);
            renderPackModel(rt, view, pm, now, true);

            slot.flushFromSsaa(rt);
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
        boolean texChanged = refreshLauncherTextures();
        long now = System.currentTimeMillis();
        CachedSlot slot = getSlot("main_player_3d", PLAYER_W, PLAYER_H);
        boolean walking = AbyssCosmeticsFeatureRenderer.PREVIEW_WALK_MODE;
        float t = (now % 100_000L) / 1000.0f;
        float swayYaw = (float) Math.sin(t * 0.9f) * 14f;
        float relX = (float) Math.max(-1.0, Math.min(1.0, (mouseX - centerX) / 90.0));
        float relY = (float) Math.max(-1.0, Math.min(1.0, (mouseY - (bottomY - scale * 1.6)) / 90.0));
        float bodyYaw = Float.isNaN(overrideYawDeg) ? (swayYaw + relX * 18f) : overrideYawDeg;
        boolean slim = cachedLauncherSkin != null ? cachedSkinSlim : slimFallback;
        String ovId = AbyssCosmeticsFeatureRenderer.PREVIEW_OVERRIDE_ID;
        String frameKey = lastSkinHash + "|" + lastCapeHash + "|" + slim + "|" + walking
                + "|" + Math.round(bodyYaw / 2f) + "|" + (ovId == null ? "" : ovId)
                + "|" + AbyssCosmeticsFeatureRenderer.ACTIVE_EQUIPPED.hashCode()
                + "|" + AbyssCosmeticsFeatureRenderer.ACTIVE_PACK_EQUIPPED.hashCode();
        if (texChanged || !frameKey.equals(slot.key) || now - slot.lastRenderMs >= PLAYER_REFRESH_MS) {
            RenderTarget rt = beginSsaa(PLAYER_W, PLAYER_H);

            float pxScale = 6.50f;
            Mat4 root = Mat4.identity()
                    .translate(rt.w * 0.5f, rt.h * 0.60f, 0f)
                    .scale(pxScale, -pxScale, pxScale)
                    .rotateX(6f)
                    .rotateY(bodyYaw)
                    .translate(0f, -13f, 0f);

            PixelTex skin = cachedLauncherSkin != null ? cachedLauncherSkin : defaultSteveSkin();

            EmoteState.EmotePose ep = EmoteState.sampleLocal(now);
            Pose pose = buildPose(t, walking, relX, relY, !Float.isNaN(overrideYawDeg), ep);
            renderPlayerRig(rt, root, skin, cachedLauncherCape, slim, pose, t, now, walking, true);

            slot.flushFromSsaa(rt);
            slot.lastRenderMs = now;
            slot.key = frameKey;
        }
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
        boolean texChanged = refreshLauncherTextures();
        long now = System.currentTimeMillis();
        CachedSlot slot = getSlot("em_" + emoteId, EMOTE_RES, EMOTE_RES);
        if (texChanged || now - slot.lastRenderMs >= 75L) {
            RenderTarget rt = beginSsaa(EMOTE_RES, EMOTE_RES);
            float t = (now % 100_000L) / 1000.0f;
            float pxScale = 3.40f;
            Mat4 root = Mat4.identity()
                    .translate(rt.w * 0.5f, rt.h * 0.56f, 0f)
                    .scale(pxScale, -pxScale, pxScale)
                    .rotateX(8f)
                    .rotateY(yawDeg)
                    .translate(0f, -12f, 0f);
            PixelTex skin = cachedLauncherSkin != null ? cachedLauncherSkin : defaultSteveSkin();
            boolean slim = cachedLauncherSkin != null ? cachedSkinSlim : slimFallback;
            EmoteState.EmotePose ep = EmoteState.sampleEmotePreview(emoteId, now);
            Pose pose = buildPose(t, false, 0f, 0f, true, ep);
            renderPlayerRig(rt, root, skin, null, slim, pose, t, now, false, false);
            slot.flushFromSsaa(rt);
            slot.lastRenderMs = now;
        }
        int drawSize = Math.max(24, Math.round(scale * 2.4f));
        drawSlot(ctx, slot, centerX, centerY, drawSize, drawSize);
    }

    // -------------------------------------------------------------------------
    // Player Rig + Cosmetics + Pack Cosmetics + Cape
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

    private static void renderPlayerRig(RenderTarget slot, Mat4 root, PixelTex skin, PixelTex cape,
                                        boolean slim, Pose p, float t, long nowMs, boolean walking, boolean withCosmetics) {
        final float rad = 57.2957795f;
        float armW = slim ? 3f : 4f;
        // Center arm box symmetrically on its pivot so slim (3px) arms sit flush at ±4.0 without clipping torso!
        float armOx = -armW * 0.5f;
        boolean hasFull64 = skin.h >= skin.w;

        // Player rig uses Y-UP (head Y=24..32, torso Y=12..24, legs Y=0..12), front faces +Z.
        Mat4 headM = root.copy().translate(0f, 24f - p.dy, 0f)
                .rotateY(p.headYaw * rad).rotateX(-p.headPitch * rad).rotateZ(p.headRoll * rad);
        Mat4 bodyM = root.copy().translate(0f, 24f - p.dy, 0f)
                .rotateY(p.bodyYaw * rad).rotateX(-p.bodyPitch * rad).rotateZ(p.bodyRoll * rad);
        Mat4 rArmM = root.copy().translate(-(4f + armW * 0.5f), 22f - p.dy, 0f)
                .rotateY(p.rArmYaw * rad).rotateX(-p.rArmPitch * rad).rotateZ(-p.rArmRoll * rad);
        Mat4 lArmM = root.copy().translate(4f + armW * 0.5f, 22f - p.dy, 0f)
                .rotateY(p.lArmYaw * rad).rotateX(-p.lArmPitch * rad).rotateZ(-p.lArmRoll * rad);
        Mat4 rLegM = root.copy().translate(-2f, 12f - p.dy, 0f)
                .rotateX(-p.rLegPitch * rad).rotateZ(-p.rLegRoll * rad);
        Mat4 lLegM = root.copy().translate(2f, 12f - p.dy, 0f)
                .rotateX(-p.lLegPitch * rad).rotateZ(-p.lLegRoll * rad);

        // Pass 1: Inner skin cubes rendered solid-cutout (alpha >= 16 => opaque + Z write)
        // matching real Minecraft entitySolid/entityCutoutNoCull so edited skins with alpha 180..249 never show holes!
        drawSkinBox(slot, headM, skin, -4f, 0f, -4f, 8f, 8f, 8f, 8f, 8f, 8f, 0f, 0f, false, true);
        drawSkinBox(slot, bodyM, skin, -4f, -12f, -2f, 8f, 12f, 4f, 8f, 12f, 4f, 16f, 16f, false, true);
        drawSkinBox(slot, rArmM, skin, armOx, -10f, -2f, armW, 12f, 4f, armW, 12f, 4f, 40f, 16f, false, true);
        drawSkinBox(slot, lArmM, skin, armOx, -10f, -2f, armW, 12f, 4f, armW, 12f, 4f,
                hasFull64 ? 32f : 40f, hasFull64 ? 48f : 16f, false, true);
        drawSkinBox(slot, rLegM, skin, -2f, -12f, -2f, 4f, 12f, 4f, 4f, 12f, 4f, 0f, 16f, false, true);
        drawSkinBox(slot, lLegM, skin, -2f, -12f, -2f, 4f, 12f, 4f, 4f, 12f, 4f,
                hasFull64 ? 16f : 0f, hasFull64 ? 48f : 16f, false, true);

        // Pass 1b: Opaque pixels of outer layers (hat always exists on 64x32 & 64x64; jacket/sleeves/pants on full-ratio)
        // Geometry is inflated (+0.5 / +0.25), while UV stays EXACT integer (8,8,8 / 8,12,4 / armW,12,4 / 4,12,4)!
        drawSkinBox(slot, headM, skin, -4.5f, -0.5f, -4.5f, 9f, 9f, 9f, 8f, 8f, 8f, 32f, 0f, false, false);
        if (hasFull64) {
            drawSkinBox(slot, bodyM, skin, -4.25f, -12.25f, -2.25f, 8.5f, 12.5f, 4.5f, 8f, 12f, 4f, 16f, 32f, false, false);
            drawSkinBox(slot, rArmM, skin, armOx - 0.25f, -10.25f, -2.25f, armW + 0.5f, 12.5f, 4.5f, armW, 12f, 4f, 40f, 32f, false, false);
            drawSkinBox(slot, lArmM, skin, armOx - 0.25f, -10.25f, -2.25f, armW + 0.5f, 12.5f, 4.5f, armW, 12f, 4f, 48f, 48f, false, false);
            drawSkinBox(slot, rLegM, skin, -2.25f, -12.25f, -2.25f, 4.5f, 12.5f, 4.5f, 4f, 12f, 4f, 0f, 32f, false, false);
            drawSkinBox(slot, lLegM, skin, -2.25f, -12.25f, -2.25f, 4.5f, 12.5f, 4.5f, 4f, 12f, 4f, 0f, 48f, false, false);
        }

        // Swaying Launcher Cape (unless a 3D cape cosmetic is equipped)
        if (cape != null && AbyssCosmeticsFeatureRenderer.ACTIVE_EQUIPPED.get("cape") == null) {
            float sway = walking ? (26f + (float) Math.sin(t * 8f) * 9f) : (9f + (float) Math.sin(t * 1.9f) * 3.5f);
            Mat4 capeM = bodyM.copy().translate(0f, 0f, -2.2f).rotateX(-sway);
            drawCapeBox(slot, capeM, cape, -5f, -16f, -1f, 10f, 16f, 1f);
        }

        // Equipped 3D .geo.json cosmetics (+ preview override)
        Map<String, String> equipped = new HashMap<>(AbyssCosmeticsFeatureRenderer.ACTIVE_EQUIPPED);
        if (withCosmetics) {
            String ovSlot = AbyssCosmeticsFeatureRenderer.PREVIEW_OVERRIDE_SLOT;
            String ovId = AbyssCosmeticsFeatureRenderer.PREVIEW_OVERRIDE_ID;
            if (ovSlot != null && ovId != null) equipped.put(ovSlot, ovId);

            // Render opaque/cutout pass first, then translucent pass for clean layering
            for (int pass = 0; pass < 2; pass++) {
                boolean transPass = (pass == 1);
                if (transPass) {
                    // Blend semi-transparent outer skin layer pixels cleanly over inner face/body
                    drawSkinBox(slot, headM, skin, -4.5f, -0.5f, -4.5f, 9f, 9f, 9f, 8f, 8f, 8f, 32f, 0f, true, false);
                    if (hasFull64) {
                        drawSkinBox(slot, bodyM, skin, -4.25f, -12.25f, -2.25f, 8.5f, 12.5f, 4.5f, 8f, 12f, 4f, 16f, 32f, true, false);
                        drawSkinBox(slot, rArmM, skin, armOx - 0.25f, -10.25f, -2.25f, armW + 0.5f, 12.5f, 4.5f, armW, 12f, 4f, 40f, 32f, true, false);
                        drawSkinBox(slot, lArmM, skin, armOx - 0.25f, -10.25f, -2.25f, armW + 0.5f, 12.5f, 4.5f, armW, 12f, 4f, 48f, 48f, true, false);
                        drawSkinBox(slot, rLegM, skin, -2.25f, -12.25f, -2.25f, 4.5f, 12.5f, 4.5f, 4f, 12f, 4f, 0f, 32f, true, false);
                        drawSkinBox(slot, lLegM, skin, -2.25f, -12.25f, -2.25f, 4.5f, 12.5f, 4.5f, 4f, 12f, 4f, 0f, 48f, true, false);
                    }
                }
                for (var entry : equipped.entrySet()) {
                    String cosId = entry.getValue();
                    if (cosId == null || cosId.isBlank()) continue;
                    var def = CosmeticsCatalog.findById(cosId);
                    var loaded = AbyssCosmeticsFeatureRenderer.getLoadedModel(cosId);
                    PixelTex ctex = loadCosmeticTexture(cosId);
                    if (def == null || loaded == null || ctex == null) continue;

                    boolean useTrans = def.translucent() || loaded.material().isTranslucent();
                    if (transPass && !useTrans) continue;

                    Mat4 attach = "head".equals(def.attachment()) ? headM : bodyM;
                    // Convert Bedrock Y-down, -Z-front coordinates to our Y-up, +Z-front rig space cleanly
                    Mat4 cm = attach.copy().scale(1f, -1f, -1f);

                    float animTime = t;
                    boolean isPet = "shoulder_right".equals(def.attachment()) || "shoulder_left".equals(def.attachment());
                    if (isPet) {
                        boolean isLeft = "shoulder_left".equals(def.attachment());
                        PetMotionController.PetOffset motion = PetMotionController.sample(t, walking ? 0.85f : 0f, isLeft, false);
                        animTime = t * motion.animSpeedMultiplier();
                        float baseX = isLeft ? -11.0f : 10.5f;
                        float baseY = isLeft ? -6.5f : -5.5f;
                        float baseZ = -0.5f;
                        cm = cm.translate(motion.txBlocks() * 16f, motion.tyBlocks() * 16f, motion.tzBlocks() * 16f)
                                .translate(baseX, baseY, baseZ)
                                .rotateY(motion.yawDeg()).rotateX(motion.pitchDeg()).rotateZ(motion.rollDeg())
                                .translate(-baseX, -baseY, -baseZ);
                    }

                    var cc = AbyssCosmeticsFeatureRenderer.customizationFor(cosId);
                    float sc = cc.scale();
                    if (Math.abs(sc - 1.0f) > 0.005f) cm = cm.scale(sc, sc, sc);

                    int tint = resolveTintColor(def, cc);
                    float shadeScale = resolveShadeScale(cc);
                    renderGeoCosmetic(slot, cm, loaded, ctex,
                            Math.max(1, loaded.geometry().textureWidth()),
                            Math.max(1, loaded.geometry().textureHeight()),
                            animTime, tint, shadeScale, 255, transPass, true, !useTrans);
                }

                // Also render equipped Deluxe Pack items on the 3D player preview!
                renderEquippedPackOnPlayer(slot, headM, bodyM, nowMs, transPass);
            }
        } else {
            // Even without cosmetics (e.g. emote preview), blend translucent outer skin layer cleanly
            drawSkinBox(slot, headM, skin, -4.5f, -0.5f, -4.5f, 9f, 9f, 9f, 8f, 8f, 8f, 32f, 0f, true, false);
            if (hasFull64) {
                drawSkinBox(slot, bodyM, skin, -4.25f, -12.25f, -2.25f, 8.5f, 12.5f, 4.5f, 8f, 12f, 4f, 16f, 32f, true, false);
                drawSkinBox(slot, rArmM, skin, armOx - 0.25f, -10.25f, -2.25f, armW + 0.5f, 12.5f, 4.5f, armW, 12f, 4f, 40f, 32f, true, false);
                drawSkinBox(slot, lArmM, skin, armOx - 0.25f, -10.25f, -2.25f, armW + 0.5f, 12.5f, 4.5f, armW, 12f, 4f, 48f, 48f, true, false);
                drawSkinBox(slot, rLegM, skin, -2.25f, -12.25f, -2.25f, 4.5f, 12.5f, 4.5f, 4f, 12f, 4f, 0f, 32f, true, false);
                drawSkinBox(slot, lLegM, skin, -2.25f, -12.25f, -2.25f, 4.5f, 12.5f, 4.5f, 4f, 12f, 4f, 0f, 48f, true, false);
            }
        }
    }

    private static void renderEquippedPackOnPlayer(RenderTarget slot, Mat4 headM, Mat4 bodyM, long nowMs, boolean transPass) {
        Map<String, String> packMap = new HashMap<>(AbyssCosmeticsFeatureRenderer.ACTIVE_PACK_EQUIPPED);
        String pvSlot = AbyssCosmeticsFeatureRenderer.PREVIEW_PACK_SLOT;
        String pvId = AbyssCosmeticsFeatureRenderer.PREVIEW_PACK_ID;
        if (pvSlot != null && pvId != null) packMap.put(pvSlot, pvId);
        if (packMap.isEmpty()) return;

        for (String pid : packMap.values()) {
            if (pid == null || pid.isBlank()) continue;
            var def = PackCosmeticCatalog.findById(pid);
            var pm = PackCosmeticCatalog.getOrLoadModel(pid);
            if (def == null || pm == null || pm.elements().isEmpty()) continue;
            Mat4 attach = "head".equals(def.attachment()) ? headM : bodyM;
            Mat4 base = attach.copy();
            if ("wings".equals(def.slot()) || "cape".equals(def.slot()) || "back".equals(def.slot())) {
                base = base.translate(0f, -6f, -3.5f).rotateY(180f).scale(1.2f, 1.2f, 1.2f).translate(-8f, -8f, -8f);
            } else if ("head".equals(def.attachment())) {
                base = base.translate(0f, 7f, 0f).scale(0.85f, 0.85f, 0.85f).translate(-8f, -8f, -8f);
            } else {
                base = base.translate(0f, -6f, 0f).scale(0.95f, 0.95f, 0.95f).translate(-8f, -8f, -8f);
            }
            renderPackModel(slot, base, pm, nowMs, transPass);
        }
    }

    private static void renderPackModel(RenderTarget slot, Mat4 view, PackCosmeticData.PackModel pm,
                                        long nowMs, boolean transPass) {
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
                int frame = meta.currentFrame(nowMs);
                int frameH = meta.frameCount() > 1 ? Math.max(1, pt.h / meta.frameCount()) : pt.h;
                float vBase = frame * frameH;
                float su = pt.w / 16f;
                float sv = frameH / 16f;
                drawElementFace(slot, em, pt, el, face,
                        face.u1() * su, vBase + face.v1() * sv,
                        face.u2() * su, vBase + face.v2() * sv,
                        transPass);
            }
        }
    }

    private static int resolveTintColor(CosmeticsCatalog.CosmeticDef def, CosmeticCustomization cc) {
        if (cc == null || cc.tintId() == null || cc.tintId().isBlank()) return 0xFFFFFFFF;
        if (CosmeticsCatalog.findTint(cc.tintId()) == null) return 0xFFFFFFFF;
        return CosmeticsCatalog.primaryColorFor(def, cc.tintId());
    }

    private static float resolveShadeScale(CosmeticCustomization cc) {
        if (cc == null || cc.materialVariant() == null) return 1.0f;
        return switch (cc.materialVariant()) {
            case "metallic" -> 1.15f;
            case "matte" -> 0.86f;
            default -> 1.0f;
        };
    }

    private static void renderGeoCosmetic(RenderTarget slot, Mat4 base, LoadedCosmetic loaded, PixelTex tex,
                                          int tw, int th, float t, int tint, float shadeScale, int baseAlpha,
                                          boolean transPass, boolean allowBlend, boolean cutoutMode) {
        String animName = loaded.animations().containsKey("idle") ? "idle"
                : loaded.animations().keySet().stream().findFirst().orElse(null);
        var clip = animName != null ? loaded.animations().get(animName) : null;
        Map<String, BoneDef> boneIndex = loaded.geometry().boneIndex();
        float uvScaleX = tex.w / (float) Math.max(1, tw);
        float uvScaleY = tex.h / (float) Math.max(1, th);

        for (BoneDef bone : loaded.geometry().bones()) {
            Mat4 bm = applyBoneHierarchy(base.copy(), bone, boneIndex, clip, t, 0);

            for (CubeDef cube : bone.cubes()) {
                Mat4 cm = bm.copy();
                if (Math.abs(cube.rotationDeg().x()) > 0.01f
                        || Math.abs(cube.rotationDeg().y()) > 0.01f
                        || Math.abs(cube.rotationDeg().z()) > 0.01f) {
                    cm = cm.translate(cube.pivot().x(), cube.pivot().y(), cube.pivot().z())
                           .rotateZ(cube.rotationDeg().z())
                           .rotateY(cube.rotationDeg().y())
                           .rotateX(cube.rotationDeg().x())
                           .translate(-cube.pivot().x(), -cube.pivot().y(), -cube.pivot().z());
                }
                float inf = cube.inflate();
                float x1 = cube.origin().x() - inf, y1 = cube.origin().y() - inf, z1 = cube.origin().z() - inf;
                float w = cube.size().x() + inf * 2f, h = cube.size().y() + inf * 2f, d = cube.size().z() + inf * 2f;
                float es = cube.emissive() ? Math.max(1.08f, shadeScale) : shadeScale;
                // In Bedrock Y-down coordinates: UP = y1 (smaller Y = top), DOWN = y1+h (larger Y = bottom)!
                drawFaceIfPresent(slot, cm, tex, cube.north(), uvScaleX, uvScaleY,
                        x1, y1, z1, x1 + w, y1, z1, x1 + w, y1 + h, z1, x1, y1 + h, z1,
                        0.96f * es, tint, baseAlpha, transPass, allowBlend, cutoutMode);
                drawFaceIfPresent(slot, cm, tex, cube.south(), uvScaleX, uvScaleY,
                        x1 + w, y1, z1 + d, x1, y1, z1 + d, x1, y1 + h, z1 + d, x1 + w, y1 + h, z1 + d,
                        0.82f * es, tint, baseAlpha, transPass, allowBlend, cutoutMode);
                drawFaceIfPresent(slot, cm, tex, cube.east(), uvScaleX, uvScaleY,
                        x1 + w, y1, z1, x1 + w, y1, z1 + d, x1 + w, y1 + h, z1 + d, x1 + w, y1 + h, z1,
                        0.88f * es, tint, baseAlpha, transPass, allowBlend, cutoutMode);
                drawFaceIfPresent(slot, cm, tex, cube.west(), uvScaleX, uvScaleY,
                        x1, y1, z1 + d, x1, y1, z1, x1, y1 + h, z1, x1, y1 + h, z1 + d,
                        0.76f * es, tint, baseAlpha, transPass, allowBlend, cutoutMode);
                drawFaceIfPresent(slot, cm, tex, cube.up(), uvScaleX, uvScaleY,
                        x1, y1, z1 + d, x1 + w, y1, z1 + d, x1 + w, y1, z1, x1, y1, z1,
                        1.05f * es, tint, baseAlpha, transPass, allowBlend, cutoutMode);
                drawFaceIfPresent(slot, cm, tex, cube.down(), uvScaleX, uvScaleY,
                        x1, y1 + h, z1, x1 + w, y1 + h, z1, x1 + w, y1 + h, z1 + d, x1, y1 + h, z1 + d,
                        0.66f * es, tint, baseAlpha, transPass, allowBlend, cutoutMode);
            }
        }
    }

    private static Mat4 applyBoneHierarchy(Mat4 m, BoneDef bone, Map<String, BoneDef> byName,
                                           com.abysslauncher.essentials.cosmetics.CosmeticModelData.AnimationClip clip,
                                           float t, int depth) {
        if (depth > 8) return m;
        if (bone.parent() != null && byName.containsKey(bone.parent())) {
            m = applyBoneHierarchy(m, byName.get(bone.parent()), byName, clip, t, depth + 1);
        }
        Vec3 animPos = Vec3.ZERO;
        Vec3 animRot = Vec3.ZERO;
        if (clip != null) {
            BoneAnim ba = clip.bones().get(bone.name());
            if (ba != null) {
                animPos = ba.samplePosition(t, clip.lengthSec(), clip.loop());
                animRot = ba.sampleRotation(t, clip.lengthSec(), clip.loop());
            }
        }
        // Match 1.21.4 AbyssCosmeticsFeatureRenderer.applyBoneHierarchy (negated animPos.y())
        m = m.translate(bone.pivot().x() + animPos.x(), bone.pivot().y() - animPos.y(), bone.pivot().z() + animPos.z());
        m = m.rotateZ(bone.rotationDeg().z() + animRot.z())
             .rotateY(bone.rotationDeg().y() + animRot.y())
             .rotateX(bone.rotationDeg().x() + animRot.x());
        return m.translate(-bone.pivot().x(), -bone.pivot().y(), -bone.pivot().z());
    }

    private static void drawFaceIfPresent(RenderTarget slot, Mat4 m, PixelTex tex, FaceUv uv,
                                          float uvScaleX, float uvScaleY,
                                          float x1, float y1, float z1, float x2, float y2, float z2,
                                          float x3, float y3, float z3, float x4, float y4, float z4,
                                          float shade, int tint, int baseAlpha,
                                          boolean transPass, boolean allowBlend, boolean cutoutMode) {
        if (uv == null) return;
        float u1 = uv.u() * uvScaleX;
        float v1 = uv.v() * uvScaleY;
        float u2 = (uv.u() + uv.uw()) * uvScaleX;
        float v2 = (uv.v() + uv.vh()) * uvScaleY;
        drawQuad(slot, m, tex, x1, y1, z1, x2, y2, z2, x3, y3, z3, x4, y4, z4,
                u1, v1, u2, v2, shade, tint, baseAlpha, transPass, allowBlend, true, cutoutMode);
    }

    private static void drawElementFace(RenderTarget slot, Mat4 m, PixelTex tex,
                                        PackCosmeticData.PackElement el, PackCosmeticData.PackFace face,
                                        float u1, float v1, float u2, float v2, boolean transPass) {
        float x1 = el.x1(), y1 = el.y1(), z1 = el.z1(), x2 = el.x2(), y2 = el.y2(), z2 = el.z2();
        switch (face.faceName()) {
            case "north" -> drawQuad(slot, m, tex, x2, y2, z1, x1, y2, z1, x1, y1, z1, x2, y1, z1, u1, v1, u2, v2, 0.96f, 0xFFFFFFFF, 255, transPass, true, true, false);
            case "south" -> drawQuad(slot, m, tex, x1, y2, z2, x2, y2, z2, x2, y1, z2, x1, y1, z2, u1, v1, u2, v2, 0.88f, 0xFFFFFFFF, 255, transPass, true, true, false);
            case "east"  -> drawQuad(slot, m, tex, x2, y2, z2, x2, y2, z1, x2, y1, z1, x2, y1, z2, u1, v1, u2, v2, 0.84f, 0xFFFFFFFF, 255, transPass, true, true, false);
            case "west"  -> drawQuad(slot, m, tex, x1, y2, z1, x1, y2, z2, x1, y1, z2, x1, y1, z1, u1, v1, u2, v2, 0.84f, 0xFFFFFFFF, 255, transPass, true, true, false);
            case "up"    -> drawQuad(slot, m, tex, x1, y2, z1, x2, y2, z1, x2, y2, z2, x1, y2, z2, u1, v1, u2, v2, 1.00f, 0xFFFFFFFF, 255, transPass, true, true, false);
            case "down"  -> drawQuad(slot, m, tex, x1, y1, z2, x2, y1, z2, x2, y1, z1, x1, y1, z1, u1, v1, u2, v2, 0.72f, 0xFFFFFFFF, 255, transPass, true, true, false);
            default -> {}
        }
    }

    /**
     * Separates inflated box geometry (gw, gh, gd) from exact UV region dimensions (uw, uh, ud)
     * and auto-scales UVs for 64x32, 64x64, 128x64, 128x128, 256x128, and 256x256 skins.
     */
    private static void drawSkinBox(RenderTarget slot, Mat4 m, PixelTex tex,
                                    float x, float y, float z,
                                    float gw, float gh, float gd,
                                    float uw, float uh, float ud,
                                    float u, float v, boolean transPass, boolean solidInner) {
        boolean hasFull64 = tex.h >= tex.w;
        float sx = tex.w / 64f;
        float sy = hasFull64 ? (tex.h / 64f) : (tex.h / 32f);
        u *= sx; v *= sy; uw *= sx; uh *= sy; ud *= sx;
        // Front (+Z)
        drawQuad(slot, m, tex, x, y + gh, z + gd, x + gw, y + gh, z + gd, x + gw, y, z + gd, x, y, z + gd,
                u + ud, v + ud, u + ud + uw, v + ud + uh, 0.98f, 0xFFFFFFFF, 255, transPass, true, true, solidInner);
        // Back (-Z)
        drawQuad(slot, m, tex, x + gw, y + gh, z, x, y + gh, z, x, y, z, x + gw, y, z,
                u + ud * 2 + uw, v + ud, u + ud * 2 + uw * 2, v + ud + uh, 0.84f, 0xFFFFFFFF, 255, transPass, true, true, solidInner);
        // Left of player (+X)
        drawQuad(slot, m, tex, x + gw, y + gh, z + gd, x + gw, y + gh, z, x + gw, y, z, x + gw, y, z + gd,
                u + ud + uw, v + ud, u + ud * 2 + uw, v + ud + uh, 0.86f, 0xFFFFFFFF, 255, transPass, true, true, solidInner);
        // Right of player (-X)
        drawQuad(slot, m, tex, x, y + gh, z, x, y + gh, z + gd, x, y, z + gd, x, y, z,
                u, v + ud, u + ud, v + ud + uh, 0.86f, 0xFFFFFFFF, 255, transPass, true, true, solidInner);
        // Top (+Y)
        drawQuad(slot, m, tex, x, y + gh, z, x + gw, y + gh, z, x + gw, y + gh, z + gd, x, y + gh, z + gd,
                u + ud, v, u + ud + uw, v + ud, 1.00f, 0xFFFFFFFF, 255, transPass, true, true, solidInner);
        // Bottom (-Y)
        drawQuad(slot, m, tex, x, y, z + gd, x + gw, y, z + gd, x + gw, y, z, x, y, z,
                u + ud + uw, v, u + ud + uw * 2, v + ud, 0.72f, 0xFFFFFFFF, 255, transPass, true, true, solidInner);
    }

    private static void drawCapeBox(RenderTarget slot, Mat4 m, PixelTex tex,
                                    float x, float y, float z, float w, float h, float d) {
        // Standard MC 64x32 cape UV scaled cleanly for HD capes (128x64, 256x128, etc.)
        float sx = tex.w / 64f;
        float sy = tex.h / 32f;
        drawQuad(slot, m, tex, x, y + h, z + d, x + w, y + h, z + d, x + w, y, z + d, x, y, z + d,
                1f * sx, 1f * sy, 11f * sx, 17f * sy, 0.90f, 0xFFFFFFFF, 255, false, true, true, true);
        drawQuad(slot, m, tex, x + w, y + h, z, x, y + h, z, x, y, z, x + w, y, z,
                12f * sx, 1f * sy, 22f * sx, 17f * sy, 0.98f, 0xFFFFFFFF, 255, false, true, true, true);
        drawQuad(slot, m, tex, x + w, y + h, z + d, x + w, y + h, z, x + w, y, z, x + w, y, z + d,
                11f * sx, 1f * sy, 12f * sx, 17f * sy, 0.80f, 0xFFFFFFFF, 255, false, true, true, true);
        drawQuad(slot, m, tex, x, y + h, z, x, y + h, z + d, x, y, z + d, x, y, z,
                0f * sx, 1f * sy, 1f * sx, 17f * sy, 0.80f, 0xFFFFFFFF, 255, false, true, true, true);
        drawQuad(slot, m, tex, x, y + h, z, x + w, y + h, z, x + w, y + h, z + d, x, y + h, z + d,
                1f * sx, 0f * sy, 11f * sx, 1f * sy, 1.0f, 0xFFFFFFFF, 255, false, true, true, true);
        drawQuad(slot, m, tex, x, y, z + d, x + w, y, z + d, x + w, y, z, x, y, z,
                11f * sx, 0f * sy, 21f * sx, 1f * sy, 0.72f, 0xFFFFFFFF, 255, false, true, true, true);
    }

    private static void drawBox(RenderTarget slot, Mat4 m, PixelTex tex,
                                float x, float y, float z, float w, float h, float d,
                                float u, float v, float uw, float vh, int tint,
                                boolean transPass, boolean writeDepth) {
        drawQuad(slot, m, tex, x, y + h, z + d, x + w, y + h, z + d, x + w, y, z + d, x, y, z + d, u, v, u + uw, v + vh, 0.96f, tint, 255, transPass, true, writeDepth, false);
        drawQuad(slot, m, tex, x + w, y + h, z, x, y + h, z, x, y, z, x + w, y, z, u, v, u + uw, v + vh, 0.85f, tint, 255, transPass, true, writeDepth, false);
        drawQuad(slot, m, tex, x + w, y + h, z + d, x + w, y + h, z, x + w, y, z, x + w, y, z + d, u, v, u + uw, v + vh, 0.82f, tint, 255, transPass, true, writeDepth, false);
        drawQuad(slot, m, tex, x, y + h, z, x, y + h, z + d, x, y, z + d, x, y, z, u, v, u + uw, v + vh, 0.86f, tint, 255, transPass, true, writeDepth, false);
        drawQuad(slot, m, tex, x, y + h, z, x + w, y + h, z, x + w, y + h, z + d, x, y + h, z + d, u, v, u + uw, v + vh, 1.0f, tint, 255, transPass, true, writeDepth, false);
        drawQuad(slot, m, tex, x, y, z + d, x + w, y, z + d, x + w, y, z, x, y, z, u, v, u + uw, v + vh, 0.72f, tint, 255, transPass, true, writeDepth, false);
    }

    private static void drawQuad(RenderTarget slot, Mat4 m, PixelTex tex,
                                 float x1, float y1, float z1, float x2, float y2, float z2,
                                 float x3, float y3, float z3, float x4, float y4, float z4,
                                 float u1, float v1, float u2, float v2,
                                 float shade, int tint, int baseAlpha,
                                 boolean transPass, boolean allowBlend, boolean writeDepth, boolean cutoutMode) {
        int minU = Math.max(0, (int) Math.floor(Math.min(u1, u2)));
        int maxU = Math.min(tex.w - 1, Math.max(minU, (int) Math.ceil(Math.max(u1, u2)) - 1));
        int minV = Math.max(0, (int) Math.floor(Math.min(v1, v2)));
        int maxV = Math.min(tex.h - 1, Math.max(minV, (int) Math.ceil(Math.max(v1, v2)) - 1));

        float ax = m.tx(x1, y1, z1), ay = m.ty(x1, y1, z1), az = m.tz(x1, y1, z1);
        float bx = m.tx(x2, y2, z2), by = m.ty(x2, y2, z2), bz = m.tz(x2, y2, z2);
        float cx = m.tx(x3, y3, z3), cy = m.ty(x3, y3, z3), cz = m.tz(x3, y3, z3);
        float dx = m.tx(x4, y4, z4), dy = m.ty(x4, y4, z4), dz = m.tz(x4, y4, z4);
        rasterTri(slot, tex, minU, minV, maxU, maxV, ax, ay, az, u1, v1, bx, by, bz, u2, v1, cx, cy, cz, u2, v2,
                shade, tint, baseAlpha, transPass, allowBlend, writeDepth, cutoutMode);
        rasterTri(slot, tex, minU, minV, maxU, maxV, ax, ay, az, u1, v1, cx, cy, cz, u2, v2, dx, dy, dz, u1, v2,
                shade, tint, baseAlpha, transPass, allowBlend, writeDepth, cutoutMode);
    }

    private static void rasterTri(RenderTarget slot, PixelTex tex,
                                  int minU, int minV, int maxU, int maxV,
                                  float x0, float y0, float z0, float u0, float v0,
                                  float x1, float y1, float z1, float u1, float v1,
                                  float x2, float y2, float z2, float u2, float v2,
                                  float shade, int tint, int baseAlpha,
                                  boolean transPass, boolean allowBlend, boolean writeDepth, boolean cutoutMode) {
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
        float ba = baseAlpha / 255f;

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
                int c = tex.sampleClamped(u, v, minU, minV, maxU, maxV);
                int rawA = (c >>> 24) & 0xFF;

                if (cutoutMode) {
                    // Exact match to MC RenderLayers.entityCutoutNoCull: alpha >= 26 (~0.1) is solid opaque + depth write
                    if (rawA < 26 || transPass) continue;
                    int r = Math.min(255, Math.round(((c >>> 16) & 0xFF) * shade * tr));
                    int g = Math.min(255, Math.round(((c >>> 8) & 0xFF) * shade * tg));
                    int b = Math.min(255, Math.round((c & 0xFF) * shade * tb));
                    if (writeDepth) slot.zbuf[idx] = z;
                    slot.pixels[idx] = 0xFF000000 | (r << 16) | (g << 8) | b;
                    continue;
                }

                int a = Math.round(rawA * ba);
                if (a < 16) continue;

                boolean isOpaque = a >= 250;
                if (transPass == isOpaque && allowBlend) continue;

                int r = Math.min(255, Math.round(((c >>> 16) & 0xFF) * shade * tr));
                int g = Math.min(255, Math.round(((c >>> 8) & 0xFF) * shade * tg));
                int b = Math.min(255, Math.round((c & 0xFF) * shade * tb));

                if (!isOpaque && allowBlend) {
                    int dst = slot.pixels[idx];
                    int da = (dst >>> 24) & 0xFF;
                    float af = a / 255f;
                    float invA = 1f - af;
                    int dr = (dst >>> 16) & 0xFF;
                    int dg = (dst >>> 8) & 0xFF;
                    int db = dst & 0xFF;
                    int outA = Math.min(255, Math.round(a + da * invA));
                    int outR = Math.min(255, Math.round(r * af + dr * invA));
                    int outG = Math.min(255, Math.round(g * af + dg * invA));
                    int outB = Math.min(255, Math.round(b * af + db * invA));
                    slot.pixels[idx] = (outA << 24) | (outR << 16) | (outG << 8) | outB;
                    if (writeDepth && a >= 220) slot.zbuf[idx] = z;
                } else {
                    if (writeDepth) slot.zbuf[idx] = z;
                    slot.pixels[idx] = (a << 24) | (r << 16) | (g << 8) | b;
                }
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
        // All 117 cosmetic .geo.json models use 128x128 UVs while PNGs are 512x512 or 1024x1024 with
        // high-frequency stripes/checkerboards. Area-average downscale to 128x128 eliminates Moire noise
        // and slashes Android preview texture memory by 16x-64x!
        return loadFromClasspath(key, "/assets/abyss/textures/cosmetics/" + id + ".png", 128);
    }

    private static PixelTex loadPackTexture(String relPath) {
        if (relPath == null || relPath.isBlank()) return null;
        String clean = relPath.startsWith("/") ? relPath.substring(1) : relPath;
        if (!clean.endsWith(".png")) clean += ".png";
        String key = "pack:" + clean;
        PixelTex cached = RAW_TEX_CACHE.get(key);
        if (cached != null) return cached;
        // Preserve crisp 16x16/32x32 pixel art on Pack+ textures; only cap oversized sheets (>256px wide)
        PixelTex loaded = loadFromClasspath(key, "/assets/abyss_packs/textures/" + clean, 256);
        return loaded != null ? loaded : loadFromClasspath(key, "/assets/abyss_packs/" + clean, 256);
    }

    private static PixelTex loadFromClasspath(String cacheKey, String path, int maxDim) {
        try (InputStream in = Software3DPreview.class.getResourceAsStream(path)) {
            if (in == null) return null;
            return decodeNativeImage(cacheKey, in, maxDim);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static PixelTex decodeNativeImage(String cacheKey, InputStream in) {
        return decodeNativeImage(cacheKey, in, 0);
    }

    private static PixelTex decodeNativeImage(String cacheKey, InputStream in, int maxDim) {
        try (NativeImage img = NativeImage.read(in)) {
            int w = img.getWidth(), h = img.getHeight();
            int[] arr = new int[w * h];
            for (int y = 0; y < h; y++) {
                int row = y * w;
                for (int x = 0; x < w; x++) arr[row + x] = img.getColorArgb(x, y);
            }
            PixelTex pt = new PixelTex(w, h, arr);
            if (maxDim > 0 && w > maxDim && w == h) {
                pt = downsampleBox(pt, maxDim, maxDim);
            }
            if (cacheKey != null) RAW_TEX_CACHE.put(cacheKey, pt);
            return pt;
        } catch (Exception ignored) {
            return null;
        }
    }

    /** Alpha-weighted area-average box filter (eliminates stripe/checkerboard Moire & black fringe halos). */
    private static PixelTex downsampleBox(PixelTex src, int dstW, int dstH) {
        int[] out = new int[dstW * dstH];
        float scaleX = src.w / (float) dstW;
        float scaleY = src.h / (float) dstH;
        for (int dy = 0; dy < dstH; dy++) {
            int sy0 = Math.max(0, (int) Math.floor(dy * scaleY));
            int sy1 = Math.min(src.h, Math.max(sy0 + 1, (int) Math.ceil((dy + 1) * scaleY)));
            for (int dx = 0; dx < dstW; dx++) {
                int sx0 = Math.max(0, (int) Math.floor(dx * scaleX));
                int sx1 = Math.min(src.w, Math.max(sx0 + 1, (int) Math.ceil((dx + 1) * scaleX)));
                long sumA = 0, sumR = 0, sumG = 0, sumB = 0;
                int count = 0;
                for (int sy = sy0; sy < sy1; sy++) {
                    int row = sy * src.w;
                    for (int sx = sx0; sx < sx1; sx++) {
                        int c = src.argb[row + sx];
                        int a = (c >>> 24) & 0xFF;
                        sumA += a;
                        if (a > 0) {
                            sumR += (long) ((c >>> 16) & 0xFF) * a;
                            sumG += (long) ((c >>> 8) & 0xFF) * a;
                            sumB += (long) (c & 0xFF) * a;
                        }
                        count++;
                    }
                }
                if (sumA == 0 || count == 0) {
                    out[dy * dstW + dx] = 0;
                } else {
                    int avgA = (int) Math.min(255, sumA / count);
                    int avgR = (int) Math.min(255, sumR / sumA);
                    int avgG = (int) Math.min(255, sumG / sumA);
                    int avgB = (int) Math.min(255, sumB / sumA);
                    out[dy * dstW + dx] = (avgA << 24) | (avgR << 16) | (avgG << 8) | avgB;
                }
            }
        }
        return new PixelTex(dstW, dstH, out);
    }

    private static boolean refreshLauncherTextures() {
        long now = System.currentTimeMillis();
        if (lastSkinCheckMs != 0L && now - lastSkinCheckMs < 1200L) return false;
        lastSkinCheckMs = now;
        boolean changed = false;
        try {
            Path gameDir = FabricLoader.getInstance().getGameDir();
            LauncherWardrobeState.SnapshotFingerprint fp = LauncherWardrobeState.fingerprint(gameDir);
            if (fp.equals(lastWardrobeFp)) return false;
            lastWardrobeFp = fp;

            LauncherWardrobeState.WardrobeConfig cfg =
                    LauncherWardrobeState.readConfig(LauncherWardrobeState.configFile(gameDir));
            if (!cfg.autoSyncLauncher()) {
                if (cachedLauncherSkin != null || !lastSkinHash.isEmpty()) {
                    cachedLauncherSkin = null;
                    lastSkinHash = "";
                    cachedSkinSlim = false;
                    changed = true;
                }
                if (cachedLauncherCape != null || !lastCapeHash.isEmpty()) {
                    cachedLauncherCape = null;
                    lastCapeHash = "";
                    changed = true;
                }
                return changed;
            }

            if (cfg.skinEnabled() && fp.skin().exists()) {
                byte[] skinBytes = LauncherWardrobeState.readValidatedSkinBytes(LauncherWardrobeState.skinFile(gameDir));
                if (skinBytes != null) {
                    String hash = LauncherWardrobeState.sha256Hex(skinBytes);
                    if (!hash.equals(lastSkinHash) || cachedLauncherSkin == null) {
                        lastSkinHash = hash;
                        cachedLauncherSkin = decodeNativeImage(null, new ByteArrayInputStream(skinBytes));
                        changed = true;
                    }
                    boolean nextSlim = resolveSlim(cachedLauncherSkin, cfg.skinModel());
                    if (nextSlim != cachedSkinSlim) {
                        cachedSkinSlim = nextSlim;
                        changed = true;
                    }
                } else if (cachedLauncherSkin != null || !lastSkinHash.isEmpty()) {
                    lastSkinHash = "";
                    cachedLauncherSkin = null;
                    cachedSkinSlim = false;
                    changed = true;
                }
            } else if (cachedLauncherSkin != null || !lastSkinHash.isEmpty()) {
                lastSkinHash = "";
                cachedLauncherSkin = null;
                cachedSkinSlim = false;
                changed = true;
            }

            if (cfg.capeEnabled() && fp.cape().exists()) {
                byte[] capeBytes = LauncherWardrobeState.readValidatedCapeBytes(LauncherWardrobeState.capeFile(gameDir));
                if (capeBytes != null) {
                    String hash = LauncherWardrobeState.sha256Hex(capeBytes);
                    if (!hash.equals(lastCapeHash) || cachedLauncherCape == null) {
                        lastCapeHash = hash;
                        cachedLauncherCape = decodeNativeImage(null, new ByteArrayInputStream(capeBytes));
                        changed = true;
                    }
                } else if (cachedLauncherCape != null || !lastCapeHash.isEmpty()) {
                    lastCapeHash = "";
                    cachedLauncherCape = null;
                    changed = true;
                }
            } else if (cachedLauncherCape != null || !lastCapeHash.isEmpty()) {
                lastCapeHash = "";
                cachedLauncherCape = null;
                changed = true;
            }
        } catch (RuntimeException ignored) {}
        return changed;
    }

    private static boolean resolveSlim(PixelTex skin, LauncherWardrobeState.SkinModel configured) {
        if (configured == LauncherWardrobeState.SkinModel.SLIM) return true;
        if (configured == LauncherWardrobeState.SkinModel.WIDE) return false;
        if (skin == null || skin.h < skin.w || skin.w < 64) return false;
        int x1 = (54 * skin.w) / 64;
        int x2 = (55 * skin.w) / 64;
        int y1 = (20 * skin.h) / 64;
        int y2 = (31 * skin.h) / 64;
        int a1 = (skin.argb[y1 * skin.w + x1] >>> 24) & 0xFF;
        int a2 = (skin.argb[y1 * skin.w + x2] >>> 24) & 0xFF;
        int a3 = (skin.argb[y2 * skin.w + x1] >>> 24) & 0xFF;
        return a1 == 0 && a2 == 0 && a3 == 0;
    }

    private static PixelTex defaultSteveSkin() {
        PixelTex cached = RAW_TEX_CACHE.get("_default_steve");
        if (cached != null) return cached;
        int w = 64, h = 64;
        int[] p = new int[w * h];
        fillRect(p, w, 0, 0, 32, 16, 0xFFB88868);
        fillRect(p, w, 8, 0, 8, 8, 0xFF3E2B1E);
        fillRect(p, w, 8, 8, 8, 2, 0xFF3E2B1E);
        fillRect(p, w, 9, 12, 2, 1, 0xFF3B2C52);
        fillRect(p, w, 13, 12, 2, 1, 0xFF3B2C52);
        fillRect(p, w, 16, 16, 24, 16, 0xFF00999E);
        fillRect(p, w, 40, 16, 16, 16, 0xFF008B90);
        fillRect(p, w, 40, 22, 16, 10, 0xFFB88868);
        fillRect(p, w, 32, 48, 16, 16, 0xFF008B90);
        fillRect(p, w, 32, 54, 16, 10, 0xFFB88868);
        fillRect(p, w, 0, 16, 16, 16, 0xFF3E3B75);
        fillRect(p, w, 16, 48, 16, 16, 0xFF3E3B75);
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
