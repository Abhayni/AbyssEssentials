package com.abysslauncher.essentials.ui;

import com.abysslauncher.essentials.AbyssEssentialsClient;
import com.abysslauncher.essentials.api.PortalApi;
import com.abysslauncher.essentials.auth.PortalSession;
import com.abysslauncher.essentials.config.EssentialsConfig;
import com.abysslauncher.essentials.cosmetics.AbyssCosmeticsFeatureRenderer;
import com.abysslauncher.essentials.cosmetics.CosmeticCustomization;
import com.abysslauncher.essentials.cosmetics.CosmeticLoadoutStore;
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

/**
 * Abyss Wardrobe & Live 3D Cosmetic Studio (105 unique free 3D cosmetics across 10 categories).
 * Features:
 *   - Real .geo.json 3D card projections + search + category + rarity filter
 *   - Live 3D player preview with drag-to-rotate, zoom in/out, reset, Front/Back
 *   - Individual cosmetic spin preview, idle/special animation toggle, preview-before-equip
 *   - Customization: color tint, material variant, safe scale (0.75-1.25), particle %, Low-Detail mode
 *   - Equipped summary & saved multi-slot loadouts (Save / Wear / Delete)
 */
public final class CosmeticsScreen extends Screen {
    private static final String[][] CATEGORIES = {
            {"all", "All (105)"},
            {"hat", "Hats"},
            {"wings", "Wings"},
            {"back", "Back"},
            {"pets", "Pets"},
            {"face", "Masks"},
            {"cape", "Capes"},
            {"particles", "Auras"},
            {"helmet", "Helmets"},
            {"companion", "Companions"},
            {"head", "Special"},
            {"favs", "Favorites"}
    };

    private final PortalSession session;
    private final CosmeticsApi cosmeticsApi;
    private final Screen parent;

