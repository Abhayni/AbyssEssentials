package com.abysslauncher.essentials.ui;

import com.abysslauncher.essentials.AbyssEssentialsClient;
import com.abysslauncher.essentials.config.EssentialsConfig;
import com.abysslauncher.essentials.cosmetics.CosmeticsManager;
import com.abysslauncher.essentials.cosmetics.EmoteState;
import java.util.List;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

/**
 * Dedicated Abyss Emotes picker modal styled identically to InviteFriendsModal:
 * - Matte-charcoal beveled panel with crisp borders
 * - Live standing 3D character on the left performing the selected emote (with equipped 3D cosmetics!)
 * - Bottom-left Wardrobe + green FREE pill
 * - Subtle dimmed right-side rail matching the rest of Abyss Essentials UI
 * - Scrollable 2-column grid of all 12 free animated emotes with LOOP / ACTIVE badges
 * - Bottom [Stop] [Back] [Done] bar
 */
public final class EmotesScreen extends Screen {
    private final Screen parent;
    private int scrollRow;
    private String notice = "";

    public EmotesScreen(Screen parent) {
        super(Text.literal("Abyss Emotes"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int modalW = Math.min(286, width - 116);
        int modalH = Math.min(height - 20, 256);
        int mx = (width - modalW) / 2;
        int my = (height - modalH) / 2;

        // Header Close button
        addDrawableChild(AbyssButton.icon(mx + modalW - 22, my + 6, 16, AbyssUiTheme.Icon.CLOSE, b -> close()));

        // Bottom 3-button row: [Stop] [Back] [Done]
        int bw = (modalW - 32) / 3;
        int by = my + modalH - 26;
        addDrawableChild(AbyssButton.standard(mx + 12, by, bw, 18, "Stop", false, b -> {
            EmoteState.stopLocal();
            notice = "Stopped emote";
        }));
        addDrawableChild(AbyssButton.standard(mx + 16 + bw, by, bw, 18, "Back", false, b -> close()));
        addDrawableChild(AbyssButton.standard(mx + 20 + bw * 2, by, modalW - 32 - bw * 2, 18, "Done", true, b -> close()));

        // Bottom-left Wardrobe + green FREE pill (exact matching UI!)
        if (mx >= 92) {
            addDrawableChild(AbyssButton.wardrobe(8, height - 28, 76, 20,
                    b -> { if (client != null) AbyssEssentialsClient.openCosmeticsFromMenu(client, this); }));
        }
    }

    @Override
    public void close() {
        if (parent != null && client != null) {
            client.setScreen(parent);
            return;
        }
        super.close();
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        // Rendered once in render() to avoid MC 1.21.4 double-blur.
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.renderBackground(ctx, mouseX, mouseY, delta);
        ctx.fill(0, 0, width, height, AbyssUiTheme.DIM_OVERLAY);

        int modalW = Math.min(286, width - 116);
        int modalH = Math.min(height - 20, 256);
        int mx = (width - modalW) / 2;
        int my = (height - modalH) / 2;

        // Live 3D character on left performing the active emote (only when margin fits cleanly!)
        if (mx >= 74) {
            int charX = mx / 2;
            int baseSc = Math.max(22, Math.min(38, height / 6));
            int pScale = Math.min(Math.max(20, (height - 70) / 2), AbyssUiScale.playerScale(baseSc));
            AbyssUiTheme.drawCharacterPreview(ctx, client, charX, height - 46,
                    pScale, mouseX, mouseY);
        }

        // Matching dimmed right-side action rail
        int railW = Math.min(92, Math.max(76, width / 6));
        int rx = width - railW - 8;
        int midY = Math.max(52, height / 2 - 36);
        int alpha = 0x552E2E2E;
        ctx.fill(rx, 16, rx + railW, 36, alpha);
        ctx.fill(rx, midY, rx + railW, midY + 20, alpha);
        ctx.fill(rx, midY + 25, rx + railW, midY + 45, alpha);
        ctx.fill(rx, midY + 50, rx + railW, midY + 70, alpha);
        ctx.fill(rx, height - 54, rx + railW, height - 34, alpha);

        // Main matte-charcoal panel
        AbyssUiTheme.drawPanel(ctx, mx, my, modalW, modalH);
        ctx.fill(mx + 1, my + 1, mx + modalW - 1, my + 26, AbyssUiTheme.HEADER_BG);
        ctx.fill(mx + 1, my + 26, mx + modalW - 1, my + 27, AbyssUiTheme.DIVIDER);
        ctx.drawTextWithShadow(textRenderer, "Emotes", mx + 10, my + 10, AbyssUiTheme.TEXT);
        AbyssUiTheme.drawFreeTag(ctx, textRenderer, mx + modalW - 60, my + 7, 14);

        // 2-column scrollable matte emote grid
        int listX = mx + 10;
        int listY = my + 34;
        int listW = modalW - 20;
        int listBot = my + modalH - 42;
        int cols = 2, gap = 5;
        int cardW = (listW - gap) / cols;
        int cardH = 34;
        int rowStep = cardH + gap;
        List<CosmeticsManager.EmotePreset> emotes = CosmeticsManager.BUILTIN_EMOTES;
        int totalRows = (emotes.size() + cols - 1) / cols;
        int visRows = Math.max(1, (listBot - listY) / rowStep);
        scrollRow = Math.max(0, Math.min(scrollRow, Math.max(0, totalRows - visRows)));

        String playingId = EmoteState.getLocalEmoteId(System.currentTimeMillis());
        String quickId = EssentialsConfig.get().quickEmoteId;

        ctx.enableScissor(listX - 1, listY - 1, listX + listW + 1, listBot + 1);
        for (int i = scrollRow * cols; i < emotes.size(); i++) {
            int relRow = (i - scrollRow * cols) / cols;
            if (relRow >= visRows + 1) break;
            int col = (i - scrollRow * cols) % cols;
            int cx = listX + col * (cardW + gap);
            int cy = listY + relRow * rowStep;
            var em = emotes.get(i);
            boolean playing = em.id().equals(playingId);
            boolean isQuick = em.id().equals(quickId);
            boolean hovered = mouseX >= cx && mouseX <= cx + cardW && mouseY >= cy && mouseY <= cy + cardH;

            AbyssUiTheme.drawBeveledBox(ctx, cx, cy, cardW, cardH,
                    playing ? 0xFF18261E : (hovered ? AbyssUiTheme.ROW_HOVER : AbyssUiTheme.ROW_BG),
                    playing ? AbyssUiTheme.STATUS_GREEN : (hovered ? em.accentColor() : 0xFF3A3A3F),
                    0xFF101012, AbyssUiTheme.BORDER_OUTER);
            // Left color accent bar
            ctx.fill(cx + 1, cy + 1, cx + 4, cy + cardH - 1, em.accentColor());

            ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, em.name(), cardW - 48),
                    cx + 8, cy + 7, playing ? AbyssUiTheme.STATUS_GREEN : AbyssUiTheme.TEXT);
            String sub = playing ? "Playing" : (isQuick ? "Quick [B]" : (em.loop() ? "Loop • Free" : em.shortTag() + " • Free"));
            ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, sub, cardW - 48),
                    cx + 8, cy + 19, playing ? AbyssUiTheme.STATUS_GREEN : AbyssUiTheme.TEXT_MUTED);

