package com.abysslauncher.essentials.ui.studio;

import com.abysslauncher.essentials.AbyssEssentialsClient;
import com.abysslauncher.essentials.config.EssentialsConfig;
import com.abysslauncher.essentials.config.PerformanceProfile;
import com.abysslauncher.essentials.connection.PlatformSupport;
import com.abysslauncher.essentials.cosmetics.CosmeticDefinition;
import com.abysslauncher.essentials.cosmetics.CosmeticRegistry;
import com.abysslauncher.essentials.cosmetics.CosmeticsManager;
import com.abysslauncher.essentials.emotes.EmoteDefinition;
import com.abysslauncher.essentials.emotes.EmoteManager;
import com.abysslauncher.essentials.emotes.EmoteRegistry;
import com.abysslauncher.essentials.pets.PetDefinition;
import com.abysslauncher.essentials.pets.PetRegistry;
import com.abysslauncher.essentials.ui.EmoteWheelScreen;
import com.abysslauncher.essentials.ui.PlainText;
import com.abysslauncher.essentials.ui.theme.AbyssTheme;
import com.abysslauncher.essentials.ui.theme.ThemePalette;
import com.abysslauncher.essentials.ui.theme.ThemeRegistry;
import com.abysslauncher.essentials.ui.widget.AbyssUiHelper;
import com.abysslauncher.essentials.ui.widget.EssentialUi;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

/**
 * Refined 3-column Essential-style Wardrobe & Studio matching screenshots
 * 18.27.57 / 18.28.00 / 18.28.04 / 18.28.06:
 * - Left sidebar: Outfits, Loadouts, Emotes, Cosmetics, Pets, Themes, Perf + slot sub-filters + LOD toggle
 * - Center panel: Search bar, All/FREE badges, crisp 3-col rarity-bordered grid (zero text clip!) & Outfits list
 * - Right preview: < [Title] > [X], live 3D PreviewViewport3D, accent bar, color swatches, 3x2 bevel controls
 * - Floating right 5-icon dock for instant navigation across Abyss screens.
 * 100% free & works completely offline.
 */
public final class CustomizationStudioScreen extends Screen {
    private static final Path LOADOUT_FILE = FabricLoader.getInstance()
            .getConfigDir().resolve("abyss-essentials-loadouts.json");

    private static final String[][] NAV_ITEMS = {
            {"outfits",   "Outfits",   "green"},
            {"loadouts",  "Loadouts",  "cyan"},
            {"emotes",    "Emotes",    "orange"},
            {"cosmetics", "Cosmetics", "yellow"},
            {"pets",      "Pets",      "purple"},
            {"themes",    "Themes",    "blue"},
            {"settings",  "Perf",      "soft"}
    };
    private static final String[] SLOT_FILTERS = {"all", "wings", "head", "face", "back"};
    private static final String[] SLOT_LABELS  = {"All", "Wings", "Head", "Face", "Back"};
    private static final int[] SWATCHES = {
            0xFF38BDF8, 0xFF34D399, 0xFFFACC15, 0xFFF43F5E, 0xFFA855F7, 0xFFFFFFFF
    };
    private static final String[] VISIBILITY_MODES = {"ALL", "FRIENDS_ONLY", "SELF_ONLY"};

    private record PresetOutfit(String name, String desc, Map<String, String> items) {}

    private static final List<PresetOutfit> PRESET_OUTFITS = List.of(
            new PresetOutfit("Abyss Hero", "Abyss Dragon Wings + Crown + Katana",
                    Map.of("wings", "wings_dragon_abyss", "head", "hat_cyber_crown", "back", "back_void_katana")),
            new PresetOutfit("Inferno Lord", "Inferno Wings + Magma Halo + Jetpack",
                    Map.of("wings", "wings_magma_inferno", "head", "hat_solar_halo", "back", "back_inferno_jetpack")),
            new PresetOutfit("Celestial Angel", "Angel Wings + Angel Halo + Ice Crown",
                    Map.of("wings", "wings_angel_seraph", "head", "hat_angel_halo", "face", "visor_cyber_neo")),
            new PresetOutfit("Shadow Ronin", "Void Demon Wings + Kitsune Mask + Scythe",
                    Map.of("wings", "wings_demon_void", "face", "mask_void_kitsune", "back", "back_abyss_scythe"))
    );

    private final Screen parent;
    private final CosmeticsManager manager = new CosmeticsManager();
    private final PreviewViewport3D viewport = new PreviewViewport3D();
    private List<StudioLoadoutStore.Loadout> loadouts = new ArrayList<>();

    private String tab = "cosmetics";
    private String slotFilter = "all";
    private String searchQuery = "";
    private int scroll;
    private int outfitIndex;
    private int selectedSwatch;
    private String previewView = "front"; // "front" | "back" | "spin"
    private CosmeticDefinition previewCosmetic;
    private PetDefinition previewPet;
    private boolean draggingViewport;
    private String notice = "";
    private String error = "";
    private TextFieldWidget searchField;
    private TextFieldWidget loadoutNameField;

    // Layout cache
    private int winX, winY, winW, winH, sideW, rightW;
    private int centerX, centerW, bodyTop, bodyBottom;
    private int rpX, rpW, vpX, vpY, vpW, vpH;

    public CustomizationStudioScreen(Screen parent) {
        super(Text.literal("Wardrobe"));
        this.parent = parent;
        this.manager.loadLocalManifest();
        this.loadouts = StudioLoadoutStore.load(LOADOUT_FILE);
        List<CosmeticDefinition> allCos = CosmeticRegistry.all();
        if (!allCos.isEmpty()) this.previewCosmetic = allCos.get(0);
    }

    private void computeLayout() {
        int dockMargin = width >= 510 ? 30 : 8;
        winW = Math.max(300, Math.min(486, width - dockMargin - 8));
        winH = Math.max(200, Math.min(276, height - 16));
        winX = Math.max(6, (width - winW - (width >= 510 ? 22 : 0)) / 2);
        winY = (height - winH) / 2;
        sideW = Math.max(66, Math.min(82, winW / 6));
        rightW = winW >= 380 ? 124 : 96;
        centerX = winX + sideW + 1;
        centerW = Math.max(120, winW - sideW - rightW - 2);
        rpX = centerX + centerW + 1;
        rpW = rightW;
        bodyTop = winY + 30;
        bodyBottom = winY + winH - 18;
        vpX = rpX + 6;
        vpY = bodyTop + 2;
        vpW = rpW - 12;
        vpH = Math.max(64, winH - 122);
    }

