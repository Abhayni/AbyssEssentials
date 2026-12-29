package com.abysslauncher.essentials.ui.studio;

import com.abysslauncher.essentials.config.EssentialsConfig;
import com.abysslauncher.essentials.config.PerformanceProfile;
import com.abysslauncher.essentials.connection.PlatformSupport;
import com.abysslauncher.essentials.cosmetics.CosmeticDefinition;
import com.abysslauncher.essentials.cosmetics.CosmeticRegistry;
import com.abysslauncher.essentials.cosmetics.CosmeticsManager;
import com.abysslauncher.essentials.pets.PetDefinition;
import com.abysslauncher.essentials.pets.PetRegistry;
import com.abysslauncher.essentials.ui.PlainText;
import com.abysslauncher.essentials.ui.theme.AbyssTheme;
import com.abysslauncher.essentials.ui.theme.ThemePalette;
import com.abysslauncher.essentials.ui.theme.ThemeRegistry;
import com.abysslauncher.essentials.ui.widget.AbyssUiHelper;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

/**
 * Phase 5 interactive Customization Studio (100% free, works completely offline).
 * Features live 3D PreviewViewport3D, 26 free 3D cosmetics, 10 animated pets,
 * 6 built-in themes, PerformanceProfile/Touch/Visibility settings, and saved loadouts.
 */
public final class CustomizationStudioScreen extends Screen {
    private static final Path LOADOUT_FILE = FabricLoader.getInstance()
            .getConfigDir().resolve("abyss-essentials-loadouts.json");
    private static final String[][] TABS = {
            {"cosmetics", "3D Gear"},
            {"pets", "Pets"},
            {"themes", "Themes"},
            {"settings", "Perf"},
            {"loadouts", "Loadouts"}
    };
    private static final String[] VISIBILITY_MODES = {"ALL", "FRIENDS_ONLY", "SELF_ONLY"};

    private final Screen parent;
    private final CosmeticsManager manager = new CosmeticsManager();
    private final PreviewViewport3D viewport = new PreviewViewport3D();
    private List<StudioLoadoutStore.Loadout> loadouts = new ArrayList<>();

    private String tab = "cosmetics";
    private int scroll;
    private CosmeticDefinition previewCosmetic;
    private PetDefinition previewPet;
    private boolean draggingViewport;
    private String notice = "";
    private String error = "";
    private TextFieldWidget loadoutNameField;

    // Layout cache updated in render() for accurate hit-testing
    private int vpX, vpY, vpW, vpH;
    private int listX, listY, listW, listBottom;

    public CustomizationStudioScreen(Screen parent) {
        super(Text.literal("Abyss Customization Studio"));
        this.parent = parent;
        this.manager.loadLocalManifest();
        this.loadouts = StudioLoadoutStore.load(LOADOUT_FILE);
        List<CosmeticDefinition> allCos = CosmeticRegistry.all();
        if (!allCos.isEmpty()) this.previewCosmetic = allCos.get(0);
    }

    @Override
    protected void init() {
        int panelW = AbyssUiHelper.responsivePanelWidth(width, 460, 8);
        int left = (width - panelW) / 2;
        int right = left + panelW;

        int closeW = 46;
        int btnH = Math.max(18, AbyssUiHelper.minTapHeight() - 2);
        addDrawableChild(com.abysslauncher.essentials.ui.widget.AbyssButton.styled(Text.literal("Close"), b -> close(),
                right - closeW - 8, 12, closeW, btnH));

        loadoutNameField = new TextFieldWidget(textRenderer, left + 12, height - 48, Math.max(100, panelW - 140), 18,
                Text.literal("Loadout name"));
        loadoutNameField.setMaxLength(StudioLoadoutStore.MAX_NAME_LEN);
        loadoutNameField.setPlaceholder(Text.literal("Outfit loadout name..."));
        addDrawableChild(loadoutNameField);
        syncLoadoutFieldVisibility();
    }

