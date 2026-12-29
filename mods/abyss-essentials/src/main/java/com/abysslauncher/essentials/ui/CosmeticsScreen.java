package com.abysslauncher.essentials.ui;

import com.abysslauncher.essentials.AbyssEssentialsClient;
import com.abysslauncher.essentials.api.LauncherApi;
import com.abysslauncher.essentials.api.PortalApi;
import com.abysslauncher.essentials.auth.PortalSession;
import com.abysslauncher.essentials.config.EssentialsConfig;
import com.abysslauncher.essentials.cosmetics.CosmeticsApi;
import com.abysslauncher.essentials.cosmetics.CosmeticsManager;
import com.abysslauncher.essentials.ui.studio.CustomizationStudioScreen;
import com.abysslauncher.essentials.ui.theme.ThemePalette;
import com.abysslauncher.essentials.ui.theme.ThemeRegistry;
import com.abysslauncher.essentials.ui.widget.AbyssUiHelper;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

/**
 * Obsidian/Magma Cosmetics & Emotes screen.
 * Syncs equip & favorite mutations with https://abyss-launcher.cloud.run and mirrors
 * equipped slots to abyss_wardrobe/cosmetics_manifest.json for AbyssWardrobeMod.
 */
public final class CosmeticsScreen extends Screen {
    private static final String[][] FILTERS = {
            {"all", "All"}, {"cape", "Capes"}, {"wings", "Wings"}, {"head", "Head"},
            {"back", "Back"}, {"pets", "Pets"}, {"fx", "FX"}, {"favs", "Favs"}
    };

    private final PortalSession session;
    private final LauncherApi launcherApi;
    private final CosmeticsApi cosmeticsApi;
    private final CosmeticsManager manager = new CosmeticsManager();
    private String mode = "cosmetics"; // "cosmetics" | "emotes"
    private String filter = "all";
    private int scroll;
    private String notice = "";
    private String error = "";
    private boolean loading;
    private ButtonWidget modeToggleButton;

    public CosmeticsScreen(PortalSession session) {
        this(session, "cosmetics");
    }

    public CosmeticsScreen(PortalSession session, String initialMode) {
        super(Text.literal("Abyss Cosmetics & Emotes"));
        this.session = session;
        PortalApi api = new PortalApi(session);
        this.launcherApi = new LauncherApi(api);
        this.cosmeticsApi = new CosmeticsApi(api);
        if ("emotes".equals(initialMode)) this.mode = "emotes";
        this.manager.loadLocalManifest();
    }

    @Override
    protected void init() {
        int center = width / 2;
        addDrawableChild(com.abysslauncher.essentials.ui.widget.AbyssButton.styled(Text.literal("Friends"), b -> {
            if (client != null) client.setScreen(new AbyssFriendsScreen(session, "friends"));
        }, center - 156, 41, 62, 18));

        addDrawableChild(com.abysslauncher.essentials.ui.widget.AbyssButton.styled(Text.literal("World"), b -> {
            if (client != null) client.setScreen(new WorldHostingScreen(session));
        }, center - 88, 41, 54, 18));

        modeToggleButton = com.abysslauncher.essentials.ui.widget.AbyssButton.styled(Text.literal(modeButtonLabel()), b -> {
            mode = "cosmetics".equals(mode) ? "emotes" : "cosmetics";
            scroll = 0;
            b.setMessage(Text.literal(modeButtonLabel()));
        }, center - 28, 41, 82, 18, true);
        addDrawableChild(modeToggleButton);

        addDrawableChild(com.abysslauncher.essentials.ui.widget.AbyssButton.styled(Text.literal("Refresh"), b -> refresh(true),
                center + 60, 41, 54, 18));

        addDrawableChild(com.abysslauncher.essentials.ui.widget.AbyssButton.styled(Text.literal("Close"), b -> close(),
                center + 120, 41, 42, 18));

        refresh(false);
    }