    @Override
    protected void init() {
        computeLayout();
        int badgeReserve = centerW >= 188 ? 72 : 38;
        int searchStart = centerX + (centerW >= 188 ? 58 : 48);
        int searchW = Math.max(40, centerW - (searchStart - centerX) - badgeReserve);
        searchField = new TextFieldWidget(textRenderer, searchStart, winY + 4, searchW, 16, Text.literal("Search"));
        searchField.setMaxLength(40);
        searchField.setPlaceholder(Text.literal("Search..."));
        searchField.setText(searchQuery);
        searchField.setChangedListener(s -> {
            searchQuery = s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
            scroll = 0;
        });
        addDrawableChild(searchField);

        loadoutNameField = new TextFieldWidget(textRenderer, centerX + 8, bodyBottom - 20, Math.max(60, centerW - 92), 16, Text.literal("Loadout"));
        loadoutNameField.setMaxLength(StudioLoadoutStore.MAX_NAME_LEN);
        loadoutNameField.setPlaceholder(Text.literal("Loadout name..."));
        addDrawableChild(loadoutNameField);
        syncFieldVisibility();
    }

    private void syncFieldVisibility() {
        if (loadoutNameField != null) loadoutNameField.visible = "loadouts".equals(tab);
        if (searchField != null) searchField.visible = "cosmetics".equals(tab) || "emotes".equals(tab) || "pets".equals(tab);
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
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {}

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        computeLayout();
        super.renderBackground(context, mouseX, mouseY, delta);
        context.fill(0, 0, width, height, EssentialUi.BACKDROP);

        PerformanceProfile profile = PerformanceProfile.active();
        ThemePalette p = ThemeRegistry.activePalette();

        // Main 3-column dark slate window frame
        EssentialUi.drawSplitWindow(context, winX, winY, winW, winH, sideW);
        // Right preview panel divider
        context.fill(rpX - 1, winY, rpX, winY + winH, EssentialUi.BORDER);
        context.fill(rpX, winY + 27, rpX + rpW, winY + winH, EssentialUi.BG_SIDEBAR);

        // Floating right 5-icon dock (matching 18.27.34.png)
        if (winX + winW + 26 <= width) {
            EssentialUi.drawRightDock(context, winX + winW + 6, Math.max(winY + 6, height / 2 - 58), mouseX, mouseY, "wardrobe");
        }

        // --- LEFT SIDEBAR ---
        context.drawTextWithShadow(textRenderer, "Wardrobe", winX + 8, winY + 9, EssentialUi.TEXT_WHITE);
        int ny = winY + 34;
        for (String[] item : NAV_ITEMS) {
            boolean active = item[0].equals(tab);
            boolean hov = EssentialUi.hit(mouseX, mouseY, winX + 2, ny, sideW - 4, 15);
            int accent = navColor(item[2]);
            if (active) {
                context.fill(winX + 2, ny, winX + sideW - 2, ny + 15, EssentialUi.BG_CARD_HOVER);
                context.fill(winX + 2, ny + 1, winX + 4, ny + 14, accent);
            } else if (hov) {
                context.fill(winX + 2, ny, winX + sideW - 2, ny + 15, 0xFF1F232A);
            }
            context.drawTextWithShadow(textRenderer, item[1], winX + 9, ny + 4,
                    active ? accent : (hov ? EssentialUi.TEXT_WHITE : EssentialUi.TEXT_SOFT));
            ny += 16;
        }

        if ("cosmetics".equals(tab)) {
            ny += 4;
            context.fill(winX + 6, ny, winX + sideW - 6, ny + 1, EssentialUi.BORDER);
            ny += 5;
            for (int i = 0; i < SLOT_FILTERS.length; i++) {
                boolean active = SLOT_FILTERS[i].equals(slotFilter);
                if (active) {
                    context.fill(winX + 2, ny, winX + 4, ny + 11, EssentialUi.CYAN);
                }
                String lbl = SLOT_LABELS[i] + (i == 0 ? " (" + CosmeticRegistry.all().size() + ")" : "");
                context.drawTextWithShadow(textRenderer, lbl, winX + 9, ny + 2,
                        active ? EssentialUi.TEXT_WHITE : EssentialUi.TEXT_MUTED);
                ny += 12;
            }
        }

        // Bottom LOD cycle button in left sidebar (matching 18.28.00.png)
        String lodLabel = "LOD: " + profile.displayName;
        int lodY = winY + winH - 22;
        EssentialUi.drawBevelButton(context, textRenderer, winX + 5, lodY, sideW - 10, 17,
                trim(lodLabel, 10), EssentialUi.BevelStyle.DARK,
                EssentialUi.hit(mouseX, mouseY, winX + 5, lodY, sideW - 10, 17), true);

        // --- CENTER HEADER ---
        String headerTitle = switch (tab) {
            case "outfits" -> "Outfits";
            case "loadouts" -> "Loadouts";
            case "emotes" -> "Emotes";
            case "pets" -> "Pets";
            case "themes" -> "Themes";
            case "settings" -> "Perf";
            default -> "Studio";
        };
        context.drawTextWithShadow(textRenderer, headerTitle, centerX + 8, winY + 9, EssentialUi.TEXT_WHITE);
        // Right pills in center header: [ All ] [ FREE (green) ] (hide All on narrow screens to avoid search collision!)
        if (centerW >= 188) {
            EssentialUi.drawBevelButton(context, textRenderer, centerX + centerW - 68, winY + 4, 28, 17, "All",
                    EssentialUi.BevelStyle.DARK, false, true);
        }
        EssentialUi.drawBevelButton(context, textRenderer, centerX + centerW - 36, winY + 4, 30, 17, "FREE",
                EssentialUi.BevelStyle.GREEN, false, true);

        // --- CENTER BODY ---
        switch (tab) {
            case "outfits" -> renderOutfits(context, mouseX, mouseY);
            case "emotes" -> renderEmotes(context, mouseX, mouseY);
            case "pets" -> renderPets(context, mouseX, mouseY);
            case "themes" -> renderThemes(context, mouseX, mouseY);
            case "settings" -> renderSettings(context, p, profile);
            case "loadouts" -> renderLoadouts(context, p, mouseX, mouseY);
            default -> renderCosmeticsGrid(context, mouseX, mouseY);
        }

        // Bottom status strip inside center panel
        int footY = winY + winH - 13;
        if (!notice.isBlank()) {
            context.drawCenteredTextWithShadow(textRenderer, trim(notice, 36), centerX + centerW / 2, footY, EssentialUi.GREEN_TOP);
        } else if (!error.isBlank()) {
            context.drawCenteredTextWithShadow(textRenderer, trim(error, 36), centerX + centerW / 2, footY, EssentialUi.DANGER);
        } else {
            String summary = CosmeticRegistry.all().size() + "/" + CosmeticRegistry.all().size()
                    + " 3D Free • " + manager.equipped.size() + " Equipped";
            context.drawCenteredTextWithShadow(textRenderer, summary, centerX + centerW / 2, footY, EssentialUi.TEXT_MUTED);
        }

        // --- RIGHT 3D PREVIEW PANEL ---
        PresetOutfit curOutfit = PRESET_OUTFITS.get(outfitIndex % PRESET_OUTFITS.size());
        EssentialUi.drawBevelButton(context, textRenderer, rpX + 4, winY + 4, 15, 17, "<",
                EssentialUi.BevelStyle.DARK, EssentialUi.hit(mouseX, mouseY, rpX + 4, winY + 4, 15, 17), true);
        String pvTitle = trim(curOutfit.name(), Math.max(6, (rpW - 58) / 5));
        context.drawCenteredTextWithShadow(textRenderer, pvTitle, rpX + (rpW - 14) / 2, winY + 9, EssentialUi.TEXT_WHITE);
        EssentialUi.drawBevelButton(context, textRenderer, rpX + rpW - 36, winY + 4, 15, 17, ">",
                EssentialUi.BevelStyle.DARK, EssentialUi.hit(mouseX, mouseY, rpX + rpW - 36, winY + 4, 15, 17), true);
        EssentialUi.drawBevelButton(context, textRenderer, rpX + rpW - 19, winY + 4, 15, 17, "X",
                EssentialUi.BevelStyle.DARK, EssentialUi.hit(mouseX, mouseY, rpX + rpW - 19, winY + 4, 15, 17), true);

        viewport.render(context, textRenderer, client, vpX, vpY, vpW, vpH, previewCosmetic, previewPet, profile);

        // Swatch accent bar + active item label below 3D preview
        int swatchColor = SWATCHES[selectedSwatch % SWATCHES.length];
        int barY = vpY + vpH + 5;
        context.fill(rpX + 12, barY, rpX + rpW - 12, barY + 4, 0xFF1F2D3A);
        context.fill(rpX + 26, barY, rpX + rpW - 26, barY + 4, swatchColor);
        AbyssUiHelper.drawBorder(context, vpX, vpY, vpW, vpH, swatchColor);
        String selName = previewPet != null ? previewPet.name()
                : (previewCosmetic != null ? previewCosmetic.name() : "Select Item");
        context.drawCenteredTextWithShadow(textRenderer, trim(selName, Math.max(8, (rpW - 8) / 5)),
                rpX + rpW / 2, barY + 8, EssentialUi.TEXT_SOFT);

        // 6 Color Swatch Squares (matching 18.28.00.png)
        int swY = barY + 21;
        int swGap = 4;
        int swSize = 11;
        int swTotal = SWATCHES.length * swSize + (SWATCHES.length - 1) * swGap;
        int swX = rpX + (rpW - swTotal) / 2;
        for (int i = 0; i < SWATCHES.length; i++) {
            int sx = swX + i * (swSize + swGap);
            context.fill(sx, swY, sx + swSize, swY + swSize, SWATCHES[i]);
            if (i == selectedSwatch) {
                AbyssUiHelper.drawBorder(context, sx - 1, swY - 1, swSize + 2, swSize + 2, 0xFFFFFFFF);
            }
        }

        // Compact 3x2 Bevel Control Grid (Anim / Eqp / Spin, Frt / Bck / Rst)
        int ctrlY = swY + 17;
        int cw = (rpW - 16) / 3;
        int cx0 = rpX + 6;
        EssentialUi.drawBevelButton(context, textRenderer, cx0, ctrlY, cw, 16,
                trim(viewport.state().previewState().name(), 4), EssentialUi.BevelStyle.DARK,
                EssentialUi.hit(mouseX, mouseY, cx0, ctrlY, cw, 16), true);
        EssentialUi.drawBevelButton(context, textRenderer, cx0 + cw + 2, ctrlY, cw, 16, "Eqp",
                EssentialUi.BevelStyle.DARK,
                EssentialUi.hit(mouseX, mouseY, cx0 + cw + 2, ctrlY, cw, 16), previewCosmetic != null || previewPet != null);
        EssentialUi.drawBevelButton(context, textRenderer, cx0 + (cw + 2) * 2, ctrlY, cw, 16, "Spin",
                viewport.state().autoRotate() ? EssentialUi.BevelStyle.BLUE : EssentialUi.BevelStyle.DARK,
                EssentialUi.hit(mouseX, mouseY, cx0 + (cw + 2) * 2, ctrlY, cw, 16), true);

        int ctrlY2 = ctrlY + 19;
        EssentialUi.drawBevelButton(context, textRenderer, cx0, ctrlY2, cw, 16, "Frt",
                (!viewport.state().autoRotate() && "front".equals(previewView)) ? EssentialUi.BevelStyle.BLUE : EssentialUi.BevelStyle.DARK,
                EssentialUi.hit(mouseX, mouseY, cx0, ctrlY2, cw, 16), true);
        EssentialUi.drawBevelButton(context, textRenderer, cx0 + cw + 2, ctrlY2, cw, 16, "Bck",
                (!viewport.state().autoRotate() && "back".equals(previewView)) ? EssentialUi.BevelStyle.BLUE : EssentialUi.BevelStyle.DARK,
                EssentialUi.hit(mouseX, mouseY, cx0 + cw + 2, ctrlY2, cw, 16), true);
        EssentialUi.drawBevelButton(context, textRenderer, cx0 + (cw + 2) * 2, ctrlY2, cw, 16, "Rst",
                EssentialUi.BevelStyle.DARK,
                EssentialUi.hit(mouseX, mouseY, cx0 + (cw + 2) * 2, ctrlY2, cw, 16), true);

        super.render(context, mouseX, mouseY, delta);
    }

