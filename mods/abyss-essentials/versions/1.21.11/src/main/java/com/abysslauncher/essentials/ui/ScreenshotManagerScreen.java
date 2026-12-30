package com.abysslauncher.essentials.ui;

import com.abysslauncher.essentials.AbyssEssentialsClient;
import com.abysslauncher.essentials.config.EssentialsConfig;
import com.abysslauncher.essentials.screenshots.ScreenshotStore;
import com.abysslauncher.essentials.screenshots.ScreenshotTextureCache;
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

        boolean compact = AbyssUiScale.isCompact(width, height);
        int left = Math.max(8, width / 2 - 204);
        int right = Math.min(width - 8, width / 2 + 204);
        int closeW = compact ? 18 : 20, syncW = compact ? 30 : 38, folderW = compact ? 32 : 42, filterW = compact ? 36 : 50, sortW = compact ? 46 : 68;
        int fixedRight = closeW + 3 + syncW + 3 + folderW + 3 + filterW + 3 + sortW + 4;
        int searchW = Math.max(36, (right - left) - fixedRight);

        searchField = new TextFieldWidget(textRenderer, left, 34, searchW, 18, Text.literal("Search screenshots"));
        searchField.setMaxLength(64);
        searchField.setPlaceholder(Text.literal("Search..."));
        searchField.setText(searchQuery);
        searchField.setChangedListener(text -> {
            searchQuery = text == null ? "" : text;
            page = 0;
            if (selectedIndex < 0) reloadEntries();
        });
        addDrawableChild(searchField);

        int bx = left + searchW + 4;
        sortButton = ButtonWidget.builder(Text.literal("Sort: " + sortMode.label), b -> {
            sortMode = sortMode.next();
            b.setMessage(Text.literal("Sort: " + sortMode.label));
            page = 0;
            reloadEntries();
        }).dimensions(bx, 34, sortW, 18).build();
        addDrawableChild(sortButton);
        bx += sortW + 3;

        filterButton = ButtonWidget.builder(Text.literal(filterLabel()), b -> {
            favoritesOnly = !favoritesOnly;
            b.setMessage(Text.literal(filterLabel()));
            page = 0;
            reloadEntries();
        }).dimensions(bx, 34, filterW, 18).build();
        addDrawableChild(filterButton);
        bx += filterW + 3;

        openFolderButton = ButtonWidget.builder(Text.literal("Folder"), b -> openDirectory())
                .dimensions(bx, 34, folderW, 18).build();
        addDrawableChild(openFolderButton);
        bx += folderW + 3;

        refreshButton = ButtonWidget.builder(Text.literal("Sync"), b -> {
            reloadEntries();
            notice = "Refreshed " + entries.size() + " screenshot(s).";
            error = "";
        }).dimensions(bx, 34, syncW, 18).build();
        addDrawableChild(refreshButton);
        bx += syncW + 3;

        closeButton = ButtonWidget.builder(Text.literal("X"), b -> close())
                .dimensions(bx, 34, closeW, 18).build();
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
        // Rendered once via super.renderBackground() at the start of render() so super.render() never blurs custom Abyss UI.
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.renderBackground(context, mouseX, mouseY, delta);
        context.fill(0, 0, width, height, 0x99000000);
        int left = Math.max(10, width / 2 - 216);
        int right = Math.min(width - 10, width / 2 + 216);
        context.fill(left, 8, right, height - 8, 0xF5181818);
        context.fill(left, 8, right, 11, 0xFF3BA4FF);
        context.drawCenteredTextWithShadow(textRenderer, "Screenshot Manager", width / 2, 16, 0xFF3BA4FF);

        if (selectedIndex >= 0 && selectedIndex < entries.size()) {
            renderPreview(context, left, right, entries.get(selectedIndex));
        } else {
            renderGrid(context, left, right, mouseX, mouseY);
        }

        if (!notice.isBlank()) {
            context.drawCenteredTextWithShadow(textRenderer, trim(notice, 66), width / 2, height - 28, 0xFF3FD466);
        } else if (!error.isBlank()) {
            context.drawCenteredTextWithShadow(textRenderer, trim(error, 66), width / 2, height - 28, 0xFFFF8D7D);
        } else {
            context.drawCenteredTextWithShadow(textRenderer,
                    "Local gallery • .minecraft/screenshots (100% free) • " + entries.size() + " shot(s)",
                    width / 2, height - 28, 0xFF7D7D7D);
        }
        super.render(context, mouseX, mouseY, delta);
    }

    private void renderGrid(DrawContext context, int left, int right, int mouseX, int mouseY) {
        context.drawCenteredTextWithShadow(textRenderer,
                "Click a shot to preview, rename, star, or delete  •  Key: [" + AbyssEssentialsClient.screenshotsKeyLabel() + "]",
                width / 2, 24, 0xFFA0A0A0);

        if (entries.isEmpty()) {
            String msg = favoritesOnly ? "No favorite screenshots yet." : "No screenshots found yet. Press F2 in-game!";
            context.drawCenteredTextWithShadow(textRenderer, msg, width / 2, height / 2 - 4, 0xFFA0A0A0);
            return;
        }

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
            ScreenshotStore.ScreenshotEntry entry = entries.get(idx);
            int col = i % COLS;
            int row = i / COLS;
            int x = left + 12 + col * (cardW + gap);
            int y = gridTop + row * (cardH + gap);
            boolean hovered = mouseX >= x && mouseX <= x + cardW && mouseY >= y && mouseY <= y + cardH;
            int border = entry.favorite() ? 0xFFF59E0B : (hovered ? 0xFF3BA4FF : 0xFF3A2E30);

            context.fill(x, y, x + cardW, y + cardH, 0xFF232323);
            drawBorder(context, x, y, cardW, cardH, border);

            int imgX = x + 4;
            int imgY = y + 4;
            int imgW = cardW - 8;
            int imgH = Math.max(24, cardH - 30);
            context.fill(imgX, imgY, imgX + imgW, imgY + imgH, 0xFF120E0F);

            var tex = textureCache.getThumbnail(client, entry);
            if (tex != null) {
                drawAspectFit(context, tex, imgX, imgY, imgW, imgH);
            } else {
                context.drawCenteredTextWithShadow(textRenderer, "Loading...", imgX + imgW / 2, imgY + imgH / 2 - 4, 0xFF7D6E68);
            }

            if (entry.favorite()) {
                context.drawTextWithShadow(textRenderer, "★", x + cardW - 14, y + 6, 0xFFFDE68A);
            }

            context.drawTextWithShadow(textRenderer, trim(ScreenshotStore.baseName(entry.fileName()), Math.max(8, cardW / 6)),
                    x + 6, y + cardH - 22, 0xFFF2F2F2);
            context.drawTextWithShadow(textRenderer,
                    entry.resolutionLabel() + " • " + ScreenshotStore.formatSize(entry.sizeBytes()),
                    x + 6, y + cardH - 12, 0xFFA0A0A0);
        }

        // Pagination footer
        int totalPages = Math.max(1, (entries.size() + PER_PAGE - 1) / PER_PAGE);
        int py = height - 48;
        drawPill(context, width / 2 - 90, py, 46, 16, page > 0 ? 0xFF2E2E2E : 0xFF1C1617,
                page > 0 ? 0xFF3BA4FF : 0xFF473A3C, "Prev", page > 0 ? 0xFFFFFFFF : 0xFF6B5D58);
        context.drawCenteredTextWithShadow(textRenderer, "Page " + (page + 1) + " / " + totalPages, width / 2, py + 4, 0xFFA0A0A0);
        drawPill(context, width / 2 + 44, py, 46, 16, page + 1 < totalPages ? 0xFF2E2E2E : 0xFF1C1617,
                page + 1 < totalPages ? 0xFF3BA4FF : 0xFF473A3C, "Next", page + 1 < totalPages ? 0xFFFFFFFF : 0xFF6B5D58);
    }

    private void renderPreview(DrawContext context, int left, int right, ScreenshotStore.ScreenshotEntry entry) {
        String header = entry.fileName() + "  •  " + entry.resolutionLabel() + "  •  "
                + ScreenshotStore.formatSize(entry.sizeBytes()) + "  •  " + ScreenshotStore.formatDate(entry.lastModifiedMs());
        context.drawCenteredTextWithShadow(textRenderer, trim(header, 72), width / 2, 24, 0xFFF2F2F2);

        // Top action pills
        int topY = 38;
        drawPill(context, left + 12, topY, 48, 16, 0xFF2E2E2E, 0xFF3BA4FF, "Back", 0xFFFFFFFF);
        drawPill(context, left + 64, topY, 26, 16, selectedIndex > 0 ? 0xFF232323 : 0xFF181213,
                selectedIndex > 0 ? 0xFF4A4A4A : 0xFF3A2E30, "<", selectedIndex > 0 ? 0xFFF2F2F2 : 0xFF645855);
        drawPill(context, left + 94, topY, 26, 16, selectedIndex + 1 < entries.size() ? 0xFF232323 : 0xFF181213,
                selectedIndex + 1 < entries.size() ? 0xFF4A4A4A : 0xFF3A2E30, ">", selectedIndex + 1 < entries.size() ? 0xFFF2F2F2 : 0xFF645855);

        drawPill(context, right - 266, topY, 54, 16,
                entry.favorite() ? 0xFF4A2E0D : 0xFF232323,
                entry.favorite() ? 0xFFF59E0B : 0xFF4A4A4A,
                entry.favorite() ? "★ Fav" : "☆ Fav",
                entry.favorite() ? 0xFFFDE68A : 0xFFF2F2F2);
        drawPill(context, right - 208, topY, 68, 16, 0xFF1E78D8, 0xFF3BA4FF, "Copy Path", 0xFF3BA4FF);
        drawPill(context, right - 136, topY, 62, 16, 0xFF1E8E46, 0xFF3FD466, "Open File", 0xFF6CE889);
        drawPill(context, right - 70, topY, 58, 16,
                confirmDelete ? 0xFF4C1D1D : 0xFF2E2E2E,
                confirmDelete ? 0xFFD12F2F : 0xFF4A4A4A,
                confirmDelete ? "Sure?" : "Delete",
                confirmDelete ? 0xFFFECACA : 0xFFFFA97A);

        // Preview frame
        int imgX = left + 14;
        int imgY = 60;
        int imgW = Math.max(120, right - left - 28);
        int imgH = Math.max(60, height - 124);
        context.fill(imgX, imgY, imgX + imgW, imgY + imgH, 0xFF0E0B0C);
        drawBorder(context, imgX, imgY, imgW, imgH, entry.favorite() ? 0xFFF59E0B : 0xFF3A2E30);

        var tex = textureCache.getPreview(client, entry);
        if (tex == null) tex = textureCache.getThumbnail(client, entry);
        if (tex != null) {
            drawAspectFit(context, tex, imgX + 2, imgY + 2, imgW - 4, imgH - 4);
        } else {
            context.drawCenteredTextWithShadow(textRenderer, "Loading preview...", imgX + imgW / 2, imgY + imgH / 2 - 4, 0xFF7D6E68);
        }

        // Rename button beside renameField
        int center = width / 2;
        drawPill(context, center + 22, height - 56, 62, 18, 0xFF1E8E46, 0xFF3FD466, "Rename", 0xFF6CE889);
        context.drawTextWithShadow(textRenderer, ".png", center + 88, height - 51, 0xFF7D7D7D);
    }

    @Override public boolean mouseClicked(net.minecraft.client.gui.Click click, boolean doubled) { return mouseClicked(click.x(), click.y(), click.button()); }
    public boolean mouseClicked(double x, double y, int button) {
        if (super.mouseClicked(new net.minecraft.client.gui.Click(x, y, new net.minecraft.client.input.MouseInput(button, 0)), false)) return true;
        int left = Math.max(10, width / 2 - 216);
        int right = Math.min(width - 10, width / 2 + 216);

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
                Util.getOperatingSystem().open((entry.path()).toFile());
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

    @Override public boolean keyPressed(net.minecraft.client.input.KeyInput keyInput) { return keyPressed(keyInput.key(), keyInput.scancode(), keyInput.modifiers()); }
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
        return super.keyPressed(new net.minecraft.client.input.KeyInput(keyCode, scanCode, modifiers));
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
            Util.getOperatingSystem().open((screenshotsDir).toFile());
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
        context.drawTexture(net.minecraft.client.gl.RenderPipelines.GUI_TEXTURED, tex.id(), dx, dy, 0.0f, 0.0f,
                dw, dh, tex.width(), tex.height(), tex.width(), tex.height());
    }

    private static void drawBorder(DrawContext context, int x, int y, int w, int h, int color) {
        context.fill(x, y, x + w, y + 1, color);
        context.fill(x, y + h - 1, x + w, y + h, color);
        context.fill(x, y, x + 1, y + h, color);
        context.fill(x + w - 1, y, x + w, y + h, color);
    }

    private void drawPill(DrawContext context, int x, int y, int w, int h, int bg, int border, String label, int textColor) {
        context.fill(x, y, x + w, y + h, bg);
        drawBorder(context, x, y, w, h, border);
        context.drawTextWithShadow(textRenderer, label, x + (w - textRenderer.getWidth(label)) / 2, y + (h - 8) / 2, textColor);
    }

    private static String trim(String value, int max) {
        return value.length() <= max ? value : value.substring(0, Math.max(1, max - 1)) + "…";
    }
}