    private void refresh(boolean announce) {
        if (loading) return;
        loading = true;
        launcherApi.bootstrap().whenComplete((data, failure) -> {
            if (client == null) return;
            client.execute(() -> {
                loading = false;
                if (failure != null) {
                    error = messageOf(failure);
                    if (manager.catalog.isEmpty()) manager.seedFallbackCatalog();
                    return;
                }
                if (data != null && data.isJsonObject()) {
                    manager.updateFromBootstrap(data.getAsJsonObject());
                    manager.saveLocalManifest(session.portalUri().toString());
                    error = "";
                    if (announce) notice = "Synced " + manager.catalog.size() + " cosmetics.";
                }
            });
        });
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
        int left = Math.max(10, width / 2 - 190);
        int right = Math.min(width - 10, width / 2 + 190);
        AbyssUiHelper.drawPanel(context, left, 8, right - left, height - 16, p.accent());
        if (right + 28 <= width) {
            com.abysslauncher.essentials.ui.widget.EssentialUi.drawRightDock(context, right + 6, Math.max(40, height / 2 - 58), mouseX, mouseY, "wardrobe");
        }
        context.drawCenteredTextWithShadow(textRenderer, "Abyss Cosmetics & Emotes", width / 2, 13, p.accent());
        context.drawCenteredTextWithShadow(textRenderer, "Portal Sync  •  100% Free Quick Emotes", width / 2, 24, p.textSecondary());
        AbyssUiHelper.drawPill(context, textRenderer, right - 64, 14, 52, 16,
                p.cardActive(), p.accent(), "Studio", p.textPrimary());

        // Wardrobe detection status strip
        boolean wardrobeLoaded = CosmeticsManager.isWardrobeModLoaded();
        AbyssUiHelper.drawCard(context, left + 12, 62, right - left - 24, 20, false,
                wardrobeLoaded ? p.success() : p.warning());
        String statusText = wardrobeLoaded
                ? "3D Wardrobe Sync ACTIVE • " + manager.equipped.size() + " equipped"
                : "Built-in 3D Engine ACTIVE • " + manager.equipped.size() + " equipped";
        context.drawTextWithShadow(textRenderer, trim(statusText, 48), left + 22, 68, wardrobeLoaded ? p.success() : p.textSecondary());

        if ("emotes".equals(mode)) {
            renderEmotes(context, p, left, right);
        } else {
            renderCosmetics(context, p, left, right);
        }

        if (!notice.isBlank()) context.drawCenteredTextWithShadow(textRenderer, trim(notice, 62), width / 2, height - 30, p.success());
        if (!error.isBlank()) context.drawCenteredTextWithShadow(textRenderer, trim(error, 62), width / 2, height - 19, p.danger());
        super.render(context, mouseX, mouseY, delta);
    }

    private void renderCosmetics(DrawContext context, ThemePalette p, int left, int right) {
        // Filter chips row
        int chipX = left + 12;
        int chipY = 90;
        for (String[] f : FILTERS) {
            int chipW = Math.max(36, textRenderer.getWidth(f[1]) + 10);
            boolean active = f[0].equals(filter);
            drawPill(context, chipX, chipY, chipW, 16,
                    active ? p.cardActive() : p.surfaceAlt(),
                    active ? p.accentAlt() : p.border(),
                    f[1],
                    active ? p.textPrimary() : p.textSecondary());
            chipX += chipW + 4;
        }

        List<JsonObject> items = filteredItems();
        int y = 114;
        int visible = Math.max(1, (height - 154) / 36);
        scroll = Math.max(0, Math.min(scroll, Math.max(0, items.size() - visible)));
        for (int i = scroll; i < Math.min(items.size(), scroll + visible); i++) {
            JsonObject item = items.get(i);
            String id = string(item, "id");
            String name = string(item, "name", id);
            String slot = string(item, "slot", "misc").replace('_', ' ');
            String rarity = string(item, "rarity", "common");
            int rarityCol = CosmeticsManager.rarityColor(rarity);
            boolean isFav = manager.favorites.contains(id);
            boolean isEq = manager.isEquipped(item);
            boolean ownedOrFree = manager.isOwnedOrFree(item);

            AbyssUiHelper.drawCard(context, left + 12, y, right - left - 24, 32, isEq, rarityCol);

            // 3-color preview swatch bar
            context.fill(left + 21, y + 6, left + 27, y + 26, CosmeticsManager.parseHexColor(item, 0, p.surfaceAlt()));
            context.fill(left + 27, y + 6, left + 33, y + 26, CosmeticsManager.parseHexColor(item, 1, rarityCol));
            context.fill(left + 33, y + 6, left + 39, y + 26, CosmeticsManager.parseHexColor(item, 2, p.textPrimary()));

            context.drawTextWithShadow(textRenderer, trim(name, 26), left + 45, y + 6, p.textPrimary());
            String sub = rarity.toUpperCase(Locale.ROOT) + " • " + slot + (isEq ? " • EQUIPPED" : "");
            context.drawTextWithShadow(textRenderer, trim(sub, 34), left + 45, y + 18, isEq ? p.success() : p.textMuted());

            // Favorite star pill
            drawPill(context, right - 100, y + 8, 22, 16,
                    isFav ? p.cardActive() : p.surfaceAlt(),
                    isFav ? p.warning() : p.border(),
                    isFav ? "★" : "☆",
                    isFav ? p.warning() : p.textMuted());

            // Equip / Unequip / Locked pill
            if (ownedOrFree) {
                drawPill(context, right - 74, y + 8, 56, 16,
                        p.surfaceAlt(),
                        isEq ? p.danger() : p.success(),
                        isEq ? "Unequip" : "Equip",
                        isEq ? p.danger() : p.success());
            } else {
                drawPill(context, right - 74, y + 8, 56, 16, p.surfaceAlt(), p.border(), "Locked", p.textMuted());
            }
            y += 36;
        }
        if (items.isEmpty()) {
            context.drawCenteredTextWithShadow(textRenderer,
                    loading ? "Loading cosmetics..." : "No cosmetics match this filter.", width / 2, height / 2, p.textMuted());
        }
    }

