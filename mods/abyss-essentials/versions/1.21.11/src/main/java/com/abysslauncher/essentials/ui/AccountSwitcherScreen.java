package com.abysslauncher.essentials.ui;

import com.abysslauncher.essentials.AbyssEssentialsClient;
import com.abysslauncher.essentials.accounts.AccountStore;
import com.abysslauncher.essentials.auth.PortalSession;
import com.abysslauncher.essentials.mixin.MinecraftClientAccessor;
import com.google.gson.JsonObject;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.session.Session;
import net.minecraft.text.Text;

/**
 * Phase 6 Obsidian-themed In-Game Account Switcher.
 *
 * Security & honesty rules:
 * - Never stores Microsoft passwords, OAuth refresh tokens, or access tokens on disk.
 * - Remembers the original boot-time Session in memory only so players can restore their
 *   Microsoft/launcher session in 1 click without restarting Minecraft.
 * - Supports safe local/offline profile switching while disconnected from worlds.
 * - Reminds players honestly that Microsoft OAuth logins are managed via Abyss Launcher.
 */
public final class AccountSwitcherScreen extends Screen {
    private static final Path STORE_FILE = FabricLoader.getInstance()
            .getConfigDir().resolve("abyss-essentials-accounts.json");
    private static volatile Session ORIGINAL_BOOT_SESSION;

    private final Screen parent;
    private List<AccountStore.AccountEntry> profiles = new ArrayList<>();
    private TextFieldWidget usernameField;
    private int scroll;
    private String confirmDelete = "";
    private String notice = "";
    private String error = "";

    public AccountSwitcherScreen(Screen parent) {
        super(Text.literal("Abyss Account Switcher"));
        this.parent = parent;
    }

    /** Captures the initial launcher-provided session once in memory (never written to disk). */
    public static void captureInitialSession(Session session) {
        if (ORIGINAL_BOOT_SESSION == null && session != null) {
            ORIGINAL_BOOT_SESSION = session;
        }
    }

    @Override
    protected void init() {
        if (client != null) {
            captureInitialSession(client.getSession());
        }
        profiles = AccountStore.load(STORE_FILE);
        int center = width / 2;

        usernameField = new TextFieldWidget(textRenderer, Math.max(18, center - 166), 146, 206, 18,
                Text.literal("Local username"));
        usernameField.setMaxLength(AccountStore.MAX_USERNAME_LEN);
        usernameField.setPlaceholder(Text.literal("Offline / local username (3–16 chars)"));
        addDrawableChild(usernameField);

        addDrawableChild(ButtonWidget.builder(Text.literal("Add"), b -> addProfile())
                .dimensions(center + 44, 146, 52, 18).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("Close"), b -> close())
                .dimensions(center + 102, 146, 62, 18).build());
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
        // Rendered once via super.renderBackground() at the start of render() so super.render() never blurs custom Abyss UI.
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.renderBackground(context, mouseX, mouseY, delta);
        context.fill(0, 0, width, height, 0x99000000);
        int left = Math.max(10, width / 2 - 190);
        int right = Math.min(width - 10, width / 2 + 190);
        context.fill(left, 8, right, height - 8, 0xF5181818);
        context.fill(left, 8, right, 11, 0xFF3BA4FF);
        context.drawCenteredTextWithShadow(textRenderer, "Account Switcher", width / 2, 16, 0xFFF2F2F2);
        context.drawCenteredTextWithShadow(textRenderer,
                "Safe local profile switcher  •  Key: [" + AbyssEssentialsClient.accountSwitcherKeyLabel() + "]",
                width / 2, 24, 0xFFA0A0A0);

        Session active = client != null ? client.getSession() : null;
        boolean inWorld = client != null && client.world != null;
        String portalHost = PortalSession.read().map(s -> s.portalUri().getHost()).orElse("");

        // 1. Current Active Minecraft Session Card
        context.fill(left + 12, 38, right - 12, 92, 0xFF232323);
        context.fill(left + 12, 38, left + 15, 92, inWorld ? 0xFFF59E0B : 0xFF3FD466);
        if (active != null) {
            UUID activeUuid = active.getUuidOrNull();
            JsonObject profileObj = new JsonObject();
            profileObj.addProperty("username", active.getUsername());
            if (activeUuid != null) profileObj.addProperty("mcUuid", activeUuid.toString());
            PlayerHeadRenderer.draw(context, textRenderer, profileObj, active.getUsername(), portalHost,
                    left + 22, 49, 26, inWorld ? 1 : 2);
            String typeBadge = "0".equals(active.getAccessToken()) ? "OFFLINE" : "ONLINE";
            int maxActiveW = (right - left) - 180;
            context.drawTextWithShadow(textRenderer,
                    AbyssUiTheme.trimToWidth(textRenderer, active.getUsername() + "  [" + typeBadge + "]", Math.max(60, maxActiveW)),
                    left + 56, 46, 0xFFF2F2F2);
            context.drawTextWithShadow(textRenderer,
                    "UUID: " + AccountStore.shortUuid(activeUuid == null ? "" : activeUuid.toString()),
                    left + 56, 59, 0xFF3BA4FF);
            context.drawTextWithShadow(textRenderer,
                    AbyssUiTheme.trimToWidth(textRenderer, inWorld ? "Leave world before switching." : "Ready to switch safely.", Math.max(60, maxActiveW)),
                    left + 56, 72, inWorld ? 0xFFFDE68A : 0xFF6CE889);

            if (ORIGINAL_BOOT_SESSION != null && !sameSession(active, ORIGINAL_BOOT_SESSION)) {
                drawPill(context, right - 114, 57, 94, 18, 0xFF1E8E46, 0xFF3FD466, "Restore Main", 0xFF6CE889);
            }
        }

