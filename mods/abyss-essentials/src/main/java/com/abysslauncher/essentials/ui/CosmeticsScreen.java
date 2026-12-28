package com.abysslauncher.essentials.ui;

import com.abysslauncher.essentials.AbyssEssentialsClient;
import com.abysslauncher.essentials.api.PortalApi;
import com.abysslauncher.essentials.auth.PortalSession;
import com.abysslauncher.essentials.config.EssentialsConfig;
import com.abysslauncher.essentials.cosmetics.AbyssCosmeticsFeatureRenderer;
import com.abysslauncher.essentials.cosmetics.CosmeticsApi;
import com.abysslauncher.essentials.cosmetics.CosmeticsCatalog;
import com.abysslauncher.essentials.cosmetics.CosmeticsManager;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import net.minecraft.util.Util;

/**
 * Exact 3-column Wardrobe & 3D Cosmetics Studio matching the reference screenshot:
 *   - Left sidebar: Wardrobe title, Outfits / Skins / Emotes / Cosmetics, category tree
 *   - Center pane: 3-column grid of isometric 3D voxel cards with green FREE tags,
 *                  gold selected outline, vertical 4-color tint swatches, and equip toggle
 *   - Right pane: < Outfit Name > switcher + [+] button, large live 3D player wearing ALL
 *                 equipped cosmetics (real FeatureRenderer!), color tint row, and [Front] [Back]
 *
 * 100% FREE forever — zero paid coins, zero VIP locks, works online & offline!
 */
public final class CosmeticsScreen extends Screen {
    private static final String[][] CATEGORIES = {
            {"all", "All"},
            {"cape", "Cape"},
            {"wings", "Wings"},
            {"back", "Back"},
            {"particles", "Particles"},
            {"pets", "Pets"},
            {"hat", "Hat"},
            {"head", "Head"},
            {"face", "Face"},
            {"favs", "Favorites"}
    };

    private final PortalSession session; // nullable when opened offline!
    private final CosmeticsApi cosmeticsApi;
    private final Screen parent;

    private String topSection = "cosmetics"; // outfits | emotes | cosmetics
    private String category = "all";
    private String searchQuery = "";
    private String selectedId = "hat_abyss_cap";
    private int outfitIndex = 0;
    private boolean backView = false;
    private int scrollRow = 0;
    private String notice = "";
    private TextFieldWidget searchField;

    public CosmeticsScreen(PortalSession session) {
        this(session, "cosmetics", null);
    }

    public CosmeticsScreen(PortalSession session, String initialMode) {
        this(session, initialMode, null);
    }

    public CosmeticsScreen(PortalSession session, String initialMode, Screen parent) {
        super(Text.literal("Abyss Wardrobe"));
        this.session = session;
        this.parent = parent;
        this.cosmeticsApi = session != null ? new CosmeticsApi(new PortalApi(session)) : null;
        if ("emotes".equals(initialMode) || "outfits".equals(initialMode)) {
            this.topSection = initialMode;
        }
        AbyssCosmeticsFeatureRenderer.loadLocalState();
    }

    @Override
    protected void init() {
        int pad = 8;
        int w = width - pad * 2;
        int leftW = Math.min(86, Math.max(70, w / 5));
        int rightW = Math.min(180, Math.max(126, (w - leftW) * 40 / 100));
        int centerX = pad + leftW + 4;
        int centerW = w - leftW - rightW - 8;

        // Subtle search box inside center top bar
        searchField = new TextFieldWidget(textRenderer, centerX + 82, pad + 5, Math.max(54, centerW - 146), 14, Text.literal("Search"));
        searchField.setDrawsBackground(false);
        searchField.setMaxLength(32);
        searchField.setText(searchQuery);
        searchField.setPlaceholder(Text.literal("Search..."));
        searchField.setChangedListener(t -> { searchQuery = t == null ? "" : t; scrollRow = 0; });
        addDrawableChild(searchField);

        // Top bar right-side Back button inside Wardrobe header
        addDrawableChild(AbyssButton.icon(pad + w - 20, pad + 4, 16, AbyssUiTheme.Icon.CLOSE, b -> close()));
    }