    private void renderEmotes(DrawContext context, ThemePalette p, int left, int right) {
        String activeQuick = EssentialsConfig.get().quickEmoteId;
        context.drawCenteredTextWithShadow(textRenderer, "Click Play to trigger particle burst & set Quick Emote", width / 2, 92, p.textSecondary());
        int innerW = (right - left) - 24;
        int cardW = (innerW - 8) / 2;
        int startY = 110;
        for (int i = 0; i < CosmeticsManager.BUILTIN_EMOTES.size(); i++) {
            var emote = CosmeticsManager.BUILTIN_EMOTES.get(i);
            int col = i % 2;
            int row = i / 2;
            int x = left + 12 + col * (cardW + 8);
            int y = startY + row * 48;
            boolean active = emote.id().equals(activeQuick);
            AbyssUiHelper.drawCard(context, x, y, cardW, 40, active, emote.accentColor());
            context.drawTextWithShadow(textRenderer, trim(emote.name(), 18), x + 10, y + 8, p.textPrimary());
            context.drawTextWithShadow(textRenderer, active ? "Quick Emote [ACTIVE]" : "Ready to play", x + 10, y + 22, active ? p.success() : p.textMuted());
            drawPill(context, x + cardW - 48, y + 12, 40, 16, p.surfaceAlt(), p.success(), "Play", p.success());
        }
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (super.mouseClicked(x, y, button)) return true;
        int left = Math.max(10, width / 2 - 190);
        int right = Math.min(width - 10, width / 2 + 190);
        if (right + 28 <= width && com.abysslauncher.essentials.ui.widget.EssentialUi.clickRightDock(
                client, this, right + 6, Math.max(40, height / 2 - 58), x, y, "wardrobe")) {
            return true;
        }
        if (y >= 14 && y <= 30 && x >= right - 64 && x <= right - 12 && client != null) {
            client.setScreen(new CustomizationStudioScreen(this));
            return true;
        }

        if ("emotes".equals(mode)) {
            int innerW = (right - left) - 24;
            int cardW = (innerW - 8) / 2;
            int startY = 110;
            for (int i = 0; i < CosmeticsManager.BUILTIN_EMOTES.size(); i++) {
                var emote = CosmeticsManager.BUILTIN_EMOTES.get(i);
                int cx = left + 12 + (i % 2) * (cardW + 8);
                int cy = startY + (i / 2) * 48;
                if (x >= cx && x <= cx + cardW && y >= cy && y <= cy + 40) {
                    if (client != null) {
                        CosmeticsManager.playEmote(client, emote.id());
                        notice = "Played " + emote.name() + " (set as Quick Emote).";
                        error = "";
                        close();
                    }
                    return true;
                }
            }
            return false;
        }

        // Category filter chips
        if (y >= 90 && y <= 106) {
            int chipX = left + 12;
            for (String[] f : FILTERS) {
                int chipW = Math.max(36, textRenderer.getWidth(f[1]) + 10);
                if (x >= chipX && x <= chipX + chipW) {
                    filter = f[0];
                    scroll = 0;
                    return true;
                }
                chipX += chipW + 4;
            }
        }

        // Cosmetic item rows
        List<JsonObject> items = filteredItems();
        int rowY = 114;
        int visible = Math.max(1, (height - 154) / 36);
        for (int i = scroll; i < Math.min(items.size(), scroll + visible); i++) {
            JsonObject item = items.get(i);
            if (y >= rowY && y <= rowY + 32) {
                String id = string(item, "id");
                if (x >= right - 100 && x <= right - 78) {
                    toggleFavorite(id);
                    return true;
                }
                if (x >= right - 74 && x <= right - 18 && manager.isOwnedOrFree(item)) {
                    toggleEquip(item);
                    return true;
                }
            }
            rowY += 36;
        }
        return false;
    }