    private void syncLoadoutFieldVisibility() {
        if (loadoutNameField != null) {
            loadoutNameField.visible = "loadouts".equals(tab);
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
        // Drawn once explicitly at the top of render() to prevent MC 1.21.4 double-blur over custom UI.
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        ThemePalette p = ThemeRegistry.activePalette();
        PerformanceProfile profile = PerformanceProfile.active();
        super.renderBackground(context, mouseX, mouseY, delta);
        context.fill(0, 0, width, height, p.bgOverlay());

        int panelW = AbyssUiHelper.responsivePanelWidth(width, 460, 8);
        int left = (width - panelW) / 2;
        int right = left + panelW;
        int panelH = Math.max(180, height - 16);
        AbyssUiHelper.drawPanel(context, left, 8, panelW, panelH, p.accent());

        context.drawTextWithShadow(textRenderer, "Abyss Customization Studio", left + 12, 16, p.accent());
        context.drawTextWithShadow(textRenderer,
                "100% Free • " + profile.displayName + " • Offline Ready", left + 12, 26, p.textSecondary());

        // Tabs row
        int pillH = AbyssUiHelper.minTapHeight();
        int tabY = 39;
        int gap = 4;
        int tabW = Math.max(40, (panelW - 24 - gap * (TABS.length - 1)) / TABS.length);
        int tx = left + 12;
        for (String[] t : TABS) {
            AbyssUiHelper.drawThemedPill(context, textRenderer, tx, tabY, tabW, pillH,
                    t[0].equals(tab), t[1]);
            tx += tabW + gap;
        }

        // Responsive split: side-by-side on desktop widths, compact on narrow mobile
        int bodyTop = tabY + pillH + 6;
        int bodyBottom = height - (loadoutsActive() ? 54 : 32);
        boolean wide = panelW >= 360;
        if (wide) {
            vpW = Math.min(180, (panelW - 32) * 2 / 5);
            vpX = left + 12;
            vpY = bodyTop;
            vpH = Math.max(96, bodyBottom - bodyTop - 24);
            listX = vpX + vpW + 8;
            listY = bodyTop;
            listW = right - 12 - listX;
            listBottom = bodyBottom;
        } else {
            vpW = panelW - 24;
            vpX = left + 12;
            vpY = bodyTop;
            vpH = Math.max(70, (bodyBottom - bodyTop) / 3);
            listX = left + 12;
            listY = vpY + vpH + 24;
            listW = panelW - 24;
            listBottom = bodyBottom;
        }

        viewport.render(context, textRenderer, client, vpX, vpY, vpW, vpH, previewCosmetic, previewPet, profile);

        // Viewport controls under preview
        int ctrlY = vpY + vpH + 4;
        int halfBtn = (vpW - 4) / 2;
        AbyssUiHelper.drawThemedPill(context, textRenderer, vpX, ctrlY, halfBtn, 16,
                false, "Anim: " + viewport.state().previewState().name());
        AbyssUiHelper.drawThemedPill(context, textRenderer, vpX + halfBtn + 4, ctrlY, vpW - halfBtn - 4, 16,
                false, "Reset Cam");

        // Right tab body
        switch (tab) {
            case "pets" -> renderPetsList(context, p, pillH);
            case "themes" -> renderThemesList(context, p, pillH);
            case "settings" -> renderSettings(context, p, pillH, profile);
            case "loadouts" -> renderLoadouts(context, p, pillH, left, panelW);
            default -> renderCosmeticsList(context, p, pillH);
        }

        if (!notice.isBlank()) {
            context.drawCenteredTextWithShadow(textRenderer, PlainText.sanitize(notice), width / 2, height - 24, p.success());
        } else if (!error.isBlank()) {
            context.drawCenteredTextWithShadow(textRenderer, PlainText.sanitize(error), width / 2, height - 24, p.danger());
        }
        super.render(context, mouseX, mouseY, delta);
    }

    private boolean loadoutsActive() {
        return "loadouts".equals(tab);
    }

    private void renderCosmeticsList(DrawContext context, ThemePalette p, int pillH) {
        List<CosmeticDefinition> items = CosmeticRegistry.all();
        int rowH = Math.max(28, pillH + 10);
        int visible = Math.max(1, (listBottom - listY) / rowH);
        scroll = clampScroll(scroll, items.size(), visible);
        int y = listY;
        for (int i = scroll; i < Math.min(items.size(), scroll + visible); i++) {
            CosmeticDefinition item = items.get(i);
            boolean eq = item.id().equals(manager.equipped.get(item.slot()));
            boolean selected = previewCosmetic != null && previewCosmetic.id().equals(item.id()) && previewPet == null;
            AbyssUiHelper.drawCard(context, listX, y, listW, rowH - 3, eq || selected, item.accentColor());
            context.fill(listX + 8, y + 6, listX + 14, y + rowH - 9, item.primaryColor());
            context.fill(listX + 14, y + 6, listX + 20, y + rowH - 9, item.secondaryColor());
            context.drawTextWithShadow(textRenderer, trim(item.name(), Math.max(10, (listW - 80) / 6)), listX + 26, y + 5, p.textPrimary());
            context.drawTextWithShadow(textRenderer, item.slot().toUpperCase(Locale.ROOT) + " • " + item.rarity().toUpperCase(Locale.ROOT),
                    listX + 26, y + 15, eq ? p.success() : p.textMuted());
            AbyssUiHelper.drawPill(context, textRenderer, listX + listW - 54, y + (rowH - 19) / 2, 48, 16,
                    eq ? p.cardActive() : p.surfaceAlt(), eq ? p.danger() : p.success(),
                    eq ? "Remove" : "Equip", eq ? p.danger() : p.success());
            y += rowH;
        }
    }

    private void renderPetsList(DrawContext context, ThemePalette p, int pillH) {
        List<PetDefinition> items = PetRegistry.all();
        int rowH = Math.max(28, pillH + 10);
        int visible = Math.max(1, (listBottom - listY) / rowH);
        scroll = clampScroll(scroll, items.size(), visible);
        int y = listY;
        for (int i = scroll; i < Math.min(items.size(), scroll + visible); i++) {
            PetDefinition pet = items.get(i);
            String slot = pet.anchorMode() == PetDefinition.AnchorMode.SHOULDER ? "shoulder_pet" : "floating_pet";
            boolean eq = pet.id().equals(manager.equipped.get(slot));
            boolean selected = previewPet != null && previewPet.id().equals(pet.id());
            AbyssUiHelper.drawCard(context, listX, y, listW, rowH - 3, eq || selected, pet.accentColor());
            context.drawTextWithShadow(textRenderer, trim(pet.name(), Math.max(10, (listW - 68) / 6)), listX + 10, y + 5, p.textPrimary());
            context.drawTextWithShadow(textRenderer, pet.anchorMode().name() + " • " + pet.species().toUpperCase(Locale.ROOT),
                    listX + 10, y + 15, eq ? p.success() : p.textMuted());
            AbyssUiHelper.drawPill(context, textRenderer, listX + listW - 54, y + (rowH - 19) / 2, 48, 16,
                    eq ? p.cardActive() : p.surfaceAlt(), eq ? p.danger() : p.success(),
                    eq ? "Remove" : "Equip", eq ? p.danger() : p.success());
            y += rowH;
        }
    }

    private void renderThemesList(DrawContext context, ThemePalette p, int pillH) {
        List<AbyssTheme> themes = ThemeRegistry.all();
        String activeId = ThemeRegistry.active().id();
        int rowH = Math.max(30, pillH + 10);
        int visible = Math.max(1, (listBottom - listY) / rowH);
        scroll = clampScroll(scroll, themes.size(), visible);
        int y = listY;
        for (int i = scroll; i < Math.min(themes.size(), scroll + visible); i++) {
            AbyssTheme t = themes.get(i);
            boolean active = t.id().equals(activeId);
            AbyssUiHelper.drawCard(context, listX, y, listW, rowH - 3, active, t.palette().accent());
            context.fill(listX + 8, y + 6, listX + 16, y + rowH - 9, t.palette().accent());
            context.fill(listX + 16, y + 6, listX + 24, y + rowH - 9, t.palette().accentAlt());
            context.drawTextWithShadow(textRenderer, t.name(), listX + 30, y + 5, p.textPrimary());
            context.drawTextWithShadow(textRenderer, trim(t.description(), Math.max(12, (listW - 86) / 6)),
                    listX + 30, y + 15, p.textMuted());
            AbyssUiHelper.drawThemedPill(context, textRenderer, listX + listW - 54, y + (rowH - 19) / 2, 48, 16,
                    active, active ? "Active" : "Apply");
            y += rowH;
        }
    }

    private void renderSettings(DrawContext context, ThemePalette p, int pillH, PerformanceProfile profile) {
        EssentialsConfig.Settings cfg = EssentialsConfig.get();
        int rowH = Math.max(28, pillH + 8);
        int y = listY;
        drawSettingRow(context, p, y, rowH, "Performance",
                "Cap: " + profile.maxBones + "b / " + profile.maxVisiblePets + " pets",
                cfg.performanceProfile.toUpperCase(Locale.ROOT) + " (" + profile.displayName + ")");
        y += rowH;
        drawSettingRow(context, p, y, rowH, "Touch Friendly UI",
                "Larger tap targets for Android launchers",
                cfg.touchFriendlyUi ? "ON" : "OFF");
        y += rowH;
        drawSettingRow(context, p, y, rowH, "Visual Visibility",
                "Who receives your synced cosmetics",
                cfg.visualVisibility);
        y += rowH;
        drawSettingRow(context, p, y, rowH, "Show Other Pets",
                "Render companions owned by other players",
                cfg.showOtherPets ? "ON" : "OFF");
        y += rowH;
        drawSettingRow(context, p, y, rowH, "Show Other Particles",
                "Render other players' emote bursts",
                cfg.showOtherParticles ? "ON" : "OFF");
        y += rowH + 4;
        context.drawTextWithShadow(textRenderer,
                "Platform: " + PlatformSupport.detect().name(), listX + 4, y, p.textMuted());
    }

    private void drawSettingRow(DrawContext context, ThemePalette p, int y, int rowH,
                                String title, String subtitle, String pillValue) {
        AbyssUiHelper.drawCard(context, listX, y, listW, rowH - 3, false, p.info());
        context.drawTextWithShadow(textRenderer, title, listX + 8, y + 4, p.textPrimary());
        context.drawTextWithShadow(textRenderer, trim(subtitle, Math.max(12, (listW - 96) / 6)),
                listX + 8, y + 14, p.textMuted());
        int pw = Math.min(92, Math.max(46, textRenderer.getWidth(pillValue) + 12));
        AbyssUiHelper.drawThemedPill(context, textRenderer, listX + listW - pw - 4, y + (rowH - 19) / 2, pw, 16,
                true, pillValue);
    }

    private void renderLoadouts(DrawContext context, ThemePalette p, int pillH, int left, int panelW) {
        int rowH = Math.max(26, pillH + 8);
        int visible = Math.max(1, (listBottom - listY) / rowH);
        scroll = clampScroll(scroll, loadouts.size(), visible);
        int y = listY;
        if (loadouts.isEmpty()) {
            context.drawTextWithShadow(textRenderer, "No saved loadouts yet.", listX + 8, y + 8, p.textMuted());
        } else {
            for (int i = scroll; i < Math.min(loadouts.size(), scroll + visible); i++) {
                StudioLoadoutStore.Loadout lo = loadouts.get(i);
                AbyssUiHelper.drawCard(context, listX, y, listW, rowH - 3, false, p.accentAlt());
                context.drawTextWithShadow(textRenderer, trim(lo.name(), 18), listX + 8, y + 4, p.textPrimary());
                context.drawTextWithShadow(textRenderer, lo.equipped().size() + " slot(s) • " + lo.themeId(),
                        listX + 8, y + 13, p.textMuted());
                AbyssUiHelper.drawPill(context, textRenderer, listX + listW - 76, y + (rowH - 19) / 2, 46, 16,
                        p.surfaceAlt(), p.success(), "Equip", p.success());
                AbyssUiHelper.drawPill(context, textRenderer, listX + listW - 26, y + (rowH - 19) / 2, 22, 16,
                        p.surfaceAlt(), p.danger(), "×", p.danger());
                y += rowH;
            }
        }
        AbyssUiHelper.drawPill(context, textRenderer, left + panelW - 122, height - 48, 108, 18,
                p.cardActive(), p.accent(), "Save Loadout", p.textPrimary());
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (super.mouseClicked(x, y, button)) return true;
        int panelW = AbyssUiHelper.responsivePanelWidth(width, 460, 8);
        int left = (width - panelW) / 2;
        int pillH = AbyssUiHelper.minTapHeight();

        // Tab clicks
        int tabY = 39;
        if (y >= tabY && y <= tabY + pillH) {
            int gap = 4;
            int tabW = Math.max(40, (panelW - 24 - gap * (TABS.length - 1)) / TABS.length);
            int tx = left + 12;
            for (String[] t : TABS) {
                if (x >= tx && x <= tx + tabW) {
                    tab = t[0];
                    scroll = 0;
                    notice = "";
                    error = "";
                    syncLoadoutFieldVisibility();
                    return true;
                }
                tx += tabW + gap;
            }
        }

        // Viewport drag start
        if (x >= vpX && x <= vpX + vpW && y >= vpY && y <= vpY + vpH) {
            draggingViewport = true;
            return true;
        }

        // Viewport control pills
        int ctrlY = vpY + vpH + 4;
        if (y >= ctrlY && y <= ctrlY + 16 && x >= vpX && x <= vpX + vpW) {
            int halfBtn = (vpW - 4) / 2;
            if (x <= vpX + halfBtn) {
                viewport.state().cyclePreviewState();
                return true;
            }
            viewport.state().resetCamera();
            return true;
        }

        // Save loadout pill
        if (loadoutsActive() && y >= height - 48 && y <= height - 30
                && x >= left + panelW - 122 && x <= left + panelW - 14) {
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
                notice = "Saved loadout '" + res.loadout().name() + "'.";
            }
            return true;
        }

        if (x < listX || x > listX + listW || y < listY || y > listBottom) {
            return false;
        }

        return switch (tab) {
            case "pets" -> handlePetClick(x, y, pillH);
            case "themes" -> handleThemeClick(y, pillH);
            case "settings" -> handleSettingsClick(y, pillH);
            case "loadouts" -> handleLoadoutClick(x, y, pillH);
            default -> handleCosmeticClick(x, y, pillH);
        };
    }

