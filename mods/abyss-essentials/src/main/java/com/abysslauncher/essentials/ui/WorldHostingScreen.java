package com.abysslauncher.essentials.ui;

import com.abysslauncher.essentials.AbyssEssentialsClient;
import com.abysslauncher.essentials.api.LauncherApi;
import com.abysslauncher.essentials.api.PortalApi;
import com.abysslauncher.essentials.auth.PortalSession;
import com.abysslauncher.essentials.chat.ChatApi;
import com.abysslauncher.essentials.config.EssentialsConfig;
import com.abysslauncher.essentials.connection.AbyssConnectionManager;
import com.abysslauncher.essentials.connection.ConnectionProvider;
import com.abysslauncher.essentials.connection.ConnectionSessionManager;
import com.abysslauncher.essentials.net.AddressValidator;
import com.abysslauncher.essentials.net.ServerJoinHelper;
import com.abysslauncher.essentials.notify.NotificationService;
import com.abysslauncher.essentials.p2p.ConnectionDiagnostics;
import com.abysslauncher.essentials.p2p.P2PConnectionManager;
import com.abysslauncher.essentials.world.WorldHostingApi;
import com.abysslauncher.essentials.world.WorldHostingHelper;
import com.abysslauncher.essentials.world.WorldHostingState;
import com.abysslauncher.essentials.world.WorldInviteInbox;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.text.Text;
import net.minecraft.util.Util;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;

/**
 * Exact Reference Photo 2 matte-charcoal World Hosting & Friends' Worlds modal:
 * - Standing live 3D player character on the left + [Wardrobe] icon button directly underneath
 * - Slim icon-only vertical rail on the right (Signal, Social, Wardrobe, Pictures, Settings)
 * - Centered matte modal:
 *     Header: <World Name>  [Folder] [X]
 *     Left Sidebar: Members | General | Game Rules | Connection  + Status / Host / Version
 *     Right Content: Crisp dark row cards with input boxes, dropdowns (◇), sliding ON/OFF toggles
 * Preserves ALL P2P-first, Free Tunnel + DM, Relay, Pause, Kick, Invite & Revoke logic.
 */
public final class WorldHostingScreen extends Screen {
    private static final String[] TABS = {"Members", "General", "Game Rules", "Connection"};
    private static final GameMode[] MODES = {GameMode.SURVIVAL, GameMode.CREATIVE, GameMode.ADVENTURE, GameMode.SPECTATOR};
    private static final Difficulty[] DIFFS = {Difficulty.PEACEFUL, Difficulty.EASY, Difficulty.NORMAL, Difficulty.HARD};

    private final PortalSession session;
    private final Screen parent;
    private final PortalApi api;
    private final LauncherApi launcherApi;
    private final ChatApi chatApi;
    private final WorldHostingApi worldApi;
    private final WorldHostingState worldState = new WorldHostingState();

    private JsonObject snapshot = new JsonObject();
    private String activeTab = "General";
    private int modeIndex;
    private boolean allowCheats;
    private WorldInviteInbox.PermissionScope permission;
    private String notice = "";
    private String error = "";
    private String confirmAction = "";
    private boolean requestPending;
    private volatile boolean relayConnecting;

    private TextFieldWidget worldNameField;
    private TextFieldWidget shareAddrField;

    public WorldHostingScreen(PortalSession session) {
        this(session, "invites", null);
    }

    public WorldHostingScreen(PortalSession session, String initialBottomMode, Screen parent) {
        super(Text.literal("Abyss World Hosting"));
        this.session = session;
        this.parent = parent;
        this.api = new PortalApi(session);
        this.launcherApi = new LauncherApi(api);
        this.chatApi = new ChatApi(api);
        this.worldApi = new WorldHostingApi(api);
        this.permission = WorldInviteInbox.PermissionScope.fromApiValue(EssentialsConfig.get().worldPermission);
        if ("invites".equals(initialBottomMode) || "guests".equals(initialBottomMode)) {
            this.activeTab = "Members";
        } else if ("dm".equals(initialBottomMode)) {
            this.activeTab = "Connection";
        } else {
            this.activeTab = "General";
        }
    }

