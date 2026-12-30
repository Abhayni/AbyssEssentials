package com.abysslauncher.essentials.ui;

import com.abysslauncher.essentials.AbyssEssentialsClient;
import com.abysslauncher.essentials.config.EssentialsConfig;
import com.abysslauncher.essentials.mixin.ScreenInvoker;
import com.abysslauncher.essentials.notify.NotificationService;
import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.GameMenuScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.util.Session;
import net.minecraft.util.Util;

/**
 * Installs the Abyss flat matte-charcoal UI overlays directly onto Minecraft's
 * TitleScreen (Photo 4 layout) and GameMenuScreen / Pause Menu (Photo 1 layout).
 * Leaves all vanilla center buttons completely unobstructed and untouched.
 */
public final class MenuOverlayController {
    private MenuOverlayController() {}

    public static void install(MinecraftClient client, Screen screen, int sw, int sh) {
        if (screen instanceof TitleScreen) {
            installTitleOverlay(client, screen, sw, sh);
        } else if (screen instanceof GameMenuScreen) {
            installPauseOverlay(client, screen, sw, sh);
        }
    }

    private static void installTitleOverlay(MinecraftClient client, Screen screen, int sw, int sh) {
        var inv = (ScreenInvoker) (Object) screen;
        int railW = Math.min(98, Math.max(82, sw / 6));
        int railX = sw - railW - 8;
        int btnH = 20;

        // Top-left Account dropdown pill (transparent click hit-box; custom-drawn with head & chevron)
        int acctW = Math.min(108, Math.max(66, sw / 5));
        inv.abyssEssentials$addDrawableChild(new AbyssButton(8, 12, acctW, 20, "",
                AbyssUiTheme.Icon.CHEVRON_DOWN, false, false, false, null, false,
                b -> AbyssEssentialsClient.openAccountSwitcher(client)) {
            @Override
            public void renderButton(DrawContext ctx, int mouseX, int mouseY, float delta) {
                Session s = client.getSession();
                String name = s != null ? s.getUsername() : "Player";
                int fill = isHovered() ? AbyssUiTheme.BTN_HOVER : AbyssUiTheme.BTN_BG;
                AbyssUiTheme.drawBeveledBox(ctx, getX(), getY(), getWidth(), getHeight(),
                        fill, AbyssUiTheme.BORDER_LIGHT, AbyssUiTheme.BORDER_DARK, AbyssUiTheme.BORDER_OUTER);
                JsonObject obj = new JsonObject();
                obj.addProperty("username", name);
                if (s != null && (s.getProfile() != null ? s.getProfile().getId() : null) != null) obj.addProperty("mcUuid", (s.getProfile() != null ? s.getProfile().getId() : null).toString());
                PlayerHeadRenderer.draw(ctx, client.textRenderer, obj, name, "", getX() + 4, getY() + 4, 12, 0);
                String trimmed = AbyssUiTheme.trimToWidth(client.textRenderer, name, getWidth() - 34);
                ctx.drawTextWithShadow(client.textRenderer, trimmed, getX() + 20, getY() + 6, AbyssUiTheme.TEXT);
                AbyssUiTheme.drawIcon(ctx, AbyssUiTheme.Icon.CHEVRON_DOWN,
                        getX() + getWidth() - 13, getY() + 5, AbyssUiTheme.TEXT_MUTED);
            }
        });

        // Bottom-left Wardrobe + green FREE pill (cleared safely above vanilla version text at sh - 12!)
        inv.abyssEssentials$addDrawableChild(AbyssButton.wardrobe(8, sh - 40, Math.min(78, Math.max(62, sw / 5)), 20,
                b -> AbyssEssentialsClient.openCosmeticsFromMenu(client, screen)));

        // Top-right Abyss brand button
        inv.abyssEssentials$addDrawableChild(AbyssButton.brand(railX, 12, railW, btnH, "Abyss",
                b -> AbyssEssentialsClient.openSocialFromMenu(client, screen, "friends")));

        // Middle-right action stack: Host World / Social (+ unread badge) / Pictures / Emotes
        int stepY = sh < 220 ? 21 : 24;
        int midY = Math.max(36, sh / 2 - stepY * 2 - 4);
        inv.abyssEssentials$addDrawableChild(AbyssButton.rail(railX, midY, railW, btnH, "Host World",
                AbyssUiTheme.Icon.GLOBE, null,
                b -> AbyssEssentialsClient.openFriendWorldsFromMenu(client, screen)));
        inv.abyssEssentials$addDrawableChild(AbyssButton.rail(railX, midY + stepY, railW, btnH, "Social",
                AbyssUiTheme.Icon.SOCIAL, NotificationService::unreadCount,
                b -> AbyssEssentialsClient.openSocialFromMenu(client, screen, "friends")));
        inv.abyssEssentials$addDrawableChild(AbyssButton.rail(railX, midY + stepY * 2, railW, btnH, "Pictures",
                AbyssUiTheme.Icon.PICTURES, null,
                b -> AbyssEssentialsClient.openScreenshots(client)));
        inv.abyssEssentials$addDrawableChild(AbyssButton.rail(railX, midY + stepY * 3, railW, btnH, "Emotes",
                AbyssUiTheme.Icon.SMILE, null,
                b -> AbyssEssentialsClient.openEmotes(client, screen)));

        // Bottom-right Folder + Settings (shifted safely above Mojang copyright line!)
        int botRowY = sh - 66;
        inv.abyssEssentials$addDrawableChild(AbyssButton.icon(railX - 24, botRowY, 20, AbyssUiTheme.Icon.FOLDER,
                b -> Util.getOperatingSystem().open(client.runDirectory)));
        inv.abyssEssentials$addDrawableChild(AbyssButton.rail(railX, botRowY, railW, btnH, "Settings",
                AbyssUiTheme.Icon.SETTINGS, null,
                b -> AbyssEssentialsClient.openSettings(client, screen)));

        // Bottom-right corner mini icon trio: Wardrobe / Mute Bell / Fullscreen (clear of copyright text!)
        int miniY = sh - 40;
        int miniStart = sw - 8 - 20 * 3 - 4 * 2;
        inv.abyssEssentials$addDrawableChild(AbyssButton.icon(miniStart, miniY, 20, AbyssUiTheme.Icon.WARDROBE,
                b -> AbyssEssentialsClient.openCosmeticsFromMenu(client, screen)));
        inv.abyssEssentials$addDrawableChild(new AbyssButton(miniStart + 24, miniY, 20, 20, "",
                AbyssUiTheme.Icon.BELL, false, true, false, null, false,
                b -> AbyssEssentialsClient.toggleDnd(client)) {
            @Override
            public void renderButton(DrawContext ctx, int mouseX, int mouseY, float delta) {
                boolean muted = EssentialsConfig.get().doNotDisturb;
                AbyssUiTheme.drawIconSquare(ctx, getX(), getY(), 20,
                        muted ? AbyssUiTheme.Icon.BELL_OFF : AbyssUiTheme.Icon.BELL, isHovered(), muted);
            }
        });
        inv.abyssEssentials$addDrawableChild(AbyssButton.icon(miniStart + 48, miniY, 20, AbyssUiTheme.Icon.FULLSCREEN,
                b -> client.getWindow().toggleFullscreen()));

        // REAL 3D rotating player character — dynamically tracks live screen.width / screen.height + Player 3D Size setting!
        ScreenEvents.afterRender(screen).register((scr, ctx, mouseX, mouseY, tickDelta) -> {
            int curW = scr.width;
            int curH = scr.height;
            int safeTop = 40;
            int safeBot = curH - 46;
            int availH = Math.max(48, safeBot - safeTop);
            int baseScale = Math.max(18, Math.min(38, availH / 3));
            int charScale = Math.min(Math.max(18, availH / 2 - 4), AbyssUiScale.playerScale(baseScale));
            int charCenterX = Math.max(42, Math.min(86, curW / 7));
            int charBottomY = safeBot - Math.max(0, (availH - charScale * 2) / 8);
            AbyssUiTheme.drawCharacterPreview(ctx, client, charCenterX, charBottomY, charScale, mouseX, mouseY);
        });
    }

