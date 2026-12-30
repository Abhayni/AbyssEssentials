package com.abysslauncher.essentials.ui;

import java.util.UUID;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.session.Session;
import net.minecraft.client.util.DefaultSkinHelper;
import net.minecraft.client.util.SkinTextures;
import net.minecraft.util.Identifier;

/**
 * Shared flat matte-charcoal UI design system for Abyss Essentials.
 * Matches the crisp Minecraft-native dark panel layout with 1px beveled highlights/shadows,
 * sliding ON/OFF toggle switches, red square notification badges, pixel-crisp drawn icons
 * (zero Unicode glyph tofu issues on Windows or Android), and standing character previews.
 *
 * 100% original Abyss branding — zero proprietary assets or paid store elements.
 */
public final class AbyssUiTheme {
    // Core flat matte charcoal palette
    public static final int DIM_OVERLAY   = 0x99000000;
    public static final int PANEL_BG      = 0xF5181818;
    public static final int SIDEBAR_BG    = 0xF51E1E1E;
    public static final int HEADER_BG     = 0xF5202020;
    public static final int ROW_BG        = 0xFF232323;
    public static final int ROW_HOVER     = 0xFF2B2B2B;
    public static final int INPUT_BG      = 0xFF141414;

    public static final int BTN_BG        = 0xFF2E2E2E;
    public static final int BTN_HOVER     = 0xFF3C3C3C;
    public static final int BTN_DISABLED  = 0xFF222222;

    public static final int PRIMARY_BG    = 0xFF1E78D8;
    public static final int PRIMARY_HOVER = 0xFF2A88EB;
    public static final int PRIMARY_LIGHT = 0xFF4CA0F4;
    public static final int PRIMARY_DARK  = 0xFF0E4785;

    public static final int BORDER_OUTER  = 0xFF0B0B0B;
    public static final int BORDER_LIGHT  = 0xFF4A4A4A;
    public static final int BORDER_DARK   = 0xFF141414;
    public static final int DIVIDER       = 0xFF323232;

    public static final int ACCENT_BLUE   = 0xFF3BA4FF;
    public static final int ACCENT_CYAN   = 0xFF22D3EE;
    public static final int STATUS_GREEN  = 0xFF3FD466;
    public static final int FREE_GREEN_BG = 0xFF1E8E46;
    public static final int STATUS_AMBER  = 0xFFF5A623;
    public static final int BADGE_RED     = 0xFFD12F2F;
    public static final int BADGE_BORDER  = 0xFF7A1515;

    public static final int TEXT          = 0xFFF2F2F2;
    public static final int TEXT_MUTED    = 0xFFA0A0A0;
    public static final int TEXT_DIM      = 0xFF6B6B6B;

    public enum Icon {
        NONE, DIAMOND, INVITE, SOCIAL, PICTURES, SETTINGS, FOLDER,
        WARDROBE, GLOBE, SIGNAL, BELL, BELL_OFF, FULLSCREEN,
        CLOSE, SEARCH, PLUS, REFRESH, ENVELOPE, CHEVRON_DOWN, DROPDOWN_ARROWS,
        DOWNLOAD, CHECK, SMILE
    }

    private AbyssUiTheme() {}

    /** Flat matte modal panel with crisp 1px outer border and inner top-left highlight. */
    public static void drawPanel(DrawContext ctx, int x, int y, int w, int h) {
        drawPanel(ctx, x, y, w, h, PANEL_BG);
    }