    private List<CosmeticDefinition> filteredCosmetics() {
        List<CosmeticDefinition> out = new ArrayList<>();
        for (CosmeticDefinition c : CosmeticRegistry.all()) {
            if (!"all".equals(slotFilter) && !slotFilter.equalsIgnoreCase(c.slot())) continue;
            if (!searchQuery.isEmpty() && !c.name().toLowerCase(Locale.ROOT).contains(searchQuery)) continue;
            out.add(c);
        }
        return out;
    }

    private void renderCosmeticsGrid(DrawContext context, int mx, int my) {
        List<CosmeticDefinition> items = filteredCosmetics();
        int cols = centerW >= 220 ? 3 : 2;
        int gap = 6;
        int cardW = (centerW - 14 - gap * (cols - 1)) / cols;
        int cardH = 62;
        int rowsVis = Math.max(1, (bodyBottom - bodyTop) / (cardH + gap));
        int maxRows = (items.size() + cols - 1) / cols;
        scroll = clampScroll(scroll, maxRows, rowsVis);

        for (int r = 0; r < rowsVis; r++) {
            for (int c = 0; c < cols; c++) {
                int idx = (scroll + r) * cols + c;
                if (idx >= items.size()) return;
                CosmeticDefinition item = items.get(idx);
                int cx = centerX + 7 + c * (cardW + gap);
                int cy = bodyTop + 2 + r * (cardH + gap);
                if (cy + cardH > bodyBottom + 2) return;
                boolean eq = item.id().equals(manager.equipped.get(item.slot()));
                boolean sel = previewCosmetic != null && previewCosmetic.id().equals(item.id()) && previewPet == null;
                boolean hov = EssentialUi.hit(mx, my, cx, cy, cardW, cardH);

                int rarityCol = rarityColor(item.rarity());
                int bg = sel ? 0xFF1F2A36 : (hov ? EssentialUi.BG_CARD_HOVER : EssentialUi.BG_CARD);
                context.fill(cx, cy, cx + cardW, cy + cardH, bg);
                AbyssUiHelper.drawBorder(context, cx, cy, cardW, cardH,
                        eq ? EssentialUi.GREEN_TOP : (sel ? EssentialUi.YELLOW : (hov ? EssentialUi.BORDER_LIGHT : rarityCol)));

                // Top-left FREE / ANIM badge + top-right rarity square
                String tag = item.animated() ? "ANIM" : "FREE";
                int tagCol = item.animated() ? EssentialUi.CYAN : EssentialUi.GREEN_TOP;
                context.fill(cx + 2, cy + 2, cx + 24, cy + 11, 0xCC0D1014);
                context.drawTextWithShadow(textRenderer, tag, cx + 4, cy + 3, tagCol);
                context.fill(cx + cardW - 7, cy + 4, cx + cardW - 3, cy + 8, eq ? EssentialUi.GREEN_TOP : rarityCol);

                // Clean centered voxel swatch preview icon (never overlaps label!)
                int ix = cx + cardW / 2;
                int iy = cy + 28;
                context.fill(ix - 11, iy - 9, ix + 11, iy + 9, item.primaryColor());
                context.fill(ix - 7, iy - 5, ix + 7, iy + 5, item.secondaryColor());
                context.fill(ix - 3, iy - 3, ix + 3, iy + 3, item.accentColor());

                // Bottom-pinned dark caption bar (ZERO text overflow/clipping!)
                context.fill(cx + 1, cy + cardH - 13, cx + cardW - 1, cy + cardH - 1, 0xEE0D0F13);
                String name = trim(item.name(), Math.max(7, (cardW - 6) / 5));
                context.drawCenteredTextWithShadow(textRenderer, name, cx + cardW / 2, cy + cardH - 11,
                        eq ? EssentialUi.GREEN_TOP : EssentialUi.TEXT_WHITE);
            }
        }
    }