    @Override
    protected void init() {
        WorldHostingHelper.LocalWorldSnapshot local = WorldHostingHelper.inspect(client);
        if (local.inSingleplayer()) {
            for (int i = 0; i < MODES.length; i++) {
                if (MODES[i] == local.gameMode()) modeIndex = i;
            }
        } else if (!"Members".equals(activeTab) && !"Connection".equals(activeTab)) {
            activeTab = "Members";
        }

        int modalW = Math.min(340, width - 84);
        int modalH = Math.min(height - 24, 226);
        int mx = (width - modalW) / 2;
        int my = (height - modalH) / 2;
        int sideW = 88;
        int cx = mx + sideW + 10;
        int cw = modalW - sideW - 20;

        // Header Folder & Close buttons (exact Photo 2)
        addDrawableChild(AbyssButton.icon(mx + modalW - 44, my + 6, 16, AbyssUiTheme.Icon.FOLDER, b -> {
            if (client != null) Util.getOperatingSystem().open(client.runDirectory.toPath().resolve("saves"));
        }));
        addDrawableChild(AbyssButton.icon(mx + modalW - 24, my + 6, 16, AbyssUiTheme.Icon.CLOSE, b -> close()));

        // Left Wardrobe square button beneath player preview (exact Photo 2)
        int charX = Math.max(40, mx / 2);
        addDrawableChild(AbyssButton.icon(charX - 10, my + modalH - 28, 20, AbyssUiTheme.Icon.WARDROBE,
                b -> { if (client != null) AbyssEssentialsClient.openCosmeticsFromMenu(client, this); }));

        // Right slim icon-only rail (exact Photo 2)
        int rx = width - 28;
        int ry = Math.max(36, height / 2 - 58);
        addDrawableChild(AbyssButton.icon(rx, ry, 20, AbyssUiTheme.Icon.SIGNAL, b -> activeTab = "Connection"));
        addDrawableChild(AbyssButton.icon(rx, ry + 24, 20, AbyssUiTheme.Icon.SOCIAL,
                b -> { if (client != null) AbyssEssentialsClient.openSocialFromMenu(client, this, "friends"); }));
        addDrawableChild(AbyssButton.icon(rx, ry + 48, 20, AbyssUiTheme.Icon.WARDROBE,
                b -> { if (client != null) AbyssEssentialsClient.openCosmeticsFromMenu(client, this); }));
        addDrawableChild(AbyssButton.icon(rx, ry + 72, 20, AbyssUiTheme.Icon.PICTURES,
                b -> { if (client != null) AbyssEssentialsClient.openScreenshots(client); }));
        addDrawableChild(AbyssButton.icon(rx, ry + 96, 20, AbyssUiTheme.Icon.SETTINGS,
                b -> { if (client != null) AbyssEssentialsClient.openSettings(client, this); }));

        // Editable World Name input (shown in General tab)
        worldNameField = new TextFieldWidget(textRenderer, cx + cw - 96, my + 40, 88, 16, Text.literal("World name"));
        worldNameField.setDrawsBackground(false);
        worldNameField.setMaxLength(48);
        worldNameField.setText(local.inSingleplayer() ? local.worldName() : "Friend World");
        addDrawableChild(worldNameField);

        // Tunnel address input (shown in Connection tab)
        shareAddrField = new TextFieldWidget(textRenderer, cx + 6, my + 114, cw - 12, 16, Text.literal("Tunnel address"));
        shareAddrField.setDrawsBackground(false);
        shareAddrField.setMaxLength(AddressValidator.MAX_ADDRESS_LENGTH);
        shareAddrField.setPlaceholder(Text.literal("Playit / Tailscale / ZeroTier / LAN IP:port"));
        String saved = EssentialsConfig.get().savedTunnelAddress;
        if (saved != null && !saved.isBlank()) shareAddrField.setText(saved);
        addDrawableChild(shareAddrField);

        syncVisibility();
        refreshFriends();
        refreshRelay(false);
    }

    private void syncVisibility() {
        if (worldNameField != null) worldNameField.visible = "General".equals(activeTab);
        if (shareAddrField != null) shareAddrField.visible = "Connection".equals(activeTab);
    }

    @Override
    public void close() {
        saveTunnelAddressIfValid(false);
        if (parent != null && client != null) {
            client.setScreen(parent);
            return;
        }
        super.close();
    }

    private void refreshFriends() {
        launcherApi.bootstrap().whenComplete((data, failure) -> {
            if (client == null) return;
            client.execute(() -> {
                if (failure != null) {
                    if (PortalApi.isAuthFailure(failure)) error = "Session expired — sign in again.";
                    return;
                }
                if (data != null && data.isJsonObject()) {
                    snapshot = data.getAsJsonObject();
                    worldState.updateFromBootstrapIfPresent(snapshot);
                    NotificationService.observeSnapshot(snapshot);
                }
            });
        });
    }

