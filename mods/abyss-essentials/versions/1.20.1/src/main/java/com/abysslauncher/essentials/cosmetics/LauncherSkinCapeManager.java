package com.abysslauncher.essentials.cosmetics;

import com.abysslauncher.essentials.cosmetics.LauncherWardrobeState.SkinModel;
import com.abysslauncher.essentials.cosmetics.LauncherWardrobeState.SnapshotFingerprint;
import com.abysslauncher.essentials.cosmetics.LauncherWardrobeState.WardrobeConfig;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.model.ModelPart;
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
 * Live GPU texture manager for the active Launcher Skin & Cape (<gameDir>/abyss_wardrobe/).
 * - Hot-reloads automatically whenever the launcher modifies active_skin.png, active_cape.png, or config.json.
 * - Destroys old OpenGL textures on reload/shutdown so GPU memory never leaks on Android or PC.
 * - Renders a gently swaying 3D cape on Title Screen, Pause Screen, Settings, World Hosting & Studio previews.
 */
public final class LauncherSkinCapeManager {
    private static final long POLL_INTERVAL_MS = 1200L;
    private static final Identifier SKIN_TEX_ID = new Identifier("abyss_wardrobe", "launcher_skin");
    private static final Identifier CAPE_TEX_ID = new Identifier("abyss_wardrobe", "launcher_cape");
    private static final int FULL_LIGHT = 0x00F000F0;

    private static volatile SnapshotFingerprint lastFingerprint = SnapshotFingerprint.EMPTY;
    private static volatile long lastPollMs = 0L;
    private static volatile String lastSkinHash = "";
    private static volatile String lastCapeHash = "";
    private static volatile boolean skinLoaded = false;
    private static volatile boolean capeLoaded = false;
    private static volatile boolean skinSlim = false;
    private static volatile boolean autoSyncEnabled = true;

    private LauncherSkinCapeManager() {}

    public static Identifier activeSkinTexture() {
        return (autoSyncEnabled && skinLoaded) ? SKIN_TEX_ID : null;
    }

    public static Identifier activeCapeTexture() {
        return (autoSyncEnabled && capeLoaded) ? CAPE_TEX_ID : null;
    }

    public static boolean isSlimModel() {
        return skinSlim;
    }

    /** Lightweight poll safe to call every tick or on screen open (stat-checks only once every ~1.2s). */
    public static void poll(MinecraftClient client) {
        if (client == null) return;
        long now = System.currentTimeMillis();
        if (lastPollMs != 0L && now - lastPollMs < POLL_INTERVAL_MS) return;
        lastPollMs = now;
        reloadIfChanged(client, false);
    }

    /** Forces an immediate check & GPU upload on the render thread when a screen initializes or skin changes. */
    public static void refreshNow(MinecraftClient client) {
        if (client == null) return;
        lastPollMs = System.currentTimeMillis();
        reloadIfChanged(client, true);
    }

    private static void reloadIfChanged(MinecraftClient client, boolean forceCheck) {
        Path gameDir = FabricLoader.getInstance().getGameDir();
        SnapshotFingerprint fp = LauncherWardrobeState.fingerprint(gameDir);
        if (!forceCheck && fp.equals(lastFingerprint)) return;
        lastFingerprint = fp;

        WardrobeConfig cfg = LauncherWardrobeState.readConfig(LauncherWardrobeState.configFile(gameDir));
        autoSyncEnabled = cfg.autoSyncLauncher();
        if (!cfg.autoSyncLauncher()) {
            clearSkin(client);
            clearCape(client);
            return;
        }

        // Skin sync
        if (cfg.skinEnabled() && fp.skin().exists()) {
            byte[] bytes = LauncherWardrobeState.readValidatedSkinBytes(LauncherWardrobeState.skinFile(gameDir));
            if (bytes != null) {
                String hash = LauncherWardrobeState.sha256Hex(bytes);
                if (!hash.equals(lastSkinHash) || !skinLoaded) {
                    uploadTexture(client, SKIN_TEX_ID, bytes, true, cfg.skinModel(), hash);
                } else if (cfg.skinModel() == SkinModel.SLIM) {
                    skinSlim = true;
                } else if (cfg.skinModel() == SkinModel.WIDE) {
                    skinSlim = false;
                }
            } else {
                clearSkin(client);
            }
        } else {
            clearSkin(client);
        }

        // Cape sync
        if (cfg.capeEnabled() && fp.cape().exists()) {
            byte[] bytes = LauncherWardrobeState.readValidatedCapeBytes(LauncherWardrobeState.capeFile(gameDir));
            if (bytes != null) {
                String hash = LauncherWardrobeState.sha256Hex(bytes);
                if (!hash.equals(lastCapeHash) || !capeLoaded) {
                    uploadTexture(client, CAPE_TEX_ID, bytes, false, SkinModel.AUTO, hash);
                }
            } else {
                clearCape(client);
            }
        } else {
            clearCape(client);
        }
    }