    public static void drawPanel(DrawContext ctx, int x, int y, int w, int h, int bg) {
        ctx.fill(x, y, x + w, y + h, BORDER_OUTER);
        ctx.fill(x + 1, y + 1, x + w - 1, y + h - 1, bg);
        ctx.fill(x + 1, y + 1, x + w - 1, y + 2, 0xFF353535);
        ctx.fill(x + 1, y + 1, x + 2, y + h - 1, 0xFF2F2F2F);
        ctx.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, 0xFF101010);
        ctx.fill(x + w - 2, y + 1, x + w - 1, y + h - 1, 0xFF101010);
    }

    /** Exact Minecraft-style flat matte beveled button matching all 4 reference photos. */
    public static void drawBeveledBox(DrawContext ctx, int x, int y, int w, int h,
                                      int fill, int topLight, int botDark, int outer) {
        ctx.fill(x, y, x + w, y + h, outer);
        ctx.fill(x + 1, y + 1, x + w - 1, y + h - 1, fill);
        if (w > 2 && h > 2) {
            ctx.fill(x + 1, y + 1, x + w - 1, y + 2, topLight);
            ctx.fill(x + 1, y + 1, x + 2, y + h - 1, topLight);
            ctx.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, botDark);
            ctx.fill(x + w - 2, y + 1, x + w - 1, y + h - 1, botDark);
        }
    }

    public static void drawButton(DrawContext ctx, TextRenderer tr, int x, int y, int w, int h,
                                  String label, boolean hovered, boolean primary, boolean enabled) {
        int fill = !enabled ? BTN_DISABLED : primary ? (hovered ? PRIMARY_HOVER : PRIMARY_BG) : (hovered ? BTN_HOVER : BTN_BG);
        int light = !enabled ? 0xFF2A2A2A : primary ? PRIMARY_LIGHT : (hovered ? 0xFF5C5C5C : BORDER_LIGHT);
        int dark = primary ? PRIMARY_DARK : BORDER_DARK;
        drawBeveledBox(ctx, x, y, w, h, fill, light, dark, BORDER_OUTER);
        int col = !enabled ? TEXT_DIM : TEXT;
        if (label != null && !label.isEmpty()) {
            String shown = trimToWidth(tr, label, Math.max(8, w - 8));
            ctx.drawTextWithShadow(tr, shown, x + (w - tr.getWidth(shown)) / 2, y + (h - 8) / 2, col);
        }
    }

    public static void drawIconSquare(DrawContext ctx, int x, int y, int size, Icon icon, boolean hovered, boolean active) {
        int fill = active ? 0xFF333C47 : (hovered ? BTN_HOVER : BTN_BG);
        int light = active ? ACCENT_BLUE : (hovered ? 0xFF5C5C5C : BORDER_LIGHT);
        drawBeveledBox(ctx, x, y, size, size, fill, light, BORDER_DARK, BORDER_OUTER);
        drawIcon(ctx, icon, x + (size - 10) / 2, y + (size - 10) / 2, active ? TEXT : (hovered ? 0xFFFFFFFF : 0xFFDCDCDC));
    }

    /** Crisp red square notification count badge positioned directly left of the Social button. */
    public static void drawBadge(DrawContext ctx, TextRenderer tr, int x, int y, int size, int count) {
        if (count <= 0) return;
        String text = count > 99 ? "99" : String.valueOf(count);
        int w = Math.max(size, tr.getWidth(text) + 8);
        drawBeveledBox(ctx, x, y, w, size, BADGE_RED, 0xFFEA5353, BADGE_BORDER, BORDER_OUTER);
        ctx.drawTextWithShadow(tr, text, x + (w - tr.getWidth(text)) / 2, y + (size - 8) / 2, 0xFFFFFFFF);
    }

    /** Green "FREE" pill shown beside the Wardrobe button (100% free — no paid store). */
    public static void drawFreeTag(DrawContext ctx, TextRenderer tr, int x, int y, int h) {
        String label = "FREE";
        int w = tr.getWidth(label) + 10;
        drawBeveledBox(ctx, x, y, w, h, FREE_GREEN_BG, 0xFF35B864, 0xFF11572A, BORDER_OUTER);
        ctx.drawTextWithShadow(tr, label, x + (w - tr.getWidth(label)) / 2, y + (h - 8) / 2, 0xFFFFFFFF);
    }

    /** Exact sliding ON/OFF toggle switch from reference Photo 2 ("Cheats"). */
    public static void drawToggleSwitch(DrawContext ctx, int x, int y, boolean on) {
        int w = 24;
        int h = 12;
        ctx.fill(x, y, x + w, y + h, BORDER_OUTER);
        ctx.fill(x + 1, y + 1, x + w - 1, y + h - 1, on ? PRIMARY_BG : 0xFF303030);
        // Inner thumb
        int thumbW = 10;
        int thumbX = on ? (x + w - thumbW - 1) : (x + 1);
        drawBeveledBox(ctx, thumbX, y + 1, thumbW, h - 2, on ? 0xFFF2F2F2 : 0xFF8C8C8C,
                on ? 0xFFFFFFFF : 0xFFAFAFAF, on ? 0xFFC5C5C5 : 0xFF555555, BORDER_OUTER);
        // Small O / I indicator on empty side
        if (!on) {
            ctx.fill(x + 15, y + 4, x + 19, y + 8, 0xFF666666);
            ctx.fill(x + 16, y + 5, x + 18, y + 7, 0xFF303030);
        } else {
            ctx.fill(x + 5, y + 4, x + 7, y + 8, 0xFFFFFFFF);
        }
    }

    /** Exact horizontal hairline section divider: "───── Selected ─────". */
    public static void drawSectionHeader(DrawContext ctx, TextRenderer tr, int x, int w, int y, String label) {
        int textW = tr.getWidth(label);
        int textX = x + (w - textW) / 2;
        int lineY = y + 4;
        if (textX - 6 > x) ctx.fill(x, lineY, textX - 6, lineY + 1, 0xFF424242);
        ctx.drawTextWithShadow(tr, label, textX, y, TEXT_MUTED);
        if (textX + textW + 6 < x + w) ctx.fill(textX + textW + 6, lineY, x + w, lineY + 1, 0xFF424242);
    }

    /** Exact matte dropdown box with double diamond arrows from reference Photo 2. */
    public static void drawDropdown(DrawContext ctx, TextRenderer tr, int x, int y, int w, int h,
                                    String value, boolean hovered) {
        drawBeveledBox(ctx, x, y, w, h, hovered ? 0xFF323232 : INPUT_BG,
                hovered ? BORDER_LIGHT : 0xFF343434, 0xFF0A0A0A, BORDER_OUTER);
        String shown = trimToWidth(tr, value, Math.max(10, w - 20));
        ctx.drawTextWithShadow(tr, shown, x + 7, y + (h - 8) / 2, TEXT);
        drawIcon(ctx, Icon.DROPDOWN_ARROWS, x + w - 13, y + (h - 10) / 2, TEXT_MUTED);
    }

    /** Exact bottom-right toast card "[ ✉ Invite sent to <name> ]" from reference Photo 3. */
    public static void drawToast(DrawContext ctx, TextRenderer tr, int rightX, int y, String text) {
        String shown = trimToWidth(tr, text, 210);
        int w = tr.getWidth(shown) + 28;
        int h = 20;
        int x = rightX - w;
        drawPanel(ctx, x, y, w, h, 0xF51A1A1A);
        drawIcon(ctx, Icon.ENVELOPE, x + 6, y + 5, TEXT);
        ctx.drawTextWithShadow(tr, shown, x + 20, y + 6, TEXT);
    }

    /**
     * Renders a TRUE 3D standing player character on the left side of the menus:
     * - In-game (client.player != null): live 3D player entity rotating toward cursor!
     * - Title Screen / Offline (client.player == null): real 3D PlayerEntityModel (wide/slim)
     *   with smooth idle sway, head mouse-tracking, AND all equipped .geo.json 3D cosmetics!
     */
    public static void drawCharacterPreview(DrawContext ctx, MinecraftClient client,
                                            int centerX, int bottomY, int scale, int mouseX, int mouseY) {
        drawCharacterPreview(ctx, client, centerX, bottomY, scale, mouseX, mouseY, Float.NaN);
    }

    public static void drawCharacterPreview(DrawContext ctx, MinecraftClient client,
                                            int centerX, int bottomY, int scale,
                                            int mouseX, int mouseY, float overrideYawDeg) {
        if (client == null) return;
        if (client.player != null && client.world != null) {
            try {
                // Remember player's real skin texture so Title Screen shows the exact same skin after leaving a world!
                SkinTextures live = client.player.getSkinTextures();
                if (live != null && live.texture() != null) {
                    lastKnownPlayerSkin = live;
                }
                int boxW = scale * 2 + 28;
                int boxH = scale * 3 + 22;
                int x1 = centerX - boxW / 2;
                int y1 = bottomY - boxH;
                float savedYaw = client.player.bodyYaw, savedHead = client.player.headYaw, savedBody = client.player.getYaw();
                try {
                    if (!Float.isNaN(overrideYawDeg)) {
                        client.player.bodyYaw = overrideYawDeg;
                        client.player.headYaw = overrideYawDeg;
                        client.player.setYaw(overrideYawDeg);
                    }
                    InventoryScreen.drawEntity(ctx, x1, y1, x1 + boxW, bottomY,
                            scale, 0.0625f, Float.isNaN(overrideYawDeg) ? (float) mouseX : centerX,
                            Float.isNaN(overrideYawDeg) ? (float) mouseY : (bottomY - scale * 1.3f), client.player);
                } finally {
                    if (!Float.isNaN(overrideYawDeg)) {
                        client.player.bodyYaw = savedYaw;
                        client.player.headYaw = savedHead;
                        client.player.setYaw(savedBody);
                    }
                }
                return;
            } catch (RuntimeException ignored) {
                // Fall through cleanly to standalone 3D PlayerEntityModel.
            }
        }
        try {
            drawStandalone3DPlayer(ctx, client, client.getSession(), centerX, bottomY, scale, mouseX, mouseY, overrideYawDeg);
        } catch (RuntimeException ignored) {
            drawSkinStandee(ctx, client, client.getSession(), centerX, bottomY, Math.max(2, scale / 10));
        }
    }

    private static net.minecraft.client.render.entity.model.PlayerEntityModel<?> cachedWideModel;
    private static net.minecraft.client.render.entity.model.PlayerEntityModel<?> cachedSlimModel;
    private static volatile SkinTextures lastKnownPlayerSkin;
    private static final java.util.Map<UUID, SkinTextures> FETCHED_SKIN_CACHE = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Set<UUID> FETCH_REQUESTED_UUIDS = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /**
     * Resolves the player's REAL Minecraft skin on Title Screen / Studio / Emote Cards:
     * 1. Live in-game player skin (client.player.getSkinTextures())
     * 2. Cached async skin fetched from Mojang/launcher SkinProvider
     * 3. Cached lastKnownPlayerSkin from the current play session
     * 4. Triggers one-time async fetchSkinTextures(profile) so custom skins appear automatically on launch!
     * 5. Falls back to DefaultSkinHelper only while loading or fully offline.
     */
    public static SkinTextures resolveRealPlayerSkin(MinecraftClient client, Session session) {
        com.abysslauncher.essentials.cosmetics.LauncherSkinCapeManager.poll(client);
        Identifier launcherSkin = com.abysslauncher.essentials.cosmetics.LauncherSkinCapeManager.activeSkinTexture();
        Identifier launcherCape = com.abysslauncher.essentials.cosmetics.LauncherSkinCapeManager.activeCapeTexture();
        if (launcherSkin != null) {
            SkinTextures.Model m = com.abysslauncher.essentials.cosmetics.LauncherSkinCapeManager.isSlimModel()
                    ? SkinTextures.Model.SLIM : SkinTextures.Model.WIDE;
            return new SkinTextures(launcherSkin, null, launcherCape, launcherCape, m, true);
        }
        if (client != null && client.player != null) {
            SkinTextures live = client.player.getSkinTextures();
            if (live != null && live.texture() != null) {
                lastKnownPlayerSkin = live;
                return live;
            }
        }
        UUID uuid = (session != null && session.getUuidOrNull() != null)
                ? session.getUuidOrNull()
                : UUID.nameUUIDFromBytes("OfflinePlayer:Steve".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String name = (session != null && session.getUsername() != null && !session.getUsername().isBlank())
                ? session.getUsername() : "Player";
        SkinTextures cached = FETCHED_SKIN_CACHE.get(uuid);
        if (cached != null) return cached;
        if (client != null && client.getSkinProvider() != null) {
            try {
                com.mojang.authlib.GameProfile profile = (client.getGameProfile() != null
                        && client.getGameProfile().getId() != null)
                        ? client.getGameProfile()
                        : new com.mojang.authlib.GameProfile(uuid, name);
                if (FETCH_REQUESTED_UUIDS.add(profile.getId())) {
                    client.getSkinProvider().fetchSkinTextures(profile).thenAccept(tex -> {
                        if (tex != null) {
                            FETCHED_SKIN_CACHE.put(profile.getId(), tex);
                            FETCHED_SKIN_CACHE.put(uuid, tex);
                            lastKnownPlayerSkin = tex;
                        }
                    });
                }
                SkinTextures immediate = client.getSkinProvider().getSkinTextures(profile);
                if (immediate != null && immediate.texture() != null
                        && !immediate.texture().equals(DefaultSkinHelper.getSkinTextures(uuid).texture())) {
                    FETCHED_SKIN_CACHE.put(uuid, immediate);
                    lastKnownPlayerSkin = immediate;
                    return immediate;
                }
            } catch (RuntimeException ignored) {}
        }
        if (lastKnownPlayerSkin != null) return lastKnownPlayerSkin;
        return DefaultSkinHelper.getSkinTextures(uuid);
    }

    private static void drawStandalone3DPlayer(DrawContext ctx, MinecraftClient client, Session session, int centerX, int bottomY,
                                               int scale, int mouseX, int mouseY, float overrideYawDeg) {
        SkinTextures skin = resolveRealPlayerSkin(client, session);
        boolean slim = skin.model() == SkinTextures.Model.SLIM;
        var model = getStandaloneModel(slim);

        float t = (System.currentTimeMillis() % 100_000L) / 1000.0f;
        float swayYaw = (float) Math.sin(t * 0.9f) * 14f;
        float relX = Math.max(-1f, Math.min(1f, (mouseX - centerX) / 90f));
        float relY = Math.max(-1f, Math.min(1f, (mouseY - (bottomY - scale * 1.6f)) / 90f));
        float bodyYaw = Float.isNaN(overrideYawDeg) ? (swayYaw + relX * 18f) : overrideYawDeg;

        // Reset pivots cleanly before applying idle / walk / live 3D emote pose
        model.head.pivotY = 0f;
        model.body.pivotY = 0f;
        model.rightArm.pivotY = 2f;
        model.leftArm.pivotY = 2f;
        model.rightLeg.pivotY = 12f;
        model.leftLeg.pivotY = 12f;

        boolean walking = com.abysslauncher.essentials.cosmetics.AbyssCosmeticsFeatureRenderer.PREVIEW_WALK_MODE;
        if (walking) {
            float wt = t * 6.8f;
            float stride = (float) Math.sin(wt) * 0.65f;
            model.head.yaw = Float.isNaN(overrideYawDeg) ? (relX * 0.25f) : 0f;
            model.head.pitch = Float.isNaN(overrideYawDeg) ? (relY * 0.15f) : (float) Math.sin(wt * 0.5f) * 0.04f;
            model.head.roll = 0f;
            model.body.yaw = 0f;
            model.body.pitch = 0.06f;
            model.body.roll = 0f;
            model.rightArm.pitch = -stride * 0.85f;
            model.rightArm.yaw = 0f;
            model.rightArm.roll = 0.06f;
            model.leftArm.pitch = stride * 0.85f;
            model.leftArm.yaw = 0f;
            model.leftArm.roll = -0.06f;
            model.rightLeg.pitch = stride;
            model.rightLeg.roll = 0f;
            model.leftLeg.pitch = -stride;
            model.leftLeg.roll = 0f;
        } else {
            // Subtle idle pose + mouse-tracking head
            model.head.yaw = Float.isNaN(overrideYawDeg) ? (relX * 0.35f) : 0f;
            model.head.pitch = Float.isNaN(overrideYawDeg) ? (relY * 0.22f) : 0f;
            model.head.roll = 0f;
            model.body.yaw = 0f;
            model.body.pitch = 0f;
            model.body.roll = 0f;
            float armSwing = (float) Math.sin(t * 1.6f) * 0.06f;
            model.rightArm.pitch = armSwing;
            model.rightArm.yaw = 0f;
            model.leftArm.pitch = -armSwing;
            model.leftArm.yaw = 0f;
            model.rightArm.roll = 0.05f + (float) Math.sin(t * 1.1f) * 0.02f;
            model.leftArm.roll = -0.05f - (float) Math.sin(t * 1.1f) * 0.02f;
            model.rightLeg.pitch = 0f;
            model.rightLeg.roll = 0f;
            model.leftLeg.pitch = 0f;
            model.leftLeg.roll = 0f;
        }

        // Apply active live Abyss 3D Emote pose directly on Title Screen / Wardrobe / EmotesScreen character!
        var emotePose = com.abysslauncher.essentials.cosmetics.EmoteState.sampleLocal(System.currentTimeMillis());
        if (emotePose.weight() > 0.001f) {
            float w = emotePose.weight();
            model.head.pitch = com.abysslauncher.essentials.cosmetics.EmoteState.lerp(model.head.pitch, emotePose.headPitch(), w);
            model.head.yaw = com.abysslauncher.essentials.cosmetics.EmoteState.lerp(model.head.yaw, emotePose.headYaw(), w);
            model.head.roll = com.abysslauncher.essentials.cosmetics.EmoteState.lerp(model.head.roll, emotePose.headRoll(), w);
            model.body.pitch = com.abysslauncher.essentials.cosmetics.EmoteState.lerp(model.body.pitch, emotePose.bodyPitch(), w);
            model.body.yaw = com.abysslauncher.essentials.cosmetics.EmoteState.lerp(model.body.yaw, emotePose.bodyYaw(), w);
            model.body.roll = com.abysslauncher.essentials.cosmetics.EmoteState.lerp(model.body.roll, emotePose.bodyRoll(), w);
            model.rightArm.pitch = com.abysslauncher.essentials.cosmetics.EmoteState.lerp(model.rightArm.pitch, emotePose.rArmPitch(), w);
            model.rightArm.yaw = com.abysslauncher.essentials.cosmetics.EmoteState.lerp(model.rightArm.yaw, emotePose.rArmYaw(), w);
            model.rightArm.roll = com.abysslauncher.essentials.cosmetics.EmoteState.lerp(model.rightArm.roll, emotePose.rArmRoll(), w);
            model.leftArm.pitch = com.abysslauncher.essentials.cosmetics.EmoteState.lerp(model.leftArm.pitch, emotePose.lArmPitch(), w);
            model.leftArm.yaw = com.abysslauncher.essentials.cosmetics.EmoteState.lerp(model.leftArm.yaw, emotePose.lArmYaw(), w);
            model.leftArm.roll = com.abysslauncher.essentials.cosmetics.EmoteState.lerp(model.leftArm.roll, emotePose.lArmRoll(), w);
            model.rightLeg.pitch = com.abysslauncher.essentials.cosmetics.EmoteState.lerp(model.rightLeg.pitch, emotePose.rLegPitch(), w);
            model.rightLeg.roll = com.abysslauncher.essentials.cosmetics.EmoteState.lerp(model.rightLeg.roll, emotePose.rLegRoll(), w);
            model.leftLeg.pitch = com.abysslauncher.essentials.cosmetics.EmoteState.lerp(model.leftLeg.pitch, emotePose.lLegPitch(), w);
            model.leftLeg.roll = com.abysslauncher.essentials.cosmetics.EmoteState.lerp(model.leftLeg.roll, emotePose.lLegRoll(), w);
            float dy = emotePose.bodyOffsetY() * w;
            model.head.pivotY += dy;
            model.body.pivotY += dy;
            model.rightArm.pivotY += dy;
            model.leftArm.pivotY += dy;
            model.rightLeg.pivotY += dy;
            model.leftLeg.pivotY += dy;
        }

        model.hat.copyTransform(model.head); model.jacket.copyTransform(model.body); model.rightSleeve.copyTransform(model.rightArm); model.leftSleeve.copyTransform(model.leftArm); model.rightPants.copyTransform(model.rightLeg); model.leftPants.copyTransform(model.leftLeg); //
        // of head/body/rightArm/leftArm/rightLeg/leftLeg. Calling copyTransform or rendering them
        // separately double-applies pivot offsets (causing floating double arms and lower legs!).
        // Soft ground shadow oval under feet
        int shadowW = Math.max(20, Math.round(scale * 1.25f));
        ctx.fill(centerX - shadowW / 2, bottomY - 2, centerX + shadowW / 2, bottomY + 2, 0x55000000);

        ctx.draw();
        net.minecraft.client.render.DiffuseLighting.method_34742();
        var ms = ctx.getMatrices();
        ms.push();
        float bobPx = (float) Math.sin(t * 1.8f) * 1.2f;
        ms.translate(centerX, bottomY - scale * 1.52f + bobPx, 120f);
        ms.scale(scale, scale, scale);
        ms.multiply(net.minecraft.util.math.RotationAxis.POSITIVE_Y.rotationDegrees(180f + bodyYaw));
        ms.multiply(net.minecraft.util.math.RotationAxis.POSITIVE_X.rotationDegrees(-6f));

        final int fullLight = 0x00F000F0;
        final int overlay = net.minecraft.client.render.OverlayTexture.DEFAULT_UV;
        final Identifier tex = skin.texture();
        var vertexConsumers = ctx.getVertexConsumers();
        var vc = vertexConsumers.getBuffer(RenderLayer.getEntityTranslucent(tex));
        model.head.render(ms, vc, fullLight, overlay); model.hat.render(ms, vc, fullLight, overlay);
        model.body.render(ms, vc, fullLight, overlay); model.jacket.render(ms, vc, fullLight, overlay);
        model.rightArm.render(ms, vc, fullLight, overlay); model.rightSleeve.render(ms, vc, fullLight, overlay);
        model.leftArm.render(ms, vc, fullLight, overlay); model.leftSleeve.render(ms, vc, fullLight, overlay);
        model.rightLeg.render(ms, vc, fullLight, overlay); model.rightPants.render(ms, vc, fullLight, overlay);
        model.leftLeg.render(ms, vc, fullLight, overlay); model.leftPants.render(ms, vc, fullLight, overlay);
        if (com.abysslauncher.essentials.cosmetics.AbyssCosmeticsFeatureRenderer.ACTIVE_EQUIPPED.get("cape") == null) {
                com.abysslauncher.essentials.cosmetics.LauncherSkinCapeManager
                        .renderPreviewCape(ms, vertexConsumers, model.body, fullLight, t, walking);
            }
            com.abysslauncher.essentials.cosmetics.AbyssCosmeticsFeatureRenderer
                .renderStandalonePreview(ms, vertexConsumers, model, fullLight);
        ctx.draw();
        ms.pop();
        net.minecraft.client.render.DiffuseLighting.enableGuiDepthLighting();
    }

    /**
     * Renders a crisp LIVE 3D animated player miniature performing a specific emote ID —
     * used in EVERY Wardrobe Emotes Studio card, 3x3 Wheel Editor slot, and Circular Emote Wheel node!
     */
    public static void drawEmotePreviewCharacter(DrawContext ctx, MinecraftClient client, String emoteId,
                                                 int centerX, int centerY, int scale, float yawDeg) {
        if (emoteId == null || emoteId.isBlank()) return;
        try {
            Session session = client != null ? client.getSession() : null;
            SkinTextures skin = resolveRealPlayerSkin(client, session);
            var model = getStandaloneModel(skin.model() == SkinTextures.Model.SLIM);

            // Reset transforms cleanly
            model.head.pivotY = 0f; model.body.pivotY = 0f;
            model.rightArm.pivotY = 2f; model.leftArm.pivotY = 2f;
            model.rightLeg.pivotY = 12f; model.leftLeg.pivotY = 12f;
            model.head.pitch = 0f; model.head.yaw = 0f; model.head.roll = 0f;
            model.body.pitch = 0f; model.body.yaw = 0f; model.body.roll = 0f;
            model.rightArm.pitch = 0f; model.rightArm.yaw = 0f; model.rightArm.roll = 0f;
            model.leftArm.pitch = 0f; model.leftArm.yaw = 0f; model.leftArm.roll = 0f;
            model.rightLeg.pitch = 0f; model.rightLeg.roll = 0f;
            model.leftLeg.pitch = 0f; model.leftLeg.roll = 0f;

            var p = com.abysslauncher.essentials.cosmetics.EmoteState.sampleEmotePreview(emoteId, System.currentTimeMillis());
            if (p.weight() > 0.001f) {
                model.head.pitch = p.headPitch(); model.head.yaw = p.headYaw(); model.head.roll = p.headRoll();
                model.body.pitch = p.bodyPitch(); model.body.yaw = p.bodyYaw(); model.body.roll = p.bodyRoll();
                model.rightArm.pitch = p.rArmPitch(); model.rightArm.yaw = p.rArmYaw(); model.rightArm.roll = p.rArmRoll();
                model.leftArm.pitch = p.lArmPitch(); model.leftArm.yaw = p.lArmYaw(); model.leftArm.roll = p.lArmRoll();
                model.rightLeg.pitch = p.rLegPitch(); model.rightLeg.roll = p.rLegRoll();
                model.leftLeg.pitch = p.lLegPitch(); model.leftLeg.roll = p.lLegRoll();
                float dy = p.bodyOffsetY() * 0.65f;
                model.head.pivotY += dy; model.body.pivotY += dy;
                model.rightArm.pivotY += dy; model.leftArm.pivotY += dy;
                model.rightLeg.pivotY += dy; model.leftLeg.pivotY += dy;
            }
            model.hat.copyTransform(model.head); model.jacket.copyTransform(model.body); model.rightSleeve.copyTransform(model.rightArm); model.leftSleeve.copyTransform(model.leftArm); model.rightPants.copyTransform(model.rightLeg); model.leftPants.copyTransform(model.leftLeg);
            ctx.draw();
            net.minecraft.client.render.DiffuseLighting.method_34742();
            var ms = ctx.getMatrices();
            ms.push();
            // Exact MC player bounds: head top = -0.5, feet bottom = +1.5 (midpoint = +0.5, total height = 2.0 units)
            ms.translate(centerX, centerY - scale * 0.5f, 118f);
            ms.scale(scale, scale, scale);
            ms.multiply(net.minecraft.util.math.RotationAxis.POSITIVE_Y.rotationDegrees(180f + yawDeg));
            ms.multiply(net.minecraft.util.math.RotationAxis.POSITIVE_X.rotationDegrees(-8f));

            final int fullLight = 0x00F000F0;
            final int overlay = net.minecraft.client.render.OverlayTexture.DEFAULT_UV;
            final Identifier tex = skin.texture();
            var vertexConsumers = ctx.getVertexConsumers();
            var vc = vertexConsumers.getBuffer(RenderLayer.getEntityTranslucent(tex));
            model.head.render(ms, vc, fullLight, overlay); model.hat.render(ms, vc, fullLight, overlay);
            model.body.render(ms, vc, fullLight, overlay); model.jacket.render(ms, vc, fullLight, overlay);
            model.rightArm.render(ms, vc, fullLight, overlay); model.rightSleeve.render(ms, vc, fullLight, overlay);
            model.leftArm.render(ms, vc, fullLight, overlay); model.leftSleeve.render(ms, vc, fullLight, overlay);
            model.rightLeg.render(ms, vc, fullLight, overlay); model.rightPants.render(ms, vc, fullLight, overlay);
            model.leftLeg.render(ms, vc, fullLight, overlay); model.leftPants.render(ms, vc, fullLight, overlay);
            ctx.draw();
            ms.pop();
            net.minecraft.client.render.DiffuseLighting.enableGuiDepthLighting();
        } catch (RuntimeException ignored) {}
    }

    private static net.minecraft.client.render.entity.model.PlayerEntityModel<?> getStandaloneModel(boolean slim) {
        if (slim) {
            if (cachedSlimModel == null) {
                var md = net.minecraft.client.render.entity.model.PlayerEntityModel
                        .getTexturedModelData(net.minecraft.client.model.Dilation.NONE, true);
                cachedSlimModel = new net.minecraft.client.render.entity.model.PlayerEntityModel(
                        net.minecraft.client.model.TexturedModelData.of(md, 64, 64).createModel(), true);
            }
            return cachedSlimModel;
        }
        if (cachedWideModel == null) {
            var md = net.minecraft.client.render.entity.model.PlayerEntityModel
                    .getTexturedModelData(net.minecraft.client.model.Dilation.NONE, false);
            cachedWideModel = new net.minecraft.client.render.entity.model.PlayerEntityModel(
                    net.minecraft.client.model.TexturedModelData.of(md, 64, 64).createModel(), false);
        }
        return cachedWideModel;
    }

    /** Fallback 2D skin sprite (only reached if 3D GUI pipeline throws on a restricted renderer). */
    private static void drawSkinStandee(DrawContext ctx, MinecraftClient client, Session session, int centerX, int bottomY, int px) {
        SkinTextures skin = resolveRealPlayerSkin(client, session);
        Identifier tex = skin.texture();
        boolean slim = skin.model() == SkinTextures.Model.SLIM;
        int armW = slim ? 3 : 4;
        int shadowW = 14 * px;
        ctx.fill(centerX - shadowW / 2, bottomY - px, centerX + shadowW / 2, bottomY + px, 0x55000000);
        int bob = (int) Math.round(Math.sin(System.currentTimeMillis() / 900.0) * (px * 0.35));
        int base = bottomY - 2 * px + bob;
        int legH = 12 * px, bodyH = 12 * px, headS = 8 * px;
        int legY = base - legH, bodyY = legY - bodyH, headY = bodyY - headS;
        drawSkinPart(ctx, tex, centerX - 4 * px, legY, 4 * px, legH, 4, 20, 4, 12);
        drawSkinPart(ctx, tex, centerX, legY, 4 * px, legH, 20, 52, 4, 12);
        drawSkinPart(ctx, tex, centerX - 4 * px, bodyY, 8 * px, bodyH, 20, 20, 8, 12);
        int awPx = armW * px;
        drawSkinPart(ctx, tex, centerX - 4 * px - awPx, bodyY, awPx, bodyH, 44, 20, armW, 12);
        drawSkinPart(ctx, tex, centerX + 4 * px, bodyY, awPx, bodyH, 36, 52, armW, 12);
        drawSkinPart(ctx, tex, centerX - 4 * px, headY, headS, headS, 8, 8, 8, 8);
    }

    private static void drawSkinPart(DrawContext ctx, Identifier tex,
                                     int x, int y, int w, int h,
                                     float u, float v, int regionW, int regionH) {
        ctx.drawTexture(tex, x, y, w, h, u, v, regionW, regionH, 64, 64);
    }

    /** Draws crisp 10x10 pixel-art UI icons via DrawContext.fill (works identically on Windows & Android). */
    public static void drawIcon(DrawContext ctx, Icon icon, int x, int y, int color) {
        switch (icon) {
            case DIAMOND -> {
                ctx.fill(x + 4, y + 1, x + 6, y + 9, ACCENT_CYAN);
                ctx.fill(x + 3, y + 2, x + 7, y + 8, ACCENT_CYAN);
                ctx.fill(x + 2, y + 3, x + 8, y + 7, ACCENT_BLUE);
                ctx.fill(x + 1, y + 4, x + 9, y + 6, ACCENT_BLUE);
                ctx.fill(x + 4, y + 2, x + 6, y + 4, 0xFFBAE6FD);
            }
            case INVITE -> {
                // Person head + shoulders
                ctx.fill(x + 2, y + 1, x + 6, y + 5, color);
                ctx.fill(x + 1, y + 6, x + 7, y + 9, color);
                // Plus sign right side
                ctx.fill(x + 8, y + 2, x + 9, y + 7, color);
                ctx.fill(x + 6, y + 4, x + 11, y + 5, color);
            }
            case SOCIAL -> {
                // Two small Minecraft heads/shoulders
                ctx.fill(x + 1, y + 2, x + 4, y + 5, color);
                ctx.fill(x + 0, y + 6, x + 5, y + 9, color);
                ctx.fill(x + 6, y + 2, x + 9, y + 5, color);
                ctx.fill(x + 5, y + 6, x + 10, y + 9, color);
            }
            case PICTURES -> {
                ctx.fill(x, y + 1, x + 10, y + 9, color);
                ctx.fill(x + 1, y + 2, x + 9, y + 8, 0xFF222222);
                ctx.fill(x + 2, y + 3, x + 4, y + 5, color); // sun
                ctx.fill(x + 2, y + 6, x + 8, y + 8, color); // mountain base
                ctx.fill(x + 4, y + 5, x + 7, y + 6, color); // peak
            }
            case SETTINGS -> {
                // Two horizontal slider bars with knobs
                ctx.fill(x, y + 2, x + 10, y + 3, color);
                ctx.fill(x + 6, y + 1, x + 8, y + 4, color);
                ctx.fill(x, y + 7, x + 10, y + 8, color);
                ctx.fill(x + 2, y + 6, x + 4, y + 9, color);
            }
            case FOLDER -> {
                ctx.fill(x, y + 1, x + 4, y + 3, color);
                ctx.fill(x, y + 2, x + 10, y + 9, color);
                ctx.fill(x + 1, y + 3, x + 9, y + 8, 0xFF242424);
            }
            case WARDROBE -> {
                // T-shirt silhouette
                ctx.fill(x + 2, y + 1, x + 8, y + 3, color);
                ctx.fill(x, y + 2, x + 10, y + 5, color);
                ctx.fill(x + 2, y + 3, x + 8, y + 9, color);
                ctx.fill(x + 4, y + 1, x + 6, y + 2, 0xFF222222); // collar notch
            }
            case GLOBE -> {
                ctx.fill(x + 2, y, x + 8, y + 10, color);
                ctx.fill(x, y + 2, x + 10, y + 8, color);
                ctx.fill(x + 1, y + 2, x + 9, y + 8, 0xFF222222);
                ctx.fill(x + 2, y + 1, x + 8, y + 9, 0xFF222222);
                ctx.fill(x + 4, y + 1, x + 6, y + 9, color);
                ctx.fill(x + 1, y + 4, x + 9, y + 6, color);
            }
            case SIGNAL -> {
                ctx.fill(x + 1, y + 7, x + 3, y + 9, color);
                ctx.fill(x + 4, y + 4, x + 6, y + 9, color);
                ctx.fill(x + 7, y + 1, x + 9, y + 9, color);
            }
            case BELL, BELL_OFF -> {
                ctx.fill(x + 3, y + 1, x + 7, y + 3, color);
                ctx.fill(x + 2, y + 3, x + 8, y + 7, color);
                ctx.fill(x + 1, y + 6, x + 9, y + 8, color);
                ctx.fill(x + 4, y + 8, x + 6, y + 9, color);
                if (icon == Icon.BELL_OFF) {
                    for (int i = 0; i < 9; i++) {
                        ctx.fill(x + i, y + i, x + i + 2, y + i + 1, BADGE_RED);
                    }
                }
            }
            case FULLSCREEN -> {
                ctx.fill(x, y, x + 3, y + 1, color);
                ctx.fill(x, y, x + 1, y + 3, color);
                ctx.fill(x + 7, y, x + 10, y + 1, color);
                ctx.fill(x + 9, y, x + 10, y + 3, color);
                ctx.fill(x, y + 9, x + 3, y + 10, color);
                ctx.fill(x, y + 7, x + 1, y + 10, color);
                ctx.fill(x + 7, y + 9, x + 10, y + 10, color);
                ctx.fill(x + 9, y + 7, x + 10, y + 10, color);
            }
            case CLOSE -> {
                for (int i = 0; i < 8; i++) {
                    ctx.fill(x + 1 + i, y + 1 + i, x + 3 + i, y + 2 + i, color);
                    ctx.fill(x + 8 - i, y + 1 + i, x + 10 - i, y + 2 + i, color);
                }
            }
            case SEARCH -> {
                ctx.fill(x + 1, y + 1, x + 6, y + 6, color);
                ctx.fill(x + 2, y + 2, x + 5, y + 5, INPUT_BG);
                ctx.fill(x + 6, y + 6, x + 9, y + 9, color);
            }
            case PLUS -> {
                ctx.fill(x + 4, y + 1, x + 6, y + 9, color);
                ctx.fill(x + 1, y + 4, x + 9, y + 6, color);
            }
            case REFRESH -> {
                ctx.fill(x + 2, y + 1, x + 8, y + 2, color);
                ctx.fill(x + 2, y + 8, x + 8, y + 9, color);
                ctx.fill(x + 1, y + 2, x + 2, y + 8, color);
                ctx.fill(x + 8, y + 2, x + 9, y + 6, color);
                ctx.fill(x + 6, y + 5, x + 10, y + 6, color);
            }
            case ENVELOPE -> {
                ctx.fill(x, y + 2, x + 10, y + 8, color);
                ctx.fill(x + 1, y + 3, x + 9, y + 7, 0xFF1A1A1A);
                ctx.fill(x + 1, y + 3, x + 3, y + 4, color);
                ctx.fill(x + 7, y + 3, x + 9, y + 4, color);
                ctx.fill(x + 3, y + 4, x + 7, y + 5, color);
            }
            case CHEVRON_DOWN -> {
                ctx.fill(x + 1, y + 3, x + 9, y + 4, color);
                ctx.fill(x + 2, y + 4, x + 8, y + 5, color);
                ctx.fill(x + 3, y + 5, x + 7, y + 6, color);
                ctx.fill(x + 4, y + 6, x + 6, y + 7, color);
            }
            case DROPDOWN_ARROWS -> {
                ctx.fill(x + 4, y + 1, x + 6, y + 2, color);
                ctx.fill(x + 3, y + 2, x + 7, y + 3, color);
                ctx.fill(x + 2, y + 3, x + 8, y + 4, color);
                ctx.fill(x + 2, y + 6, x + 8, y + 7, color);
                ctx.fill(x + 3, y + 7, x + 7, y + 8, color);
                ctx.fill(x + 4, y + 8, x + 6, y + 9, color);
            }
            case DOWNLOAD -> {
                ctx.fill(x + 4, y + 1, x + 6, y + 6, color);
                ctx.fill(x + 2, y + 4, x + 8, y + 6, color);
                ctx.fill(x + 3, y + 6, x + 7, y + 7, color);
                ctx.fill(x + 1, y + 8, x + 9, y + 9, color);
            }
            case CHECK -> {
                ctx.fill(x + 1, y + 5, x + 3, y + 7, color);
                ctx.fill(x + 3, y + 7, x + 5, y + 8, color);
                ctx.fill(x + 5, y + 5, x + 7, y + 7, color);
                ctx.fill(x + 7, y + 3, x + 9, y + 5, color);
            }
            case SMILE -> {
                ctx.fill(x + 2, y + 1, x + 8, y + 2, color);
                ctx.fill(x + 2, y + 8, x + 8, y + 9, color);
                ctx.fill(x + 1, y + 2, x + 2, y + 8, color);
                ctx.fill(x + 8, y + 2, x + 9, y + 8, color);
                ctx.fill(x + 3, y + 3, x + 4, y + 5, color);
                ctx.fill(x + 6, y + 3, x + 7, y + 5, color);
                ctx.fill(x + 3, y + 6, x + 7, y + 7, color);
            }
            case NONE -> {}
        }
    }

    public static String trimToWidth(TextRenderer tr, String s, int maxWidth) {
        if (s == null || s.isEmpty()) return "";
        if (tr.getWidth(s) <= maxWidth) return s;
        String ell = "…";
        int limit = Math.max(0, maxWidth - tr.getWidth(ell));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (tr.getWidth(sb.toString() + c) > limit) break;
            sb.append(c);
        }
        return sb + ell;
    }
}