    private void refreshRelay(boolean force) {
        if (requestPending) return;
        if (!force && worldState.backendStatus == WorldHostingState.BackendStatus.UNAVAILABLE) return;
        requestPending = true;
        worldApi.getStatus().whenComplete((data, failure) -> {
            if (client == null) return;
            client.execute(() -> {
                requestPending = false;
                if (failure != null) {
                    if (WorldHostingApi.isEndpointMissing(failure)) {
                        worldState.markUnavailable();
                        error = "";
                    } else {
                        error = messageOf(failure);
                    }
                } else if (data != null && data.isJsonObject()) {
                    worldState.updateFromResponse(data.getAsJsonObject());
                    if (worldState.hasActiveSession()) {
                        WorldHostingHelper.trackActiveRelaySession(worldState.sessionId);
                    }
                    error = "";
                }
            });
        });
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        // Rendered once in render() to prevent MC 1.21.4 double-blur.
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.renderBackground(ctx, mouseX, mouseY, delta);
        ctx.fill(0, 0, width, height, AbyssUiTheme.DIM_OVERLAY);
        syncVisibility();

        int modalW = Math.min(340, width - 84);
        int modalH = Math.min(height - 24, 226);
        int mx = (width - modalW) / 2;
        int my = (height - modalH) / 2;
        int sideW = 88;
        int cx = mx + sideW + 10;
        int cw = modalW - sideW - 20;

        WorldHostingHelper.LocalWorldSnapshot local = WorldHostingHelper.inspect(client);

        // Live 3D player character on the left (exact Photo 2!)
        int charX = Math.max(40, mx / 2);
        AbyssUiTheme.drawCharacterPreview(ctx, client, charX, my + modalH - 36, Math.max(22, Math.min(32, height / 8)), mouseX, mouseY);

        AbyssUiTheme.drawPanel(ctx, mx, my, modalW, modalH);

        // Header bar
        ctx.fill(mx + 1, my + 1, mx + modalW - 1, my + 27, AbyssUiTheme.HEADER_BG);
        ctx.fill(mx + 1, my + 27, mx + modalW - 1, my + 28, AbyssUiTheme.DIVIDER);
        String title = local.inSingleplayer() ? local.worldName() : "Friend Worlds";
        ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, title, modalW - 64),
                mx + 10, my + 10, AbyssUiTheme.TEXT);

        // Left sidebar
        ctx.fill(mx + 1, my + 28, mx + sideW, my + modalH - 1, AbyssUiTheme.SIDEBAR_BG);
        ctx.fill(mx + sideW, my + 28, mx + sideW + 1, my + modalH - 1, AbyssUiTheme.DIVIDER);

        int ty = my + 38;
        for (String t : TABS) {
            boolean active = activeTab.equals(t);
            ctx.drawTextWithShadow(textRenderer, t, mx + 12, ty, active ? AbyssUiTheme.ACCENT_BLUE : AbyssUiTheme.TEXT_MUTED);
            ty += 16;
        }

        // Bottom sidebar metadata block (Status / Host / Version — exact Photo 2!)
        String statusText = local.lanOpen() ? (local.joinsPaused() ? "Paused" : "Online") : (worldState.hasActiveSession() ? "Online" : "Offline");
        int statusCol = "Online".equals(statusText) ? AbyssUiTheme.STATUS_GREEN
                : "Paused".equals(statusText) ? AbyssUiTheme.STATUS_AMBER : AbyssUiTheme.TEXT_DIM;
        String hostName = client != null && client.getSession() != null ? client.getSession().getUsername() : "Host";
        ctx.drawTextWithShadow(textRenderer, "Status", mx + 10, my + modalH - 72, AbyssUiTheme.TEXT_MUTED);
        ctx.drawTextWithShadow(textRenderer, statusText, mx + 10, my + modalH - 62, statusCol);
        ctx.drawTextWithShadow(textRenderer, "Host", mx + 10, my + modalH - 48, AbyssUiTheme.TEXT_MUTED);
        ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, hostName, sideW - 16),
                mx + 10, my + modalH - 38, AbyssUiTheme.TEXT);
        ctx.drawTextWithShadow(textRenderer, "Version", mx + 10, my + modalH - 24, AbyssUiTheme.TEXT_MUTED);
        ctx.drawTextWithShadow(textRenderer, "1.21.4 Fabric", mx + 10, my + modalH - 14, AbyssUiTheme.TEXT_DIM);

        // Right content pane
        if ("General".equals(activeTab)) {
            renderGeneralTab(ctx, cx, my + 36, cw, local, mouseX, mouseY);
        } else if ("Members".equals(activeTab)) {
            renderMembersTab(ctx, cx, my + 36, cw, my + modalH - 22, local, mouseX, mouseY);
        } else if ("Game Rules".equals(activeTab)) {
            renderGameRulesTab(ctx, cx, my + 36, cw);
        } else {
            renderConnectionTab(ctx, cx, my + 36, cw, local, mouseX, mouseY);
        }

        // Bottom notice/error line inside content pane
        if (!error.isBlank()) {
            ctx.drawCenteredTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, error, cw),
                    cx + cw / 2, my + modalH - 13, 0xFFFF8D7D);
        } else if (!notice.isBlank()) {
            ctx.drawCenteredTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, notice, cw),
                    cx + cw / 2, my + modalH - 13, AbyssUiTheme.STATUS_GREEN);
        }

        super.render(ctx, mouseX, mouseY, delta);
    }

    private void renderGeneralTab(DrawContext ctx, int x, int y, int w,
                                  WorldHostingHelper.LocalWorldSnapshot local, int mx, int my) {
        // Row 1: Name
        drawRowBg(ctx, x, y, w, 24);
        ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, "Name", Math.max(20, w - 108)), x + 8, y + 8, AbyssUiTheme.TEXT);
        AbyssUiTheme.drawBeveledBox(ctx, x + w - 98, y + 3, 92, 18,
                AbyssUiTheme.INPUT_BG, 0xFF363636, 0xFF0A0A0A, AbyssUiTheme.BORDER_OUTER);
        y += 26;

        // Row 2: Game Mode dropdown
        drawRowBg(ctx, x, y, w, 24);
        ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, "Game Mode", Math.max(20, w - 108)), x + 8, y + 8, AbyssUiTheme.TEXT);
        AbyssUiTheme.drawDropdown(ctx, textRenderer, x + w - 98, y + 4, 92, 16, modeLabel(),
                hit(mx, my, x + w - 98, y + 4, 92, 16));
        y += 26;

        // Row 3: Difficulty dropdown
        drawRowBg(ctx, x, y, w, 24);
        ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, "Difficulty", Math.max(20, w - 108)), x + 8, y + 8, AbyssUiTheme.TEXT);
        Difficulty diff = currentDifficulty();
        String diffLabel = diff.getName().substring(0, 1).toUpperCase() + diff.getName().substring(1);
        AbyssUiTheme.drawDropdown(ctx, textRenderer, x + w - 98, y + 4, 92, 16, diffLabel,
                hit(mx, my, x + w - 98, y + 4, 92, 16));
        y += 26;

        // Row 4: Cheats sliding toggle
        drawRowBg(ctx, x, y, w, 24);
        ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, "Cheats", Math.max(20, w - 46)), x + 8, y + 8, AbyssUiTheme.TEXT);
        AbyssUiTheme.drawToggleSwitch(ctx, x + w - 32, y + 6, allowCheats);
        y += 26;

        // Row 5: Privacy & Max Players
        drawRowBg(ctx, x, y, w, 24);
        ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, "Privacy", Math.max(20, w - 108)), x + 8, y + 8, AbyssUiTheme.TEXT);
        AbyssUiTheme.drawDropdown(ctx, textRenderer, x + w - 98, y + 4, 92, 16, permission.displayLabel,
                hit(mx, my, x + w - 98, y + 4, 92, 16));
        y += 26;

        // Primary action row
        if (!local.inSingleplayer()) {
            AbyssUiTheme.drawButton(ctx, textRenderer, x, y + 4, w, 20, "Open a Singleplayer World to Host", false, false, false);
        } else if (!local.lanOpen()) {
            boolean confirm = "open-local".equals(confirmAction);
            AbyssUiTheme.drawButton(ctx, textRenderer, x, y + 4, w, 20,
                    confirm ? "Confirm Host World?" : "Host World (P2P / LAN)",
                    hit(mx, my, x, y + 4, w, 20), !confirm, true);
        } else {
            int hw = (w - 6) / 2;
            AbyssUiTheme.drawButton(ctx, textRenderer, x, y + 4, hw, 20,
                    local.joinsPaused() ? "Resume Joins" : "Pause Joins",
                    hit(mx, my, x, y + 4, hw, 20), false, true);
            AbyssUiTheme.drawButton(ctx, textRenderer, x + hw + 6, y + 4, w - hw - 6, 20,
                    "Invite Friends",
                    hit(mx, my, x + hw + 6, y + 4, w - hw - 6, 20), true, true);
        }
    }

    private void renderMembersTab(DrawContext ctx, int x, int y, int w, int bottomY,
                                  WorldHostingHelper.LocalWorldSnapshot local, int mx, int my) {
        String portalHost = session.portalUri().getHost();
        int cap = Math.min(WorldHostingHelper.getMaxPlayers(), WorldHostingHelper.MAX_FREE_P2P_PLAYERS);
        drawRowBg(ctx, x, y, w, 24);
        ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, "Capacity: " + local.playerCount() + "/" + cap + " (P2P)", Math.max(20, w - 76)), x + 8, y + 8, AbyssUiTheme.TEXT);
        AbyssUiTheme.drawButton(ctx, textRenderer, x + w - 66, y + 4, 60, 16, "Invite +",
                hit(mx, my, x + w - 66, y + 4, 60, 16), true, true);
        y += 28;

        // Connected local guests
        List<WorldHostingHelper.ConnectedGuest> lanGuests = WorldHostingHelper.getConnectedGuests(client);
        if (!lanGuests.isEmpty()) {
            AbyssUiTheme.drawSectionHeader(ctx, textRenderer, x, w, y, "Connected");
            y += 12;
            for (var g : lanGuests) {
                if (y + 22 > bottomY) break;
                drawRowBg(ctx, x, y, w, 20);
                PlayerHeadRenderer.draw(ctx, textRenderer, null, g.name(), portalHost, x + 5, y + 4, 12, 2);
                ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, g.name(), w - 72),
                        x + 22, y + 6, AbyssUiTheme.TEXT);
                String kKey = "kick:" + g.uuid();
                AbyssUiTheme.drawButton(ctx, textRenderer, x + w - 46, y + 2, 42, 16,
                        kKey.equals(confirmAction) ? "Sure?" : "Kick",
                        hit(mx, my, x + w - 46, y + 2, 42, 16), false, true);
                y += 22;
            }
        }

        // Incoming Friend Worlds & Invites (1-click Join!)
        List<WorldInviteInbox.InviteEntry> dmInvites = WorldInviteInbox.all();
        int totalInv = dmInvites.size() + worldState.incomingInvites.size();
        AbyssUiTheme.drawSectionHeader(ctx, textRenderer, x, w, y, "Friend Worlds (" + totalInv + ")");
        y += 12;
        if (totalInv == 0 && lanGuests.isEmpty()) {
            ctx.drawCenteredTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, "No friend worlds right now.", w - 10),
                    x + w / 2, y + 18, AbyssUiTheme.TEXT_MUTED);
            return;
        }
        for (var entry : dmInvites) {
            if (y + 22 > bottomY) break;
            drawRowBg(ctx, x, y, w, 20);
            PlayerHeadRenderer.draw(ctx, textRenderer, entry.hostProfile(), entry.hostName(), portalHost, x + 5, y + 4, 12, 2);
            ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, entry.hostName() + " • " + entry.worldName(), w - 76),
                    x + 22, y + 6, AbyssUiTheme.TEXT);
            AbyssUiTheme.drawButton(ctx, textRenderer, x + w - 46, y + 2, 42, 16, "Join",
                    hit(mx, my, x + w - 46, y + 2, 42, 16), true, true);
            y += 22;
        }
        for (JsonObject inv : worldState.incomingInvites) {
            if (y + 22 > bottomY) break;
            String hostName = string(inv, "fromUsername", "Friend");
            String wName = string(inv, "worldName", "World");
            drawRowBg(ctx, x, y, w, 20);
            PlayerHeadRenderer.draw(ctx, textRenderer, inv, hostName, portalHost, x + 5, y + 4, 12, 2);
            ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, hostName + " • " + wName, w - 76),
                    x + 22, y + 6, AbyssUiTheme.TEXT);
            AbyssUiTheme.drawButton(ctx, textRenderer, x + w - 46, y + 2, 42, 16, "Join",
                    hit(mx, my, x + w - 46, y + 2, 42, 16), true, true);
            y += 22;
        }
    }

    private void renderGameRulesTab(DrawContext ctx, int x, int y, int w) {
        IntegratedServer srv = client != null ? client.getServer() : null;
        if (srv == null) {
            ctx.drawCenteredTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, "Open a singleplayer world first.", w - 10),
                    x + w / 2, y + 40, AbyssUiTheme.TEXT_MUTED);
            return;
        }
        GameRules rules = srv.getGameRules();
        drawRuleRow(ctx, x, y, w, "Keep Inventory", rules.getBoolean(GameRules.KEEP_INVENTORY)); y += 26;
        drawRuleRow(ctx, x, y, w, "Daylight Cycle", rules.getBoolean(GameRules.DO_DAYLIGHT_CYCLE)); y += 26;
        drawRuleRow(ctx, x, y, w, "Weather Cycle", rules.getBoolean(GameRules.DO_WEATHER_CYCLE)); y += 26;
        drawRuleRow(ctx, x, y, w, "Mob Griefing", rules.getBoolean(GameRules.DO_MOB_GRIEFING)); y += 26;
        drawRuleRow(ctx, x, y, w, "Immediate Respawn", rules.getBoolean(GameRules.DO_IMMEDIATE_RESPAWN));
    }

    private void drawRuleRow(DrawContext ctx, int x, int y, int w, String label, boolean on) {
        drawRowBg(ctx, x, y, w, 24);
        ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, label, Math.max(20, w - 46)), x + 8, y + 8, AbyssUiTheme.TEXT);
        AbyssUiTheme.drawToggleSwitch(ctx, x + w - 32, y + 6, on);
    }

    private void renderConnectionTab(DrawContext ctx, int x, int y, int w,
                                     WorldHostingHelper.LocalWorldSnapshot local, int mx, int my) {
        ConnectionDiagnostics.Mode p2pMode = WorldHostingHelper.guestP2pManager().diagnostics().mode();
        int p2pGuests = WorldHostingHelper.hostP2pMux().activeGuestCount();
        drawRowBg(ctx, x, y, w, 34);
        String head = p2pGuests > 0 ? "Direct P2P Active (" + (1 + p2pGuests) + "/5)"
                : worldState.hasActiveSession() ? "Direct P2P Ready (5 max)"
                : p2pMode == ConnectionDiagnostics.Mode.FAILED ? "P2P Unavailable"
                : "Direct P2P + STUN (Free $0)";
        int hCol = p2pMode == ConnectionDiagnostics.Mode.FAILED ? 0xFFFF8D7D : AbyssUiTheme.STATUS_GREEN;
        ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, head, w - 16), x + 8, y + 6, hCol);
        String sub = p2pMode == ConnectionDiagnostics.Mode.FAILED
                ? P2PConnectionManager.NO_FREE_RELAY_MESSAGE
                : local.lanOpen() ? "LAN port :" + local.lanPort() + " • Auto-revokes on exit"
                : "Host a world to enable Direct P2P or Tunnel DM.";
        ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, sub, w - 16),
                x + 8, y + 19, AbyssUiTheme.TEXT_MUTED);
        y += 40;

        // Free Tunnel + DM address box
        ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, "Free Tunnel / LAN Address (Optional):", w - 4), x + 2, y, AbyssUiTheme.TEXT_MUTED);
        y += 12;
        AbyssUiTheme.drawBeveledBox(ctx, x, y, w, 20, AbyssUiTheme.INPUT_BG, 0xFF3A3A3A, 0xFF0A0A0A, AbyssUiTheme.BORDER_OUTER);
        y += 26;

        int bw = (w - 8) / 3;
        AbyssUiTheme.drawButton(ctx, textRenderer, x, y, bw, 18, "Save",
                hit(mx, my, x, y, bw, 18), true, true);
        AbyssUiTheme.drawButton(ctx, textRenderer, x + bw + 4, y, bw, 18, "Copy Local",
                hit(mx, my, x + bw + 4, y, bw, 18), false, local.lanOpen());
        AbyssUiTheme.drawButton(ctx, textRenderer, x + (bw + 4) * 2, y, w - (bw + 4) * 2, 18,
                worldState.hasActiveSession() ? "Stop Host" : "Clear",
                hit(mx, my, x + (bw + 4) * 2, y, w - (bw + 4) * 2, 18), false, true);
        y += 26;

        if (ServerJoinHelper.canReconnect()) {
            AbyssUiTheme.drawButton(ctx, textRenderer, x, y, w, 18, AbyssUiTheme.trimToWidth(textRenderer, "Reconnect: " + ServerJoinHelper.getLastAddress(), w - 12),
                    hit(mx, my, x, y, w, 18), false, true);
        } else if (local.lanOpen()) {
            AbyssUiTheme.drawButton(ctx, textRenderer, x, y, w, 18, "Share Tunnel DM to All Friends",
                    hit(mx, my, x, y, w, 18), false, true);
        }
    }

    private void drawRowBg(DrawContext ctx, int x, int y, int w, int h) {
        AbyssUiTheme.drawBeveledBox(ctx, x, y, w, h, AbyssUiTheme.ROW_BG, 0xFF353535, 0xFF141414, AbyssUiTheme.BORDER_OUTER);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        int modalW = Math.min(340, width - 84);
        int modalH = Math.min(height - 24, 226);
        int mx = (width - modalW) / 2;
        int my = (height - modalH) / 2;
        int sideW = 88;
        int cx = mx + sideW + 10;
        int cw = modalW - sideW - 20;
        int y = my + 36;

        // Sidebar tabs
        if (mouseX >= mx + 4 && mouseX <= mx + sideW) {
            int ty = my + 34;
            for (String t : TABS) {
                if (mouseY >= ty && mouseY <= ty + 16) {
                    activeTab = t;
                    confirmAction = "";
                    syncVisibility();
                    return true;
                }
                ty += 16;
            }
        }

        WorldHostingHelper.LocalWorldSnapshot local = WorldHostingHelper.inspect(client);

        if ("General".equals(activeTab)) {
            y += 26; // skip Name field
            if (hit(mouseX, mouseY, cx + cw - 98, y + 4, 92, 16)) {
                modeIndex = (modeIndex + 1) % MODES.length;
                return true;
            }
            y += 26;
            if (hit(mouseX, mouseY, cx + cw - 98, y + 4, 92, 16) && client != null && client.getServer() != null) {
                Difficulty cur = client.getServer().getSaveProperties().getDifficulty();
                int nextIdx = 0;
                for (int i = 0; i < DIFFS.length; i++) if (DIFFS[i] == cur) nextIdx = (i + 1) % DIFFS.length;
                client.getServer().setDifficulty(DIFFS[nextIdx], true);
                return true;
            }
            y += 26;
            if (hit(mouseX, mouseY, cx + cw - 36, y, 32, 24)) {
                allowCheats = !allowCheats;
                return true;
            }
            y += 26;
            if (hit(mouseX, mouseY, cx + cw - 98, y + 4, 92, 16)) {
                permission = permission.next();
                EssentialsConfig.get().worldPermission = permission.apiValue;
                EssentialsConfig.save();
                return true;
            }
            y += 26;
            if (local.inSingleplayer() && !local.lanOpen() && hit(mouseX, mouseY, cx, y + 4, cw, 20)) {
                if ("open-local".equals(confirmAction)) {
                    confirmAction = "";
                    var res = WorldHostingHelper.openLocalWorld(client, MODES[modeIndex], allowCheats);
                    if (res.ok()) {
                        notice = "Opened :" + res.port() + " — registering P2P session...";
                        error = "";
                        startRelaySession(WorldHostingHelper.inspect(client));
                    } else {
                        error = res.error() == null ? "Failed to open world." : res.error();
                    }
                } else {
                    confirmAction = "open-local";
                    notice = "Click again to confirm hosting your world.";
                }
                return true;
            } else if (local.lanOpen()) {
                int hw = (cw - 6) / 2;
                if (hit(mouseX, mouseY, cx, y + 4, hw, 20)) {
                    boolean next = !local.joinsPaused();
                    WorldHostingHelper.setJoinsPaused(next);
                    if (worldState.hasActiveSession()) {
                        runRelayCall(worldApi.setJoinsPaused(worldState.sessionId, next),
                                next ? "New joins paused." : "New joins resumed.");
                    } else notice = next ? "New joins paused." : "New joins resumed.";
                    return true;
                }
                if (hit(mouseX, mouseY, cx + hw + 6, y + 4, cw - hw - 6, 20) && client != null) {
                    client.setScreen(new InviteFriendsModal(session, this));
                    return true;
                }
            }
        } else if ("Members".equals(activeTab)) {
            if (hit(mouseX, mouseY, cx + cw - 66, y + 4, 60, 16) && client != null) {
                client.setScreen(new InviteFriendsModal(session, this));
                return true;
            }
            y += 28;
            List<WorldHostingHelper.ConnectedGuest> lanGuests = WorldHostingHelper.getConnectedGuests(client);
            if (!lanGuests.isEmpty()) {
                y += 12;
                for (var g : lanGuests) {
                    if (hit(mouseX, mouseY, cx + cw - 46, y + 2, 42, 16)) {
                        String kKey = "kick:" + g.uuid();
                        if (kKey.equals(confirmAction)) {
                            confirmAction = "";
                            WorldHostingHelper.kickGuest(client, g.uuid(), "Removed by host.");
                            notice = "Removed " + g.name() + ".";
                        } else {
                            confirmAction = kKey;
                            notice = "Click Sure? to kick " + g.name() + ".";
                        }
                        return true;
                    }
                    y += 22;
                }
            }
            List<WorldInviteInbox.InviteEntry> dmInvites = WorldInviteInbox.all();
            y += 12;
            for (var entry : dmInvites) {
                if (hit(mouseX, mouseY, cx + cw - 46, y + 2, 42, 16) && client != null) {
                    String err = ServerJoinHelper.join(client, entry.hostName(), entry.address());
                    if (err != null) error = err;
                    return true;
                }
                y += 22;
            }
            for (JsonObject inv : worldState.incomingInvites) {
                if (hit(mouseX, mouseY, cx + cw - 46, y + 2, 42, 16) && client != null) {
                    String id = WorldHostingState.inviteId(inv);
                    String hostName = string(inv, "fromUsername", "Friend");
                    String addr = WorldHostingState.inviteJoinAddress(inv);
                    if (ServerJoinHelper.isValidAddress(addr)) {
                        String err = ServerJoinHelper.join(client, hostName, addr);
                        if (err != null) error = err;
                    } else {
                        WorldHostingHelper.joinRelayInvite(client, id, hostName,
                                msg -> notice = msg, err -> error = err);
                    }
                    return true;
                }
                y += 22;
            }
        } else if ("Game Rules".equals(activeTab) && client != null && client.getServer() != null) {
            IntegratedServer srv = client.getServer();
            GameRules rules = srv.getGameRules();
            if (hit(mouseX, mouseY, cx + cw - 36, y, 32, 24)) { toggleRule(srv, rules, GameRules.KEEP_INVENTORY); return true; } y += 26;
            if (hit(mouseX, mouseY, cx + cw - 36, y, 32, 24)) { toggleRule(srv, rules, GameRules.DO_DAYLIGHT_CYCLE); return true; } y += 26;
            if (hit(mouseX, mouseY, cx + cw - 36, y, 32, 24)) { toggleRule(srv, rules, GameRules.DO_WEATHER_CYCLE); return true; } y += 26;
            if (hit(mouseX, mouseY, cx + cw - 36, y, 32, 24)) { toggleRule(srv, rules, GameRules.DO_MOB_GRIEFING); return true; } y += 26;
            if (hit(mouseX, mouseY, cx + cw - 36, y, 32, 24)) { toggleRule(srv, rules, GameRules.DO_IMMEDIATE_RESPAWN); return true; }
        } else if ("Connection".equals(activeTab)) {
            int btnY = y + 40 + 12 + 26;
            int bw = (cw - 8) / 3;
            if (hit(mouseX, mouseY, cx, btnY, bw, 18)) {
                saveTunnelAddressIfValid(true);
                return true;
            }
            if (hit(mouseX, mouseY, cx + bw + 4, btnY, bw, 18) && local.lanOpen() && client != null) {
                client.keyboard.setClipboard("127.0.0.1:" + local.lanPort());
                notice = "Copied 127.0.0.1:" + local.lanPort();
                return true;
            }
            if (hit(mouseX, mouseY, cx + (bw + 4) * 2, btnY, cw - (bw + 4) * 2, 18)) {
                if (worldState.hasActiveSession()) {
                    WorldHostingHelper.cleanupAndRevokeActiveSession();
                    runRelayCall(worldApi.stop(worldState.sessionId), "Hosting stopped.");
                } else {
                    if (shareAddrField != null) shareAddrField.setText("");
                    EssentialsConfig.get().savedTunnelAddress = "";
                    EssentialsConfig.save();
                    notice = "Cleared saved address.";
                }
                return true;
            }
            int extraY = btnY + 26;
            if (ServerJoinHelper.canReconnect() && hit(mouseX, mouseY, cx, extraY, cw, 18) && client != null) {
                String err = ServerJoinHelper.reconnect(client);
                if (err != null) error = err;
                return true;
            } else if (local.lanOpen() && hit(mouseX, mouseY, cx, extraY, cw, 18)) {
                shareTunnelDmToAll(local);
                return true;
            }
        }
        return false;
    }

    private void toggleRule(IntegratedServer srv, GameRules rules, GameRules.Key<GameRules.BooleanRule> key) {
        GameRules.BooleanRule rule = rules.get(key);
        rule.set(!rule.get(), srv);
        notice = "Updated game rule.";
    }

    private Difficulty currentDifficulty() {
        if (client != null && client.getServer() != null) {
            return client.getServer().getSaveProperties().getDifficulty();
        }
        return Difficulty.NORMAL;
    }

    private void saveTunnelAddressIfValid(boolean announce) {
        if (shareAddrField == null) return;
        String raw = shareAddrField.getText().trim();
        if (raw.isBlank()) return;
        AddressValidator.AddressInfo info = AddressValidator.analyze(raw);
        if (!info.valid()) {
            if (announce) error = info.error();
            return;
        }
        shareAddrField.setText(info.normalized());
        EssentialsConfig.get().savedTunnelAddress = info.normalized();
        EssentialsConfig.save();
        if (announce) { error = ""; notice = "Saved " + info.label() + " address."; }
    }

    private void shareTunnelDmToAll(WorldHostingHelper.LocalWorldSnapshot local) {
        String raw = shareAddrField != null ? shareAddrField.getText().trim() : "";
        var info = AddressValidator.analyze(raw);
        if (!info.valid()) { error = info.error(); return; }
        saveTunnelAddressIfValid(false);
        JsonArray arr = snapshot.has("friends") && snapshot.get("friends").isJsonArray()
                ? snapshot.getAsJsonArray("friends") : new JsonArray();
        List<CompletableFuture<Void>> futs = new ArrayList<>();
        AtomicInteger ok = new AtomicInteger();
        String msg = WorldInviteInbox.formatInviteMessage(local.worldName(), info.normalized(),
                permission, Math.min(local.maxPlayers(), WorldHostingHelper.MAX_FREE_P2P_PLAYERS), System.currentTimeMillis());
        for (JsonElement el : arr) {
            if (!el.isJsonObject()) continue;
            JsonObject f = el.getAsJsonObject();
            String uid = string(f, "id", "");
            if (uid.isBlank()) uid = string(f, "uid", "");
            if (uid.isBlank()) continue;
            String finalUid = uid;
            futs.add(chatApi.send(uid, msg).handle((ig, er) -> {
                if (er == null) { ok.incrementAndGet(); WorldHostingHelper.trackActiveInvite(local.worldName(), info.normalized(), finalUid); }
                return null;
            }));
        }
        CompletableFuture.allOf(futs.toArray(new CompletableFuture[0])).whenComplete((ig, u) -> {
            if (client != null) client.execute(() -> notice = "Sent tunnel DM to " + ok.get() + " friend(s).");
        });
    }

    private void startRelaySession(WorldHostingHelper.LocalWorldSnapshot local) {
        if (relayConnecting) return;
        relayConnecting = true;
        String mcVer = client != null ? client.getGameVersion() : "1.21.4";
        worldApi.createSession(local.worldName(), mcVer, local.lanPort(),
                permission.apiValue, allowCheats, modeLabel(), Math.min(local.maxPlayers(), WorldHostingHelper.MAX_FREE_P2P_PLAYERS))
                .whenComplete((data, failure) -> {
                    if (client == null) { relayConnecting = false; return; }
                    client.execute(() -> {
                        relayConnecting = false;
                        if (failure != null) {
                            if (WorldHostingApi.isEndpointMissing(failure)) {
                                worldState.markUnavailable();
                                notice = "Local world open — Free Tunnel + DM mode active.";
                            } else {
                                error = messageOf(failure);
                            }
                            return;
                        }
                        if (data == null || !data.isJsonObject()) { error = "Invalid session response."; return; }
                        JsonObject obj = data.getAsJsonObject();
                        worldState.updateFromResponse(obj);
                        final String sid = worldState.sessionId;
                        if (!sid.isBlank()) WorldHostingHelper.trackActiveRelaySession(sid, local.lanPort());
                        ConnectionProvider.RelayCredentials creds = WorldHostingApi.parseRelayCredentials(obj, sid, "hostToken");
                        if (creds == null) {
                            notice = "Direct P2P session ready (5 max) — starting listener...";
                            PortalSession.read().ifPresent(ps ->
                                    WorldHostingHelper.startDirectP2pHostResponder(ps, sid, local.lanPort(), m -> {
                                        if (client != null) client.execute(() -> notice = m);
                                    }));
                            return;
                        }
                        Thread t = new Thread(() -> {
                            AbyssConnectionManager mgr = WorldHostingHelper.connectionManager();
                            try {
                                mgr.startHost(local.lanPort(), creds, () -> { if (!sid.isBlank()) worldApi.heartbeat(sid); },
                                        () -> WorldHostingHelper.attemptHostRelayRecovery(client, sid, local.lanPort(), m -> notice = m));
                                WorldHostingHelper.setRelayOnlyMode(true);
                                if (client != null) client.execute(() -> notice = "Relay active — invite friends!");
                            } catch (Exception ex) {
                                WorldHostingHelper.setRelayOnlyMode(false);
                                if (client != null) client.execute(() -> error = "Relay unreachable: " + messageOf(ex));
                            }
                        }, "abyss-relay-start-host");
                        t.setDaemon(true);
                        t.start();
                    });
                });
    }

    private void runRelayCall(CompletableFuture<JsonElement> call, String successMsg) {
        call.whenComplete((data, failure) -> {
            if (client == null) return;
            client.execute(() -> {
                if (failure != null) { error = messageOf(failure); return; }
                error = "";
                notice = successMsg;
                refreshRelay(true);
            });
        });
    }

    private String modeLabel() {
        String name = MODES[modeIndex].getName();
        return Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    private static boolean hit(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    private static String string(JsonObject obj, String key, String fallback) {
        try { return obj != null && obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsString().trim() : fallback; }
        catch (RuntimeException ignored) { return fallback; }
    }

    private static String messageOf(Throwable failure) {
        Throwable cur = failure;
        while (cur.getCause() != null) cur = cur.getCause();
        return cur.getMessage() == null ? "Request failed." : cur.getMessage();
    }
}