    private static void uploadTexture(MinecraftClient client, Identifier id, byte[] pngBytes,
                                      boolean isSkin, SkinModel configuredModel, String hash) {
        Runnable task = () -> {
            NativeImage img = null;
            try {
                img = NativeImage.read(new ByteArrayInputStream(pngBytes));
                if (isSkin) {
                    skinSlim = resolveSlim(img, configuredModel);
                }
                safeDestroy(client, id);
                client.getTextureManager().registerTexture(id, new NativeImageBackedTexture(img));
                img = null;
                if (isSkin) {
                    lastSkinHash = hash;
                    skinLoaded = true;
                } else {
                    lastCapeHash = hash;
                    capeLoaded = true;
                }
            } catch (IOException | RuntimeException ex) {
                if (isSkin) clearSkin(client); else clearCape(client);
            } finally {
                if (img != null) img.close();
            }
        };
        if (client.isOnThread()) {
            task.run();
        } else {
            client.execute(task);
        }
    }

    private static boolean resolveSlim(NativeImage img, SkinModel configured) {
        if (configured == SkinModel.SLIM) return true;
        if (configured == SkinModel.WIDE) return false;
        // Standard Mojang auto-detection for 64x64 (or scaled 1:1) skins: right arm pixel (54..55, 20) alpha==0 => slim
        int w = img.getWidth();
        int h = img.getHeight();
        if (w == h && w >= 64) {
            int x1 = (54 * w) / 64;
            int x2 = (55 * w) / 64;
            int y1 = (20 * h) / 64;
            int y2 = (31 * h) / 64;
            int a1 = (img.getColor(x1, y1) >>> 24) & 0xFF;
            int a2 = (img.getColor(x2, y1) >>> 24) & 0xFF;
            int a3 = (img.getColor(x1, y2) >>> 24) & 0xFF;
            return a1 == 0 && a2 == 0 && a3 == 0;
        }
        return false;
    }

    private static void clearSkin(MinecraftClient client) {
        if (skinLoaded) {
            skinLoaded = false;
            lastSkinHash = "";
            if (client != null) {
                if (client.isOnThread()) safeDestroy(client, SKIN_TEX_ID);
                else client.execute(() -> safeDestroy(client, SKIN_TEX_ID));
            }
        }
    }

    private static void clearCape(MinecraftClient client) {
        if (capeLoaded) {
            capeLoaded = false;
            lastCapeHash = "";
            if (client != null) {
                if (client.isOnThread()) safeDestroy(client, CAPE_TEX_ID);
                else client.execute(() -> safeDestroy(client, CAPE_TEX_ID));
            }
        }
    }

    public static void release(MinecraftClient client) {
        skinLoaded = false;
        capeLoaded = false;
        lastSkinHash = "";
        lastCapeHash = "";
        lastFingerprint = SnapshotFingerprint.EMPTY;
        lastPollMs = 0L;
        if (client != null) {
            safeDestroy(client, SKIN_TEX_ID);
            safeDestroy(client, CAPE_TEX_ID);
        }
    }

    private static void safeDestroy(MinecraftClient client, Identifier id) {
        try {
            client.getTextureManager().destroyTexture(id);
        } catch (RuntimeException ignored) {}
    }