        // 2. Abyss Portal Identity Strip (honest OAuth notice)
        context.fill(left + 12, 98, right - 12, 134, 0xFF1E1E1E);
        context.fill(left + 12, 98, left + 15, 134, portalHost.isBlank() ? 0xFF4A4A4A : 0xFF3BA4FF);
        context.drawTextWithShadow(textRenderer,
                AbyssUiTheme.trimToWidth(textRenderer,
                        portalHost.isBlank() ? "Abyss Portal: Not signed in" : "Abyss Portal: " + portalHost,
                        (right - left) - 42),
                left + 22, 105, portalHost.isBlank() ? 0xFFA0A0A0 : 0xFFF2F2F2);
        context.drawTextWithShadow(textRenderer,
                AbyssUiTheme.trimToWidth(textRenderer, "Microsoft OAuth runs in Abyss Launcher — no passwords stored.", (right - left) - 42),
                left + 22, 118, 0xFF7D7D7D);

        // 3. Saved Local / Offline Profiles List
        int listTop = 176;
        int maxRows = Math.max(0, (height - 46 - listTop) / 36);
        if (profiles.isEmpty()) {
            context.drawCenteredTextWithShadow(textRenderer,
                    AbyssUiTheme.trimToWidth(textRenderer, "No saved offline profiles yet.", (right - left) - 36),
                    width / 2, listTop + 14, 0xFF8C8C8C);
        } else {
            int y = listTop;
            int maxRowW = Math.max(60, (right - left) - 160);
            for (int i = scroll; i < Math.min(profiles.size(), scroll + maxRows); i++) {
                AccountStore.AccountEntry entry = profiles.get(i);
                boolean isCurrent = active != null
                        && active.getUsername().equalsIgnoreCase(entry.username())
                        && "0".equals(active.getAccessToken());
                context.fill(left + 12, y, right - 12, y + 32, 0xFF232323);
                context.fill(left + 12, y, left + 15, y + 32, isCurrent ? 0xFF3FD466 : 0xFF3BA4FF);

                JsonObject rowObj = new JsonObject();
                rowObj.addProperty("username", entry.username());
                rowObj.addProperty("mcUuid", entry.uuid());
                PlayerHeadRenderer.draw(context, textRenderer, rowObj, entry.username(), portalHost,
                        left + 20, y + 6, 20, isCurrent ? 2 : 0);
                context.drawTextWithShadow(textRenderer,
                        AbyssUiTheme.trimToWidth(textRenderer, entry.username() + "  [OFFLINE]", maxRowW), left + 47, y + 5, 0xFFF2F2F2);
                context.drawTextWithShadow(textRenderer,
                        AbyssUiTheme.trimToWidth(textRenderer, AccountStore.shortUuid(entry.uuid()) + " • " + AccountStore.formatLastUsed(entry.lastUsedMs()), maxRowW),
                        left + 47, y + 17, 0xFFA0A0A0);

                if (isCurrent) {
                    drawPill(context, right - 102, y + 8, 56, 16, 0xFF1E8E46, 0xFF3FD466, "Active", 0xFF6CE889);
                } else {
                    drawPill(context, right - 102, y + 8, 56, 16, 0xFF2E2E2E, 0xFF3BA4FF, "Switch", 0xFFFFFFFF);
                }
                boolean confirming = entry.username().equalsIgnoreCase(confirmDelete);
                drawPill(context, right - 42, y + 8, 26, 16,
                        confirming ? 0xFF4C1D1D : 0xFF2E2E2E,
                        confirming ? 0xFFD12F2F : 0xFF4A4A4A,
                        confirming ? "Ok?" : "×",
                        confirming ? 0xFFFECACA : 0xFFFFA97A);
                y += 36;
            }
        }