            int btnW = 34;
            AbyssUiTheme.drawButton(ctx, textRenderer, cx + cardW - btnW - 4, cy + 9, btnW, 16,
                    playing ? "Stop" : "Play",
                    mouseX >= cx + cardW - btnW - 4 && mouseX <= cx + cardW - 4 && mouseY >= cy + 9 && mouseY <= cy + 25,
                    !playing, true);
        }
        ctx.disableScissor();

        // Compact footer hint / status
        String foot = !notice.isBlank() ? notice : "Press [B] in-game for quick emote • Shift+B opens this menu";
        ctx.drawCenteredTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, foot, modalW - 20),
                mx + modalW / 2, my + modalH - 38, notice.isBlank() ? AbyssUiTheme.TEXT_DIM : AbyssUiTheme.STATUS_GREEN);

        super.render(ctx, mouseX, mouseY, delta);
    }

    @Override public boolean mouseClicked(net.minecraft.client.gui.Click click, boolean doubled) { return mouseClicked(click.x(), click.y(), click.button()); }
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(new net.minecraft.client.gui.Click(mouseX, mouseY, new net.minecraft.client.input.MouseInput(button, 0)), false)) return true;
        int modalW = Math.min(286, width - 116);
        int modalH = Math.min(height - 20, 256);
        int mx = (width - modalW) / 2;
        int my = (height - modalH) / 2;
        int listX = mx + 10, listY = my + 34, listW = modalW - 20, listBot = my + modalH - 42;
        if (mouseX < listX || mouseX > listX + listW || mouseY < listY || mouseY > listBot) return false;

        int cols = 2, gap = 5, cardW = (listW - gap) / cols, cardH = 34, rowStep = cardH + gap;
        List<CosmeticsManager.EmotePreset> emotes = CosmeticsManager.BUILTIN_EMOTES;
        String playingId = EmoteState.getLocalEmoteId(System.currentTimeMillis());

        for (int i = scrollRow * cols; i < emotes.size(); i++) {
            int relRow = (i - scrollRow * cols) / cols;
            int col = (i - scrollRow * cols) % cols;
            int cx = listX + col * (cardW + gap);
            int cy = listY + relRow * rowStep;
            if (cy + cardH > listBot + 2) break;
            if (mouseX >= cx && mouseX <= cx + cardW && mouseY >= cy && mouseY <= cy + cardH) {
                var em = emotes.get(i);
                if (em.id().equals(playingId)) {
                    EmoteState.stopLocal();
                    notice = "Stopped " + em.name();
                } else {
                    CosmeticsManager.playEmote(client, em.id());
                    notice = "Playing " + em.name();
                }
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double hAmount, double vAmount) {
        int totalRows = (CosmeticsManager.BUILTIN_EMOTES.size() + 1) / 2;
        scrollRow = Math.max(0, Math.min(Math.max(0, totalRows - 2), scrollRow - (int) Math.signum(vAmount)));
        return true;
    }
}