    private void renderOutfits(DrawContext context, int mx, int my) {
        int y = bodyTop + 4;
        int rowH = 38;
        for (int i = 0; i < PRESET_OUTFITS.size() && y + rowH <= bodyBottom + 4; i++) {
            PresetOutfit o = PRESET_OUTFITS.get(i);
            boolean active = o.items().entrySet().stream()
                    .allMatch(e -> e.getValue().equals(manager.equipped.get(e.getKey())));
            boolean hov = EssentialUi.hit(mx, my, centerX + 7, y, centerW - 14, rowH - 4);
            EssentialUi.drawCard(context, centerX + 7, y, centerW - 14, rowH - 4, hov, active, EssentialUi.CYAN);
            context.drawTextWithShadow(textRenderer, o.name(), centerX + 15, y + 7,
                    active ? EssentialUi.CYAN : EssentialUi.TEXT_WHITE);
            context.drawTextWithShadow(textRenderer, o.items().size() + " 3D items • Free",
                    centerX + 15, y + 19, EssentialUi.TEXT_MUTED);
            EssentialUi.drawBevelButton(context, textRenderer, centerX + centerW - 60, y + 8, 46, 18,
                    active ? "Active" : "Wear",
                    active ? EssentialUi.BevelStyle.DARK : EssentialUi.BevelStyle.BLUE,
                    EssentialUi.hit(mx, my, centerX + centerW - 60, y + 8, 46, 18), !active);
            y += rowH;
        }
    }

