package com.abysslauncher.essentials.ui;

import com.abysslauncher.essentials.AbyssEssentialsClient;
import com.abysslauncher.essentials.config.EssentialsConfig;
import com.abysslauncher.essentials.screenshots.ScreenshotStore;
import com.abysslauncher.essentials.screenshots.ScreenshotTextureCache;
import com.abysslauncher.essentials.ui.theme.ThemePalette;
import com.abysslauncher.essentials.ui.theme.ThemeRegistry;
import com.abysslauncher.essentials.ui.widget.AbyssUiHelper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.text.Text;
import net.minecraft.util.Util;
import org.lwjgl.glfw.GLFW;

/**
 * Phase 5 Obsidian-themed local Screenshot Manager for .minecraft/screenshots.
 * 100% free, local-first (no fake cloud upload endpoints):
 * - 3x2 paginated thumbnail grid with async downscaled loading
 * - Search, Sort (Newest / Oldest / Largest / Name), and Favorites filter
 * - Full preview mode with arrow navigation, Favorite star, Copy Path, Rename, 2-click Delete, and Open File/Folder
 */
public final class ScreenshotManagerScreen extends Screen {
    private static final int COLS = 3;
    private static final int ROWS = 2;
    private static final int PER_PAGE = COLS * ROWS;

    private final Screen parent;
    private final ScreenshotTextureCache textureCache = new ScreenshotTextureCache();

    private Path screenshotsDir;
    private List<ScreenshotStore.ScreenshotEntry> entries = new ArrayList<>();
    private ScreenshotStore.SortMode sortMode = ScreenshotStore.SortMode.NEWEST;
    private boolean favoritesOnly;
    private String searchQuery = "";
    private int page;
    private int selectedIndex = -1; // >= 0 when viewing full preview
    private boolean confirmDelete;
    private String notice = "";
    private String error = "";

    private TextFieldWidget searchField;
    private TextFieldWidget renameField;
    private ButtonWidget sortButton;
    private ButtonWidget filterButton;
    private ButtonWidget openFolderButton;
    private ButtonWidget refreshButton;
    private ButtonWidget closeButton;