    private boolean handleCosmeticClick(double x, double y, int pillH) {
        int rowH = Math.max(28, pillH + 10);
        int idx = scroll + ((int) y - listY) / rowH;
        List<CosmeticDefinition> items = CosmeticRegistry.all();
        if (idx < 0 || idx >= items.size()) return false;
        CosmeticDefinition item = items.get(idx);
        previewCosmetic = item;
        previewPet = null;
        if (x >= listX + listW - 58) {
            boolean equipped = item.id().equals(manager.equipped.get(item.slot()));
            if (equipped) {
                manager.equipped.remove(item.slot());
                notice = "Removed " + item.name();
            } else {
                manager.equipped.put(item.slot(), item.id());
                notice = "Equipped " + item.name();
            }
            manager.saveLocalManifest("");
        }
        return true;
    }

    private boolean handlePetClick(double x, double y, int pillH) {
        int rowH = Math.max(28, pillH + 10);
        int idx = scroll + ((int) y - listY) / rowH;
        List<PetDefinition> items = PetRegistry.all();
        if (idx < 0 || idx >= items.size()) return false;
        PetDefinition pet = items.get(idx);
        previewPet = pet;
        previewCosmetic = null;
        if (x >= listX + listW - 58) {
            String slot = pet.anchorMode() == PetDefinition.AnchorMode.SHOULDER ? "shoulder_pet" : "floating_pet";
            boolean equipped = pet.id().equals(manager.equipped.get(slot));
            if (equipped) {
                manager.equipped.remove(slot);
                notice = "Dismissed " + pet.name();
            } else {
                manager.equipped.put(slot, pet.id());
                notice = "Summoned " + pet.name();
            }
            manager.saveLocalManifest("");
        }
        return true;
    }