    private void toggleEquip(JsonObject item) {
        String id = string(item, "id");
        String slot = string(item, "slot");
        if (id.isBlank() || slot.isBlank()) return;
        boolean unequipping = manager.isEquipped(item);
        String nextId = unequipping ? "" : id;

        if (unequipping) manager.equipped.remove(slot);
        else manager.equipped.put(slot, id);
        manager.saveLocalManifest(session.portalUri().toString());
        notice = (unequipping ? "Unequipped " : "Equipped ") + string(item, "name", id) + " (syncing...)";
        error = "";

        cosmeticsApi.equip(slot, unequipping ? null : nextId).whenComplete((ignored, failure) -> {
            if (client == null) return;
            client.execute(() -> {
                if (failure != null) {
                    error = "Portal sync failed (local manifest updated): " + messageOf(failure);
                } else {
                    notice = (unequipping ? "Unequipped " : "Equipped ") + string(item, "name", id) + "!";
                    error = "";
                }
            });
        });
    }

    private void toggleFavorite(String id) {
        if (id.isBlank()) return;
        boolean added = manager.favorites.contains(id) ? !manager.favorites.remove(id) : manager.favorites.add(id);
        cosmeticsApi.toggleFavorite(id).whenComplete((ignored, failure) -> {
            if (client == null) return;
            client.execute(() -> {
                if (failure != null) {
                    if (added) manager.favorites.remove(id);
                    else manager.favorites.add(id);
                    error = messageOf(failure);
                } else {
                    error = "";
                    notice = added ? "Added to favorites." : "Removed from favorites.";
                }
            });
        });
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if ("cosmetics".equals(mode)) {
            int maxScroll = Math.max(0, filteredItems().size() - Math.max(1, (height - 154) / 36));
            scroll = Math.max(0, Math.min(maxScroll, scroll + (verticalAmount < 0 ? 1 : -1)));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (AbyssEssentialsClient.matchesOpenCosmetics(keyCode, scanCode)) {
            close();
            return true;
        }
        if (AbyssEssentialsClient.matchesOpenWorldHost(keyCode, scanCode) && client != null) {
            client.setScreen(new WorldHostingScreen(session));
            return true;
        }
        if (AbyssEssentialsClient.matchesJoinWorldInvite(keyCode, scanCode) && client != null) {
            AbyssEssentialsClient.joinLatestWorldInvite(client);
            return true;
        }
        String tab = AbyssEssentialsClient.matchedTab(keyCode, scanCode);
        if (tab != null && client != null) {
            client.setScreen(new AbyssFriendsScreen(session, tab));
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private List<JsonObject> filteredItems() {
        List<JsonObject> list = new ArrayList<>();
        for (JsonObject item : manager.catalog) {
            if (CosmeticsManager.matchesCategory(item, filter, manager.favorites)) list.add(item);
        }
        return list;
    }

    private String modeButtonLabel() {
        return "cosmetics".equals(mode) ? "Show Emotes" : "Cosmetics";
    }

    private void drawPill(DrawContext context, int x, int y, int w, int h, int bg, int border, String label, int textColor) {
        AbyssUiHelper.drawPill(context, textRenderer, x, y, w, h, bg, border, label, textColor);
    }

    private static String string(JsonObject obj, String key) { return string(obj, key, ""); }

    private static String string(JsonObject obj, String key, String fallback) {
        try {
            return obj != null && obj.has(key) && !obj.get(key).isJsonNull()
                    ? PlainText.sanitize(obj.get(key).getAsString().trim()) : fallback;
        }
        catch (RuntimeException ignored) { return fallback; }
    }

    private static String trim(String value, int max) {
        String safe = PlainText.sanitize(value);
        return safe.length() <= max ? safe : safe.substring(0, Math.max(1, max - 1)) + "…";
    }

    private static String messageOf(Throwable failure) {
        Throwable item = failure;
        while (item.getCause() != null) item = item.getCause();
        return item.getMessage() == null ? "Portal request failed." : item.getMessage();
    }
}