    private static void installPauseOverlay(MinecraftClient client, Screen screen, int sw, int sh) {
        var inv = (ScreenInvoker) (Object) screen;
        int railW = Math.min(104, Math.max(76, sw / 6));
        int railX = sw - railW - 8;
        int btnH = 20;

        // Top-right Abyss brand button
        inv.abyssEssentials$addDrawableChild(AbyssButton.brand(railX, 16, railW, btnH, "Abyss",
                b -> AbyssEssentialsClient.openSocialFromMenu(client, screen, "friends")));

        // Middle-right stack: Invite / Social (+ unread badge) / Pictures / Emotes
        int stepY = sh < 220 ? 21 : 24;
        int midY = Math.max(40, sh / 2 - stepY * 2 + 2);
        inv.abyssEssentials$addDrawableChild(AbyssButton.rail(railX, midY, railW, btnH, "Invite",
                AbyssUiTheme.Icon.INVITE, null,
                b -> AbyssEssentialsClient.openInviteFriends(client, screen)));
        inv.abyssEssentials$addDrawableChild(AbyssButton.rail(railX, midY + stepY, railW, btnH, "Social",
                AbyssUiTheme.Icon.SOCIAL, NotificationService::unreadCount,
                b -> AbyssEssentialsClient.openSocialFromMenu(client, screen, "friends")));
        inv.abyssEssentials$addDrawableChild(AbyssButton.rail(railX, midY + stepY * 2, railW, btnH, "Pictures",
                AbyssUiTheme.Icon.PICTURES, null,
                b -> AbyssEssentialsClient.openScreenshots(client)));
        inv.abyssEssentials$addDrawableChild(AbyssButton.rail(railX, midY + stepY * 3, railW, btnH, "Emotes",
                AbyssUiTheme.Icon.SMILE, null,
                b -> AbyssEssentialsClient.openEmotes(client, screen)));

        // Bottom-right Folder + Settings
        int botRowY = sh - 54;
        inv.abyssEssentials$addDrawableChild(AbyssButton.icon(railX - 24, botRowY, 20, AbyssUiTheme.Icon.FOLDER,
                b -> Util.getOperatingSystem().open(client.runDirectory.toPath().resolve("screenshots").toFile())));
        inv.abyssEssentials$addDrawableChild(AbyssButton.rail(railX, botRowY, railW, btnH, "Settings",
                AbyssUiTheme.Icon.SETTINGS, null,
                b -> AbyssEssentialsClient.openSettings(client, screen)));

        // Corner mini icons
        int miniY = sh - 28;
        int miniStart = sw - 8 - 20 * 3 - 4 * 2;
        inv.abyssEssentials$addDrawableChild(AbyssButton.icon(miniStart, miniY, 20, AbyssUiTheme.Icon.WARDROBE,
                b -> AbyssEssentialsClient.openCosmeticsFromMenu(client, screen)));
        inv.abyssEssentials$addDrawableChild(new AbyssButton(miniStart + 24, miniY, 20, 20, "",
                AbyssUiTheme.Icon.BELL, false, true, false, null, false,
                b -> AbyssEssentialsClient.toggleDnd(client)) {
            @Override
            public void renderButton(DrawContext ctx, int mouseX, int mouseY, float delta) {
                boolean muted = EssentialsConfig.get().doNotDisturb;
                AbyssUiTheme.drawIconSquare(ctx, getX(), getY(), 20,
                        muted ? AbyssUiTheme.Icon.BELL_OFF : AbyssUiTheme.Icon.BELL, isHovered(), muted);
            }
        });
        inv.abyssEssentials$addDrawableChild(AbyssButton.icon(miniStart + 48, miniY, 20, AbyssUiTheme.Icon.FULLSCREEN,
                b -> client.getWindow().toggleFullscreen()));

        // Live 3D rotating player preview dynamically tracking screen.width / screen.height + Player 3D Size setting!
        ScreenEvents.afterRender(screen).register((scr, ctx, mouseX, mouseY, tickDelta) -> {
            int curW = scr.width;
            int curH = scr.height;
            int availH = Math.max(56, curH - 56);
            int baseScale = Math.max(20, Math.min(40, curH / 6));
            int charScale = Math.min(Math.max(18, availH / 2 - 4), AbyssUiScale.playerScale(baseScale));
            int charCenterX = Math.max(42, Math.min(86, curW / 7));
            int charBottomY = Math.min(curH - 34, curH / 2 + Math.min(68, curH / 3));
            AbyssUiTheme.drawCharacterPreview(ctx, client, charCenterX, charBottomY, charScale, mouseX, mouseY);
        });
    }
}