    private boolean handleThemeClick(double y, int pillH) {
        int rowH = Math.max(30, pillH + 10);
        int idx = scroll + ((int) y - listY) / rowH;
        List<AbyssTheme> themes = ThemeRegistry.all();
        if (idx < 0 || idx >= themes.size()) return false;
        AbyssTheme t = themes.get(idx);
        EssentialsConfig.get().themeId = t.id();
        EssentialsConfig.save();
        notice = "Theme applied: " + t.name();
        error = "";
        return true;
    }

    private boolean handleSettingsClick(double y, int pillH) {
        int rowH = Math.max(28, pillH + 8);
        int row = ((int) y - listY) / rowH;
        EssentialsConfig.Settings cfg = EssentialsConfig.get();
        switch (row) {
            case 0 -> {
                cfg.performanceProfile = switch (cfg.performanceProfile == null ? "auto" : cfg.performanceProfile.toLowerCase(Locale.ROOT)) {
                    case "auto" -> PerformanceProfile.HIGH.id;
                    case "high" -> PerformanceProfile.BALANCED.id;
                    case "balanced" -> PerformanceProfile.LOW_END.id;
                    default -> "auto";
                };
                notice = "Performance profile: " + cfg.performanceProfile.toUpperCase(Locale.ROOT);
            }
            case 1 -> {
                cfg.touchFriendlyUi = !cfg.touchFriendlyUi;
                notice = "Touch Friendly UI: " + (cfg.touchFriendlyUi ? "ON" : "OFF");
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
                notice = "Show Other Pets: " + (cfg.showOtherPets ? "ON" : "OFF");
            }
            case 4 -> {
                cfg.showOtherParticles = !cfg.showOtherParticles;
                notice = "Show Other Particles: " + (cfg.showOtherParticles ? "ON" : "OFF");
            }
            default -> {
                return false;
            }
        }
        EssentialsConfig.save();
        return true;
    }