    /**
     * Renders a crisp swaying 3D Minecraft cape on the back of a standalone preview player
     * (Title Screen, Pause Screen, Settings, World Hosting & Wardrobe Studio) using active_cape.png.
     */
    public static void renderPreviewCape(MatrixStack ms, VertexConsumerProvider vcs, ModelPart body,
                                         int light, float timeSec, boolean walking) {
        Identifier capeId = activeCapeTexture();
        if (capeId == null || ms == null || vcs == null || body == null) return;
        ms.push();
        body.rotate(ms);
        ms.translate(0f, 0f, 0.135f);
        float sway = walking ? (26f + (float) Math.sin(timeSec * 8f) * 9f)
                : (9f + (float) Math.sin(timeSec * 1.9f) * 3.5f);
        ms.multiply(RotationAxis.POSITIVE_X.rotationDegrees(sway));
        float hw = 5f / 16f;
        float h = 16f / 16f;
        float t = 1f / 16f;
        int l = light > 0 ? light : FULL_LIGHT;
        VertexConsumer vc = vcs.getBuffer(RenderLayer.getEntityCutoutNoCull(capeId));
        MatrixStack.Entry entry = ms.peek();
        // Minecraft 64x32 cape sheet UV coordinates
        // Back face (outer visible cape art: u=1..11, v=1..17)
        emitQuad(vc, entry, l, hw, h, t, -hw, h, t, -hw, 0f, t, hw, 0f, t,
                1f / 64f, 1f / 32f, 11f / 64f, 17f / 32f, 0, 0, 1, 255);
        // Inner face (u=12..22, v=1..17)
        emitQuad(vc, entry, l, -hw, h, 0f, hw, h, 0f, hw, 0f, 0f, -hw, 0f, 0f,
                12f / 64f, 1f / 32f, 22f / 64f, 17f / 32f, 0, 0, -1, 200);
        // Left edge
        emitQuad(vc, entry, l, -hw, h, t, -hw, h, 0f, -hw, 0f, 0f, -hw, 0f, t,
                0f / 64f, 1f / 32f, 1f / 64f, 17f / 32f, -1, 0, 0, 195);
        // Right edge
        emitQuad(vc, entry, l, hw, h, 0f, hw, h, t, hw, 0f, t, hw, 0f, 0f,
                11f / 64f, 1f / 32f, 12f / 64f, 17f / 32f, 1, 0, 0, 210);
        // Top edge
        emitQuad(vc, entry, l, -hw, 0f, 0f, hw, 0f, 0f, hw, 0f, t, -hw, 0f, t,
                1f / 64f, 0f / 32f, 11f / 64f, 1f / 32f, 0, -1, 0, 240);
        // Bottom edge
        emitQuad(vc, entry, l, -hw, h, t, hw, h, t, hw, h, 0f, -hw, h, 0f,
                11f / 64f, 0f / 32f, 21f / 64f, 1f / 32f, 0, 1, 0, 175);
        ms.pop();
    }

    private static void emitQuad(VertexConsumer vc, MatrixStack.Entry entry, int light,
                                 float x1, float y1, float z1, float x2, float y2, float z2,
                                 float x3, float y3, float z3, float x4, float y4, float z4,
                                 float u1, float v1, float u2, float v2,
                                 float nx, float ny, float nz, int shade) {
        vc.vertex(entry.getPositionMatrix(), x1, y1, z1).color(shade, shade, shade, 255).texture(u1, v2).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry.getNormalMatrix(), nx, ny, nz).next();
        vc.vertex(entry.getPositionMatrix(), x2, y2, z2).color(shade, shade, shade, 255).texture(u2, v2).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry.getNormalMatrix(), nx, ny, nz).next();
        vc.vertex(entry.getPositionMatrix(), x3, y3, z3).color(shade, shade, shade, 255).texture(u2, v1).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry.getNormalMatrix(), nx, ny, nz).next();
        vc.vertex(entry.getPositionMatrix(), x4, y4, z4).color(shade, shade, shade, 255).texture(u1, v1).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry.getNormalMatrix(), nx, ny, nz).next();
    }
}