    private void renderEmotes(DrawContext context, int mx, int my) {
        List<EmoteDefinition> items = new ArrayList<>();
        for (EmoteDefinition e : EmoteRegistry.all()) {
            if (!searchQuery.isEmpty() && !e.name().toLowerCase(Locale.ROOT).contains(searchQuery)) continue;
            items.add(e);
        }
        int cols = centerW >= 220 ? 3 : 2;
        int gap = 6;
        int cardW = (centerW - 14 - gap * (cols - 1)) / cols;
        int cardH = 54;
        int wheelY = bodyBottom - 20;
        for (int i = 0; i < Math.min(items.size(), cols * 3); i++) {
            EmoteDefinition em = items.get(i);
            int r = i / cols, c = i % cols;
            int cx = centerX + 7 + c * (cardW + gap);
            int cy = bodyTop + 2 + r * (cardH + gap);
            if (cy + cardH > wheelY - 4) break;
            boolean hov = EssentialUi.hit(mx, my, cx, cy, cardW, cardH);
            context.fill(cx, cy, cx + cardW, cy + cardH, hov ? EssentialUi.BG_CARD_HOVER : EssentialUi.BG_CARD);
            AbyssUiHelper.drawBorder(context, cx, cy, cardW, cardH, hov ? EssentialUi.CYAN : em.accentColor());
            context.drawTextWithShadow(textRenderer, String.valueOf(i + 1), cx + 4, cy + 3, EssentialUi.TEXT_MUTED);
            // Simple crisp figure preview
            int px = cx + cardW / 2;
            int py = cy + 23;
            context.fill(px - 3, py - 6, px + 3, py - 1, 0xFFD9A37C);
            context.fill(px - 4, py - 1, px + 4, py + 7, em.accentColor());
            context.fill(px - 7, py - 2, px - 4, py + 4, 0xFFC8916A);
            context.fill(px + 4, py - 2, px + 7, py + 4, 0xFFC8916A);
            context.fill(cx + 1, cy + cardH - 13, cx + cardW - 1, cy + cardH - 1, 0xEE0D0F13);
            context.drawCenteredTextWithShadow(textRenderer, trim(em.name(), Math.max(7, (cardW - 6) / 5)),
                    cx + cardW / 2, cy + cardH - 11, EssentialUi.TEXT_WHITE);
        }
        EssentialUi.drawBevelButton(context, textRenderer, centerX + 7, wheelY, 90, 18, "Open Wheel",
                EssentialUi.BevelStyle.BLUE, EssentialUi.hit(mx, my, centerX + 7, wheelY, 90, 18), true);
        EssentialUi.drawBevelButton(context, textRenderer, centerX + 102, wheelY, 50, 18, "Stop",
                EssentialUi.BevelStyle.DARK, EssentialUi.hit(mx, my, centerX + 102, wheelY, 50, 18), true);
    }

    private void renderPets(DrawContext context, int mx, int my) {
        List<PetDefinition> items = PetRegistry.all();
        int rowH = 30;
        int visible = Math.max(1, (bodyBottom - bodyTop) / rowH);
        scroll = clampScroll(scroll, items.size(), visible);
        int y = bodyTop + 2;
        for (int i = scroll; i < Math.min(items.size(), scroll + visible); i++) {
            PetDefinition pet = items.get(i);
            String slot = pet.anchorMode() == PetDefinition.AnchorMode.SHOULDER ? "shoulder_pet" : "floating_pet";
            boolean eq = pet.id().equals(manager.equipped.get(slot));
            boolean sel = previewPet != null && previewPet.id().equals(pet.id());
            EssentialUi.drawCard(context, centerX + 7, y, centerW - 14, rowH - 3,
                    EssentialUi.hit(mx, my, centerX + 7, y, centerW - 14, rowH - 3), eq || sel, pet.accentColor());
            context.drawTextWithShadow(textRenderer, trim(pet.name(), 20), centerX + 15, y + 5, EssentialUi.TEXT_WHITE);
            context.drawTextWithShadow(textRenderer, pet.species().toUpperCase(Locale.ROOT) + " • " + pet.anchorMode().name(),
                    centerX + 15, y + 15, eq ? EssentialUi.GREEN_TOP : EssentialUi.TEXT_MUTED);
            EssentialUi.drawBevelButton(context, textRenderer, centerX + centerW - 58, y + 5, 46, 17,
                    eq ? "Remove" : "Summon", eq ? EssentialUi.BevelStyle.DANGER : EssentialUi.BevelStyle.BLUE, false, true);
            y += rowH;
        }
    }

    private void renderThemes(DrawContext context, int mx, int my) {
        List<AbyssTheme> themes = ThemeRegistry.all();
        String activeId = ThemeRegistry.active().id();
        int rowH = 30;
        int visible = Math.max(1, (bodyBottom - bodyTop) / rowH);
        scroll = clampScroll(scroll, themes.size(), visible);
        int y = bodyTop + 2;
        for (int i = scroll; i < Math.min(themes.size(), scroll + visible); i++) {
            AbyssTheme t = themes.get(i);
            boolean active = t.id().equals(activeId);
            EssentialUi.drawCard(context, centerX + 7, y, centerW - 14, rowH - 3,
                    EssentialUi.hit(mx, my, centerX + 7, y, centerW - 14, rowH - 3), active, t.palette().accent());
            context.fill(centerX + 14, y + 7, centerX + 22, y + 20, t.palette().accent());
            context.fill(centerX + 22, y + 7, centerX + 30, y + 20, t.palette().accentAlt());
            context.drawTextWithShadow(textRenderer, t.name(), centerX + 36, y + 5, EssentialUi.TEXT_WHITE);
            context.drawTextWithShadow(textRenderer, trim(t.description(), 24), centerX + 36, y + 15, EssentialUi.TEXT_MUTED);
            EssentialUi.drawBevelButton(context, textRenderer, centerX + centerW - 56, y + 5, 44, 17,
                    active ? "Active" : "Apply", active ? EssentialUi.BevelStyle.DARK : EssentialUi.BevelStyle.BLUE, false, !active);
            y += rowH;
        }
    }