    private String topSection = "cosmetics"; // outfits | emotes | cosmetics | loadouts
    private String category = "all";
    private int rarityIndex = 0; // index into CosmeticsCatalog.RARITIES
    private String searchQuery = "";
    private String selectedId = "hat_abyss_cap";
    private int outfitIndex = 0;
    private boolean backView = false;
    private boolean previewOnly = false;
    private boolean spinCards = false;
    private boolean specialAnimPreview = false;
    private float previewYawDeg = 0f;
    private float previewZoom = 1.0f;
    private boolean draggingPreview = false;
    private double lastDragX = 0;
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
        if ("emotes".equals(initialMode) || "outfits".equals(initialMode) || "loadouts".equals(initialMode)) {
            this.topSection = initialMode;
        }
        AbyssCosmeticsFeatureRenderer.loadLocalState();
        AbyssCosmeticsFeatureRenderer.LOADOUT_STORE.load();
    }

    @Override
    protected void init() {
        int pad = 6;
        int w = width - pad * 2;
        int leftW = Math.min(88, Math.max(72, w / 5));
        int rightW = Math.min(188, Math.max(134, (w - leftW) * 40 / 100));
        int centerX = pad + leftW + 4;
        int centerW = w - leftW - rightW - 8;

        searchField = new TextFieldWidget(textRenderer, centerX + 64, pad + 5, Math.max(48, centerW - 166), 14, Text.literal("Search"));
        searchField.setDrawsBackground(false);
        searchField.setMaxLength(32);
        searchField.setText(searchQuery);
        searchField.setPlaceholder(Text.literal("Search 105..."));
        searchField.setChangedListener(t -> { searchQuery = t == null ? "" : t; scrollRow = 0; });
        addDrawableChild(searchField);

        addDrawableChild(AbyssButton.icon(pad + w - 20, pad + 4, 16, AbyssUiTheme.Icon.CLOSE, b -> close()));
    }

    @Override
    public void close() {
        AbyssCosmeticsFeatureRenderer.clearPreviewOverride();
        AbyssCosmeticsFeatureRenderer.saveLocalState();
        if (parent != null && client != null) {
            client.setScreen(parent);
            return;
        }
        super.close();
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {}

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.renderBackground(ctx, mouseX, mouseY, delta);
        ctx.fill(0, 0, width, height, 0xFF0E0E10);

        int pad = 6;
        int panelX = pad, panelY = pad;
        int panelW = width - pad * 2, panelH = height - pad * 2;
        int leftW = Math.min(88, Math.max(72, panelW / 5));
        int rightW = Math.min(188, Math.max(134, (panelW - leftW) * 40 / 100));
        int centerX = panelX + leftW + 4;
        int centerW = panelW - leftW - rightW - 8;
        int rightX = centerX + centerW + 4;

        AbyssUiTheme.drawPanel(ctx, panelX, panelY, leftW, panelH, 0xFF171719);
        AbyssUiTheme.drawPanel(ctx, centerX, panelY, centerW, panelH, 0xFF141416);
        AbyssUiTheme.drawPanel(ctx, rightX, panelY, rightW, panelH, 0xFF171719);

        ctx.fill(panelX + 1, panelY + 23, panelX + leftW - 1, panelY + 24, 0xFF2B2B2E);
        ctx.fill(centerX + 1, panelY + 23, centerX + centerW - 1, panelY + 24, 0xFF2B2B2E);
        ctx.fill(rightX + 1, panelY + 23, rightX + rightW - 1, panelY + 24, 0xFF2B2B2E);

        renderLeftSidebar(ctx, panelX, panelY, leftW, panelH);

        // Center top header: title + search + rarity filter + FREE pill
        String headerTitle = switch (topSection) {
            case "outfits" -> "Outfits";
            case "emotes" -> "Emotes";
            case "loadouts" -> "Loadouts";
            default -> "Studio";
        };
        ctx.drawTextWithShadow(textRenderer, headerTitle, centerX + 8, panelY + 8, AbyssUiTheme.TEXT);
        AbyssUiTheme.drawBeveledBox(ctx, centerX + 60, panelY + 4, Math.max(52, centerW - 160), 16,
                AbyssUiTheme.INPUT_BG, 0xFF343438, 0xFF0A0A0C, AbyssUiTheme.BORDER_OUTER);

        String rarityLabel = currentRarity().toUpperCase();
        int rBtnX = centerX + centerW - 96;
        AbyssUiTheme.drawButton(ctx, textRenderer, rBtnX, panelY + 4, 44, 16,
                "ALL".equals(rarityLabel) ? "Rarity" : rarityLabel.substring(0, Math.min(5, rarityLabel.length())),
                hit(mouseX, mouseY, rBtnX, panelY + 4, 44, 16), rarityIndex > 0, true);
        AbyssUiTheme.drawFreeTag(ctx, textRenderer, centerX + centerW - 48, panelY + 4, 16);

        int bodyTop = panelY + 28;
        int bodyBot = panelY + panelH - 18;
        switch (topSection) {
            case "outfits" -> renderOutfitsGrid(ctx, centerX + 6, bodyTop, centerW - 12, bodyBot, mouseX, mouseY);
            case "emotes" -> renderEmotesGrid(ctx, centerX + 6, bodyTop, centerW - 12, bodyBot, mouseX, mouseY);
            case "loadouts" -> renderLoadoutsGrid(ctx, centerX + 6, bodyTop, centerW - 12, bodyBot, mouseX, mouseY);
            default -> renderCosmeticsGrid(ctx, centerX + 6, bodyTop, centerW - 12, bodyBot, mouseX, mouseY);
        }

        renderRightPreviewStage(ctx, rightX, panelY, rightW, panelH, mouseX, mouseY);

        String footer = !notice.isBlank() ? notice
                : (filteredItems().size() + "/" + CosmeticsCatalog.ITEMS.size() + " 3D Free • "
                + AbyssCosmeticsFeatureRenderer.ACTIVE_EQUIPPED.size() + " Equipped"
                + (AbyssCosmeticsFeatureRenderer.LOW_DETAIL_MODE ? " • Low-Detail" : ""));
        ctx.drawCenteredTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, footer, centerW - 12),
                centerX + centerW / 2, panelY + panelH - 12, notice.isBlank() ? AbyssUiTheme.TEXT_DIM : AbyssUiTheme.STATUS_GREEN);

        super.render(ctx, mouseX, mouseY, delta);
    }

    private void renderLeftSidebar(DrawContext ctx, int x, int y, int w, int h) {
        ctx.drawTextWithShadow(textRenderer, "Wardrobe", x + 8, y + 8, AbyssUiTheme.TEXT);
        int ty = y + 28;
        drawSidebarItem(ctx, x, ty, w, "Outfits", "outfits".equals(topSection), AbyssUiTheme.STATUS_GREEN); ty += 14;
        drawSidebarItem(ctx, x, ty, w, "Loadouts", "loadouts".equals(topSection), AbyssUiTheme.ACCENT_CYAN); ty += 14;
        drawSidebarItem(ctx, x, ty, w, "Emotes", "emotes".equals(topSection), 0xFFFACC15); ty += 14;
        drawSidebarItem(ctx, x, ty, w, "Cosmetics", "cosmetics".equals(topSection), 0xFFFACC15); ty += 16;

        ctx.fill(x + 8, ty - 2, x + w - 8, ty - 1, 0xFF2B2B2E);
        if ("cosmetics".equals(topSection)) {
            for (String[] c : CATEGORIES) {
                if (ty + 11 > y + h - 22) break;
                boolean active = category.equals(c[0]);
                ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, c[1], w - 16),
                        x + 11, ty + 1, active ? AbyssUiTheme.TEXT : AbyssUiTheme.TEXT_MUTED);
                if (active) ctx.fill(x + 4, ty + 1, x + 6, ty + 9, AbyssUiTheme.ACCENT_BLUE);
                ty += 11;
            }
        }
        // Bottom Low-Detail Android Performance toggle
        int ldY = y + h - 18;
        AbyssUiTheme.drawButton(ctx, textRenderer, x + 5, ldY, w - 10, 14,
                AbyssCosmeticsFeatureRenderer.LOW_DETAIL_MODE ? "LOD: Low" : "LOD: High",
                false, AbyssCosmeticsFeatureRenderer.LOW_DETAIL_MODE, true);
    }

    private void drawSidebarItem(DrawContext ctx, int x, int y, int w, String label, boolean active, int accent) {
        if (active) ctx.fill(x + 2, y - 1, x + w - 2, y + 11, 0xFF242429);
        ctx.drawTextWithShadow(textRenderer, label, x + 8, y + 1, active ? accent : AbyssUiTheme.TEXT_MUTED);
    }

    private void renderCosmeticsGrid(DrawContext ctx, int x, int y, int w, int botY, int mx, int my) {
        List<CosmeticsCatalog.CosmeticDef> items = filteredItems();
        int cols = 3, gap = 5;
        int cardW = (w - gap * (cols - 1)) / cols;
        int cardH = Math.max(54, Math.min(68, (botY - y) / 3 - 4));
        int visRows = Math.max(1, (botY - y) / (cardH + gap));
        int totalRows = (items.size() + cols - 1) / cols;
        scrollRow = Math.max(0, Math.min(scrollRow, Math.max(0, totalRows - visRows)));
        float spinYaw = spinCards ? ((System.currentTimeMillis() % 6000L) * 0.06f) : 0f;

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

            int border = isSelected ? 0xFFFACC15 : isEquipped ? AbyssUiTheme.STATUS_GREEN : hovered ? 0xFF5A5A62 : 0xFF27272C;
            int bg = isSelected ? 0xFF22201A : isEquipped ? 0xFF19241D : 0xFF1C1C20;
            ctx.fill(cx, cy, cx + cardW, cy + cardH, border);
            ctx.fill(cx + 1, cy + 1, cx + cardW - 1, cy + cardH - 1, bg);

            CosmeticCustomization cc = AbyssCosmeticsFeatureRenderer.customizationFor(def.id());
            CosmeticThumbnailRenderer.drawCardPreview(ctx, def, cc.tintId(), cx + cardW / 2, cy + cardH / 2 - 4, spinYaw);

            // Rarity pip + badge
            String badge = "ANIM".equals(def.tag()) ? "ANIM" : "FREE";
            int bw = textRenderer.getWidth(badge) + 4;
            ctx.fill(cx + 3, cy + 3, cx + 3 + bw, cy + 11, "ANIM".equals(badge) ? 0xFF1E78D8 : AbyssUiTheme.FREE_GREEN_BG);
            ctx.drawTextWithShadow(textRenderer, badge, cx + 5, cy + 3, 0xFFFFFFFF);
            ctx.fill(cx + cardW - 8, cy + 4, cx + cardW - 3, cy + 9, CosmeticsManager.rarityColor(def.rarity()));
            if (isEquipped) {
                ctx.fill(cx + cardW - 15, cy + 4, cx + cardW - 10, cy + 9, AbyssUiTheme.STATUS_GREEN);
            }

            ctx.fill(cx + 1, cy + cardH - 12, cx + cardW - 1, cy + cardH - 1, 0xBB101012);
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

    private void renderLoadoutsGrid(DrawContext ctx, int x, int y, int w, int botY, int mx, int my) {
        AbyssUiTheme.drawButton(ctx, textRenderer, x, y, w, 20, "+ Save Current Equipped as Loadout",
                hit(mx, my, x, y, w, 20), true, true);
        var saved = AbyssCosmeticsFeatureRenderer.LOADOUT_STORE.list();
        if (saved.isEmpty()) {
            ctx.drawCenteredTextWithShadow(textRenderer, "No saved loadouts yet.", x + w / 2, y + 48, AbyssUiTheme.TEXT_DIM);
            return;
        }
        int rowY = y + 26;
        for (int i = 0; i < saved.size(); i++) {
            var l = saved.get(i);
            if (rowY + 34 > botY) break;
            AbyssUiTheme.drawBeveledBox(ctx, x, rowY, w, 32, AbyssUiTheme.ROW_BG, 0xFF3A3A3F, 0xFF101012, AbyssUiTheme.BORDER_OUTER);
            ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, l.name(), w - 104), x + 8, rowY + 6, AbyssUiTheme.TEXT);
            ctx.drawTextWithShadow(textRenderer, l.equipped().size() + " items", x + 8, rowY + 18, AbyssUiTheme.TEXT_MUTED);
            AbyssUiTheme.drawButton(ctx, textRenderer, x + w - 92, rowY + 7, 44, 18, "Wear", hit(mx, my, x + w - 92, rowY + 7, 44, 18), true, true);
            AbyssUiTheme.drawButton(ctx, textRenderer, x + w - 44, rowY + 7, 38, 18, "Del", hit(mx, my, x + w - 44, rowY + 7, 38, 18), false, true);
            rowY += 36;
        }
    }

    private void renderEmotesGrid(DrawContext ctx, int x, int y, int w, int botY, int mx, int my) {
        String activeQuick = EssentialsConfig.get().quickEmoteId;
        int cols = 2, gap = 6, cw = (w - gap) / cols, ch = 40;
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
        // Outfit switcher header
        AbyssUiTheme.drawButton(ctx, textRenderer, x + 5, y + 4, 15, 16, "<", hit(mx, my, x + 5, y + 4, 15, 16), false, true);
        ctx.drawCenteredTextWithShadow(textRenderer,
                AbyssUiTheme.trimToWidth(textRenderer, AbyssCosmeticsFeatureRenderer.ACTIVE_OUTFIT_NAME, w - 66),
                x + w / 2 - 8, y + 8, AbyssUiTheme.TEXT);
        AbyssUiTheme.drawButton(ctx, textRenderer, x + w - 41, y + 4, 15, 16, ">", hit(mx, my, x + w - 41, y + 4, 15, 16), false, true);

        // Live 3D player stage (drag-to-rotate + zoom!)
        int stageCx = x + w / 2;
        int stageBottom = y + h - 88;
        int baseScale = Math.max(24, Math.min(44, Math.min(w / 3, h / 5)));
        int scale = Math.max(18, Math.min(72, Math.round(baseScale * previewZoom)));
        float targetYaw = (backView ? 180f : 0f) + previewYawDeg;

        if (client != null && client.player != null && client.world != null) {
            float savedYaw = client.player.bodyYaw, savedHead = client.player.headYaw, savedBody = client.player.getYaw();
            try {
                client.player.bodyYaw = targetYaw;
                client.player.headYaw = targetYaw;
                client.player.setYaw(targetYaw);
                InventoryScreen.drawEntity(ctx, x + 4, y + 26, x + w - 4, stageBottom,
                        scale, 0.0625f, stageCx, (float) (y + 60), client.player);
            } catch (RuntimeException ignored) {
                AbyssUiTheme.drawCharacterPreview(ctx, client, stageCx, stageBottom, scale, mx, my);
            } finally {
                client.player.bodyYaw = savedYaw;
                client.player.headYaw = savedHead;
                client.player.setYaw(savedBody);
            }
        } else {
            AbyssUiTheme.drawCharacterPreview(ctx, client, stageCx, stageBottom, scale, mx, my);
        }

        // Selected item customization block
        var selDef = CosmeticsCatalog.findById(selectedId);
        CosmeticCustomization cc = AbyssCosmeticsFeatureRenderer.customizationFor(selectedId);
        int ctrlY = y + h - 84;
        if (selDef != null) {
            ctx.drawCenteredTextWithShadow(textRenderer,
                    AbyssUiTheme.trimToWidth(textRenderer, selDef.name(), w - 12), x + w / 2, ctrlY, AbyssUiTheme.TEXT);
        }

        // Color swatches
        int swSize = 11, swGap = 4;
        int totalSwW = CosmeticsCatalog.TINTS.size() * swSize + (CosmeticsCatalog.TINTS.size() - 1) * swGap;
        int swX = x + (w - totalSwW) / 2;
        int swY = y + h - 71;
        for (var tv : CosmeticsCatalog.TINTS) {
            boolean isAct = tv.id().equals(cc.tintId());
            ctx.fill(swX - 1, swY - 1, swX + swSize + 1, swY + swSize + 1, isAct ? 0xFFFFFFFF : 0xFF0A0A0C);
            ctx.fill(swX, swY, swX + swSize, swY + swSize, tv.accentArgb());
            swX += swSize + swGap;
        }

        // Row 1: Material | Scale -/+ | Particles %
        int r1Y = y + h - 55;
        int bw = (w - 18) / 3;
        AbyssUiTheme.drawButton(ctx, textRenderer, x + 5, r1Y, bw, 14,
                cc.materialVariant().substring(0, 3).toUpperCase(), hit(mx, my, x + 5, r1Y, bw, 14), false, true);
        AbyssUiTheme.drawButton(ctx, textRenderer, x + 9 + bw, r1Y, bw, 14,
                String.format("%.2fx", cc.scale()), hit(mx, my, x + 9 + bw, r1Y, bw, 14), false, true);
        AbyssUiTheme.drawButton(ctx, textRenderer, x + 13 + bw * 2, r1Y, w - 18 - bw * 2, 14,
                "FX:" + cc.particlePercent() + "%", hit(mx, my, x + 13 + bw * 2, r1Y, w - 18 - bw * 2, 14), false, true);

        // Row 2: Anim | Preview/Equip | Spin Cards
        int r2Y = y + h - 38;
        AbyssUiTheme.drawButton(ctx, textRenderer, x + 5, r2Y, bw, 14,
                specialAnimPreview ? "Special" : "Idle", hit(mx, my, x + 5, r2Y, bw, 14), specialAnimPreview, true);
        AbyssUiTheme.drawButton(ctx, textRenderer, x + 9 + bw, r2Y, bw, 14,
                previewOnly ? "Preview" : "Equip", hit(mx, my, x + 9 + bw, r2Y, bw, 14), previewOnly, true);
        AbyssUiTheme.drawButton(ctx, textRenderer, x + 13 + bw * 2, r2Y, w - 18 - bw * 2, 14,
                spinCards ? "Spin:ON" : "Spin", hit(mx, my, x + 13 + bw * 2, r2Y, w - 18 - bw * 2, 14), spinCards, true);

        // Row 3: Front | Back | - | + | Reset
        int r3Y = y + h - 21;
        int seg = (w - 16) / 5;
        AbyssUiTheme.drawButton(ctx, textRenderer, x + 5, r3Y, seg + 4, 15, "Frt", !backView && hit(mx, my, x + 5, r3Y, seg + 4, 15), !backView, true);
        AbyssUiTheme.drawButton(ctx, textRenderer, x + 10 + seg + 4, r3Y, seg + 4, 15, "Bck", backView && hit(mx, my, x + 10 + seg + 4, r3Y, seg + 4, 15), backView, true);
        int zx = x + 16 + (seg + 4) * 2;
        AbyssUiTheme.drawButton(ctx, textRenderer, zx, r3Y, 16, 15, "-", hit(mx, my, zx, r3Y, 16, 15), false, true);
        AbyssUiTheme.drawButton(ctx, textRenderer, zx + 18, r3Y, 16, 15, "+", hit(mx, my, zx + 18, r3Y, 16, 15), false, true);
        AbyssUiTheme.drawButton(ctx, textRenderer, zx + 36, r3Y, Math.max(18, x + w - 5 - (zx + 36)), 15, "Rst", false, false, true);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button)) return true;
        int pad = 6;
        int panelW = width - pad * 2, panelH = height - pad * 2;
        int leftW = Math.min(88, Math.max(72, panelW / 5));
        int rightW = Math.min(188, Math.max(134, (panelW - leftW) * 40 / 100));
        int centerX = pad + leftW + 4;
        int centerW = panelW - leftW - rightW - 8;
        int rightX = centerX + centerW + 4;

        // Drag preview stage to rotate player
        if (hit(mx, my, rightX + 4, pad + 26, rightW - 8, panelH - 114)) {
            draggingPreview = true;
            lastDragX = mx;
            return true;
        }

        // Left sidebar
        if (mx >= pad && mx <= pad + leftW) {
            if (my >= pad + panelH - 20) {
                AbyssCosmeticsFeatureRenderer.LOW_DETAIL_MODE = !AbyssCosmeticsFeatureRenderer.LOW_DETAIL_MODE;
                AbyssCosmeticsFeatureRenderer.saveLocalState();
                notice = "Low-Detail Mode: " + (AbyssCosmeticsFeatureRenderer.LOW_DETAIL_MODE ? "ON (Android)" : "OFF");
                return true;
            }
            int ty = pad + 28;
            if (my >= ty && my <= ty + 13) { topSection = "outfits"; scrollRow = 0; return true; } ty += 14;
            if (my >= ty && my <= ty + 13) { topSection = "loadouts"; scrollRow = 0; return true; } ty += 14;
            if (my >= ty && my <= ty + 13) { topSection = "emotes"; scrollRow = 0; return true; } ty += 14;
            if (my >= ty && my <= ty + 13) { topSection = "cosmetics"; scrollRow = 0; return true; } ty += 16;
            if ("cosmetics".equals(topSection)) {
                for (String[] c : CATEGORIES) {
                    if (my >= ty && my <= ty + 11) { category = c[0]; scrollRow = 0; return true; }
                    ty += 11;
                }
            }
        }

        // Rarity filter cycle
        if (hit(mx, my, centerX + centerW - 96, pad + 4, 44, 16)) {
            rarityIndex = (rarityIndex + 1) % CosmeticsCatalog.RARITIES.size();
            scrollRow = 0;
            notice = "Rarity: " + currentRarity().toUpperCase();
            return true;
        }

        // Right stage buttons
        if (hit(mx, my, rightX + 5, pad + 4, 15, 16)) {
            outfitIndex = (outfitIndex + CosmeticsCatalog.DEFAULT_OUTFITS.size() - 1) % CosmeticsCatalog.DEFAULT_OUTFITS.size();
            AbyssCosmeticsFeatureRenderer.applyOutfit(CosmeticsCatalog.DEFAULT_OUTFITS.get(outfitIndex));
            notice = "Outfit: " + AbyssCosmeticsFeatureRenderer.ACTIVE_OUTFIT_NAME;
            return true;
        }
        if (hit(mx, my, rightX + rightW - 41, pad + 4, 15, 16)) {
            outfitIndex = (outfitIndex + 1) % CosmeticsCatalog.DEFAULT_OUTFITS.size();
            AbyssCosmeticsFeatureRenderer.applyOutfit(CosmeticsCatalog.DEFAULT_OUTFITS.get(outfitIndex));
            notice = "Outfit: " + AbyssCosmeticsFeatureRenderer.ACTIVE_OUTFIT_NAME;
            return true;
        }

        // Swatches
        int swSize = 11, swGap = 4;
        int totalSwW = CosmeticsCatalog.TINTS.size() * swSize + (CosmeticsCatalog.TINTS.size() - 1) * swGap;
        int swX = rightX + (rightW - totalSwW) / 2;
        int swY = pad + panelH - 71;
        for (var tv : CosmeticsCatalog.TINTS) {
            if (hit(mx, my, swX - 1, swY - 1, swSize + 2, swSize + 2) && selectedId != null) {
                CosmeticCustomization cc = AbyssCosmeticsFeatureRenderer.customizationFor(selectedId).withTint(tv.id());
                AbyssCosmeticsFeatureRenderer.setCustomization(selectedId, cc);
                notice = "Color: " + tv.name();
                return true;
            }
            swX += swSize + swGap;
        }

        int bw = (rightW - 18) / 3;
        int r1Y = pad + panelH - 55;
        if (selectedId != null && hit(mx, my, rightX + 5, r1Y, bw, 14)) {
            CosmeticCustomization cc = AbyssCosmeticsFeatureRenderer.customizationFor(selectedId);
            String next = cc.nextMaterial();
            AbyssCosmeticsFeatureRenderer.setCustomization(selectedId, cc.withMaterial(next));
            notice = "Material: " + next;
            return true;
        }
        if (selectedId != null && hit(mx, my, rightX + 9 + bw, r1Y, bw, 14)) {
            CosmeticCustomization cc = AbyssCosmeticsFeatureRenderer.customizationFor(selectedId);
            float next = cc.scale() >= 1.24f ? 0.75f : Math.round((cc.scale() + 0.125f) * 100f) / 100f;
            AbyssCosmeticsFeatureRenderer.setCustomization(selectedId, cc.withScale(next));
            notice = String.format("Scale: %.2fx", next);
            return true;
        }
        if (selectedId != null && hit(mx, my, rightX + 13 + bw * 2, r1Y, rightW - 18 - bw * 2, 14)) {
            CosmeticCustomization cc = AbyssCosmeticsFeatureRenderer.customizationFor(selectedId);
            int next = cc.particlePercent() == 100 ? 50 : (cc.particlePercent() == 50 ? 0 : 100);
            AbyssCosmeticsFeatureRenderer.setCustomization(selectedId, cc.withParticles(next));
            notice = "Particles: " + next + "%";
            return true;
        }

        int r2Y = pad + panelH - 38;
        if (hit(mx, my, rightX + 5, r2Y, bw, 14)) {
            specialAnimPreview = !specialAnimPreview;
            AbyssCosmeticsFeatureRenderer.PREVIEW_ANIM_PRESET = specialAnimPreview ? "special" : "idle";
            notice = "Animation: " + (specialAnimPreview ? "Special" : "Idle");
            return true;
        }
        if (hit(mx, my, rightX + 9 + bw, r2Y, bw, 14)) {
            previewOnly = !previewOnly;
            if (!previewOnly) AbyssCosmeticsFeatureRenderer.PREVIEW_OVERRIDE_SLOT = null;
            notice = previewOnly ? "Preview before equip ON" : "Direct equip ON";
            return true;
        }
        if (hit(mx, my, rightX + 13 + bw * 2, r2Y, rightW - 18 - bw * 2, 14)) {
            spinCards = !spinCards;
            return true;
        }

        int r3Y = pad + panelH - 21;
        int seg = (rightW - 16) / 5;
        int zx = rightX + 16 + (seg + 4) * 2;
        if (hit(mx, my, rightX + 5, r3Y, seg + 4, 15)) { backView = false; return true; }
        if (hit(mx, my, rightX + 10 + seg + 4, r3Y, seg + 4, 15)) { backView = true; return true; }
        if (hit(mx, my, zx, r3Y, 16, 15)) { previewZoom = Math.max(0.6f, previewZoom - 0.15f); return true; }
        if (hit(mx, my, zx + 18, r3Y, 16, 15)) { previewZoom = Math.min(1.8f, previewZoom + 0.15f); return true; }
        if (hit(mx, my, zx + 36, r3Y, Math.max(18, rightX + rightW - 5 - (zx + 36)), 15)) {
            previewYawDeg = 0f;
            previewZoom = 1.0f;
            backView = false;
            AbyssCosmeticsFeatureRenderer.clearPreviewOverride();
            notice = "Preview reset";
            return true;
        }

        // Center grid clicks
        int x = centerX + 6, y = pad + 28, w = centerW - 12, botY = pad + panelH - 18;
        if ("outfits".equals(topSection)) {
            for (int i = 0; i < CosmeticsCatalog.DEFAULT_OUTFITS.size(); i++) {
                if (hit(mx, my, x, y + i * 44, w, 38)) {
                    outfitIndex = i;
                    AbyssCosmeticsFeatureRenderer.applyOutfit(CosmeticsCatalog.DEFAULT_OUTFITS.get(i));
                    notice = "Applied outfit: " + CosmeticsCatalog.DEFAULT_OUTFITS.get(i).name();
                    return true;
                }
            }
            return false;
        }
        if ("loadouts".equals(topSection)) {
            if (hit(mx, my, x, y, w, 20)) {
                int num = AbyssCosmeticsFeatureRenderer.LOADOUT_STORE.list().size() + 1;
                var saved = AbyssCosmeticsFeatureRenderer.LOADOUT_STORE.saveLoadout(
                        "Loadout " + num,
                        AbyssCosmeticsFeatureRenderer.ACTIVE_EQUIPPED,
                        AbyssCosmeticsFeatureRenderer.ACTIVE_CUSTOMIZATIONS
                );
                notice = "Saved: " + saved.name();
                return true;
            }
            var savedList = AbyssCosmeticsFeatureRenderer.LOADOUT_STORE.list();
            int rowY = y + 26;
            for (CosmeticLoadoutStore.SavedLoadout l : savedList) {
                if (hit(mx, my, x + w - 92, rowY + 7, 44, 18)) {
                    AbyssCosmeticsFeatureRenderer.applyLoadout(l);
                    notice = "Equipped loadout: " + l.name();
                    return true;
                }
                if (hit(mx, my, x + w - 44, rowY + 7, 38, 18)) {
                    AbyssCosmeticsFeatureRenderer.LOADOUT_STORE.deleteByName(l.name());
                    notice = "Deleted: " + l.name();
                    return true;
                }
                rowY += 36;
            }
            return false;
        }
        if ("emotes".equals(topSection)) {
            int cw = (w - 6) / 2;
            for (int i = 0; i < CosmeticsManager.BUILTIN_EMOTES.size(); i++) {
                var em = CosmeticsManager.BUILTIN_EMOTES.get(i);
                if (hit(mx, my, x + (i % 2) * (cw + 6), y + (i / 2) * 46, cw, 40) && client != null) {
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
        int cardH = Math.max(54, Math.min(68, (botY - y) / 3 - 4));
        int startIdx = scrollRow * cols;
        for (int idx = startIdx; idx < items.size(); idx++) {
            int relRow = (idx - startIdx) / cols;
            int col = (idx - startIdx) % cols;
            int cx = x + col * (cardW + gap);
            int cy = y + relRow * (cardH + gap);
            if (cy + cardH > botY) break;
            if (hit(mx, my, cx, cy, cardW, cardH)) {
                var def = items.get(idx);
                selectedId = def.id();
                if (previewOnly) {
                    AbyssCosmeticsFeatureRenderer.PREVIEW_OVERRIDE_SLOT = def.slot();
                    AbyssCosmeticsFeatureRenderer.PREVIEW_OVERRIDE_ID = def.id();
                    notice = "Previewing " + def.name();
                } else {
                    AbyssCosmeticsFeatureRenderer.clearPreviewOverride();
                    AbyssCosmeticsFeatureRenderer.toggleEquip(def);
                    boolean eq = def.id().equals(AbyssCosmeticsFeatureRenderer.ACTIVE_EQUIPPED.get(def.slot()));
                    notice = (eq ? "Equipped " : "Removed ") + def.name();
                    if (cosmeticsApi != null) {
                        cosmeticsApi.equip(def.slot(), eq ? def.id() : null);
                    }
                }
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (draggingPreview) {
            previewYawDeg += (float) ((mx - lastDragX) * 1.4);
            lastDragX = mx;
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        draggingPreview = false;
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double hAmount, double vAmount) {
        int pad = 6, panelW = width - pad * 2;
        int leftW = Math.min(88, Math.max(72, panelW / 5));
        int rightW = Math.min(188, Math.max(134, (panelW - leftW) * 40 / 100));
        int rightX = width - pad - rightW;
        if (mx >= rightX) {
            previewZoom = Math.max(0.6f, Math.min(1.8f, previewZoom + (float) (Math.signum(vAmount) * 0.12)));
            return true;
        }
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

    private String currentRarity() {
        return CosmeticsCatalog.RARITIES.get(rarityIndex);
    }

    private List<CosmeticsCatalog.CosmeticDef> filteredItems() {
        if ("favs".equals(category)) {
            List<CosmeticsCatalog.CosmeticDef> out = new ArrayList<>();
            for (var d : CosmeticsCatalog.ITEMS) {
                if (AbyssCosmeticsFeatureRenderer.ACTIVE_FAVORITES.contains(d.id())) out.add(d);
            }
            return out;
        }
        return CosmeticsCatalog.filterByCategoryAndRarity(category, currentRarity(), searchQuery);
    }

    private static boolean hit(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }
}
