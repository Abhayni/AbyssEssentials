package com.abysslauncher.essentials.ui;

import com.abysslauncher.essentials.AbyssEssentialsClient;
import com.abysslauncher.essentials.api.LauncherApi;
import com.abysslauncher.essentials.api.PortalApi;
import com.abysslauncher.essentials.auth.PortalSession;
import com.abysslauncher.essentials.config.EssentialsConfig;
import com.abysslauncher.essentials.cosmetics.CosmeticsApi;
import com.abysslauncher.essentials.cosmetics.CosmeticsManager;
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
        addDrawableChild(ButtonWidget.builder(Text.literal("Friends"), b -> {
            if (client != null) client.setScreen(new AbyssFriendsScreen(session, "friends"));
        }).dimensions(center - 156, 34, 62, 20).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("World"), b -> {
            if (client != null) client.setScreen(new WorldHostingScreen(session));
        }).dimensions(center - 88, 34, 54, 20).build());

        modeToggleButton = ButtonWidget.builder(Text.literal(modeButtonLabel()), b -> {
            mode = "cosmetics".equals(mode) ? "emotes" : "cosmetics";
            scroll = 0;
            b.setMessage(Text.literal(modeButtonLabel()));
        }).dimensions(center - 28, 34, 82, 20).build();
        addDrawableChild(modeToggleButton);

        addDrawableChild(ButtonWidget.builder(Text.literal("Refresh"), b -> refresh(true))
                .dimensions(center + 60, 34, 54, 20).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("Close"), b -> close())
                .dimensions(center + 120, 34, 42, 20).build());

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
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        renderBackground(context, mouseX, mouseY, delta);
        context.fill(0, 0, width, height, 0xE90B090A);
        int left = Math.max(10, width / 2 - 190);
        int right = Math.min(width - 10, width / 2 + 190);
        context.fill(left, 8, right, height - 8, 0xF3151112);
        context.fill(left, 8, right, 11, 0xFFA855F7);
        context.drawCenteredTextWithShadow(textRenderer, "Abyss Cosmetics & Emotes", width / 2, 16, 0xFFD8B4FE);
        context.drawCenteredTextWithShadow(textRenderer, "Portal Sync  •  100% Free Quick Emotes", width / 2, 24, 0xFFB8A7A0);

        // Wardrobe detection status strip
        boolean wardrobeLoaded = CosmeticsManager.isWardrobeModLoaded();
        context.fill(left + 12, 62, right - 12, 82, 0xFF211A1B);
        context.fill(left + 12, 62, left + 15, 82, wardrobeLoaded ? 0xFF34D399 : 0xFFF59E0B);
        String statusText = wardrobeLoaded
                ? "3D Wardrobe Sync ACTIVE • " + manager.equipped.size() + " equipped"
                : "Manifest saved • Install Abyss Wardrobe for 3D render";
        context.drawTextWithShadow(textRenderer, trim(statusText, 48), left + 22, 68, wardrobeLoaded ? 0xFF86EFAC : 0xFFFDE68A);

        if ("emotes".equals(mode)) {
            renderEmotes(context, left, right);
        } else {
            renderCosmetics(context, left, right);
        }

        if (!notice.isBlank()) context.drawCenteredTextWithShadow(textRenderer, trim(notice, 62), width / 2, height - 30, 0xFF78E6A2);
        if (!error.isBlank()) context.drawCenteredTextWithShadow(textRenderer, trim(error, 62), width / 2, height - 19, 0xFFFF8D7D);
        super.render(context, mouseX, mouseY, delta);
    }

    private void renderCosmetics(DrawContext context, int left, int right) {
        // Filter chips row
        int chipX = left + 12;
        int chipY = 90;
        for (String[] f : FILTERS) {
            int chipW = Math.max(36, textRenderer.getWidth(f[1]) + 10);
            boolean active = f[0].equals(filter);
            drawPill(context, chipX, chipY, chipW, 16,
                    active ? 0xFF3B1F4A : 0xFF1D1718,
                    active ? 0xFFA855F7 : 0xFF574A4C,
                    f[1],
                    active ? 0xFFE9D5FF : 0xFFB9AAA4);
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

            context.fill(left + 12, y, right - 12, y + 32, isEq ? 0xFF2B1C33 : 0xFF211A1B);
            context.fill(left + 12, y, left + 15, y + 32, rarityCol);

            // 3-color preview swatch bar
            context.fill(left + 21, y + 6, left + 27, y + 26, CosmeticsManager.parseHexColor(item, 0, 0xFF1F1617));
            context.fill(left + 27, y + 6, left + 33, y + 26, CosmeticsManager.parseHexColor(item, 1, rarityCol));
            context.fill(left + 33, y + 6, left + 39, y + 26, CosmeticsManager.parseHexColor(item, 2, 0xFFFFF4EF));

            context.drawTextWithShadow(textRenderer, trim(name, 26), left + 45, y + 6, isEq ? 0xFFE9D5FF : 0xFFFFF4EF);
            String sub = rarity.toUpperCase(Locale.ROOT) + " • " + slot + (isEq ? " • EQUIPPED" : "");
            context.drawTextWithShadow(textRenderer, trim(sub, 34), left + 45, y + 18, isEq ? 0xFF86EFAC : 0xFFB9AAA4);

            // Favorite star pill
            drawPill(context, right - 100, y + 8, 22, 16,
                    isFav ? 0xFF42310C : 0xFF1D1718,
                    isFav ? 0xFFFBBF24 : 0xFF574A4C,
                    isFav ? "★" : "☆",
                    isFav ? 0xFFFDE68A : 0xFF94A3B8);

            // Equip / Unequip / Locked pill
            if (ownedOrFree) {
                drawPill(context, right - 74, y + 8, 56, 16,
                        isEq ? 0xFF4C1D1D : 0xFF12382D,
                        isEq ? 0xFFF87171 : 0xFF34D399,
                        isEq ? "Unequip" : "Equip",
                        isEq ? 0xFFFECACA : 0xFF86EFAC);
            } else {
                drawPill(context, right - 74, y + 8, 56, 16, 0xFF1E1A1B, 0xFF574A4C, "Locked", 0xFF94A3B8);
            }
            y += 36;
        }
        if (items.isEmpty()) {
            context.drawCenteredTextWithShadow(textRenderer,
                    loading ? "Loading cosmetics..." : "No cosmetics match this filter.", width / 2, height / 2, 0xFFA3948E);
        }
    }

    private void renderEmotes(DrawContext context, int left, int right) {
        String activeQuick = EssentialsConfig.get().quickEmoteId;
        context.drawCenteredTextWithShadow(textRenderer, "Click Play to trigger particle burst & set Quick Emote", width / 2, 92, 0xFFC5B5AE);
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
            context.fill(x, y, x + cardW, y + 40, active ? 0xFF281A33 : 0xFF211A1B);
            context.fill(x, y, x + 3, y + 40, emote.accentColor());
            context.drawTextWithShadow(textRenderer, trim(emote.name(), 18), x + 10, y + 8, 0xFFFFF4EF);
            context.drawTextWithShadow(textRenderer, active ? "Quick Emote [ACTIVE]" : "Ready to play", x + 10, y + 22, active ? 0xFF86EFAC : 0xFFB9AAA4);
            drawPill(context, x + cardW - 48, y + 12, 40, 16, 0xFF12382D, 0xFF34D399, "Play", 0xFF86EFAC);
        }
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (super.mouseClicked(x, y, button)) return true;
        int left = Math.max(10, width / 2 - 190);
        int right = Math.min(width - 10, width / 2 + 190);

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
        context.fill(x, y, x + w, y + h, bg);
        context.fill(x, y, x + w, y + 1, border);
        context.fill(x, y + h - 1, x + w, y + h, border);
        context.fill(x, y, x + 1, y + h, border);
        context.fill(x + w - 1, y, x + w, y + h, border);
        context.drawTextWithShadow(textRenderer, label, x + (w - textRenderer.getWidth(label)) / 2, y + (h - 8) / 2, textColor);
    }

    private static String string(JsonObject obj, String key) { return string(obj, key, ""); }

    private static String string(JsonObject obj, String key, String fallback) {
        try { return obj != null && obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsString().trim() : fallback; }
        catch (RuntimeException ignored) { return fallback; }
    }

    private static String trim(String value, int max) {
        return value.length() <= max ? value : value.substring(0, Math.max(1, max - 1)) + "…";
    }

    private static String messageOf(Throwable failure) {
        Throwable item = failure;
        while (item.getCause() != null) item = item.getCause();
        return item.getMessage() == null ? "Portal request failed." : item.getMessage();
    }
}