    private void renderSettings(DrawContext context, ThemePalette p, PerformanceProfile profile) {
        EssentialsConfig.Settings cfg = EssentialsConfig.get();
        int rowH = 28;
        int y = bodyTop + 2;
        drawSettingRow(context, y, rowH, "Performance", profile.displayName, cfg.performanceProfile.toUpperCase(Locale.ROOT));
        y += rowH;
        drawSettingRow(context, y, rowH, "Touch Friendly", "Larger tap targets", cfg.touchFriendlyUi ? "ON" : "OFF");
        y += rowH;
        drawSettingRow(context, y, rowH, "Visibility", "Who sees your gear", cfg.visualVisibility);
        y += rowH;
        drawSettingRow(context, y, rowH, "Other Pets", "Show friends' pets", cfg.showOtherPets ? "ON" : "OFF");
        y += rowH;
        drawSettingRow(context, y, rowH, "Particles", "Show emote bursts", cfg.showOtherParticles ? "ON" : "OFF");
        y += rowH + 6;
        context.drawTextWithShadow(textRenderer, "Platform: " + PlatformSupport.detect().name(),
                centerX + 10, y, p.textMuted());
    }

    private void drawSettingRow(DrawContext context, int y, int rowH, String title, String sub, String val) {
        EssentialUi.drawCard(context, centerX + 7, y, centerW - 14, rowH - 3, false, false, EssentialUi.CYAN);
        context.drawTextWithShadow(textRenderer, title, centerX + 15, y + 4, EssentialUi.TEXT_WHITE);
        context.drawTextWithShadow(textRenderer, sub, centerX + 15, y + 14, EssentialUi.TEXT_MUTED);
        int pw = Math.min(72, Math.max(38, textRenderer.getWidth(val) + 12));
        EssentialUi.drawBevelButton(context, textRenderer, centerX + centerW - pw - 12, y + 4, pw, 17,
                val, EssentialUi.BevelStyle.ACTIVE, false, true);
    }

    private void renderLoadouts(DrawContext context, ThemePalette p, int mx, int my) {
        int rowH = 26;
        int visible = Math.max(1, (bodyBottom - 26 - bodyTop) / rowH);
        scroll = clampScroll(scroll, loadouts.size(), visible);
        int y = bodyTop + 2;
        if (loadouts.isEmpty()) {
            context.drawTextWithShadow(textRenderer, "No saved loadouts yet.", centerX + 12, y + 10, p.textMuted());
        } else {
            for (int i = scroll; i < Math.min(loadouts.size(), scroll + visible); i++) {
                StudioLoadoutStore.Loadout lo = loadouts.get(i);
                EssentialUi.drawCard(context, centerX + 7, y, centerW - 14, rowH - 3, false, false, EssentialUi.CYAN);
                context.drawTextWithShadow(textRenderer, trim(lo.name(), 16), centerX + 14, y + 4, EssentialUi.TEXT_WHITE);
                context.drawTextWithShadow(textRenderer, lo.equipped().size() + " slots", centerX + 14, y + 13, EssentialUi.TEXT_MUTED);
                EssentialUi.drawBevelButton(context, textRenderer, centerX + centerW - 76, y + 4, 42, 15, "Wear",
                        EssentialUi.BevelStyle.BLUE, false, true);
                EssentialUi.drawBevelButton(context, textRenderer, centerX + centerW - 30, y + 4, 18, 15, "×",
                        EssentialUi.BevelStyle.DANGER, false, true);
                y += rowH;
            }
        }
        EssentialUi.drawBevelButton(context, textRenderer, centerX + centerW - 80, bodyBottom - 20, 72, 16, "Save Outfit",
                EssentialUi.BevelStyle.BLUE, EssentialUi.hit(mx, my, centerX + centerW - 80, bodyBottom - 20, 72, 16), true);
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (super.mouseClicked(x, y, button)) return true;
        computeLayout();

        // Floating right icon dock
        if (winX + winW + 26 <= width && EssentialUi.clickRightDock(
                client, this, winX + winW + 6, Math.max(winY + 6, height / 2 - 58), x, y, "wardrobe")) {
            return true;
        }

        // Right panel header: <  >  X
        if (EssentialUi.hit(x, y, rpX + 4, winY + 4, 15, 17)) {
            outfitIndex = (outfitIndex + PRESET_OUTFITS.size() - 1) % PRESET_OUTFITS.size();
            return true;
        }
        if (EssentialUi.hit(x, y, rpX + rpW - 36, winY + 4, 15, 17)) {
            outfitIndex = (outfitIndex + 1) % PRESET_OUTFITS.size();
            return true;
        }
        if (EssentialUi.hit(x, y, rpX + rpW - 19, winY + 4, 15, 17)) {
            close();
            return true;
        }

        // Left sidebar nav
        int ny = winY + 34;
        for (String[] item : NAV_ITEMS) {
            if (EssentialUi.hit(x, y, winX + 2, ny, sideW - 4, 15)) {
                tab = item[0];
                scroll = 0;
                notice = "";
                error = "";
                syncFieldVisibility();
                return true;
            }
            ny += 16;
        }
        // Left sidebar slot sub-filters
        if ("cosmetics".equals(tab)) {
            ny += 9;
            for (String f : SLOT_FILTERS) {
                if (EssentialUi.hit(x, y, winX + 2, ny, sideW - 4, 12)) {
                    slotFilter = f;
                    scroll = 0;
                    return true;
                }
                ny += 12;
            }
        }
        // Left sidebar LOD cycle button
        int lodY = winY + winH - 22;
        if (EssentialUi.hit(x, y, winX + 5, lodY, sideW - 10, 17)) {
            cyclePerformanceProfile();
            return true;
        }

        // Viewport drag
        if (EssentialUi.hit(x, y, vpX, vpY, vpW, vpH)) {
            draggingViewport = true;
            return true;
        }

        // Color swatches
        int barY = vpY + vpH + 5;
        int swY = barY + 21;
        int swGap = 4;
        int swSize = 11;
        int swTotal = SWATCHES.length * swSize + (SWATCHES.length - 1) * swGap;
        int swX = rpX + (rpW - swTotal) / 2;
        for (int i = 0; i < SWATCHES.length; i++) {
            if (EssentialUi.hit(x, y, swX + i * (swSize + swGap), swY, swSize, swSize)) {
                selectedSwatch = i;
                return true;
            }
        }

        // Right 3x2 controls
        int ctrlY = swY + 17;
        int cw = (rpW - 16) / 3;
        int cx0 = rpX + 6;
        if (EssentialUi.hit(x, y, cx0, ctrlY, cw, 16)) {
            viewport.state().cyclePreviewState();
            return true;
        }
        if (EssentialUi.hit(x, y, cx0 + cw + 2, ctrlY, cw, 16)) {
            toggleSelectedPreviewItem();
            return true;
        }
        if (EssentialUi.hit(x, y, cx0 + (cw + 2) * 2, ctrlY, cw, 16)) {
            boolean nextSpin = !viewport.state().autoRotate();
            viewport.state().setAutoRotate(nextSpin);
            previewView = nextSpin ? "spin" : "front";
            return true;
        }
        int ctrlY2 = ctrlY + 19;
        if (EssentialUi.hit(x, y, cx0, ctrlY2, cw, 16)) {
            viewport.state().resetCamera();
            viewport.state().setAutoRotate(false);
            previewView = "front";
            return true;
        }
        if (EssentialUi.hit(x, y, cx0 + cw + 2, ctrlY2, cw, 16)) {
            viewport.state().resetCamera();
            viewport.state().setAutoRotate(false);
            viewport.state().drag(180.0 / 0.9, 0);
            previewView = "back";
            return true;
        }
        if (EssentialUi.hit(x, y, cx0 + (cw + 2) * 2, ctrlY2, cw, 16)) {
            viewport.state().resetCamera();
            previewView = "spin";
            return true;
        }

        // Center body clicks
        if (x >= centerX && x <= centerX + centerW && y >= bodyTop && y <= bodyBottom + 6) {
            return switch (tab) {
                case "outfits" -> handleOutfitClick(y);
                case "emotes" -> handleEmoteClick(x, y);
                case "pets" -> handlePetClick(x, y);
                case "themes" -> handleThemeClick(y);
                case "settings" -> handleSettingsClick(y);
                case "loadouts" -> handleLoadoutClick(x, y);
                default -> handleCosmeticGridClick(x, y);
            };
        }
        return false;
    }