    @Override
    public void close() {
        AbyssCosmeticsFeatureRenderer.saveLocalState();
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
        ctx.fill(0, 0, width, height, 0xFF0E0E10);

        int pad = 8;
        int panelX = pad;
        int panelY = pad;
        int panelW = width - pad * 2;
        int panelH = height - pad * 2;

        int leftW = Math.min(86, Math.max(70, panelW / 5));
        int rightW = Math.min(180, Math.max(126, (panelW - leftW) * 40 / 100));
        int centerX = panelX + leftW + 4;
        int centerW = panelW - leftW - rightW - 8;
        int rightX = centerX + centerW + 4;

        // 3 Column Matte Panels (exact reference layout!)
        AbyssUiTheme.drawPanel(ctx, panelX, panelY, leftW, panelH, 0xFF171719);
        AbyssUiTheme.drawPanel(ctx, centerX, panelY, centerW, panelH, 0xFF141416);
        AbyssUiTheme.drawPanel(ctx, rightX, panelY, rightW, panelH, 0xFF171719);

        // Header bars
        ctx.fill(panelX + 1, panelY + 23, panelX + leftW - 1, panelY + 24, 0xFF2B2B2E);
        ctx.fill(centerX + 1, panelY + 23, centerX + centerW - 1, panelY + 24, 0xFF2B2B2E);
        ctx.fill(rightX + 1, panelY + 23, rightX + rightW - 1, panelY + 24, 0xFF2B2B2E);

        // Left Sidebar: Wardrobe + top tabs + category tree
        renderLeftSidebar(ctx, panelX, panelY, leftW);

        // Center Top Header: Title + Search + FREE pill (replaces coins!)
        String headerTitle = "outfits".equals(topSection) ? "Outfits"
                : "emotes".equals(topSection) ? "Emotes" : "Cosmetics";
        ctx.drawTextWithShadow(textRenderer, headerTitle, centerX + 8, panelY + 8, AbyssUiTheme.TEXT);
        AbyssUiTheme.drawBeveledBox(ctx, centerX + 78, panelY + 4, Math.max(58, centerW - 140), 16,
                AbyssUiTheme.INPUT_BG, 0xFF343438, 0xFF0A0A0C, AbyssUiTheme.BORDER_OUTER);
        AbyssUiTheme.drawFreeTag(ctx, textRenderer, centerX + centerW - 56, panelY + 4, 16);

        // Center Body
        int bodyTop = panelY + 28;
        int bodyBot = panelY + panelH - 18;
        if ("outfits".equals(topSection)) {
            renderOutfitsGrid(ctx, centerX + 6, bodyTop, centerW - 12, bodyBot, mouseX, mouseY);
        } else if ("emotes".equals(topSection)) {
            renderEmotesGrid(ctx, centerX + 6, bodyTop, centerW - 12, bodyBot, mouseX, mouseY);
        } else {
            renderCosmeticsGrid(ctx, centerX + 6, bodyTop, centerW - 12, bodyBot, mouseX, mouseY);
        }

        // Right Stage: < Feeling Cute > + live 3D rotating player + swatches + Front/Back
        renderRightPreviewStage(ctx, rightX, panelY, rightW, panelH, mouseX, mouseY);

        // Footer notice inside center panel
        String footer = !notice.isBlank() ? notice
                : (CosmeticsCatalog.ITEMS.size() + " Free 3D Cosmetics • " + AbyssCosmeticsFeatureRenderer.ACTIVE_EQUIPPED.size() + " Equipped");
        ctx.drawCenteredTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, footer, centerW - 12),
                centerX + centerW / 2, panelY + panelH - 12, notice.isBlank() ? AbyssUiTheme.TEXT_DIM : AbyssUiTheme.STATUS_GREEN);

        super.render(ctx, mouseX, mouseY, delta);
    }

    private void renderLeftSidebar(DrawContext ctx, int x, int y, int w) {
        ctx.drawTextWithShadow(textRenderer, "Wardrobe", x + 8, y + 8, AbyssUiTheme.TEXT);
        int ty = y + 30;
        drawSidebarItem(ctx, x, ty, w, "Outfits", "outfits".equals(topSection), AbyssUiTheme.STATUS_GREEN); ty += 16;
        drawSidebarItem(ctx, x, ty, w, "Emotes", "emotes".equals(topSection), 0xFFFACC15); ty += 16;
        drawSidebarItem(ctx, x, ty, w, "Cosmetics", "cosmetics".equals(topSection), 0xFFFACC15); ty += 18;

        ctx.fill(x + 8, ty - 2, x + w - 8, ty - 1, 0xFF2B2B2E);
        if ("cosmetics".equals(topSection)) {
            for (String[] c : CATEGORIES) {
                if (ty + 12 > y + height - 28) break;
                boolean active = category.equals(c[0]);
                ctx.drawTextWithShadow(textRenderer, c[1], x + 12, ty + 2, active ? AbyssUiTheme.TEXT : AbyssUiTheme.TEXT_MUTED);
                if (active) ctx.fill(x + 4, ty + 2, x + 6, ty + 10, AbyssUiTheme.ACCENT_BLUE);
                ty += 12;
            }
        }
    }

    private void drawSidebarItem(DrawContext ctx, int x, int y, int w, String label, boolean active, int accent) {
        if (active) ctx.fill(x + 2, y - 1, x + w - 2, y + 12, 0xFF242429);
        ctx.drawTextWithShadow(textRenderer, label, x + 8, y + 2, active ? accent : AbyssUiTheme.TEXT_MUTED);
    }

    private void renderCosmeticsGrid(DrawContext ctx, int x, int y, int w, int botY, int mx, int my) {
        List<CosmeticsCatalog.CosmeticDef> items = filteredItems();
        int cols = 3;
        int gap = 5;
        int cardW = (w - gap * (cols - 1)) / cols;
        int cardH = Math.max(58, Math.min(72, (botY - y) / 3 - 4));
        int visRows = Math.max(1, (botY - y) / (cardH + gap));
        int totalRows = (items.size() + cols - 1) / cols;
        scrollRow = Math.max(0, Math.min(scrollRow, Math.max(0, totalRows - visRows)));

        ctx.enableScissor(x - 2, y - 2, x + w + 2, botY);
        int startIdx = scrollRow * cols;
        for (int idx = startIdx; idx < items.size(); idx++) {
            int relRow = (idx - startIdx) / cols;
            if (relRow >= visRows) break;
            int col = (idx - startIdx) % cols;
            int cx = x + col * (cardW + gap);
            int cy = y + relRow * (cardH + gap);

            var def = items.get(idx);
            boolean isSelected = def.id().equals(selectedId);
            boolean isEquipped = def.id().equals(AbyssCosmeticsFeatureRenderer.ACTIVE_EQUIPPED.get(def.slot()));
            boolean hovered = hit(mx, my, cx, cy, cardW, cardH);

            // Card container (gold/cyan border when selected, matching reference!)
            int border = isSelected ? 0xFFFACC15 : isEquipped ? AbyssUiTheme.STATUS_GREEN : hovered ? 0xFF5A5A62 : 0xFF27272C;
            int bg = isSelected ? 0xFF22201A : isEquipped ? 0xFF19241D : 0xFF1C1C20;
            ctx.fill(cx, cy, cx + cardW, cy + cardH, border);
            ctx.fill(cx + 1, cy + 1, cx + cardW - 1, cy + cardH - 1, bg);

            // 3D Isometric Voxel Preview
            String tint = AbyssCosmeticsFeatureRenderer.ACTIVE_TINTS.get(def.id());
            CosmeticThumbnailRenderer.drawCardPreview(ctx, def, tint, cx + cardW / 2, cy + cardH / 2 - 4);

            // Green FREE / ANIM badge top-left (replaces reference "NEW" tag!)
            String badge = "ANIM".equals(def.tag()) ? "ANIM" : "FREE";
            int bw = textRenderer.getWidth(badge) + 4;
            ctx.fill(cx + 3, cy + 3, cx + 3 + bw, cy + 12, "ANIM".equals(badge) ? 0xFF1E78D8 : AbyssUiTheme.FREE_GREEN_BG);
            ctx.drawTextWithShadow(textRenderer, badge, cx + 5, cy + 4, 0xFFFFFFFF);

            // Equipped checkmark dot top-right
            if (isEquipped) {
                ctx.fill(cx + cardW - 10, cy + 3, cx + cardW - 3, cy + 10, AbyssUiTheme.STATUS_GREEN);
            }

            // Selected card: vertical 4-color tint swatches on right edge (exact reference!)
            if (isSelected && def.supportsTint()) {
                int sx = cx + cardW - 9;
                int sy = cy + 14;
                for (int ti = 0; ti < Math.min(4, CosmeticsCatalog.TINTS.size()); ti++) {
                    var tv = CosmeticsCatalog.TINTS.get(ti);
                    boolean activeTint = tv.id().equals(tint);
                    ctx.fill(sx - 1, sy - 1, sx + 7, sy + 7, activeTint ? 0xFFFFFFFF : 0xFF000000);
                    ctx.fill(sx, sy, sx + 6, sy + 6, tv.accentArgb());
                    sy += 8;
                }
            }

            // Item name bottom strip
            ctx.fill(cx + 1, cy + cardH - 13, cx + cardW - 1, cy + cardH - 1, 0xAA101012);
            ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, def.name(), cardW - 6),
                    cx + 4, cy + cardH - 10, isEquipped ? AbyssUiTheme.STATUS_GREEN : AbyssUiTheme.TEXT);
        }
        ctx.disableScissor();
    }

    private void renderOutfitsGrid(DrawContext ctx, int x, int y, int w, int botY, int mx, int my) {
        int cardH = 38;
        for (int i = 0; i < CosmeticsCatalog.DEFAULT_OUTFITS.size(); i++) {
            var preset = CosmeticsCatalog.DEFAULT_OUTFITS.get(i);
            int cy = y + i * (cardH + 6);
            if (cy + cardH > botY) break;
            boolean active = preset.name().equals(AbyssCosmeticsFeatureRenderer.ACTIVE_OUTFIT_NAME);
            AbyssUiTheme.drawBeveledBox(ctx, x, cy, w, cardH,
                    active ? 0xFF202C38 : AbyssUiTheme.ROW_BG,
                    active ? AbyssUiTheme.ACCENT_BLUE : 0xFF3A3A3F,
                    0xFF101012, AbyssUiTheme.BORDER_OUTER);
            ctx.drawTextWithShadow(textRenderer, preset.name(), x + 10, cy + 8, active ? AbyssUiTheme.ACCENT_CYAN : AbyssUiTheme.TEXT);
            ctx.drawTextWithShadow(textRenderer, preset.equipped().size() + " 3D items • 100% Free", x + 10, cy + 21, AbyssUiTheme.TEXT_MUTED);
            AbyssUiTheme.drawButton(ctx, textRenderer, x + w - 58, cy + 10, 50, 18,
                    active ? "Active" : "Wear", hit(mx, my, x + w - 58, cy + 10, 50, 18), !active, true);
        }
    }

    private void renderEmotesGrid(DrawContext ctx, int x, int y, int w, int botY, int mx, int my) {
        String activeQuick = EssentialsConfig.get().quickEmoteId;
        int cols = 2;
        int gap = 6;
        int cw = (w - gap) / cols;
        int ch = 40;
        for (int i = 0; i < CosmeticsManager.BUILTIN_EMOTES.size(); i++) {
            var em = CosmeticsManager.BUILTIN_EMOTES.get(i);
            int cx = x + (i % cols) * (cw + gap);
            int cy = y + (i / cols) * (ch + gap);
            if (cy + ch > botY) break;
            boolean active = em.id().equals(activeQuick);
            AbyssUiTheme.drawBeveledBox(ctx, cx, cy, cw, ch,
                    active ? 0xFF1F2B24 : AbyssUiTheme.ROW_BG, em.accentColor(), 0xFF101012, AbyssUiTheme.BORDER_OUTER);
            ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, em.name(), cw - 54), cx + 8, cy + 9, AbyssUiTheme.TEXT);
            ctx.drawTextWithShadow(textRenderer, active ? "Quick [B]" : "Free Emote", cx + 8, cy + 22, active ? AbyssUiTheme.STATUS_GREEN : AbyssUiTheme.TEXT_MUTED);
            AbyssUiTheme.drawButton(ctx, textRenderer, cx + cw - 44, cy + 11, 38, 18, "Play",
                    hit(mx, my, cx + cw - 44, cy + 11, 38, 18), true, true);
        }
    }

    private void renderRightPreviewStage(DrawContext ctx, int x, int y, int w, int h, int mx, int my) {
        // Header: <  Outfit Name  >
        AbyssUiTheme.drawButton(ctx, textRenderer, x + 6, y + 4, 16, 16, "<", hit(mx, my, x + 6, y + 4, 16, 16), false, true);
        ctx.drawCenteredTextWithShadow(textRenderer,
                AbyssUiTheme.trimToWidth(textRenderer, AbyssCosmeticsFeatureRenderer.ACTIVE_OUTFIT_NAME, w - 72),
                x + w / 2 - 8, y + 8, AbyssUiTheme.TEXT);
        AbyssUiTheme.drawButton(ctx, textRenderer, x + w - 42, y + 4, 16, 16, ">", hit(mx, my, x + w - 42, y + 4, 16, 16), false, true);

        // Large live 3D player stage (renders REAL equipped 3D cosmetics via FeatureRenderer!)
        int stageCx = x + w / 2;
        int stageBottom = y + h - 54;
        int scale = Math.max(28, Math.min(46, Math.min(w / 3, h / 5)));
        if (client != null && client.player != null && client.world != null) {
            float fakeMouseX = backView ? (stageCx + (stageCx - mx)) : mx;
            float savedYaw = client.player.bodyYaw;
            float savedHead = client.player.headYaw;
            float savedBody = client.player.getYaw();
            try {
                if (backView) {
                    client.player.bodyYaw = 180f;
                    client.player.headYaw = 180f;
                    client.player.setYaw(180f);
                }
                InventoryScreen.drawEntity(ctx, x + 6, y + 28, x + w - 6, stageBottom,
                        scale, 0.0625f, fakeMouseX, (float) my, client.player);
            } catch (RuntimeException ignored) {
                AbyssUiTheme.drawCharacterPreview(ctx, client, stageCx, stageBottom, scale, mx, my);
            } finally {
                if (backView) {
                    client.player.bodyYaw = savedYaw;
                    client.player.headYaw = savedHead;
                    client.player.setYaw(savedBody);
                }
            }
        } else {
            AbyssUiTheme.drawCharacterPreview(ctx, client, stageCx, stageBottom, scale, mx, my);
        }

        // Color variant swatches row directly beneath feet (exact reference!)
        var selDef = CosmeticsCatalog.findById(selectedId);
        String activeTint = selDef != null ? AbyssCosmeticsFeatureRenderer.ACTIVE_TINTS.get(selDef.id()) : null;
        int swSize = 12;
        int swGap = 4;
        int totalSwW = CosmeticsCatalog.TINTS.size() * swSize + (CosmeticsCatalog.TINTS.size() - 1) * swGap;
        int swX = x + (w - totalSwW) / 2;
        int swY = y + h - 46;
        for (var tv : CosmeticsCatalog.TINTS) {
            boolean isAct = tv.id().equals(activeTint);
            ctx.fill(swX - 1, swY - 1, swX + swSize + 1, swY + swSize + 1, isAct ? 0xFFFFFFFF : 0xFF0A0A0C);
            ctx.fill(swX, swY, swX + swSize, swY + swSize, tv.accentArgb());
            swX += swSize + swGap;
        }

        // [ Front ] [ Back ] toggle bar (exact reference!)
        int fbW = Math.min(84, w - 16);
        int fbX = x + (w - fbW) / 2;
        int fbY = y + h - 26;
        int half = fbW / 2;
        AbyssUiTheme.drawButton(ctx, textRenderer, fbX, fbY, half, 18, "Front", !backView && hit(mx, my, fbX, fbY, half, 18), !backView, true);
        AbyssUiTheme.drawButton(ctx, textRenderer, fbX + half, fbY, fbW - half, 18, "Back", backView && hit(mx, my, fbX + half, fbY, fbW - half, 18), backView, true);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button)) return true;
        int pad = 8;
        int panelW = width - pad * 2;
        int panelH = height - pad * 2;
        int leftW = Math.min(86, Math.max(70, panelW / 5));
        int rightW = Math.min(180, Math.max(126, (panelW - leftW) * 40 / 100));
        int centerX = pad + leftW + 4;
        int centerW = panelW - leftW - rightW - 8;
        int rightX = centerX + centerW + 4;

        // Left sidebar clicks
        if (mx >= pad && mx <= pad + leftW) {
            int ty = pad + 30;
            if (my >= ty && my <= ty + 14) { topSection = "outfits"; scrollRow = 0; return true; } ty += 16;
            if (my >= ty && my <= ty + 14) { topSection = "emotes"; scrollRow = 0; return true; } ty += 16;
            if (my >= ty && my <= ty + 14) { topSection = "cosmetics"; scrollRow = 0; return true; } ty += 18;
            if ("cosmetics".equals(topSection)) {
                for (String[] c : CATEGORIES) {
                    if (my >= ty && my <= ty + 12) { category = c[0]; scrollRow = 0; return true; }
                    ty += 12;
                }
            }
        }

        // Right stage: < / > outfit switcher, color swatches, Front / Back
        if (hit(mx, my, rightX + 6, pad + 4, 16, 16)) {
            outfitIndex = (outfitIndex + CosmeticsCatalog.DEFAULT_OUTFITS.size() - 1) % CosmeticsCatalog.DEFAULT_OUTFITS.size();
            AbyssCosmeticsFeatureRenderer.applyOutfit(CosmeticsCatalog.DEFAULT_OUTFITS.get(outfitIndex));
            notice = "Outfit: " + AbyssCosmeticsFeatureRenderer.ACTIVE_OUTFIT_NAME;
            return true;
        }
        if (hit(mx, my, rightX + rightW - 42, pad + 4, 16, 16)) {
            outfitIndex = (outfitIndex + 1) % CosmeticsCatalog.DEFAULT_OUTFITS.size();
            AbyssCosmeticsFeatureRenderer.applyOutfit(CosmeticsCatalog.DEFAULT_OUTFITS.get(outfitIndex));
            notice = "Outfit: " + AbyssCosmeticsFeatureRenderer.ACTIVE_OUTFIT_NAME;
            return true;
        }
        int swSize = 12, swGap = 4;
        int totalSwW = CosmeticsCatalog.TINTS.size() * swSize + (CosmeticsCatalog.TINTS.size() - 1) * swGap;
        int swX = rightX + (rightW - totalSwW) / 2;
        int swY = pad + panelH - 46;
        for (var tv : CosmeticsCatalog.TINTS) {
            if (hit(mx, my, swX - 1, swY - 1, swSize + 2, swSize + 2)) {
                if (selectedId != null) {
                    AbyssCosmeticsFeatureRenderer.ACTIVE_TINTS.put(selectedId, tv.id());
                    AbyssCosmeticsFeatureRenderer.saveLocalState();
                    notice = "Color: " + tv.name();
                }
                return true;
            }
            swX += swSize + swGap;
        }
        int fbW = Math.min(84, rightW - 16);
        int fbX = rightX + (rightW - fbW) / 2;
        int fbY = pad + panelH - 26;
        if (hit(mx, my, fbX, fbY, fbW / 2, 18)) { backView = false; return true; }
        if (hit(mx, my, fbX + fbW / 2, fbY, fbW - fbW / 2, 18)) { backView = true; return true; }

        // Center body clicks
        int x = centerX + 6;
        int y = pad + 28;
        int w = centerW - 12;
        int botY = pad + panelH - 18;
        if ("outfits".equals(topSection)) {
            for (int i = 0; i < CosmeticsCatalog.DEFAULT_OUTFITS.size(); i++) {
                int cy = y + i * 44;
                if (hit(mx, my, x, cy, w, 38)) {
                    outfitIndex = i;
                    AbyssCosmeticsFeatureRenderer.applyOutfit(CosmeticsCatalog.DEFAULT_OUTFITS.get(i));
                    notice = "Applied outfit: " + CosmeticsCatalog.DEFAULT_OUTFITS.get(i).name();
                    return true;
                }
            }
            return false;
        }
        if ("emotes".equals(topSection)) {
            int cw = (w - 6) / 2;
            for (int i = 0; i < CosmeticsManager.BUILTIN_EMOTES.size(); i++) {
                var em = CosmeticsManager.BUILTIN_EMOTES.get(i);
                int cx = x + (i % 2) * (cw + 6);
                int cy = y + (i / 2) * 46;
                if (hit(mx, my, cx, cy, cw, 40) && client != null) {
                    CosmeticsManager.playEmote(client, em.id());
                    notice = "Played " + em.name() + " [B]";
                    return true;
                }
            }
            return false;
        }

        List<CosmeticsCatalog.CosmeticDef> items = filteredItems();
        int cols = 3, gap = 5;
        int cardW = (w - gap * (cols - 1)) / cols;
        int cardH = Math.max(58, Math.min(72, (botY - y) / 3 - 4));
        int startIdx = scrollRow * cols;
        for (int idx = startIdx; idx < items.size(); idx++) {
            int relRow = (idx - startIdx) / cols;
            int col = (idx - startIdx) % cols;
            int cx = x + col * (cardW + gap);
            int cy = y + relRow * (cardH + gap);
            if (cy + cardH > botY) break;
            if (hit(mx, my, cx, cy, cardW, cardH)) {
                var def = items.get(idx);
                // Check vertical swatch click on already-selected card
                if (def.id().equals(selectedId) && def.supportsTint() && mx >= cx + cardW - 11) {
                    int sy = cy + 14;
                    for (int ti = 0; ti < Math.min(4, CosmeticsCatalog.TINTS.size()); ti++) {
                        if (my >= sy - 1 && my <= sy + 7) {
                            var tv = CosmeticsCatalog.TINTS.get(ti);
                            AbyssCosmeticsFeatureRenderer.ACTIVE_TINTS.put(def.id(), tv.id());
                            AbyssCosmeticsFeatureRenderer.saveLocalState();
                            notice = def.name() + " • " + tv.name();
                            return true;
                        }
                        sy += 8;
                    }
                }
                selectedId = def.id();
                AbyssCosmeticsFeatureRenderer.toggleEquip(def);
                boolean eq = def.id().equals(AbyssCosmeticsFeatureRenderer.ACTIVE_EQUIPPED.get(def.slot()));
                notice = (eq ? "Equipped " : "Removed ") + def.name();
                if (cosmeticsApi != null) {
                    cosmeticsApi.equip(def.slot(), eq ? def.id() : null);
                }
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double hAmount, double vAmount) {
        if ("cosmetics".equals(topSection)) {
            int totalRows = (filteredItems().size() + 2) / 3;
            scrollRow = Math.max(0, Math.min(Math.max(0, totalRows - 2), scrollRow - (int) Math.signum(vAmount)));
            return true;
        }
        return super.mouseScrolled(mx, my, hAmount, vAmount);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (searchField != null && searchField.isFocused()) {
            return super.keyPressed(keyCode, scanCode, modifiers);
        }
        if (AbyssEssentialsClient.matchesOpenCosmetics(keyCode, scanCode)) {
            close();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private List<CosmeticsCatalog.CosmeticDef> filteredItems() {
        if ("favs".equals(category)) {
            List<CosmeticsCatalog.CosmeticDef> out = new ArrayList<>();
            for (var d : CosmeticsCatalog.ITEMS) {
                if (AbyssCosmeticsFeatureRenderer.ACTIVE_FAVORITES.contains(d.id())) out.add(d);
            }
            return out;
        }
        return CosmeticsCatalog.filterByCategory(category, searchQuery);
    }

    private static boolean hit(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }
}