        if (!notice.isBlank()) {
            context.drawCenteredTextWithShadow(textRenderer, trim(notice, 64), width / 2, height - 28, 0xFF3FD466);
        } else if (!error.isBlank()) {
            context.drawCenteredTextWithShadow(textRenderer, trim(error, 64), width / 2, height - 28, 0xFFFF8D7D);
        } else {
            context.drawCenteredTextWithShadow(textRenderer,
                    "100% free • Saved metadata only (config/abyss-essentials-accounts.json)",
                    width / 2, height - 28, 0xFF7D7D7D);
        }
        super.render(context, mouseX, mouseY, delta);
    }

    @Override public boolean mouseClicked(net.minecraft.client.gui.Click click, boolean doubled) { return mouseClicked(click.x(), click.y(), click.button()); }
    public boolean mouseClicked(double x, double y, int button) {
        if (super.mouseClicked(new net.minecraft.client.gui.Click(x, y, new net.minecraft.client.input.MouseInput(button, 0)), false)) return true;
        int left = Math.max(10, width / 2 - 190);
        int right = Math.min(width - 10, width / 2 + 190);

        // Restore main boot-time session pill
        Session active = client != null ? client.getSession() : null;
        if (active != null && ORIGINAL_BOOT_SESSION != null && !sameSession(active, ORIGINAL_BOOT_SESSION)
                && y >= 57 && y <= 75 && x >= right - 114 && x <= right - 20) {
            if (client.world != null) {
                error = "Disconnect from the current world before switching accounts.";
                notice = "";
                return true;
            }
            ((MinecraftClientAccessor) client).abyssEssentials$setSession(ORIGINAL_BOOT_SESSION);
            error = "";
            notice = "Restored launcher session: " + ORIGINAL_BOOT_SESSION.getUsername();
            return true;
        }

        // Saved profile row clicks
        int listTop = 176;
        int maxRows = Math.max(0, (height - 46 - listTop) / 36);
        int rowY = listTop;
        for (int i = scroll; i < Math.min(profiles.size(), scroll + maxRows); i++) {
            AccountStore.AccountEntry entry = profiles.get(i);
            if (y >= rowY + 8 && y <= rowY + 24) {
                if (x >= right - 102 && x <= right - 46) {
                    switchToOffline(entry);
                    return true;
                }
                if (x >= right - 42 && x <= right - 16) {
                    if (entry.username().equalsIgnoreCase(confirmDelete)) {
                        confirmDelete = "";
                        AccountStore.removeByUsername(profiles, entry.username());
                        AccountStore.save(STORE_FILE, profiles);
                        error = "";
                        notice = "Removed profile " + entry.username() + ".";
                    } else {
                        confirmDelete = entry.username();
                        error = "";
                        notice = "Click Ok? to remove " + entry.username() + ".";
                    }
                    return true;
                }
            }
            rowY += 36;
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        int listTop = 176;
        int maxRows = Math.max(1, (height - 46 - listTop) / 36);
        int maxScroll = Math.max(0, profiles.size() - maxRows);
        if (verticalAmount < 0 && scroll < maxScroll) {
            scroll++;
            return true;
        }
        if (verticalAmount > 0 && scroll > 0) {
            scroll--;
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override public boolean keyPressed(net.minecraft.client.input.KeyInput keyInput) { return keyPressed(keyInput.key(), keyInput.scancode(), keyInput.modifiers()); }
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        boolean typing = usernameField != null && usernameField.isFocused();
        if (!typing && AbyssEssentialsClient.matchesOpenAccountSwitcher(keyCode, scanCode)) {
            close();
            return true;
        }
        return super.keyPressed(new net.minecraft.client.input.KeyInput(keyCode, scanCode, modifiers));
    }

    private void addProfile() {
        String raw = usernameField != null ? usernameField.getText() : "";
        var res = AccountStore.addOffline(profiles, raw, System.currentTimeMillis());
        if (!res.ok()) {
            error = res.error();
            notice = "";
            return;
        }
        AccountStore.save(STORE_FILE, profiles);
        if (usernameField != null) usernameField.setText("");
        error = "";
        notice = "Added offline profile " + res.entry().username() + ".";
    }

    private void switchToOffline(AccountStore.AccountEntry entry) {
        if (client == null) return;
        if (client.world != null) {
            error = "Disconnect from the current world before switching accounts.";
            notice = "";
            return;
        }
        UUID uuid = AccountStore.parseOrOfflineUuid(entry.uuid(), entry.username());
        Session next = new Session(entry.username(), uuid, "0", Optional.empty(), Optional.empty());
        ((MinecraftClientAccessor) client).abyssEssentials$setSession(next);
        AccountStore.markUsed(profiles, entry.username(), System.currentTimeMillis());
        AccountStore.save(STORE_FILE, profiles);
        confirmDelete = "";
        error = "";
        notice = "Switched to " + entry.username() + " (OFFLINE).";
    }

    private static boolean sameSession(Session a, Session b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        return a.getUsername().equalsIgnoreCase(b.getUsername()) && java.util.Objects.equals("0".equals(a.getAccessToken()), "0".equals(b.getAccessToken()));
    }

    

    private void drawPill(DrawContext context, int x, int y, int w, int h, int bg, int border, String label, int textColor) {
        context.fill(x, y, x + w, y + h, bg);
        context.fill(x, y, x + w, y + 1, border);
        context.fill(x, y + h - 1, x + w, y + h, border);
        context.fill(x, y, x + 1, y + h, border);
        context.fill(x + w - 1, y, x + w, y + h, border);
        context.drawTextWithShadow(textRenderer, label, x + (w - textRenderer.getWidth(label)) / 2, y + (h - 8) / 2, textColor);
    }

    private static String trim(String value, int max) {
        return value.length() <= max ? value : value.substring(0, Math.max(1, max - 1)) + "…";
    }
}