    private void toggleSelectedPreviewItem() {
        if (previewPet != null) {
            String slot = previewPet.anchorMode() == PetDefinition.AnchorMode.SHOULDER ? "shoulder_pet" : "floating_pet";
            if (previewPet.id().equals(manager.equipped.get(slot))) {
                manager.equipped.remove(slot);
                notice = "Dismissed " + previewPet.name();
            } else {
                manager.equipped.put(slot, previewPet.id());
                notice = "Summoned " + previewPet.name();
            }
            manager.saveLocalManifest("");
        } else if (previewCosmetic != null) {
            if (previewCosmetic.id().equals(manager.equipped.get(previewCosmetic.slot()))) {
                manager.equipped.remove(previewCosmetic.slot());
                notice = "Removed " + previewCosmetic.name();
            } else {
                manager.equipped.put(previewCosmetic.slot(), previewCosmetic.id());
                notice = "Equipped " + previewCosmetic.name();
            }
            manager.saveLocalManifest("");
        }
    }

    private boolean handleCosmeticGridClick(double x, double y) {
        List<CosmeticDefinition> items = filteredCosmetics();
        int cols = centerW >= 220 ? 3 : 2;
        int gap = 6;
        int cardW = (centerW - 14 - gap * (cols - 1)) / cols;
        int cardH = 62;
        int c = ((int) x - (centerX + 7)) / (cardW + gap);
        int r = ((int) y - (bodyTop + 2)) / (cardH + gap);
        if (c < 0 || c >= cols || r < 0) return false;
        int idx = (scroll + r) * cols + c;
        if (idx < 0 || idx >= items.size()) return false;
        CosmeticDefinition item = items.get(idx);
        boolean wasSelected = previewCosmetic != null && previewCosmetic.id().equals(item.id()) && previewPet == null;
        previewCosmetic = item;
        previewPet = null;
        if (wasSelected) {
            toggleSelectedPreviewItem();
        }
        return true;
    }

    private boolean handleOutfitClick(double y) {
        int idx = ((int) y - (bodyTop + 4)) / 38;
        if (idx < 0 || idx >= PRESET_OUTFITS.size()) return false;
        PresetOutfit o = PRESET_OUTFITS.get(idx);
        manager.equipped.putAll(o.items());
        manager.saveLocalManifest("");
        notice = "Equipped outfit: " + o.name();
        error = "";
        return true;
    }

    private boolean handleEmoteClick(double x, double y) {
        int wheelY = bodyBottom - 20;
        if (EssentialUi.hit(x, y, centerX + 7, wheelY, 90, 18)) {
            if (client != null) client.setScreen(new EmoteWheelScreen(this));
            return true;
        }
        if (EssentialUi.hit(x, y, centerX + 102, wheelY, 50, 18)) {
            if (client != null && client.player != null) {
                EmoteManager.shared().stop(client.player.getId(), "user_stop");
            }
            notice = "Emote stopped.";
            return true;
        }
        List<EmoteDefinition> items = new ArrayList<>();
        for (EmoteDefinition e : EmoteRegistry.all()) {
            if (!searchQuery.isEmpty() && !e.name().toLowerCase(Locale.ROOT).contains(searchQuery)) continue;
            items.add(e);
        }
        int cols = centerW >= 220 ? 3 : 2;
        int gap = 6;
        int cardW = (centerW - 14 - gap * (cols - 1)) / cols;
        int cardH = 54;
        int c = ((int) x - (centerX + 7)) / (cardW + gap);
        int r = ((int) y - (bodyTop + 2)) / (cardH + gap);
        if (c < 0 || c >= cols || r < 0) return false;
        int cy = bodyTop + 2 + r * (cardH + gap);
        if (cy + cardH > wheelY - 4) return false;
        int idx = r * cols + c;
        if (idx >= 0 && idx < items.size()) {
            EmoteDefinition em = items.get(idx);
            if (client != null && client.player != null) {
                EmoteManager.shared().start(client.player.getId(), em.id(), System.currentTimeMillis(), false);
                notice = "Playing " + em.name();
            } else {
                notice = "Join a world to play " + em.name();
            }
            return true;
        }
        return false;
    }