    public ScreenshotManagerScreen(Screen parent) {
        super(Text.literal("Abyss Screenshot Manager"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        this.screenshotsDir = client != null ? client.runDirectory.toPath().resolve("screenshots") : Path.of("screenshots");
        int center = width / 2;

        int left = Math.max(10, center - 216);
        int right = Math.min(width - 10, center + 216);
        int innerW = right - left - 20;
        int closeW = 20, syncW = 38, folderW = 44, filterW = 48, sortW = 70;
        int fixed = closeW + syncW + folderW + filterW + sortW + 20; // 5 gaps * 4px
        int searchW = Math.max(60, innerW - fixed);
        int bx = left + 10;

        searchField = new TextFieldWidget(textRenderer, bx, 42, searchW, 18, Text.literal("Search screenshots"));
        searchField.setMaxLength(64);
        searchField.setPlaceholder(Text.literal("Search name..."));
        searchField.setText(searchQuery);
        searchField.setChangedListener(text -> {
            searchQuery = text == null ? "" : text;
            page = 0;
            if (selectedIndex < 0) reloadEntries();
        });
        addDrawableChild(searchField);
        bx += searchW + 4;

        sortButton = com.abysslauncher.essentials.ui.widget.AbyssButton.styled(Text.literal("Sort: " + sortMode.label), b -> {
            sortMode = sortMode.next();
            b.setMessage(Text.literal("Sort: " + sortMode.label));
            page = 0;
            reloadEntries();
        }, bx, 42, sortW, 18);
        addDrawableChild(sortButton);
        bx += sortW + 4;

        filterButton = com.abysslauncher.essentials.ui.widget.AbyssButton.styled(Text.literal(filterLabel()), b -> {
            favoritesOnly = !favoritesOnly;
            b.setMessage(Text.literal(filterLabel()));
            page = 0;
            reloadEntries();
        }, bx, 42, filterW, 18);
        addDrawableChild(filterButton);
        bx += filterW + 4;

        openFolderButton = com.abysslauncher.essentials.ui.widget.AbyssButton.styled(Text.literal("Folder"), b -> openDirectory(),
                bx, 42, folderW, 18);
        addDrawableChild(openFolderButton);
        bx += folderW + 4;

        refreshButton = com.abysslauncher.essentials.ui.widget.AbyssButton.styled(Text.literal("Sync"), b -> {
            reloadEntries();
            notice = "Refreshed " + entries.size() + " screenshot(s).";
            error = "";
        }, bx, 42, syncW, 18, true);
        addDrawableChild(refreshButton);
        bx += syncW + 4;

        closeButton = com.abysslauncher.essentials.ui.widget.AbyssButton.styled(Text.literal("X"), b -> close(),
                bx, 42, closeW, 18);
        addDrawableChild(closeButton);

        renameField = new TextFieldWidget(textRenderer, Math.max(18, center - 170), height - 56, 186, 18, Text.literal("Rename screenshot"));
        renameField.setMaxLength(ScreenshotStore.MAX_NAME_LENGTH);
        renameField.setPlaceholder(Text.literal("New file name"));
        addDrawableChild(renameField);

        reloadEntries();
        syncWidgetVisibility();
    }

    @Override
    public void close() {
        textureCache.dispose(client);
        if (parent != null && client != null) {
            client.setScreen(parent);
            return;
        }
        super.close();
    }

    @Override
    public void removed() {
        textureCache.dispose(client);
        super.removed();
    }

    private void reloadEntries() {
        Set<String> favs = currentFavorites();
        String prevSelectedName = (selectedIndex >= 0 && selectedIndex < entries.size())
                ? entries.get(selectedIndex).fileName() : null;
        entries = new ArrayList<>(ScreenshotStore.list(screenshotsDir, favs, searchQuery, favoritesOnly, sortMode));
        int maxPage = Math.max(0, (entries.size() - 1) / PER_PAGE);
        if (page > maxPage) page = maxPage;

        if (prevSelectedName != null) {
            selectedIndex = -1;
            for (int i = 0; i < entries.size(); i++) {
                if (entries.get(i).fileName().equals(prevSelectedName)) {
                    selectedIndex = i;
                    break;
                }
            }
            if (selectedIndex < 0) textureCache.clearPreview(client);
        }
        syncWidgetVisibility();
    }

    private void syncWidgetVisibility() {
        boolean inPreview = selectedIndex >= 0 && selectedIndex < entries.size();
        if (searchField != null) searchField.visible = !inPreview;
        if (sortButton != null) sortButton.visible = !inPreview;
        if (filterButton != null) filterButton.visible = !inPreview;
        if (openFolderButton != null) openFolderButton.visible = !inPreview;
        if (refreshButton != null) refreshButton.visible = !inPreview;
        if (renameField != null) {
            renameField.visible = inPreview;
            if (inPreview && !renameField.isFocused()) {
                renameField.setText(ScreenshotStore.baseName(entries.get(selectedIndex).fileName()));
            }
        }
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        // Drawn once explicitly at the top of render() to prevent MC 1.21.4 double-blur over custom UI.
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        ThemePalette p = ThemeRegistry.activePalette();
        super.renderBackground(context, mouseX, mouseY, delta);
        context.fill(0, 0, width, height, p.bgOverlay());
        int left = Math.max(10, width / 2 - 216);
        int right = Math.min(width - 10, width / 2 + 216);
        AbyssUiHelper.drawPanel(context, left, 8, right - left, height - 16, p.accent());
        if (right + 28 <= width) {
            com.abysslauncher.essentials.ui.widget.EssentialUi.drawRightDock(context, right + 6, Math.max(40, height / 2 - 58), mouseX, mouseY, "pictures");
        }
        context.drawCenteredTextWithShadow(textRenderer, "Screenshot Manager", width / 2, 13, p.accent());

        if (selectedIndex >= 0 && selectedIndex < entries.size()) {
            renderPreview(context, p, left, right, entries.get(selectedIndex));
        } else {
            renderGrid(context, p, left, right, mouseX, mouseY);
        }

        if (!notice.isBlank()) {
            context.drawCenteredTextWithShadow(textRenderer, trim(notice, 66), width / 2, height - 28, p.success());
        } else if (!error.isBlank()) {
            context.drawCenteredTextWithShadow(textRenderer, trim(error, 66), width / 2, height - 28, p.danger());
        } else {
            context.drawCenteredTextWithShadow(textRenderer,
                    "Local gallery • .minecraft/screenshots (100% free) • " + entries.size() + " shot(s)",
                    width / 2, height - 28, p.textMuted());
        }
        super.render(context, mouseX, mouseY, delta);
    }

    private void renderGrid(DrawContext context, ThemePalette p, int left, int right, int mouseX, int mouseY) {
        context.drawCenteredTextWithShadow(textRenderer,
                "Click a shot to preview, rename, star, or delete  •  Key: [" + AbyssEssentialsClient.screenshotsKeyLabel() + "]",
                width / 2, 24, p.textSecondary());

        if (entries.isEmpty()) {
            String msg = favoritesOnly ? "No favorite screenshots yet." : "No screenshots found yet. Press F2 in-game!";
            context.drawCenteredTextWithShadow(textRenderer, msg, width / 2, height / 2 - 4, p.textMuted());
            return;
        }

        int gridTop = 66;
        int gridBottom = height - 56;
        int availW = Math.max(180, right - left - 24);
        int availH = Math.max(100, gridBottom - gridTop);
        int gap = 8;
        int cardW = (availW - gap * (COLS - 1)) / COLS;
        int cardH = (availH - gap * (ROWS - 1)) / ROWS;
        int startIdx = page * PER_PAGE;

        for (int i = 0; i < PER_PAGE; i++) {
            int idx = startIdx + i;
            if (idx >= entries.size()) break;
            ScreenshotStore.ScreenshotEntry entry = entries.get(idx);
            int col = i % COLS;
            int row = i / COLS;
            int x = left + 12 + col * (cardW + gap);
            int y = gridTop + row * (cardH + gap);
            boolean hovered = mouseX >= x && mouseX <= x + cardW && mouseY >= y && mouseY <= y + cardH;
            int border = entry.favorite() ? p.warning() : (hovered ? p.info() : p.border());

            context.fill(x, y, x + cardW, y + cardH, hovered ? p.cardActive() : p.card());
            drawBorder(context, x, y, cardW, cardH, border);

            int imgX = x + 4;
            int imgY = y + 4;
            int imgW = cardW - 8;
            int imgH = Math.max(24, cardH - 30);
            context.fill(imgX, imgY, imgX + imgW, imgY + imgH, p.surfaceAlt());

            var tex = textureCache.getThumbnail(client, entry);
            if (tex != null) {
                drawAspectFit(context, tex, imgX, imgY, imgW, imgH);
            } else {
                context.drawCenteredTextWithShadow(textRenderer, "Loading...", imgX + imgW / 2, imgY + imgH / 2 - 4, p.textMuted());
            }

            if (entry.favorite()) {
                context.drawTextWithShadow(textRenderer, "★", x + cardW - 14, y + 6, p.warning());
            }

            context.drawTextWithShadow(textRenderer, trim(ScreenshotStore.baseName(entry.fileName()), Math.max(8, cardW / 6)),
                    x + 6, y + cardH - 22, p.textPrimary());
            context.drawTextWithShadow(textRenderer,
                    entry.resolutionLabel() + " • " + ScreenshotStore.formatSize(entry.sizeBytes()),
                    x + 6, y + cardH - 12, p.textSecondary());
        }

        // Pagination footer
        int totalPages = Math.max(1, (entries.size() + PER_PAGE - 1) / PER_PAGE);
        int py = height - 48;
        drawPill(context, width / 2 - 90, py, 46, 16, p.surfaceAlt(),
                page > 0 ? p.info() : p.border(), "Prev", page > 0 ? p.textPrimary() : p.textMuted());
        context.drawCenteredTextWithShadow(textRenderer, "Page " + (page + 1) + " / " + totalPages, width / 2, py + 4, p.textSecondary());
        drawPill(context, width / 2 + 44, py, 46, 16, p.surfaceAlt(),
                page + 1 < totalPages ? p.info() : p.border(), "Next", page + 1 < totalPages ? p.textPrimary() : p.textMuted());
    }

    private void renderPreview(DrawContext context, ThemePalette p, int left, int right, ScreenshotStore.ScreenshotEntry entry) {
        String header = entry.fileName() + "  •  " + entry.resolutionLabel() + "  •  "
                + ScreenshotStore.formatSize(entry.sizeBytes()) + "  •  " + ScreenshotStore.formatDate(entry.lastModifiedMs());
        context.drawCenteredTextWithShadow(textRenderer, trim(header, 72), width / 2, 24, p.info());

        // Top action pills
        int topY = 38;
        drawPill(context, left + 12, topY, 48, 16, p.surfaceAlt(), p.info(), "Back", p.textPrimary());
        drawPill(context, left + 64, topY, 26, 16, p.surfaceAlt(),
                selectedIndex > 0 ? p.border() : p.surface(), "<", selectedIndex > 0 ? p.textPrimary() : p.textMuted());
        drawPill(context, left + 94, topY, 26, 16, p.surfaceAlt(),
                selectedIndex + 1 < entries.size() ? p.border() : p.surface(), ">", selectedIndex + 1 < entries.size() ? p.textPrimary() : p.textMuted());

        drawPill(context, right - 266, topY, 54, 16,
                entry.favorite() ? p.cardActive() : p.surfaceAlt(),
                entry.favorite() ? p.warning() : p.border(),
                entry.favorite() ? "★ Fav" : "☆ Fav",
                entry.favorite() ? p.warning() : p.textPrimary());
        drawPill(context, right - 208, topY, 68, 16, p.surfaceAlt(), p.info(), "Copy Path", p.info());
        drawPill(context, right - 136, topY, 62, 16, p.surfaceAlt(), p.success(), "Open File", p.success());
        drawPill(context, right - 70, topY, 58, 16,
                confirmDelete ? p.cardActive() : p.surfaceAlt(),
                p.danger(),
                confirmDelete ? "Sure?" : "Delete",
                p.danger());

        // Preview frame
        int imgX = left + 14;
        int imgY = 60;
        int imgW = Math.max(120, right - left - 28);
        int imgH = Math.max(60, height - 124);
        context.fill(imgX, imgY, imgX + imgW, imgY + imgH, p.surfaceAlt());
        drawBorder(context, imgX, imgY, imgW, imgH, entry.favorite() ? p.warning() : p.border());

        var tex = textureCache.getPreview(client, entry);
        if (tex == null) tex = textureCache.getThumbnail(client, entry);
        if (tex != null) {
            drawAspectFit(context, tex, imgX + 2, imgY + 2, imgW - 4, imgH - 4);
        } else {
            context.drawCenteredTextWithShadow(textRenderer, "Loading preview...", imgX + imgW / 2, imgY + imgH / 2 - 4, p.textMuted());
        }

        // Rename button beside renameField
        int center = width / 2;
        drawPill(context, center + 22, height - 56, 62, 18, p.surfaceAlt(), p.success(), "Rename", p.success());
        context.drawTextWithShadow(textRenderer, ".png", center + 88, height - 51, p.textMuted());
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (super.mouseClicked(x, y, button)) return true;
        int left = Math.max(10, width / 2 - 216);
        int right = Math.min(width - 10, width / 2 + 216);
        if (right + 28 <= width && com.abysslauncher.essentials.ui.widget.EssentialUi.clickRightDock(
                client, this, right + 6, Math.max(40, height / 2 - 58), x, y, "pictures")) {
            return true;
        }

        if (selectedIndex >= 0 && selectedIndex < entries.size()) {
            return handlePreviewClick(x, y, left, right, entries.get(selectedIndex));
        }

        // Pagination clicks
        int totalPages = Math.max(1, (entries.size() + PER_PAGE - 1) / PER_PAGE);
        int py = height - 48;
        if (y >= py && y <= py + 16) {
            if (x >= width / 2 - 90 && x <= width / 2 - 44 && page > 0) {
                page--;
                return true;
            }
            if (x >= width / 2 + 44 && x <= width / 2 + 90 && page + 1 < totalPages) {
                page++;
                return true;
            }
        }

        // Grid card clicks
        if (entries.isEmpty()) return false;
        int gridTop = 60;
        int gridBottom = height - 56;
        int availW = Math.max(180, right - left - 24);
        int availH = Math.max(100, gridBottom - gridTop);
        int gap = 8;
        int cardW = (availW - gap * (COLS - 1)) / COLS;
        int cardH = (availH - gap * (ROWS - 1)) / ROWS;
        int startIdx = page * PER_PAGE;

        for (int i = 0; i < PER_PAGE; i++) {
            int idx = startIdx + i;
            if (idx >= entries.size()) break;
            int col = i % COLS;
            int row = i / COLS;
            int cx = left + 12 + col * (cardW + gap);
            int cy = gridTop + row * (cardH + gap);
            if (x >= cx && x <= cx + cardW && y >= cy && y <= cy + cardH) {
                selectedIndex = idx;
                confirmDelete = false;
                notice = "";
                error = "";
                if (renameField != null) {
                    renameField.setText(ScreenshotStore.baseName(entries.get(idx).fileName()));
                }
                syncWidgetVisibility();
                return true;
            }
        }
        return false;
    }

    private boolean handlePreviewClick(double x, double y, int left, int right, ScreenshotStore.ScreenshotEntry entry) {
        int topY = 38;
        if (y >= topY && y <= topY + 16) {
            if (x >= left + 12 && x <= left + 60) {
                exitPreview();
                return true;
            }
            if (x >= left + 64 && x <= left + 90 && selectedIndex > 0) {
                stepPreview(-1);
                return true;
            }
            if (x >= left + 94 && x <= left + 120 && selectedIndex + 1 < entries.size()) {
                stepPreview(1);
                return true;
            }
            if (x >= right - 266 && x <= right - 212) {
                toggleFavorite(entry.fileName());
                return true;
            }
            if (x >= right - 208 && x <= right - 140 && client != null) {
                client.keyboard.setClipboard(entry.path().toAbsolutePath().toString());
                error = "";
                notice = "Copied path to clipboard.";
                return true;
            }
            if (x >= right - 136 && x <= right - 74) {
                Util.getOperatingSystem().open(entry.path());
                error = "";
                notice = "Opened screenshot file.";
                return true;
            }
            if (x >= right - 70 && x <= right - 12) {
                if (confirmDelete) {
                    confirmDelete = false;
                    var res = ScreenshotStore.delete(screenshotsDir, entry.fileName());
                    if (res.ok()) {
                        removeFavorite(entry.fileName());
                        exitPreview();
                        reloadEntries();
                        error = "";
                        notice = "Deleted " + entry.fileName() + ".";
                    } else {
                        error = res.error();
                    }
                } else {
                    confirmDelete = true;
                    error = "";
                    notice = "Click Sure? to permanently delete this screenshot.";
                }
                return true;
            }
        }
        int center = width / 2;
        if (y >= height - 56 && y <= height - 38 && x >= center + 22 && x <= center + 84) {
            String requested = renameField != null ? renameField.getText() : "";
            var res = ScreenshotStore.rename(screenshotsDir, entry.fileName(), requested);
            if (res.ok()) {
                migrateFavorite(entry.fileName(), res.fileName());
                error = "";
                notice = "Renamed to " + res.fileName() + ".";
                // Keep preview focused on renamed item
                entries.set(selectedIndex, new ScreenshotStore.ScreenshotEntry(
                        res.fileName(),
                        screenshotsDir.resolve(res.fileName()),
                        entry.sizeBytes(),
                        entry.lastModifiedMs(),
                        entry.width(),
                        entry.height(),
                        entry.favorite()
                ));
                reloadEntries();
            } else {
                error = res.error();
            }
            return true;
        }
        return false;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        boolean typing = (searchField != null && searchField.isFocused())
                || (renameField != null && renameField.isFocused());
        if (!typing) {
            if (selectedIndex >= 0) {
                if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                    exitPreview();
                    return true;
                }
                if (keyCode == GLFW.GLFW_KEY_LEFT) {
                    stepPreview(-1);
                    return true;
                }
                if (keyCode == GLFW.GLFW_KEY_RIGHT) {
                    stepPreview(1);
                    return true;
                }
            }
            if (AbyssEssentialsClient.matchesOpenScreenshots(keyCode, scanCode)) {
                close();
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void exitPreview() {
        selectedIndex = -1;
        confirmDelete = false;
        textureCache.clearPreview(client);
        syncWidgetVisibility();
    }

    private void stepPreview(int delta) {
        int next = selectedIndex + delta;
        if (next < 0 || next >= entries.size()) return;
        selectedIndex = next;
        confirmDelete = false;
        notice = "";
        error = "";
        if (renameField != null) {
            renameField.setText(ScreenshotStore.baseName(entries.get(selectedIndex).fileName()));
        }
    }

    private void openDirectory() {
        try {
            if (!Files.exists(screenshotsDir)) Files.createDirectories(screenshotsDir);
            Util.getOperatingSystem().open(screenshotsDir);
            error = "";
            notice = "Opened screenshots folder.";
        } catch (Exception ex) {
            error = "Could not open screenshots folder.";
        }
    }

    private Set<String> currentFavorites() {
        var list = EssentialsConfig.get().favoriteScreenshots;
        return list == null ? Set.of() : new HashSet<>(list);
    }

    private void toggleFavorite(String fileName) {
        var prefs = EssentialsConfig.get();
        if (prefs.favoriteScreenshots == null) prefs.favoriteScreenshots = new ArrayList<>();
        if (prefs.favoriteScreenshots.contains(fileName)) {
            prefs.favoriteScreenshots.remove(fileName);
            notice = "Removed from favorites.";
        } else {
            prefs.favoriteScreenshots.add(fileName);
            notice = "Added to favorites!";
        }
        EssentialsConfig.save();
        error = "";
        reloadEntries();
    }

    private void removeFavorite(String fileName) {
        var prefs = EssentialsConfig.get();
        if (prefs.favoriteScreenshots != null && prefs.favoriteScreenshots.remove(fileName)) {
            EssentialsConfig.save();
        }
    }

    private void migrateFavorite(String oldName, String newName) {
        if (oldName.equals(newName)) return;
        var prefs = EssentialsConfig.get();
        if (prefs.favoriteScreenshots != null && prefs.favoriteScreenshots.remove(oldName)) {
            if (!prefs.favoriteScreenshots.contains(newName)) prefs.favoriteScreenshots.add(newName);
            EssentialsConfig.save();
        }
    }

    private String filterLabel() {
        return favoritesOnly ? "★ Favs" : "All";
    }

    private static void drawAspectFit(DrawContext context, ScreenshotTextureCache.LoadedTexture tex,
                                      int boxX, int boxY, int boxW, int boxH) {
        double scale = Math.min(boxW / (double) Math.max(1, tex.width()), boxH / (double) Math.max(1, tex.height()));
        int dw = Math.max(1, (int) Math.round(tex.width() * scale));
        int dh = Math.max(1, (int) Math.round(tex.height() * scale));
        int dx = boxX + (boxW - dw) / 2;
        int dy = boxY + (boxH - dh) / 2;
        context.drawTexture(RenderLayer::getGuiTextured, tex.id(), dx, dy, 0.0f, 0.0f,
                dw, dh, tex.width(), tex.height(), tex.width(), tex.height());
    }

    private static void drawBorder(DrawContext context, int x, int y, int w, int h, int color) {
        AbyssUiHelper.drawBorder(context, x, y, w, h, color);
    }

    private void drawPill(DrawContext context, int x, int y, int w, int h, int bg, int border, String label, int textColor) {
        AbyssUiHelper.drawPill(context, textRenderer, x, y, w, h, bg, border, label, textColor);
    }

    private static String trim(String value, int max) {
        String safe = PlainText.sanitize(value);
        return safe.length() <= max ? safe : safe.substring(0, Math.max(1, max - 1)) + "…";
    }
}