    private boolean handleLoadoutClick(double x, double y, int pillH) {
        int rowH = Math.max(26, pillH + 8);
        int idx = scroll + ((int) y - listY) / rowH;
        if (idx < 0 || idx >= loadouts.size()) return false;
        StudioLoadoutStore.Loadout lo = loadouts.get(idx);
        if (x >= listX + listW - 28) {
            StudioLoadoutStore.removeByName(loadouts, lo.name());
            StudioLoadoutStore.save(LOADOUT_FILE, loadouts);
            notice = "Deleted loadout '" + lo.name() + "'.";
            return true;
        }
        if (x >= listX + listW - 78) {
            manager.equipped.clear();
            manager.equipped.putAll(lo.equipped());
            manager.saveLocalManifest("");
            EssentialsConfig.get().themeId = lo.themeId();
            EssentialsConfig.save();
            notice = "Applied loadout '" + lo.name() + "'.";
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
        if (mouseX >= vpX && mouseX <= vpX + vpW && mouseY >= vpY && mouseY <= vpY + vpH) {
            viewport.state().adjustZoom(verticalAmount);
            return true;
        }
        scroll = Math.max(0, scroll + (verticalAmount < 0 ? 1 : -1));
        return true;
    }

    private static int clampScroll(int current, int total, int visible) {
        return Math.max(0, Math.min(current, Math.max(0, total - visible)));
    }

    private static String trim(String raw, int max) {
        String safe = PlainText.sanitize(raw);
        return safe.length() <= max ? safe : safe.substring(0, Math.max(1, max - 1)) + "…";
    }
}