    private boolean handlePetClick(double x, double y) {
        int idx = scroll + ((int) y - (bodyTop + 2)) / 30;
        List<PetDefinition> items = PetRegistry.all();
        if (idx < 0 || idx >= items.size()) return false;
        PetDefinition pet = items.get(idx);
        previewPet = pet;
        previewCosmetic = null;
        if (x >= centerX + centerW - 62) {
            toggleSelectedPreviewItem();
        }
        return true;
    }

    private boolean handleThemeClick(double y) {
        int idx = scroll + ((int) y - (bodyTop + 2)) / 30;
        List<AbyssTheme> themes = ThemeRegistry.all();
        if (idx < 0 || idx >= themes.size()) return false;
        AbyssTheme t = themes.get(idx);
        EssentialsConfig.get().themeId = t.id();
        EssentialsConfig.save();
        notice = "Theme applied: " + t.name();
        error = "";
        return true;
    }

    private boolean handleSettingsClick(double y) {
        int row = ((int) y - (bodyTop + 2)) / 28;
        EssentialsConfig.Settings cfg = EssentialsConfig.get();
        switch (row) {
            case 0 -> cyclePerformanceProfile();
            case 1 -> {
                cfg.touchFriendlyUi = !cfg.touchFriendlyUi;
                notice = "Touch UI: " + (cfg.touchFriendlyUi ? "ON" : "OFF");
            }
            case 2 -> {
                int idx = 0;
                for (int i = 0; i < VISIBILITY_MODES.length; i++) {
                    if (VISIBILITY_MODES[i].equals(cfg.visualVisibility)) idx = i;
                }
                cfg.visualVisibility = VISIBILITY_MODES[(idx + 1) % VISIBILITY_MODES.length];
                com.abysslauncher.essentials.sync.VisualSyncClient.shared().sendVisibility(
                        com.abysslauncher.essentials.sync.VisibilityPolicy.Mode.fromString(cfg.visualVisibility));
                notice = "Visibility: " + cfg.visualVisibility;
            }
            case 3 -> {
                cfg.showOtherPets = !cfg.showOtherPets;
                notice = "Other Pets: " + (cfg.showOtherPets ? "ON" : "OFF");
            }
            case 4 -> {
                cfg.showOtherParticles = !cfg.showOtherParticles;
                notice = "Particles: " + (cfg.showOtherParticles ? "ON" : "OFF");
            }
            default -> {
                return false;
            }
        }
        EssentialsConfig.save();
        return true;
    }

    private void cyclePerformanceProfile() {
        EssentialsConfig.Settings cfg = EssentialsConfig.get();
        cfg.performanceProfile = switch (cfg.performanceProfile == null ? "auto" : cfg.performanceProfile.toLowerCase(Locale.ROOT)) {
            case "auto" -> PerformanceProfile.HIGH.id;
            case "high" -> PerformanceProfile.BALANCED.id;
            case "balanced" -> PerformanceProfile.LOW_END.id;
            default -> "auto";
        };
        EssentialsConfig.save();
        notice = "LOD: " + cfg.performanceProfile.toUpperCase(Locale.ROOT);
    }

    private boolean handleLoadoutClick(double x, double y) {
        if (EssentialUi.hit(x, y, centerX + centerW - 80, bodyBottom - 20, 72, 16)) {
            String rawName = loadoutNameField != null ? loadoutNameField.getText() : "";
            var res = StudioLoadoutStore.upsert(loadouts, rawName, manager.equipped,
                    ThemeRegistry.active().id(), System.currentTimeMillis());
            if (!res.ok()) {
                error = res.error();
                notice = "";
            } else {
                StudioLoadoutStore.save(LOADOUT_FILE, loadouts);
                if (loadoutNameField != null) loadoutNameField.setText("");
                error = "";
                notice = "Saved '" + res.loadout().name() + "'.";
            }
            return true;
        }
        int idx = scroll + ((int) y - (bodyTop + 2)) / 26;
        if (idx < 0 || idx >= loadouts.size()) return false;
        StudioLoadoutStore.Loadout lo = loadouts.get(idx);
        if (x >= centerX + centerW - 30) {
            StudioLoadoutStore.removeByName(loadouts, lo.name());
            StudioLoadoutStore.save(LOADOUT_FILE, loadouts);
            notice = "Deleted '" + lo.name() + "'.";
            return true;
        }
        if (x >= centerX + centerW - 76) {
            manager.equipped.clear();
            manager.equipped.putAll(lo.equipped());
            manager.saveLocalManifest("");
            EssentialsConfig.get().themeId = lo.themeId();
            EssentialsConfig.save();
            notice = "Equipped '" + lo.name() + "'.";
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        if (draggingViewport) {
            viewport.state().drag(deltaX, deltaY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, deltaX, deltaY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        draggingViewport = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (EssentialUi.hit(mouseX, mouseY, vpX, vpY, vpW, vpH)) {
            viewport.state().adjustZoom(verticalAmount);
            return true;
        }
        scroll = Math.max(0, scroll + (verticalAmount < 0 ? 1 : -1));
        return true;
    }

    private static int navColor(String name) {
        return switch (name) {
            case "green" -> EssentialUi.GREEN_TOP;
            case "cyan" -> EssentialUi.CYAN;
            case "orange" -> EssentialUi.ORANGE;
            case "yellow" -> EssentialUi.YELLOW;
            case "purple" -> EssentialUi.PURPLE;
            case "blue" -> EssentialUi.BLUE_TOP;
            default -> EssentialUi.TEXT_SOFT;
        };
    }

    private static int rarityColor(String rarity) {
        if (rarity == null) return EssentialUi.BORDER_LIGHT;
        return switch (rarity.toLowerCase(Locale.ROOT)) {
            case "mythic" -> EssentialUi.DANGER;
            case "legendary" -> EssentialUi.ORANGE;
            case "epic" -> EssentialUi.PURPLE;
            case "rare" -> EssentialUi.CYAN;
            default -> EssentialUi.BORDER_LIGHT;
        };
    }

    private static int clampScroll(int current, int total, int visible) {
        return Math.max(0, Math.min(current, Math.max(0, total - visible)));
    }

    private static String trim(String raw, int max) {
        String safe = PlainText.sanitize(raw);
        return safe.length() <= max ? safe : safe.substring(0, Math.max(1, max - 1)) + "…";
    }
}
