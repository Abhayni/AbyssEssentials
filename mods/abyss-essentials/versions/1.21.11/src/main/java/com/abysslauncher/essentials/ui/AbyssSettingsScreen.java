package com.abysslauncher.essentials.ui;

import com.abysslauncher.essentials.AbyssEssentialsClient;
import com.abysslauncher.essentials.auth.PortalSession;
import com.abysslauncher.essentials.config.EssentialsConfig;
import com.abysslauncher.essentials.world.WorldHostingHelper;
import com.abysslauncher.essentials.world.WorldInviteInbox;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.option.KeybindsScreen;
import net.minecraft.text.Text;
import net.minecraft.util.Util;

/**
 * Exact Reference Photo 2 matte-charcoal modal for Abyss Settings:
 * Left sidebar tabs (General / Alerts / Controls / About) + right row cards with sliding ON/OFF switches.
 */
public final class AbyssSettingsScreen extends Screen {
    private static final String[] TABS = {"General", "Alerts", "Controls", "About"};

    private final Screen parent;
    private String activeTab = "General";
    private String notice = "";

    public AbyssSettingsScreen(Screen parent) {
        super(Text.literal("Abyss Settings"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        boolean compact = AbyssUiScale.isCompact(width, height);
        int modalW = AbyssUiScale.modalWidth(width, 340, compact ? 16 : 84);
        int modalH = AbyssUiScale.modalHeight(height, 254, 14);
        int mx = (width - modalW) / 2;
        int my = (height - modalH) / 2;

        addDrawableChild(AbyssButton.icon(mx + modalW - 44, my + 6, 16, AbyssUiTheme.Icon.FOLDER,
                b -> { if (client != null) Util.getOperatingSystem().open((client.runDirectory.toPath().resolve("config")).toFile()); }));
        addDrawableChild(AbyssButton.icon(mx + modalW - 24, my + 6, 16, AbyssUiTheme.Icon.CLOSE, b -> close()));

        // Left outside standing player + Wardrobe button only when room exists
        if (!compact && mx >= 56) {
            int charX = Math.max(36, mx / 2);
            addDrawableChild(AbyssButton.icon(charX - 10, my + modalH - 28, 20, AbyssUiTheme.Icon.WARDROBE,
                    b -> { if (client != null) AbyssEssentialsClient.openCosmeticsFromMenu(client, this); }));
        }

        // Right slim icon rail matching Photo 2 (hidden on tiny GUI scales to prevent overlap)
        if (!compact && width - (mx + modalW) >= 34) {
            int rx = width - 28;
            int ry = Math.max(36, height / 2 - 58);
            addDrawableChild(AbyssButton.icon(rx, ry, 20, AbyssUiTheme.Icon.SIGNAL,
                    b -> { if (client != null) AbyssEssentialsClient.openFriendWorldsFromMenu(client, this); }));
            addDrawableChild(AbyssButton.icon(rx, ry + 24, 20, AbyssUiTheme.Icon.SOCIAL,
                    b -> { if (client != null) AbyssEssentialsClient.openSocialFromMenu(client, this, "friends"); }));
            addDrawableChild(AbyssButton.icon(rx, ry + 48, 20, AbyssUiTheme.Icon.WARDROBE,
                    b -> { if (client != null) AbyssEssentialsClient.openCosmeticsFromMenu(client, this); }));
            addDrawableChild(AbyssButton.icon(rx, ry + 72, 20, AbyssUiTheme.Icon.PICTURES,
                    b -> { if (client != null) AbyssEssentialsClient.openScreenshots(client); }));
            addDrawableChild(AbyssButton.icon(rx, ry + 96, 20, AbyssUiTheme.Icon.SETTINGS, b -> {}));
        }
    }

    @Override
    public void close() {
        EssentialsConfig.save();
        if (parent != null && client != null) {
            client.setScreen(parent);
            return;
        }
        super.close();
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        // Rendered once in render() to prevent MC 1.21.4 double-blur.
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.renderBackground(ctx, mouseX, mouseY, delta);
        ctx.fill(0, 0, width, height, AbyssUiTheme.DIM_OVERLAY);

        boolean compact = AbyssUiScale.isCompact(width, height);
        int modalW = AbyssUiScale.modalWidth(width, 340, compact ? 16 : 84);
        int modalH = AbyssUiScale.modalHeight(height, 254, 14);
        int mx = (width - modalW) / 2;
        int my = (height - modalH) / 2;
        int sideW = AbyssUiScale.sidebarWidth(modalW, 64, 88);

        // Standing player on left only when room exists (never overlaps modal on high GUI scale!)
        if (!compact && mx >= 56) {
            int charX = Math.max(36, mx / 2);
            int baseSc = Math.max(20, Math.min(34, height / 7));
            AbyssUiTheme.drawCharacterPreview(ctx, client, charX, my + modalH - 36, AbyssUiScale.playerScale(baseSc), mouseX, mouseY);
        }

        AbyssUiTheme.drawPanel(ctx, mx, my, modalW, modalH);
        // Header strip
        ctx.fill(mx + 1, my + 1, mx + modalW - 1, my + 27, AbyssUiTheme.HEADER_BG);
        ctx.fill(mx + 1, my + 27, mx + modalW - 1, my + 28, AbyssUiTheme.DIVIDER);
        ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, "Abyss Settings", modalW - 60), mx + 10, my + 10, AbyssUiTheme.TEXT);

        // Left sidebar
        ctx.fill(mx + 1, my + 28, mx + sideW, my + modalH - 1, AbyssUiTheme.SIDEBAR_BG);
        ctx.fill(mx + sideW, my + 28, mx + sideW + 1, my + modalH - 1, AbyssUiTheme.DIVIDER);

        int ty = my + 38;
        for (String t : TABS) {
            boolean active = activeTab.equals(t);
            ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, t, sideW - 14), mx + 10, ty, active ? AbyssUiTheme.ACCENT_BLUE : AbyssUiTheme.TEXT_MUTED);
            ty += 16;
        }

        // Bottom metadata in sidebar
        String user = PortalSession.read().map(s -> s.portalUri().getHost()).orElse("Signed out");
        if (modalH >= 190) {
            ctx.drawTextWithShadow(textRenderer, "Status", mx + 8, my + modalH - 54, AbyssUiTheme.TEXT_MUTED);
            ctx.drawTextWithShadow(textRenderer, PortalSession.read().isPresent() ? "Online" : "Offline",
                    mx + 8, my + modalH - 44, PortalSession.read().isPresent() ? AbyssUiTheme.STATUS_GREEN : AbyssUiTheme.TEXT_DIM);
            ctx.drawTextWithShadow(textRenderer, "Scale", mx + 8, my + modalH - 30, AbyssUiTheme.TEXT_MUTED);
            ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, AbyssUiScale.currentLabel(client), sideW - 12),
                    mx + 8, my + modalH - 20, AbyssUiTheme.ACCENT_CYAN);
        }

        // Right content pane
        int cx = mx + sideW + 8;
        int cw = Math.max(80, modalW - sideW - 16);
        int cy = my + 32;
        var cfg = EssentialsConfig.get();

        if ("General".equals(activeTab)) {
            drawToggleRow(ctx, cx, cy, cw, "Do Not Disturb", cfg.doNotDisturb); cy += 25;
            drawDropdownRow(ctx, cx, cy, cw, "GUI Scale", AbyssUiScale.currentLabel(client), mouseX, mouseY); cy += 25;
            drawDropdownRow(ctx, cx, cy, cw, "Player 3D Size", AbyssUiScale.playerScaleLabel(), mouseX, mouseY); cy += 25;
            drawDropdownRow(ctx, cx, cy, cw, "World Privacy",
                    WorldInviteInbox.PermissionScope.fromApiValue(cfg.worldPermission).displayLabel, mouseX, mouseY); cy += 25;
            drawDropdownRow(ctx, cx, cy, cw, "Max Players (P2P)", String.valueOf(Math.min(cfg.maxWorldPlayers, 5)), mouseX, mouseY); cy += 25;
            drawActionRow(ctx, cx, cy, cw, "Abyss Account", PortalSession.read().isPresent() ? "Manage" : "Sign In",
                    mouseX >= cx + cw - Math.min(84, cw / 2) && mouseX <= cx + cw - 6 && mouseY >= cy + 5 && mouseY <= cy + 21); cy += 27;
            if (cy + 10 < my + modalH - 12) {
                ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, "Backend: " + user, cw - 8),
                        cx + 6, cy + 4, AbyssUiTheme.TEXT_DIM);
            }
        } else if ("Alerts".equals(activeTab)) {
            drawToggleRow(ctx, cx, cy, cw, "Friend Online", !cfg.muteFriendOnline); cy += 26;
            drawToggleRow(ctx, cx, cy, cw, "Friend Requests", !cfg.muteFriendRequest); cy += 26;
            drawToggleRow(ctx, cx, cy, cw, "Direct Messages", !cfg.muteMessage); cy += 26;
            drawToggleRow(ctx, cx, cy, cw, "Party Invites", !cfg.mutePartyInvite); cy += 26;
            drawToggleRow(ctx, cx, cy, cw, "World Invites", !cfg.muteWorldInvite);
        } else if ("Controls".equals(activeTab)) {
            drawInfoRow(ctx, cx, cy, cw, "Social / Friends", "[O]"); cy += 22;
            drawInfoRow(ctx, cx, cy, cw, "World Hosting", "[H]"); cy += 22;
            drawInfoRow(ctx, cx, cy, cw, "Join Latest Invite", "[" + AbyssEssentialsClient.joinInviteKeyLabel() + "]"); cy += 22;
            drawInfoRow(ctx, cx, cy, cw, "Wardrobe / Packs+", "[G]"); cy += 22;
            drawInfoRow(ctx, cx, cy, cw, "Pictures / Shots", "[" + AbyssEssentialsClient.screenshotsKeyLabel() + "]"); cy += 26;
            drawActionRow(ctx, cx, cy, cw, "Edit in Minecraft", "Key Binds...",
                    mouseX >= cx + cw - Math.min(84, cw / 2) && mouseX <= cx + cw - 6 && mouseY >= cy + 5 && mouseY <= cy + 21);
        } else {
            ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, "Abyss Essentials v0.1.0", cw - 12), cx + 6, cy + 6, AbyssUiTheme.TEXT);
            ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, "Minecraft 1.21.4 • Fabric • Java 21", cw - 12), cx + 6, cy + 22, AbyssUiTheme.TEXT_MUTED);
            ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, "100% Free Forever — Zero VIP or Ads", cw - 12), cx + 6, cy + 40, AbyssUiTheme.STATUS_GREEN);
            ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, "Direct P2P + STUN (max 5 players)", cw - 12), cx + 6, cy + 58, AbyssUiTheme.ACCENT_CYAN);
            ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, "HD 3D Cosmetics + Main Pack + Armor", cw - 12), cx + 6, cy + 74, AbyssUiTheme.TEXT_DIM);
            ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, "GUI: " + AbyssUiScale.currentLabel(client) + " | 3D: " + AbyssUiScale.playerScaleLabel(), cw - 12), cx + 6, cy + 92, AbyssUiTheme.ACCENT_BLUE);
        }

        if (!notice.isBlank()) {
            ctx.drawCenteredTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, notice, cw), mx + sideW + (modalW - sideW) / 2, my + modalH - 14, AbyssUiTheme.STATUS_GREEN);
        }
        super.render(ctx, mouseX, mouseY, delta);
    }

    private void drawToggleRow(DrawContext ctx, int x, int y, int w, String label, boolean on) {
        AbyssUiTheme.drawBeveledBox(ctx, x, y, w, 23, AbyssUiTheme.ROW_BG, 0xFF363636, 0xFF141414, AbyssUiTheme.BORDER_OUTER);
        ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, label, Math.max(20, w - 44)), x + 8, y + 7, AbyssUiTheme.TEXT);
        AbyssUiTheme.drawToggleSwitch(ctx, x + w - 32, y + 5, on);
    }

    private void drawDropdownRow(DrawContext ctx, int x, int y, int w, String label, String value, int mx, int my) {
        int ddW = Math.min(90, Math.max(58, w * 46 / 100));
        AbyssUiTheme.drawBeveledBox(ctx, x, y, w, 23, AbyssUiTheme.ROW_BG, 0xFF363636, 0xFF141414, AbyssUiTheme.BORDER_OUTER);
        ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, label, Math.max(18, w - ddW - 14)), x + 8, y + 7, AbyssUiTheme.TEXT);
        boolean hovered = mx >= x + w - ddW - 6 && mx <= x + w - 6 && my >= y + 4 && my <= y + 19;
        AbyssUiTheme.drawDropdown(ctx, textRenderer, x + w - ddW - 6, y + 4, ddW, 15, value, hovered);
    }

    private void drawActionRow(DrawContext ctx, int x, int y, int w, String label, String btnLabel, boolean hovered) {
        int bw = Math.min(84, Math.max(52, w * 44 / 100));
        AbyssUiTheme.drawBeveledBox(ctx, x, y, w, 25, AbyssUiTheme.ROW_BG, 0xFF363636, 0xFF141414, AbyssUiTheme.BORDER_OUTER);
        ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, label, Math.max(18, w - bw - 16)), x + 8, y + 8, AbyssUiTheme.TEXT);
        AbyssUiTheme.drawButton(ctx, textRenderer, x + w - bw - 6, y + 4, bw, 16, btnLabel, hovered, false, true);
    }

    private void drawInfoRow(DrawContext ctx, int x, int y, int w, String label, String keyText) {
        AbyssUiTheme.drawBeveledBox(ctx, x, y, w, 20, AbyssUiTheme.ROW_BG, 0xFF343434, 0xFF141414, AbyssUiTheme.BORDER_OUTER);
        int kw = textRenderer.getWidth(keyText);
        ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, label, Math.max(20, w - kw - 22)), x + 8, y + 6, AbyssUiTheme.TEXT);
        ctx.drawTextWithShadow(textRenderer, keyText, x + w - kw - 8, y + 6, AbyssUiTheme.ACCENT_CYAN);
    }

    @Override public boolean mouseClicked(net.minecraft.client.gui.Click click, boolean doubled) { return mouseClicked(click.x(), click.y(), click.button()); }
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(new net.minecraft.client.gui.Click(mouseX, mouseY, new net.minecraft.client.input.MouseInput(button, 0)), false)) return true;
        boolean compact = AbyssUiScale.isCompact(width, height);
        int modalW = AbyssUiScale.modalWidth(width, 340, compact ? 16 : 84);
        int modalH = AbyssUiScale.modalHeight(height, 254, 14);
        int mx = (width - modalW) / 2;
        int my = (height - modalH) / 2;
        int sideW = AbyssUiScale.sidebarWidth(modalW, 64, 88);

        // Sidebar tabs
        if (mouseX >= mx + 4 && mouseX <= mx + sideW) {
            int ty = my + 34;
            for (String t : TABS) {
                if (mouseY >= ty && mouseY <= ty + 16) {
                    activeTab = t;
                    notice = "";
                    return true;
                }
                ty += 16;
            }
        }

        int cx = mx + sideW + 8;
        int cw = Math.max(80, modalW - sideW - 16);
        int cy = my + 32;
        int ddW = Math.min(90, Math.max(58, cw * 46 / 100));
        int bw = Math.min(84, Math.max(52, cw * 44 / 100));
        var cfg = EssentialsConfig.get();

        if ("General".equals(activeTab)) {
            if (hit(mouseX, mouseY, cx + cw - 36, cy, 32, 23)) { cfg.doNotDisturb = !cfg.doNotDisturb; EssentialsConfig.save(); return true; }
            cy += 25;
            if (hit(mouseX, mouseY, cx + cw - ddW - 6, cy, ddW, 23)) {
                String lbl = AbyssUiScale.cycleAndApply(client);
                notice = "GUI Scale: " + lbl;
                return true;
            }
            cy += 25;
            if (hit(mouseX, mouseY, cx + cw - ddW - 6, cy, ddW, 23)) {
                String lbl = AbyssUiScale.cyclePlayerScale();
                notice = "Player 3D Size: " + lbl;
                return true;
            }
            cy += 25;
            if (hit(mouseX, mouseY, cx + cw - ddW - 6, cy, ddW, 23)) {
                var next = WorldInviteInbox.PermissionScope.fromApiValue(cfg.worldPermission).next();
                cfg.worldPermission = next.apiValue;
                EssentialsConfig.save();
                return true;
            }
            cy += 25;
            if (hit(mouseX, mouseY, cx + cw - ddW - 6, cy, ddW, 23)) {
                int next = cfg.maxWorldPlayers >= 5 ? 2 : cfg.maxWorldPlayers + 1;
                WorldHostingHelper.setMaxPlayers(next);
                return true;
            }
            cy += 25;
            if (hit(mouseX, mouseY, cx + cw - bw - 6, cy, bw, 25) && client != null) {
                AbyssEssentialsClient.openLogin(client, this, "Manage your Abyss account.", s -> client.setScreen(this));
                return true;
            }
        } else if ("Alerts".equals(activeTab)) {
            if (hit(mouseX, mouseY, cx + cw - 36, cy, 32, 23)) { cfg.muteFriendOnline = !cfg.muteFriendOnline; EssentialsConfig.save(); return true; } cy += 26;
            if (hit(mouseX, mouseY, cx + cw - 36, cy, 32, 23)) { cfg.muteFriendRequest = !cfg.muteFriendRequest; EssentialsConfig.save(); return true; } cy += 26;
            if (hit(mouseX, mouseY, cx + cw - 36, cy, 32, 23)) { cfg.muteMessage = !cfg.muteMessage; EssentialsConfig.save(); return true; } cy += 26;
            if (hit(mouseX, mouseY, cx + cw - 36, cy, 32, 23)) { cfg.mutePartyInvite = !cfg.mutePartyInvite; EssentialsConfig.save(); return true; } cy += 26;
            if (hit(mouseX, mouseY, cx + cw - 36, cy, 32, 23)) { cfg.muteWorldInvite = !cfg.muteWorldInvite; EssentialsConfig.save(); return true; }
        } else if ("Controls".equals(activeTab)) {
            cy += 22 * 4 + 26;
            if (hit(mouseX, mouseY, cx + cw - bw - 6, cy, bw, 25) && client != null) {
                client.setScreen(new KeybindsScreen(this, client.options));
                return true;
            }
        }
        return false;
    }

    private static boolean hit(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }
}
