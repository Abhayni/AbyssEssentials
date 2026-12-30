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
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

/**
 * Abyss Wardrobe & Live 3D Cosmetic Studio (105 unique free 3D cosmetics across 10 categories).
 * Polished matte-charcoal layout with ZERO overlapping text across compact & wide GUI scales:
 *   - Real lit textured 3D .geo.json models inside every Wardrobe card (with rarity pedestal glow!)
 *   - Real 3D rotating player wearing ALL equipped 3D cosmetics (works BOTH in-game & from Title Screen!)
 *   - Drag-to-rotate, zoom in/out, reset, Front/Back, idle/special anim preview, preview-before-equip
 *   - Customization: color tint, material variant, safe scale (0.75-1.25), particle %, LOD toggle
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
            {"companion", "Comp."},
            {"head", "Special"},
            {"favs", "Favs"}
    };

    private final PortalSession session;
    private final CosmeticsApi cosmeticsApi;
    private final Screen parent;

    private String topSection = "cosmetics";
    private String category = "all";
    private int rarityIndex = 0;
    private String searchQuery = "";
    private String selectedId = "hat_abyss_cap";
    private int outfitIndex = 0;
    private boolean backView = false;
    private boolean previewOnly = false;
    private boolean spinCards = true;
    private boolean specialAnimPreview = false;
    private boolean walkAnimPreview = false;
    private float previewYawDeg = 0f;
    private float previewZoom = 1.0f;
    private boolean draggingPreview = false;
    private double lastDragX = 0;
    private static final int[] WHEEL_GRID_TO_SLOT = {7, 0, 1, 6, -1, 2, 5, 4, 3};

    private int scrollRow = 0;
    private int emoteScrollY = 0;
    private String emoteCategory = "All";
    private String packFilter = "all";
    private String selectedEmoteId = "emote_cosmic_wave";
    private boolean emoteWheelEditorMode = true;
    private String notice = "";
    private TextFieldWidget searchField;

    // Cached dynamic layout metrics (shared strictly between render & mouseClicked)
    private int pad, panelW, panelH, leftW, rightW, centerX, centerW, rightX;
    private int searchBoxX, searchBoxW, rarityBtnX, rarityBtnW, freeTagX;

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
        AbyssCosmeticsFeatureRenderer.EMOTE_WHEELS.load();
    }

    private void computeLayout() {
        pad = AbyssUiScale.outerPad(width, height);
        panelW = width - pad * 2;
        panelH = height - pad * 2;
        boolean compact = AbyssUiScale.isCompact(width, height);
        leftW = Math.min(84, Math.max(compact ? 54 : 66, panelW * 18 / 100));
        rightW = Math.min(186, Math.max(compact ? 104 : 132, (panelW - leftW) * (compact ? 36 : 38) / 100));
        centerX = pad + leftW + 4;
        centerW = Math.max(88, panelW - leftW - rightW - 8);
        rightX = centerX + centerW + 4;

        // Guaranteed non-overlapping header strip: [Title]  [Search Box]  [Rarity]  [FREE]
        int freeW = textRenderer.getWidth("FREE") + 10;
        freeTagX = centerX + centerW - freeW - 4;
        rarityBtnW = compact ? 30 : 38;
        rarityBtnX = freeTagX - rarityBtnW - 4;
        int titleRight = centerX + (compact ? 36 : 46);
        searchBoxX = titleRight + 4;
        searchBoxW = Math.max(20, rarityBtnX - searchBoxX - 4);
    }

    @Override
    protected void init() {
        computeLayout();
        searchField = new TextFieldWidget(textRenderer, searchBoxX + 3, pad + 6, Math.max(22, searchBoxW - 6), 12, Text.literal("Search"));
        searchField.setDrawsBackground(false);
        searchField.setMaxLength(32);
        searchField.setText(searchQuery);
        searchField.setPlaceholder(Text.literal("Search..."));
        searchField.setChangedListener(t -> { searchQuery = t == null ? "" : t; scrollRow = 0; emoteScrollY = 0; });
        searchField.visible = searchBoxW >= 36;
        addDrawableChild(searchField);

        addDrawableChild(AbyssButton.icon(pad + panelW - 20, pad + 4, 16, AbyssUiTheme.Icon.CLOSE, b -> close()));
    }

    @Override
    public void close() {
        AbyssCosmeticsFeatureRenderer.clearPreviewOverride();
        AbyssCosmeticsFeatureRenderer.PREVIEW_WALK_MODE = false;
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
        computeLayout();
        ctx.fill(0, 0, width, height, 0xFF0E0E10);

        AbyssUiTheme.drawPanel(ctx, pad, pad, leftW, panelH, 0xFF171719);
        AbyssUiTheme.drawPanel(ctx, centerX, pad, centerW, panelH, 0xFF141416);
        AbyssUiTheme.drawPanel(ctx, rightX, pad, rightW, panelH, 0xFF171719);

        ctx.fill(pad + 1, pad + 23, pad + leftW - 1, pad + 24, 0xFF2B2B2E);
        ctx.fill(centerX + 1, pad + 23, centerX + centerW - 1, pad + 24, 0xFF2B2B2E);
        ctx.fill(rightX + 1, pad + 23, rightX + rightW - 1, pad + 24, 0xFF2B2B2E);

        renderLeftSidebar(ctx, pad, pad, leftW, panelH);

        // Clean non-overlapping center header
        String headerTitle = switch (topSection) {
            case "outfits" -> "Outfits";
            case "emotes" -> "Emotes";
            case "loadouts" -> "Saved";
            case "packs" -> "Packs";
            default -> "Studio";
        };
        ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, headerTitle, 40),
                centerX + 6, pad + 8, AbyssUiTheme.TEXT);
        if (searchBoxW >= 36) {
            AbyssUiTheme.drawBeveledBox(ctx, searchBoxX, pad + 4, searchBoxW, 16,
                    AbyssUiTheme.INPUT_BG, 0xFF343438, 0xFF0A0A0C, AbyssUiTheme.BORDER_OUTER);
        }
        String rLabel = rarityIndex == 0 ? "All" : currentRarity().substring(0, Math.min(4, currentRarity().length())).toUpperCase();
        AbyssUiTheme.drawButton(ctx, textRenderer, rarityBtnX, pad + 4, rarityBtnW, 16,
                rLabel, hit(mouseX, mouseY, rarityBtnX, pad + 4, rarityBtnW, 16), rarityIndex > 0, true);
        AbyssUiTheme.drawFreeTag(ctx, textRenderer, freeTagX, pad + 4, 16);

        int bodyTop = pad + 28;
        int bodyBot = pad + panelH - 18;
        switch (topSection) {
            case "outfits" -> renderOutfitsGrid(ctx, centerX + 6, bodyTop, centerW - 12, bodyBot, mouseX, mouseY);
            case "emotes" -> renderEmotesGrid(ctx, centerX + 6, bodyTop, centerW - 12, bodyBot, mouseX, mouseY);
            case "loadouts" -> renderLoadoutsGrid(ctx, centerX + 6, bodyTop, centerW - 12, bodyBot, mouseX, mouseY);
            case "packs" -> renderPacksGrid(ctx, centerX + 6, bodyTop, centerW - 12, bodyBot, mouseX, mouseY);
            default -> renderCosmeticsGrid(ctx, centerX + 6, bodyTop, centerW - 12, bodyBot, mouseX, mouseY);
        }

        if ("emotes".equals(topSection) && emoteWheelEditorMode) {
            renderRightWheelEditor(ctx, rightX, pad, rightW, panelH, mouseX, mouseY);
        } else {
            renderRightPreviewStage(ctx, rightX, pad, rightW, panelH, mouseX, mouseY);
        }

        String footer = !notice.isBlank() ? notice
                : ("emotes".equals(topSection)
                ? ("Click emote → click Wheel slot • 12 Free Emotes • Press [B] for Circular Wheel")
                : ("packs".equals(topSection)
                ? (com.abysslauncher.essentials.cosmetics.PackCosmeticCatalog.ITEMS.size() + " Animated Pack Items + "
                + com.abysslauncher.essentials.cosmetics.PackCosmeticCatalog.ARMOR_SETS.size() + " Armor Sets • FREE")
                : (filteredItems().size() + "/" + CosmeticsCatalog.ITEMS.size() + " 3D Free • "
                + AbyssCosmeticsFeatureRenderer.ACTIVE_EQUIPPED.size() + " Equipped")));
        ctx.drawCenteredTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, footer, centerW - 12),
                centerX + centerW / 2, pad + panelH - 12, notice.isBlank() ? AbyssUiTheme.TEXT_DIM : AbyssUiTheme.STATUS_GREEN);

        super.render(ctx, mouseX, mouseY, delta);
    }

    private void renderLeftSidebar(DrawContext ctx, int x, int y, int w, int h) {
        ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, "Wardrobe", w - 12), x + 7, y + 8, AbyssUiTheme.TEXT);
        int ty = y + 27;
        drawSidebarItem(ctx, x, ty, w, "Outfits", "outfits".equals(topSection), AbyssUiTheme.STATUS_GREEN); ty += 11;
        drawSidebarItem(ctx, x, ty, w, "Loadouts", "loadouts".equals(topSection), AbyssUiTheme.ACCENT_CYAN); ty += 11;
        drawSidebarItem(ctx, x, ty, w, "Emotes", "emotes".equals(topSection), 0xFFF5A623); ty += 11;
        drawSidebarItem(ctx, x, ty, w, "Cosmetics", "cosmetics".equals(topSection), 0xFFFACC15); ty += 11;
        drawSidebarItem(ctx, x, ty, w, "Packs+", "packs".equals(topSection), 0xFFF43F5E); ty += 12;

        ctx.fill(x + 6, ty - 1, x + w - 6, ty, 0xFF2B2B2E);
        ty += 2;
        int bottomLimit = y + h - 20;
        if ("cosmetics".equals(topSection)) {
            int rowPitch = Math.max(9, Math.min(11, (bottomLimit - ty) / CATEGORIES.length));
            for (String[] c : CATEGORIES) {
                if (ty + 8 > bottomLimit) break;
                boolean active = category.equals(c[0]);
                ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, c[1], w - 14),
                        x + 10, ty, active ? AbyssUiTheme.TEXT : AbyssUiTheme.TEXT_MUTED);
                if (active) ctx.fill(x + 4, ty, x + 6, ty + 8, AbyssUiTheme.ACCENT_BLUE);
                ty += rowPitch;
            }
        } else if ("packs".equals(topSection)) {
            String[][] pFilters = {{"all", "All (77)"}, {"darkwitherset", "Wither"}, {"cosmo_pack", "Cosmo"},
                    {"dragonstone_guardians", "Dragon"}, {"galaxy_set", "Galaxy"}, {"classic_assets", "Classic"}, {"armor", "Armor"}};
            for (String[] pf : pFilters) {
                if (ty + 10 > bottomLimit) break;
                boolean active = packFilter.equals(pf[0]);
                ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, pf[1], w - 14),
                        x + 10, ty + 1, active ? AbyssUiTheme.TEXT : AbyssUiTheme.TEXT_MUTED);
                if (active) ctx.fill(x + 4, ty + 1, x + 6, ty + 9, 0xFFF43F5E);
                ty += 12;
            }
        } else if ("emotes".equals(topSection)) {
            for (String ec : com.abysslauncher.essentials.cosmetics.EmoteCatalog.CATEGORIES) {
                if (ty + 10 > bottomLimit) break;
                boolean active = emoteCategory.equalsIgnoreCase(ec);
                ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, ec, w - 14),
                        x + 10, ty + 1, active ? AbyssUiTheme.TEXT : AbyssUiTheme.TEXT_MUTED);
                if (active) ctx.fill(x + 4, ty + 1, x + 6, ty + 9, 0xFFF5A623);
                ty += 12;
            }
        }
        int ldY = y + h - 18;
        AbyssUiTheme.drawButton(ctx, textRenderer, x + 4, ldY, w - 8, 14,
                AbyssCosmeticsFeatureRenderer.LOW_DETAIL_MODE ? "LOD: Low" : "LOD: High",
                false, AbyssCosmeticsFeatureRenderer.LOW_DETAIL_MODE, true);
    }

    private void drawSidebarItem(DrawContext ctx, int x, int y, int w, String label, boolean active, int accent) {
        if (active) ctx.fill(x + 2, y - 1, x + w - 2, y + 10, 0xFF242429);
        ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, label, w - 12), x + 7, y + 1, active ? accent : AbyssUiTheme.TEXT_MUTED);
    }

    private void renderCosmeticsGrid(DrawContext ctx, int x, int y, int w, int botY, int mx, int my) {
        List<CosmeticsCatalog.CosmeticDef> items = filteredItems();
        int cols = AbyssUiScale.studioColumns(w), gap = 5;
        int cardW = (w - gap * (cols - 1)) / cols;
        int cardH = Math.max(54, Math.min(68, (botY - y) / 3 - 4));
        int visRows = Math.max(1, (botY - y) / (cardH + gap));
        int totalRows = (items.size() + cols - 1) / cols;
        scrollRow = Math.max(0, Math.min(scrollRow, Math.max(0, totalRows - visRows)));
        float spinYaw = spinCards ? ((System.currentTimeMillis() % 7200L) * 0.05f) : 0f;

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
            int rarCol = CosmeticsManager.rarityColor(def.rarity());

            int border = isSelected ? 0xFFFACC15 : isEquipped ? AbyssUiTheme.STATUS_GREEN : hovered ? rarCol : 0xFF2B2B32;
            int bg = isSelected ? 0xFF24211A : isEquipped ? 0xFF18241C : 0xFF1B1B20;
            ctx.fill(cx, cy, cx + cardW, cy + cardH, border);
            ctx.fill(cx + 1, cy + 1, cx + cardW - 1, cy + cardH - 1, bg);
            // Subtle rarity accent strip along top inner edge
            ctx.fill(cx + 1, cy + 1, cx + cardW - 1, cy + 2, (rarCol & 0x00FFFFFF) | 0x66000000);

            // Real lit textured 3D .geo.json model preview!
            CosmeticCustomization cc = AbyssCosmeticsFeatureRenderer.customizationFor(def.id());
            float modelScale = Math.min(30f, Math.min(cardW - 14f, cardH - 22f));
            CosmeticThumbnailRenderer.drawCardPreview(ctx, def, cc, cx + cardW / 2, cy + (cardH - 10) / 2 + 1, spinYaw, modelScale);

            // Compact top badge (hidden only if card extremely narrow)
            if (cardW >= 46) {
                String badge = "ANIM".equals(def.tag()) ? "ANIM" : "FREE";
                int badgeBg = "ANIM".equals(badge) ? 0xFF0284C7 : AbyssUiTheme.FREE_GREEN_BG;
                int bw = textRenderer.getWidth(badge) + 4;
                ctx.fill(cx + 2, cy + 3, cx + 2 + bw, cy + 11, badgeBg);
                ctx.drawTextWithShadow(textRenderer, badge, cx + 4, cy + 3, 0xFFFFFFFF);
            }
            // Rarity pip & equipped pip on top-right
            ctx.fill(cx + cardW - 7, cy + 4, cx + cardW - 3, cy + 8, rarCol);
            if (isEquipped) {
                ctx.fill(cx + cardW - 13, cy + 4, cx + cardW - 9, cy + 8, AbyssUiTheme.STATUS_GREEN);
            }

            // Crisp bottom title strip
            ctx.fill(cx + 1, cy + cardH - 12, cx + cardW - 1, cy + cardH - 1, 0xCC0D0D10);
            ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, def.name(), cardW - 6),
                    cx + 3, cy + cardH - 10, isEquipped ? AbyssUiTheme.STATUS_GREEN : AbyssUiTheme.TEXT);
        }
        ctx.disableScissor();
    }

    private void renderPacksGrid(DrawContext ctx, int x, int y, int w, int botY, int mx, int my) {
        if ("armor".equals(packFilter)) {
            var armors = com.abysslauncher.essentials.cosmetics.PackCosmeticCatalog.ARMOR_SETS;
            int ry = y;
            for (var a : armors) {
                boolean eq = a.id().equals(AbyssCosmeticsFeatureRenderer.ACTIVE_ARMOR_SET);
                boolean hov = hit(mx, my, x, ry, w, 38);
                AbyssUiTheme.drawBeveledBox(ctx, x, ry, w, 38, eq ? 0xFF1F2B28 : (hov ? 0xFF23232A : 0xFF1A1A20),
                        eq ? 0xFF34D399 : 0xFF383842, 0xFF0A0A0D, eq ? 0xFF10B981 : 0xFF0B0B0E);
                ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, a.name(), w - 70),
                        x + 10, ry + 8, eq ? 0xFF6EE7B7 : AbyssUiTheme.TEXT);
                ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer,
                        a.packDisplayName() + " Full Body Armor Skin" + (a.layer1Emissive() != null ? " • GLOW" : ""), w - 70),
                        x + 10, ry + 21, AbyssUiTheme.TEXT_DIM);
                AbyssUiTheme.drawButton(ctx, textRenderer, x + w - 58, ry + 10, 50, 18,
                        eq ? "Remove" : "Wear", hov, eq, true);
                ry += 44;
            }
            return;
        }
        var items = com.abysslauncher.essentials.cosmetics.PackCosmeticCatalog.filter(packFilter, searchQuery);
        int cols = AbyssUiScale.studioColumns(w), gap = 5;
        int cardW = (w - gap * (cols - 1)) / cols;
        int cardH = Math.max(54, Math.min(68, (botY - y) / 3 - 4));
        int visRows = Math.max(1, (botY - y) / (cardH + gap));
        int totalRows = (items.size() + cols - 1) / cols;
        scrollRow = Math.max(0, Math.min(scrollRow, Math.max(0, totalRows - visRows)));
        float spinYaw = spinCards ? ((System.currentTimeMillis() % 8000L) * 0.045f) : 0f;

        int startIdx = scrollRow * cols;
        for (int idx = startIdx; idx < items.size(); idx++) {
            int relRow = (idx - startIdx) / cols;
            int col = (idx - startIdx) % cols;
            int cx = x + col * (cardW + gap);
            int cy = y + relRow * (cardH + gap);
            if (cy + cardH > botY) break;
            var def = items.get(idx);
            boolean eq = def.id().equals(AbyssCosmeticsFeatureRenderer.ACTIVE_PACK_EQUIPPED.get(def.slot()));
            boolean hov = hit(mx, my, cx, cy, cardW, cardH);
            int rarCol = def.rarityColor();
            AbyssUiTheme.drawBeveledBox(ctx, cx, cy, cardW, cardH,
                    eq ? 0xFF1A2825 : (hov ? 0xFF23232A : 0xFF18181E),
                    eq ? 0xFF34D399 : (hov ? rarCol : 0xFF2F2F38),
                    0xFF0A0A0D, 0xFF0B0B0E);
            ctx.fill(cx + 1, cy + cardH - 2, cx + cardW - 1, cy + cardH - 1, rarCol);

            CosmeticThumbnailRenderer.drawPackCardPreview(ctx, def, cx + cardW / 2, cy + (cardH - 16) / 2 + 2, spinYaw, Math.min(28f, cardH * 0.44f));

            String badge = def.animated() ? (def.emissive() ? "ANIM+GLOW" : "ANIM") : (def.elementCount() + "EL");
            ctx.drawTextWithShadow(textRenderer, badge, cx + 4, cy + 3, def.animated() ? 0xFF38BDF8 : 0xFFFACC15);
            if (eq) {
                ctx.drawTextWithShadow(textRenderer, "✓", cx + cardW - 10, cy + 3, 0xFF4ADE80);
            }
            String lbl = AbyssUiTheme.trimToWidth(textRenderer, def.name(), cardW - 8);
            ctx.drawCenteredTextWithShadow(textRenderer, lbl, cx + cardW / 2, cy + cardH - 12, AbyssUiTheme.TEXT);
        }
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
            ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, preset.name(), w - 70), x + 10, cy + 8, active ? AbyssUiTheme.ACCENT_CYAN : AbyssUiTheme.TEXT);
            ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, preset.equipped().size() + " 3D items • Free", w - 70), x + 10, cy + 21, AbyssUiTheme.TEXT_MUTED);
            AbyssUiTheme.drawButton(ctx, textRenderer, x + w - 58, cy + 10, 50, 18,
                    active ? "Active" : "Wear", hit(mx, my, x + w - 58, cy + 10, 50, 18), !active, true);
        }
    }

    private void renderLoadoutsGrid(DrawContext ctx, int x, int y, int w, int botY, int mx, int my) {
        AbyssUiTheme.drawButton(ctx, textRenderer, x, y, w, 20, "+ Save Equipped Loadout",
                hit(mx, my, x, y, w, 20), true, true);
        var saved = AbyssCosmeticsFeatureRenderer.LOADOUT_STORE.list();
        if (saved.isEmpty()) {
            ctx.drawCenteredTextWithShadow(textRenderer, "No saved loadouts yet.", x + w / 2, y + 48, AbyssUiTheme.TEXT_DIM);
            return;
        }
        int rowY = y + 26;
        for (var l : saved) {
            if (rowY + 34 > botY) break;
            AbyssUiTheme.drawBeveledBox(ctx, x, rowY, w, 32, AbyssUiTheme.ROW_BG, 0xFF3A3A3F, 0xFF101012, AbyssUiTheme.BORDER_OUTER);
            ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, l.name(), w - 104), x + 8, rowY + 6, AbyssUiTheme.TEXT);
            ctx.drawTextWithShadow(textRenderer, l.equipped().size() + " items", x + 8, rowY + 18, AbyssUiTheme.TEXT_MUTED);
            AbyssUiTheme.drawButton(ctx, textRenderer, x + w - 92, rowY + 7, 44, 18, "Wear", hit(mx, my, x + w - 92, rowY + 7, 44, 18), true, true);
            AbyssUiTheme.drawButton(ctx, textRenderer, x + w - 44, rowY + 7, 38, 18, "Del", hit(mx, my, x + w - 44, rowY + 7, 38, 18), false, true);
            rowY += 36;
        }
    }

    private static final String[] EMOTE_SECTIONS = {"Movement", "Dances", "Advanced", "Basic"};

    private List<com.abysslauncher.essentials.cosmetics.EmoteCatalog.EmoteDef> filteredEmotesForSection(String section) {
        String q = searchQuery == null ? "" : searchQuery.trim().toLowerCase(java.util.Locale.ROOT);
        List<com.abysslauncher.essentials.cosmetics.EmoteCatalog.EmoteDef> out = new ArrayList<>();
        for (var em : com.abysslauncher.essentials.cosmetics.EmoteCatalog.byCategory(section)) {
            if (q.isEmpty() || em.name().toLowerCase(java.util.Locale.ROOT).contains(q)
                    || em.category().toLowerCase(java.util.Locale.ROOT).contains(q)) {
                out.add(em);
            }
        }
        return out;
    }

    private String[] visibleEmoteSections() {
        if (emoteCategory == null || "All".equalsIgnoreCase(emoteCategory)) return EMOTE_SECTIONS;
        return new String[]{emoteCategory};
    }

    private int computeEmotesTotalHeight(int w) {
        int cols = AbyssUiScale.studioColumns(w), gap = 5;
        int cardW = Math.max(30, (w - gap * (cols - 1)) / cols);
        int cardH = Math.max(44, Math.min(60, cardW - 6));
        int nameH = 12;
        int totalH = 0;
        for (String sec : visibleEmoteSections()) {
            var list = filteredEmotesForSection(sec);
            if (list.isEmpty()) continue;
            totalH += 16; // section header
            int rows = (list.size() + cols - 1) / cols;
            totalH += rows * (cardH + nameH + gap) + 4;
        }
        return totalH;
    }

    private void renderEmotesGrid(DrawContext ctx, int x, int y, int w, int botY, int mx, int my) {
        String playingId = com.abysslauncher.essentials.cosmetics.EmoteState.getLocalEmoteId(System.currentTimeMillis());
        int cols = AbyssUiScale.studioColumns(w), gap = 5;
        int cardW = Math.max(30, (w - gap * (cols - 1)) / cols);
        int cardH = Math.max(44, Math.min(60, cardW - 6));
        int nameH = 12;
        int viewH = Math.max(1, botY - y);
        int totalH = computeEmotesTotalHeight(w);
        emoteScrollY = Math.max(0, Math.min(emoteScrollY, Math.max(0, totalH - viewH)));

        var wheelStore = AbyssCosmeticsFeatureRenderer.EMOTE_WHEELS;
        int activeW = wheelStore.activeWheel();

        ctx.enableScissor(x - 2, y - 2, x + w + 2, botY);
        int cursorY = y - emoteScrollY;
        boolean drewAny = false;
        for (String sec : visibleEmoteSections()) {
            var list = filteredEmotesForSection(sec);
            if (list.isEmpty()) continue;
            drewAny = true;

            // Section divider header: ──── Dances ──── (matching reference screenshot)
            if (cursorY + 14 >= y && cursorY <= botY) {
                int labelW = textRenderer.getWidth(sec);
                int lx = x + (w - labelW) / 2;
                int lineY = cursorY + 6;
                if (lx - 6 > x) ctx.fill(x + 2, lineY, lx - 6, lineY + 1, 0xFF33333A);
                if (lx + labelW + 6 < x + w - 2) ctx.fill(lx + labelW + 6, lineY, x + w - 2, lineY + 1, 0xFF33333A);
                ctx.drawTextWithShadow(textRenderer, sec, lx, cursorY + 2, 0xFFB8B8C2);
            }
            cursorY += 16;

            for (int i = 0; i < list.size(); i++) {
                int col = i % cols;
                int row = i / cols;
                int cx = x + col * (cardW + gap);
                int cy = cursorY + row * (cardH + nameH + gap);
                if (cy + cardH + nameH < y || cy > botY) continue;

                var em = list.get(i);
                boolean isSelected = em.id().equals(selectedEmoteId);
                boolean isPlaying = em.id().equals(playingId);
                boolean hovered = my >= y && my <= botY && hit(mx, my, cx, cy, cardW, cardH + nameH);

                // Card matte dark background + thin violet/gold border matching screenshot
                int border = isPlaying ? AbyssUiTheme.STATUS_GREEN
                        : (isSelected ? 0xFFC084FC : (hovered ? 0xFF9CA3AF : 0xFF2B2B33));
                int bg = isPlaying ? 0xFF1A261E : (isSelected ? 0xFF241E2B : (hovered ? 0xFF23232A : 0xFF1B1B20));
                ctx.fill(cx, cy, cx + cardW, cy + cardH, border);
                ctx.fill(cx + 1, cy + 1, cx + cardW - 1, cy + cardH - 1, bg);
                // Subtle ambient purple/accent bottom glow inside card
                int glowBase = isPlaying ? 0x0022C55E : (em.accentColor() & 0x00FFFFFF);
                ctx.fill(cx + 1, cy + cardH - 11, cx + cardW - 1, cy + cardH - 1, glowBase | 0x22000000);
                ctx.fill(cx + 1, cy + cardH - 5, cx + cardW - 1, cy + cardH - 1, glowBase | 0x33000000);

                // Live 3D animated mini character performing THIS emote
                int charScale = Math.max(12, Math.min(22, (cardH - 8) / 2));
                float yaw = isSelected ? 18f : (hovered ? 12f : 0f);
                AbyssUiTheme.drawEmotePreviewCharacter(ctx, client, em.id(),
                        cx + cardW / 2, cy + cardH / 2 + 1, charScale, yaw);

                // Tiny wheel slot badge top-left if assigned to active wheel
                for (int s = 0; s < com.abysslauncher.essentials.cosmetics.EmoteWheelStore.SLOTS_PER_WHEEL; s++) {
                    if (em.id().equals(wheelStore.getSlot(activeW, s))) {
                        String b = String.valueOf(s + 1);
                        int bw = textRenderer.getWidth(b) + 4;
                        ctx.fill(cx + 2, cy + 2, cx + 2 + bw, cy + 11, 0xCC0D0D12);
                        ctx.drawTextWithShadow(textRenderer, b, cx + 4, cy + 2, 0xFF38BDF8);
                        break;
                    }
                }

                // Crisp green checkmark bottom-right (100% Free owned!)
                ctx.drawTextWithShadow(textRenderer, "✓", cx + cardW - 9, cy + cardH - 10, AbyssUiTheme.STATUS_GREEN);

                // Clean emote name BELOW the card (matches uploaded screenshot — zero overlap!)
                ctx.drawTextWithShadow(textRenderer,
                        AbyssUiTheme.trimToWidth(textRenderer, em.name(), cardW),
                        cx + 1, cy + cardH + 2,
                        isPlaying ? AbyssUiTheme.STATUS_GREEN : (isSelected ? 0xFFF1F5F9 : AbyssUiTheme.TEXT));
            }
            int rows = (list.size() + cols - 1) / cols;
            cursorY += rows * (cardH + nameH + gap) + 4;
        }
        ctx.disableScissor();
        if (!drewAny) {
            ctx.drawCenteredTextWithShadow(textRenderer, "No matching emotes.", x + w / 2, y + 36, AbyssUiTheme.TEXT_DIM);
        }
    }

    private void renderRightEmoteHeader(DrawContext ctx, int x, int y, int w, int mx, int my) {
        // [P] Player preview | [W] 3x3 Wheel Editor | < Wheel #1 >  (spaced cleanly left of Close [X])
        AbyssUiTheme.drawButton(ctx, textRenderer, x + 5, y + 4, 15, 16, "P",
                hit(mx, my, x + 5, y + 4, 15, 16), !emoteWheelEditorMode, true);
        AbyssUiTheme.drawButton(ctx, textRenderer, x + 22, y + 4, 15, 16, "W",
                hit(mx, my, x + 22, y + 4, 15, 16), emoteWheelEditorMode, true);

        int prevX = x + 42;
        int nextX = x + w - 41;
        AbyssUiTheme.drawButton(ctx, textRenderer, prevX, y + 4, 14, 16, "<",
                hit(mx, my, prevX, y + 4, 14, 16), false, true);
        AbyssUiTheme.drawButton(ctx, textRenderer, nextX, y + 4, 14, 16, ">",
                hit(mx, my, nextX, y + 4, 14, 16), false, true);
        int labelW = Math.max(16, nextX - (prevX + 15) - 2);
        String wl = "Wheel #" + (AbyssCosmeticsFeatureRenderer.EMOTE_WHEELS.activeWheel() + 1);
        ctx.drawCenteredTextWithShadow(textRenderer,
                AbyssUiTheme.trimToWidth(textRenderer, wl, labelW),
                prevX + 15 + labelW / 2, y + 8, AbyssUiTheme.TEXT);
    }

    private void renderRightWheelEditor(DrawContext ctx, int x, int y, int w, int h, int mx, int my) {
        renderRightEmoteHeader(ctx, x, y, w, mx, my);

        var store = AbyssCosmeticsFeatureRenderer.EMOTE_WHEELS;
        int activeW = store.activeWheel();

        // 3x3 Wheel Editor Grid with 8 outer slots around an empty center (matches reference screenshot!)
        int availH = h - 84;
        int availW = w - 16;
        int gap = 4;
        int cellSize = Math.max(26, Math.min(46, Math.min((availW - gap * 2) / 3, (availH - gap * 2) / 3)));
        int gridSize = cellSize * 3 + gap * 2;
        int gx = x + (w - gridSize) / 2;
        int gy = y + 28 + Math.max(4, (availH - gridSize) / 2);

        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 3; c++) {
                int slot = WHEEL_GRID_TO_SLOT[r * 3 + c];
                if (slot < 0) continue; // Center stays clean & open like screenshot
                int sx = gx + c * (cellSize + gap);
                int sy = gy + r * (cellSize + gap);
                String eid = store.getSlot(activeW, slot);
                boolean hov = hit(mx, my, sx, sy, cellSize, cellSize);
                boolean matchesSel = eid != null && eid.equals(selectedEmoteId);

                int border = hov ? AbyssUiTheme.ACCENT_BLUE : (matchesSel ? 0xFFC084FC : 0xFF2B2B33);
                int bg = hov ? 0xFF222832 : (eid != null ? 0xFF1F1F25 : 0xFF1A1A1F);
                ctx.fill(sx, sy, sx + cellSize, sy + cellSize, border);
                ctx.fill(sx + 1, sy + 1, sx + cellSize - 1, sy + cellSize - 1, bg);

                if (eid != null) {
                    int cs = Math.max(10, Math.min(18, (cellSize - 6) / 2));
                    AbyssUiTheme.drawEmotePreviewCharacter(ctx, client, eid,
                            sx + cellSize / 2, sy + cellSize / 2 + 1, cs, hov ? 18f : 0f);
                } else if (hov) {
                    ctx.drawCenteredTextWithShadow(textRenderer, "+", sx + cellSize / 2, sy + cellSize / 2 - 4, AbyssUiTheme.TEXT_MUTED);
                }
                // Subtle slot index (1-8) top-left matching circular wheel hotkeys
                ctx.drawTextWithShadow(textRenderer, String.valueOf(slot + 1), sx + 2, sy + 2, hov ? AbyssUiTheme.ACCENT_CYAN : 0xFF555562);
            }
        }

        // Bottom info & action row
        var selDef = com.abysslauncher.essentials.cosmetics.EmoteCatalog.findById(selectedEmoteId);
        ctx.drawCenteredTextWithShadow(textRenderer,
                AbyssUiTheme.trimToWidth(textRenderer, "Sel: " + selDef.name(), w - 10),
                x + w / 2, y + h - 46, 0xFFC084FC);
        ctx.drawCenteredTextWithShadow(textRenderer,
                AbyssUiTheme.trimToWidth(textRenderer, "Click slot: Set • RClick: Clear", w - 10),
                x + w / 2, y + h - 34, AbyssUiTheme.TEXT_DIM);

        int innerW = w - 12;
        int wheelBtnW = Math.max(44, innerW * 64 / 100);
        int stopBtnW = Math.max(28, innerW - wheelBtnW - 4);
        int btnY = y + h - 21;
        AbyssUiTheme.drawButton(ctx, textRenderer, x + 6, btnY, wheelBtnW, 15,
                "Open Wheel", hit(mx, my, x + 6, btnY, wheelBtnW, 15), true, true);
        AbyssUiTheme.drawButton(ctx, textRenderer, x + 10 + wheelBtnW, btnY, stopBtnW, 15,
                "Stop", hit(mx, my, x + 10 + wheelBtnW, btnY, stopBtnW, 15), false, true);
    }

    private void renderRightPreviewStage(DrawContext ctx, int x, int y, int w, int h, int mx, int my) {
        if ("emotes".equals(topSection)) {
            renderRightEmoteHeader(ctx, x, y, w, mx, my);
        } else {
            // Outfit switcher header (safely spaced left of the top-right Close [X] button)
            AbyssUiTheme.drawButton(ctx, textRenderer, x + 5, y + 4, 15, 16, "<", hit(mx, my, x + 5, y + 4, 15, 16), false, true);
            int arrowRightX = x + w - 41;
            int titleAreaW = Math.max(20, arrowRightX - (x + 22) - 2);
            ctx.drawCenteredTextWithShadow(textRenderer,
                    AbyssUiTheme.trimToWidth(textRenderer, AbyssCosmeticsFeatureRenderer.ACTIVE_OUTFIT_NAME, titleAreaW),
                    x + 22 + titleAreaW / 2, y + 8, AbyssUiTheme.TEXT);
            AbyssUiTheme.drawButton(ctx, textRenderer, arrowRightX, y + 4, 15, 16, ">", hit(mx, my, arrowRightX, y + 4, 15, 16), false, true);
        }

        // Soft glowing showcase ring behind player feet
        int stageCx = x + w / 2;
        int stageBottom = y + h - 94;
        ctx.fill(stageCx - 30, stageBottom - 3, stageCx + 30, stageBottom + 2, 0x3338BDF8);
        ctx.fill(stageCx - 20, stageBottom - 2, stageCx + 20, stageBottom + 1, 0x5538BDF8);

        // TRUE 3D player + ALL equipped 3D cosmetics (works BOTH in-game & offline!)
        int baseScale = Math.max(22, Math.min(42, Math.min(w / 4, (stageBottom - (y + 28)) / 3)));
        int scale = Math.max(16, Math.min(72, Math.round(baseScale * AbyssUiScale.playerScaleFactor() * previewZoom)));
        float targetYaw = (backView ? 180f : 0f) + previewYawDeg;
        AbyssUiTheme.drawCharacterPreview(ctx, client, stageCx, stageBottom, scale, mx, my, targetYaw);

        // Selected item name (clean 10px gap below feet!)
        var selDef = CosmeticsCatalog.findById(selectedId);
        CosmeticCustomization cc = AbyssCosmeticsFeatureRenderer.customizationFor(selectedId);
        if (selDef != null) {
            ctx.drawCenteredTextWithShadow(textRenderer,
                    AbyssUiTheme.trimToWidth(textRenderer, selDef.name(), w - 12),
                    x + w / 2, y + h - 84, CosmeticsManager.rarityColor(selDef.rarity()));
        }

        // Color swatches row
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

        // Compact, guaranteed non-overlapping control rows
        int innerW = w - 10;
        int bw3 = (innerW - 6) / 3;
        int r1Y = y + h - 55;
        AbyssUiTheme.drawButton(ctx, textRenderer, x + 5, r1Y, bw3, 14,
                cc.materialVariant().substring(0, 3).toUpperCase(), hit(mx, my, x + 5, r1Y, bw3, 14), false, true);
        AbyssUiTheme.drawButton(ctx, textRenderer, x + 8 + bw3, r1Y, bw3, 14,
                String.format("%.2fx", cc.scale()), hit(mx, my, x + 8 + bw3, r1Y, bw3, 14), false, true);
        AbyssUiTheme.drawButton(ctx, textRenderer, x + 11 + bw3 * 2, r1Y, innerW - bw3 * 2 - 6, 14,
                "FX" + cc.particlePercent(), hit(mx, my, x + 11 + bw3 * 2, r1Y, innerW - bw3 * 2 - 6, 14), false, true);

        int r2Y = y + h - 38;
        String animBtn = walkAnimPreview ? "Walk" : (specialAnimPreview ? "Spec" : "Idle");
        AbyssUiTheme.drawButton(ctx, textRenderer, x + 5, r2Y, bw3, 14,
                animBtn, hit(mx, my, x + 5, r2Y, bw3, 14), walkAnimPreview || specialAnimPreview, true);
        AbyssUiTheme.drawButton(ctx, textRenderer, x + 8 + bw3, r2Y, bw3, 14,
                previewOnly ? "Prev" : "Eqp", hit(mx, my, x + 8 + bw3, r2Y, bw3, 14), previewOnly, true);
        AbyssUiTheme.drawButton(ctx, textRenderer, x + 11 + bw3 * 2, r2Y, innerW - bw3 * 2 - 6, 14,
                spinCards ? "Spin" : "Still", hit(mx, my, x + 11 + bw3 * 2, r2Y, innerW - bw3 * 2 - 6, 14), spinCards, true);

        int r3Y = y + h - 21;
        int fbW = Math.max(22, (innerW - 44) / 2);
        AbyssUiTheme.drawButton(ctx, textRenderer, x + 5, r3Y, fbW, 15, "Frt", !backView && hit(mx, my, x + 5, r3Y, fbW, 15), !backView, true);
        AbyssUiTheme.drawButton(ctx, textRenderer, x + 7 + fbW, r3Y, fbW, 15, "Bck", backView && hit(mx, my, x + 7 + fbW, r3Y, fbW, 15), backView, true);
        int zx = x + 9 + fbW * 2;
        AbyssUiTheme.drawButton(ctx, textRenderer, zx, r3Y, 13, 15, "-", hit(mx, my, zx, r3Y, 13, 15), false, true);
        AbyssUiTheme.drawButton(ctx, textRenderer, zx + 15, r3Y, 13, 15, "+", hit(mx, my, zx + 15, r3Y, 13, 15), false, true);
        AbyssUiTheme.drawButton(ctx, textRenderer, zx + 30, r3Y, Math.max(14, x + w - 5 - (zx + 30)), 15, "Rst", false, false, true);
    }

    @Override public boolean mouseClicked(net.minecraft.client.gui.Click click, boolean doubled) { return mouseClicked(click.x(), click.y(), click.button()); }
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(new net.minecraft.client.gui.Click(mx, my, new net.minecraft.client.input.MouseInput(button, 0)), false)) return true;
        computeLayout();

        // Right panel header controls in Emotes mode ([P] [W] < Wheel #N >)
        if ("emotes".equals(topSection) && my >= pad + 3 && my <= pad + 21 && mx >= rightX) {
            if (hit(mx, my, rightX + 5, pad + 4, 15, 16)) {
                emoteWheelEditorMode = false;
                notice = "Player preview mode";
                return true;
            }
            if (hit(mx, my, rightX + 22, pad + 4, 15, 16)) {
                emoteWheelEditorMode = true;
                notice = "Wheel editor mode";
                return true;
            }
            if (hit(mx, my, rightX + 42, pad + 4, 14, 16)) {
                AbyssCosmeticsFeatureRenderer.EMOTE_WHEELS.prevWheel();
                AbyssCosmeticsFeatureRenderer.EMOTE_WHEELS.save();
                notice = "Wheel #" + (AbyssCosmeticsFeatureRenderer.EMOTE_WHEELS.activeWheel() + 1);
                return true;
            }
            if (hit(mx, my, rightX + rightW - 41, pad + 4, 14, 16)) {
                AbyssCosmeticsFeatureRenderer.EMOTE_WHEELS.nextWheel();
                AbyssCosmeticsFeatureRenderer.EMOTE_WHEELS.save();
                notice = "Wheel #" + (AbyssCosmeticsFeatureRenderer.EMOTE_WHEELS.activeWheel() + 1);
                return true;
            }
        }

        // Right panel 3x3 Wheel Editor body clicks (never bleed through to player preview controls!)
        if ("emotes".equals(topSection) && emoteWheelEditorMode && mx >= rightX && mx <= rightX + rightW && my >= pad + 24) {
            int availH = panelH - 84;
            int availW = rightW - 16;
            int gap = 4;
            int cellSize = Math.max(26, Math.min(46, Math.min((availW - gap * 2) / 3, (availH - gap * 2) / 3)));
            int gridSize = cellSize * 3 + gap * 2;
            int gx = rightX + (rightW - gridSize) / 2;
            int gy = pad + 28 + Math.max(4, (availH - gridSize) / 2);

            for (int r = 0; r < 3; r++) {
                for (int c = 0; c < 3; c++) {
                    int slot = WHEEL_GRID_TO_SLOT[r * 3 + c];
                    if (slot < 0) continue;
                    int sx = gx + c * (cellSize + gap);
                    int sy = gy + r * (cellSize + gap);
                    if (hit(mx, my, sx, sy, cellSize, cellSize)) {
                        var store = AbyssCosmeticsFeatureRenderer.EMOTE_WHEELS;
                        int aw = store.activeWheel();
                        if (button == 1) {
                            store.clearSlot(aw, slot);
                            store.save();
                            notice = "Cleared Wheel #" + (aw + 1) + " Slot " + (slot + 1);
                        } else {
                            store.setSlot(aw, slot, selectedEmoteId);
                            store.save();
                            var def = com.abysslauncher.essentials.cosmetics.EmoteCatalog.findById(selectedEmoteId);
                            notice = "Set Slot " + (slot + 1) + ": " + def.name();
                            CosmeticsManager.playEmote(client, def.id());
                        }
                        return true;
                    }
                }
            }
            int innerW = rightW - 12;
            int wheelBtnW = Math.max(44, innerW * 64 / 100);
            int stopBtnW = Math.max(28, innerW - wheelBtnW - 4);
            int btnY = pad + panelH - 21;
            if (hit(mx, my, rightX + 6, btnY, wheelBtnW, 15)) {
                if (client != null) AbyssEssentialsClient.openEmotes(client, this);
                return true;
            }
            if (hit(mx, my, rightX + 10 + wheelBtnW, btnY, stopBtnW, 15)) {
                com.abysslauncher.essentials.cosmetics.EmoteState.stopLocal();
                notice = "Stopped emote";
                return true;
            }
            return true;
        }

        if (hit(mx, my, rightX + 4, pad + 26, rightW - 8, panelH - 120)) {
            draggingPreview = true;
            lastDragX = mx;
            return true;
        }

        if (mx >= pad && mx <= pad + leftW) {
            if (my >= pad + panelH - 20) {
                AbyssCosmeticsFeatureRenderer.LOW_DETAIL_MODE = !AbyssCosmeticsFeatureRenderer.LOW_DETAIL_MODE;
                AbyssCosmeticsFeatureRenderer.saveLocalState();
                notice = "LOD: " + (AbyssCosmeticsFeatureRenderer.LOW_DETAIL_MODE ? "Low (Android)" : "High");
                return true;
            }
            int ty = pad + 27;
            if (my >= ty && my <= ty + 10) { topSection = "outfits"; scrollRow = 0; return true; } ty += 11;
            if (my >= ty && my <= ty + 10) { topSection = "loadouts"; scrollRow = 0; return true; } ty += 11;
            if (my >= ty && my <= ty + 10) { topSection = "emotes"; emoteScrollY = 0; return true; } ty += 11;
            if (my >= ty && my <= ty + 10) { topSection = "cosmetics"; scrollRow = 0; return true; } ty += 11;
            if (my >= ty && my <= ty + 10) { topSection = "packs"; scrollRow = 0; return true; } ty += 12;
            ty += 2;
            int bottomLimit = pad + panelH - 20;
            if ("cosmetics".equals(topSection)) {
                int rowPitch = Math.max(9, Math.min(11, (bottomLimit - ty) / CATEGORIES.length));
                for (String[] c : CATEGORIES) {
                    if (ty + 8 > bottomLimit) break;
                    if (my >= ty && my < ty + rowPitch) { category = c[0]; scrollRow = 0; return true; }
                    ty += rowPitch;
                }
            } else if ("packs".equals(topSection)) {
                String[] pKeys = {"all", "darkwitherset", "cosmo_pack", "dragonstone_guardians", "galaxy_set", "classic_assets", "armor"};
                for (String pk : pKeys) {
                    if (ty + 10 > bottomLimit) break;
                    if (my >= ty && my < ty + 12) { packFilter = pk; scrollRow = 0; return true; }
                    ty += 12;
                }
            } else if ("emotes".equals(topSection)) {
                for (String ec : com.abysslauncher.essentials.cosmetics.EmoteCatalog.CATEGORIES) {
                    if (ty + 10 > bottomLimit) break;
                    if (my >= ty && my < ty + 12) { emoteCategory = ec; emoteScrollY = 0; return true; }
                    ty += 12;
                }
            }
        }

        if (hit(mx, my, rarityBtnX, pad + 4, rarityBtnW, 16)) {
            rarityIndex = (rarityIndex + 1) % CosmeticsCatalog.RARITIES.size();
            scrollRow = 0;
            notice = "Rarity: " + currentRarity().toUpperCase();
            return true;
        }

        if (!"emotes".equals(topSection)) {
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
        }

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

        int innerW = rightW - 10;
        int bw3 = (innerW - 6) / 3;
        int r1Y = pad + panelH - 55;
        if (selectedId != null && hit(mx, my, rightX + 5, r1Y, bw3, 14)) {
            CosmeticCustomization cc = AbyssCosmeticsFeatureRenderer.customizationFor(selectedId);
            String next = cc.nextMaterial();
            AbyssCosmeticsFeatureRenderer.setCustomization(selectedId, cc.withMaterial(next));
            notice = "Material: " + next;
            return true;
        }
        if (selectedId != null && hit(mx, my, rightX + 8 + bw3, r1Y, bw3, 14)) {
            CosmeticCustomization cc = AbyssCosmeticsFeatureRenderer.customizationFor(selectedId);
            float next = cc.scale() >= 1.24f ? 0.75f : Math.round((cc.scale() + 0.125f) * 100f) / 100f;
            AbyssCosmeticsFeatureRenderer.setCustomization(selectedId, cc.withScale(next));
            notice = String.format("Scale: %.2fx", next);
            return true;
        }
        if (selectedId != null && hit(mx, my, rightX + 11 + bw3 * 2, r1Y, innerW - bw3 * 2 - 6, 14)) {
            CosmeticCustomization cc = AbyssCosmeticsFeatureRenderer.customizationFor(selectedId);
            int next = cc.particlePercent() == 100 ? 50 : (cc.particlePercent() == 50 ? 0 : 100);
            AbyssCosmeticsFeatureRenderer.setCustomization(selectedId, cc.withParticles(next));
            notice = "Particles: " + next + "%";
            return true;
        }

        int r2Y = pad + panelH - 38;
        if (hit(mx, my, rightX + 5, r2Y, bw3, 14)) {
            if (!walkAnimPreview && !specialAnimPreview) {
                walkAnimPreview = true;
                specialAnimPreview = false;
                AbyssCosmeticsFeatureRenderer.PREVIEW_WALK_MODE = true;
                AbyssCosmeticsFeatureRenderer.PREVIEW_ANIM_PRESET = "walk";
                notice = "Preview: Walk (pets orbit + flap!)";
            } else if (walkAnimPreview) {
                walkAnimPreview = false;
                specialAnimPreview = true;
                AbyssCosmeticsFeatureRenderer.PREVIEW_WALK_MODE = false;
                AbyssCosmeticsFeatureRenderer.PREVIEW_ANIM_PRESET = "special";
                notice = "Preview: Special Anim";
            } else {
                walkAnimPreview = false;
                specialAnimPreview = false;
                AbyssCosmeticsFeatureRenderer.PREVIEW_WALK_MODE = false;
                AbyssCosmeticsFeatureRenderer.PREVIEW_ANIM_PRESET = "idle";
                notice = "Preview: Idle";
            }
            return true;
        }
        if (hit(mx, my, rightX + 8 + bw3, r2Y, bw3, 14)) {
            previewOnly = !previewOnly;
            if (!previewOnly) AbyssCosmeticsFeatureRenderer.PREVIEW_OVERRIDE_SLOT = null;
            notice = previewOnly ? "Preview before equip" : "Direct equip";
            return true;
        }
        if (hit(mx, my, rightX + 11 + bw3 * 2, r2Y, innerW - bw3 * 2 - 6, 14)) {
            spinCards = !spinCards;
            return true;
        }

        int r3Y = pad + panelH - 21;
        int fbW = Math.max(22, (innerW - 44) / 2);
        int zx = rightX + 9 + fbW * 2;
        if (hit(mx, my, rightX + 5, r3Y, fbW, 15)) { backView = false; return true; }
        if (hit(mx, my, rightX + 7 + fbW, r3Y, fbW, 15)) { backView = true; return true; }
        if (hit(mx, my, zx, r3Y, 13, 15)) { previewZoom = Math.max(0.6f, previewZoom - 0.15f); return true; }
        if (hit(mx, my, zx + 15, r3Y, 13, 15)) { previewZoom = Math.min(1.8f, previewZoom + 0.15f); return true; }
        if (hit(mx, my, zx + 30, r3Y, Math.max(14, rightX + rightW - 5 - (zx + 30)), 15)) {
            previewYawDeg = 0f;
            previewZoom = 1.0f;
            backView = false;
            walkAnimPreview = false;
            specialAnimPreview = false;
            AbyssCosmeticsFeatureRenderer.PREVIEW_WALK_MODE = false;
            AbyssCosmeticsFeatureRenderer.clearPreviewOverride();
            com.abysslauncher.essentials.cosmetics.EmoteState.stopLocal();
            notice = "Preview reset";
            return true;
        }

        int x = centerX + 6, y = pad + 28, w = centerW - 12, botY = pad + panelH - 18;
        if ("outfits".equals(topSection)) {
            for (int i = 0; i < CosmeticsCatalog.DEFAULT_OUTFITS.size(); i++) {
                if (hit(mx, my, x, y + i * 44, w, 38)) {
                    outfitIndex = i;
                    AbyssCosmeticsFeatureRenderer.applyOutfit(CosmeticsCatalog.DEFAULT_OUTFITS.get(i));
                    notice = "Outfit: " + CosmeticsCatalog.DEFAULT_OUTFITS.get(i).name();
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
                    notice = "Worn: " + l.name();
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
            if (my < y || my > botY) return false;
            int cols = AbyssUiScale.studioColumns(w), gap = 5;
            int cardW = Math.max(30, (w - gap * (cols - 1)) / cols);
            int cardH = Math.max(44, Math.min(60, cardW - 6));
            int nameH = 12;
            String playingId = com.abysslauncher.essentials.cosmetics.EmoteState.getLocalEmoteId(System.currentTimeMillis());
            int cursorY = y - emoteScrollY;
            for (String sec : visibleEmoteSections()) {
                var list = filteredEmotesForSection(sec);
                if (list.isEmpty()) continue;
                cursorY += 16;
                for (int i = 0; i < list.size(); i++) {
                    int col = i % cols;
                    int row = i / cols;
                    int cx = x + col * (cardW + gap);
                    int cy = cursorY + row * (cardH + nameH + gap);
                    if (hit(mx, my, cx, cy, cardW, cardH + nameH)) {
                        var em = list.get(i);
                        boolean wasSelected = em.id().equals(selectedEmoteId);
                        selectedEmoteId = em.id();
                        if (wasSelected && em.id().equals(playingId)) {
                            com.abysslauncher.essentials.cosmetics.EmoteState.stopLocal();
                            notice = "Stopped " + em.name();
                        } else {
                            CosmeticsManager.playEmote(client, em.id());
                            notice = "Selected " + em.name() + " → click a Wheel slot";
                        }
                        return true;
                    }
                }
                int rows = (list.size() + cols - 1) / cols;
                cursorY += rows * (cardH + nameH + gap) + 4;
            }
            return false;
        }
        if ("packs".equals(topSection)) {
            if ("armor".equals(packFilter)) {
                var armors = com.abysslauncher.essentials.cosmetics.PackCosmeticCatalog.ARMOR_SETS;
                for (int i = 0; i < armors.size(); i++) {
                    if (hit(mx, my, x, y + i * 44, w, 38)) {
                        var a = armors.get(i);
                        AbyssCosmeticsFeatureRenderer.toggleArmorSet(a.id());
                        boolean worn = a.id().equals(AbyssCosmeticsFeatureRenderer.ACTIVE_ARMOR_SET);
                        notice = (worn ? "Wearing " : "Removed ") + a.name();
                        return true;
                    }
                }
                return false;
            }
            var pItems = com.abysslauncher.essentials.cosmetics.PackCosmeticCatalog.filter(packFilter, searchQuery);
            int cols = AbyssUiScale.studioColumns(w), gap = 5;
            int cardW = (w - gap * (cols - 1)) / cols;
            int cardH = Math.max(54, Math.min(68, (botY - y) / 3 - 4));
            int startIdx = scrollRow * cols;
            for (int idx = startIdx; idx < pItems.size(); idx++) {
                int relRow = (idx - startIdx) / cols;
                int col = (idx - startIdx) % cols;
                int cx = x + col * (cardW + gap);
                int cy = y + relRow * (cardH + gap);
                if (cy + cardH > botY) break;
                if (hit(mx, my, cx, cy, cardW, cardH)) {
                    var def = pItems.get(idx);
                    if (previewOnly) {
                        AbyssCosmeticsFeatureRenderer.PREVIEW_PACK_SLOT = def.slot();
                        AbyssCosmeticsFeatureRenderer.PREVIEW_PACK_ID = def.id();
                        notice = "Previewing " + def.name();
                    } else {
                        AbyssCosmeticsFeatureRenderer.PREVIEW_PACK_SLOT = null;
                        AbyssCosmeticsFeatureRenderer.PREVIEW_PACK_ID = null;
                        AbyssCosmeticsFeatureRenderer.togglePackEquip(def);
                        boolean eq = def.id().equals(AbyssCosmeticsFeatureRenderer.ACTIVE_PACK_EQUIPPED.get(def.slot()));
                        notice = (eq ? "Equipped " : "Removed ") + def.name();
                    }
                    return true;
                }
            }
            return false;
        }

        List<CosmeticsCatalog.CosmeticDef> items = filteredItems();
        int cols = AbyssUiScale.studioColumns(w), gap = 5;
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

    @Override public boolean mouseDragged(net.minecraft.client.gui.Click click, double dx, double dy) { return mouseDragged(click.x(), click.y(), click.button(), dx, dy); }
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (draggingPreview) {
            previewYawDeg += (float) ((mx - lastDragX) * 1.4);
            lastDragX = mx;
            return true;
        }
        return super.mouseDragged(new net.minecraft.client.gui.Click(mx, my, new net.minecraft.client.input.MouseInput(button, 0)), dx, dy);
    }

    @Override public boolean mouseReleased(net.minecraft.client.gui.Click click) { return mouseReleased(click.x(), click.y(), click.button()); }
    public boolean mouseReleased(double mx, double my, int button) {
        draggingPreview = false;
        return super.mouseReleased(new net.minecraft.client.gui.Click(mx, my, new net.minecraft.client.input.MouseInput(button, 0)));
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double hAmount, double vAmount) {
        computeLayout();
        if (mx >= rightX) {
            if ("emotes".equals(topSection) && emoteWheelEditorMode) {
                if (vAmount > 0) AbyssCosmeticsFeatureRenderer.EMOTE_WHEELS.prevWheel();
                else if (vAmount < 0) AbyssCosmeticsFeatureRenderer.EMOTE_WHEELS.nextWheel();
                AbyssCosmeticsFeatureRenderer.EMOTE_WHEELS.save();
                notice = "Wheel #" + (AbyssCosmeticsFeatureRenderer.EMOTE_WHEELS.activeWheel() + 1);
                return true;
            }
            previewZoom = Math.max(0.6f, Math.min(1.8f, previewZoom + (float) (Math.signum(vAmount) * 0.12)));
            return true;
        }
        if ("emotes".equals(topSection)) {
            int viewH = Math.max(1, (pad + panelH - 18) - (pad + 28));
            int maxScroll = Math.max(0, computeEmotesTotalHeight(centerW - 12) - viewH);
            emoteScrollY = Math.max(0, Math.min(maxScroll, emoteScrollY - (int) (Math.signum(vAmount) * 24)));
            return true;
        }
        if ("cosmetics".equals(topSection)) {
            int cols = AbyssUiScale.studioColumns(centerW - 12);
            int totalRows = (filteredItems().size() + cols - 1) / cols;
            scrollRow = Math.max(0, Math.min(Math.max(0, totalRows - 2), scrollRow - (int) Math.signum(vAmount)));
            return true;
        }
        if ("packs".equals(topSection) && !"armor".equals(packFilter)) {
            int cols = AbyssUiScale.studioColumns(centerW - 12);
            int totalRows = (com.abysslauncher.essentials.cosmetics.PackCosmeticCatalog.filter(packFilter, searchQuery).size() + cols - 1) / cols;
            scrollRow = Math.max(0, Math.min(Math.max(0, totalRows - 2), scrollRow - (int) Math.signum(vAmount)));
            return true;
        }
        return super.mouseScrolled(mx, my, hAmount, vAmount);
    }

    @Override public boolean keyPressed(net.minecraft.client.input.KeyInput keyInput) { return keyPressed(keyInput.key(), keyInput.scancode(), keyInput.modifiers()); }
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (searchField != null && searchField.isFocused()) {
            return super.keyPressed(new net.minecraft.client.input.KeyInput(keyCode, scanCode, modifiers));
        }
        if (AbyssEssentialsClient.matchesOpenCosmetics(keyCode, scanCode)) {
            close();
            return true;
        }
        return super.keyPressed(new net.minecraft.client.input.KeyInput(keyCode, scanCode, modifiers));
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
