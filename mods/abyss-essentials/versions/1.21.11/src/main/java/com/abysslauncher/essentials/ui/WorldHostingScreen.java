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
import net.minecraft.world.rule.GameRules;
import net.minecraft.world.rule.GameRule;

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

    private HostingLayout layout;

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

        layout = HostingLayout.compute(width, height);

        // Header Folder & Close buttons
        addDrawableChild(AbyssButton.icon(layout.folderBtn.x(), layout.folderBtn.y(), layout.folderBtn.w(),
                AbyssUiTheme.Icon.FOLDER, b -> {
                    if (client != null) Util.getOperatingSystem().open((client.runDirectory.toPath().resolve("saves")).toFile());
                }));
        addDrawableChild(AbyssButton.icon(layout.closeBtn.x(), layout.closeBtn.y(), layout.closeBtn.w(),
                AbyssUiTheme.Icon.CLOSE, b -> close()));

        // Left Wardrobe square button beneath player preview (only shown when left margin has room)
        if (layout.showCharPreview) {
            addDrawableChild(AbyssButton.icon(layout.wardrobeBtn.x(), layout.wardrobeBtn.y(), layout.wardrobeBtn.w(),
                    AbyssUiTheme.Icon.WARDROBE,
                    b -> { if (client != null) AbyssEssentialsClient.openCosmeticsFromMenu(client, this); }));
        }

        // Right slim icon-only rail
        int rx = layout.railX;
        int ry = layout.railStartY;
        addDrawableChild(AbyssButton.icon(rx, ry, 20, AbyssUiTheme.Icon.SIGNAL, b -> { activeTab = "Connection"; syncVisibility(); }));
        addDrawableChild(AbyssButton.icon(rx, ry + 24, 20, AbyssUiTheme.Icon.SOCIAL,
                b -> { if (client != null) AbyssEssentialsClient.openSocialFromMenu(client, this, "friends"); }));
        addDrawableChild(AbyssButton.icon(rx, ry + 48, 20, AbyssUiTheme.Icon.WARDROBE,
                b -> { if (client != null) AbyssEssentialsClient.openCosmeticsFromMenu(client, this); }));
        addDrawableChild(AbyssButton.icon(rx, ry + 72, 20, AbyssUiTheme.Icon.PICTURES,
                b -> { if (client != null) AbyssEssentialsClient.openScreenshots(client); }));
        addDrawableChild(AbyssButton.icon(rx, ry + 96, 20, AbyssUiTheme.Icon.SETTINGS,
                b -> { if (client != null) AbyssEssentialsClient.openSettings(client, this); }));

        // Editable World Name input strictly centered inside layout.nameInput (General tab)
        worldNameField = new TextFieldWidget(textRenderer,
                layout.nameTextField.x(), layout.nameTextField.y(),
                layout.nameTextField.w(), layout.nameTextField.h(), Text.literal("World name"));
        worldNameField.setDrawsBackground(false);
        worldNameField.setMaxLength(48);
        worldNameField.setText(local.inSingleplayer() ? local.worldName() : "Friend World");
        addDrawableChild(worldNameField);

        // Tunnel address input strictly centered inside layout.connAddrBox (Connection tab — fixes button overlap!)
        shareAddrField = new TextFieldWidget(textRenderer,
                layout.connAddrField.x(), layout.connAddrField.y(),
                layout.connAddrField.w(), layout.connAddrField.h(), Text.literal("Tunnel address"));
        shareAddrField.setDrawsBackground(false);
        shareAddrField.setMaxLength(AddressValidator.MAX_ADDRESS_LENGTH);
        shareAddrField.setPlaceholder(Text.literal("Playit / Tailscale / LAN IP:port"));
        String saved = EssentialsConfig.get().savedTunnelAddress;
        if (saved != null && !saved.isBlank()) shareAddrField.setText(saved);
        addDrawableChild(shareAddrField);

        syncVisibility();
        refreshFriends();
        refreshRelay(false);
    }

    private void syncVisibility() {
        boolean showName = "General".equals(activeTab);
        boolean showAddr = "Connection".equals(activeTab);
        if (worldNameField != null) {
            worldNameField.visible = showName;
            worldNameField.active = showName;
            if (!showName) worldNameField.setFocused(false);
        }
        if (shareAddrField != null) {
            shareAddrField.visible = showAddr;
            shareAddrField.active = showAddr;
            if (!showAddr) shareAddrField.setFocused(false);
        }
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
        if (layout == null || layout.screenW != width || layout.screenH != height) {
            layout = HostingLayout.compute(width, height);
            if (worldNameField != null) {
                worldNameField.setPosition(layout.nameTextField.x(), layout.nameTextField.y());
                worldNameField.setWidth(layout.nameTextField.w());
            }
            if (shareAddrField != null) {
                shareAddrField.setPosition(layout.connAddrField.x(), layout.connAddrField.y());
                shareAddrField.setWidth(layout.connAddrField.w());
            }
        }
        syncVisibility();

        WorldHostingHelper.LocalWorldSnapshot local = WorldHostingHelper.inspect(client);

        // Live 3D player character on the left (only when plenty of margin exists — zero modal overlap!)
        if (layout.showCharPreview) {
            int pScale = Math.min(Math.max(18, (height - 56) / 2), AbyssUiScale.playerScale(layout.charScale));
            AbyssUiTheme.drawCharacterPreview(ctx, client,
                    layout.charX, layout.charBottomY, pScale, mouseX, mouseY);
        }

        HostingLayout.Rect m = layout.modal;
        HostingLayout.Rect sb = layout.sidebar;
        AbyssUiTheme.drawPanel(ctx, m.x(), m.y(), m.w(), m.h());

        // Polished Header bar + live ONLINE/PAUSED/OFFLINE status pill
        ctx.fill(layout.header.x(), layout.header.y(), layout.header.right(), layout.header.bottom(), AbyssUiTheme.HEADER_BG);
        ctx.fill(layout.header.x(), layout.header.bottom(), layout.header.right(), layout.header.bottom() + 1, AbyssUiTheme.DIVIDER);
        String title = local.inSingleplayer() ? local.worldName() : "Friend Worlds";
        ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, title, layout.headerTitle.w()),
                layout.headerTitle.x(), layout.headerTitle.y(), AbyssUiTheme.TEXT);

        String statusText = local.lanOpen() ? (local.joinsPaused() ? "Paused" : "Online")
                : (worldState.hasActiveSession() ? "Online" : "Offline");
        int statusCol = "Online".equals(statusText) ? AbyssUiTheme.STATUS_GREEN
                : "Paused".equals(statusText) ? AbyssUiTheme.STATUS_AMBER : AbyssUiTheme.TEXT_MUTED;
        int pillBg = "Online".equals(statusText) ? 0xFF162C1E : "Paused".equals(statusText) ? 0xFF2E2414 : 0xFF232326;
        HostingLayout.Rect pill = layout.statusPill;
        AbyssUiTheme.drawBeveledBox(ctx, pill.x(), pill.y(), pill.w(), pill.h(),
                pillBg, statusCol, 0xFF0E0E10, AbyssUiTheme.BORDER_OUTER);
        ctx.fill(pill.x() + 4, pill.y() + 5, pill.x() + 8, pill.y() + 9, statusCol);
        ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, statusText, pill.w() - 12),
                pill.x() + 11, pill.y() + 3, statusCol);

        // Left sidebar with highlight row & blue active accent bar
        ctx.fill(sb.x(), sb.y(), sb.right(), sb.bottom(), AbyssUiTheme.SIDEBAR_BG);
        ctx.fill(sb.right(), sb.y(), sb.right() + 1, sb.bottom(), AbyssUiTheme.DIVIDER);

        for (int i = 0; i < TABS.length; i++) {
            String t = TABS[i];
            HostingLayout.Rect tr = layout.tabRects[i];
            boolean active = activeTab.equals(t);
            boolean hovered = tr.contains(mouseX, mouseY);
            if (active) {
                ctx.fill(tr.x(), tr.y(), tr.right(), tr.bottom(), 0xFF272D36);
                ctx.fill(tr.x(), tr.y(), tr.x() + 2, tr.bottom(), AbyssUiTheme.ACCENT_BLUE);
            } else if (hovered) {
                ctx.fill(tr.x(), tr.y(), tr.right(), tr.bottom(), 0xFF242428);
            }
            ctx.drawTextWithShadow(textRenderer,
                    AbyssUiTheme.trimToWidth(textRenderer, t, tr.w() - 10),
                    tr.x() + 7, tr.y() + (tr.h() - 8) / 2,
                    active ? AbyssUiTheme.ACCENT_BLUE : (hovered ? AbyssUiTheme.TEXT : AbyssUiTheme.TEXT_MUTED));
        }

        // Bottom sidebar metadata block (only drawn where guaranteed clear of tabs!)
        if (layout.metaBlock.h() > 0) {
            int mxMeta = layout.metaBlock.x();
            int myMeta = layout.metaBlock.bottom();
            int maxMetaW = layout.metaBlock.w();
            ctx.fill(mxMeta, layout.metaBlock.y() - 3, mxMeta + maxMetaW, layout.metaBlock.y() - 2, AbyssUiTheme.DIVIDER);
            if (layout.showMetaVersion) {
                ctx.drawTextWithShadow(textRenderer, "Version", mxMeta, myMeta - 18, AbyssUiTheme.TEXT_DIM);
                ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, "1.21.4 Fabric", maxMetaW),
                        mxMeta, myMeta - 9, AbyssUiTheme.TEXT_MUTED);
                myMeta -= 20;
            }
            if (layout.showMetaHost) {
                String hostName = client != null && client.getSession() != null ? client.getSession().getUsername() : "Host";
                ctx.drawTextWithShadow(textRenderer, "Host", mxMeta, myMeta - 18, AbyssUiTheme.TEXT_DIM);
                ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, hostName, maxMetaW),
                        mxMeta, myMeta - 9, AbyssUiTheme.TEXT);
                myMeta -= 20;
            }
            if (layout.showMetaStatus) {
                ctx.drawTextWithShadow(textRenderer, "Status", mxMeta, myMeta - 18, AbyssUiTheme.TEXT_DIM);
                ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, statusText, maxMetaW),
                        mxMeta, myMeta - 9, statusCol);
            }
        }

        // Right content pane
        if ("General".equals(activeTab)) {
            renderGeneralTab(ctx, local, mouseX, mouseY);
        } else if ("Members".equals(activeTab)) {
            renderMembersTab(ctx, local, mouseX, mouseY);
        } else if ("Game Rules".equals(activeTab)) {
            renderGameRulesTab(ctx);
        } else {
            renderConnectionTab(ctx, local, mouseX, mouseY);
        }

        // Dedicated reserved bottom notice/error strip (ZERO overlap with rows or buttons!)
        HostingLayout.Rect nb = layout.noticeBar;
        if (!error.isBlank()) {
            ctx.drawCenteredTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, error, nb.w() - 4),
                    nb.centerX(), nb.y() + 2, 0xFFFF8D7D);
        } else if (!notice.isBlank()) {
            ctx.drawCenteredTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, notice, nb.w() - 4),
                    nb.centerX(), nb.y() + 2, AbyssUiTheme.STATUS_GREEN);
        }

        super.render(ctx, mouseX, mouseY, delta);
    }

    private void renderGeneralTab(DrawContext ctx, WorldHostingHelper.LocalWorldSnapshot local, int mx, int my) {
        // Row 1: Name
        drawRowBg(ctx, layout.generalRows[0]);
        ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, "Name", layout.nameLabel.w()),
                layout.nameLabel.x(), layout.nameLabel.y(), AbyssUiTheme.TEXT);
        AbyssUiTheme.drawBeveledBox(ctx, layout.nameInput.x(), layout.nameInput.y(),
                layout.nameInput.w(), layout.nameInput.h(),
                AbyssUiTheme.INPUT_BG, 0xFF3A3A3E, 0xFF0A0A0C, AbyssUiTheme.BORDER_OUTER);

        // Row 2: Game Mode dropdown
        drawRowBg(ctx, layout.generalRows[1]);
        ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, "Game Mode", layout.modeLabel.w()),
                layout.modeLabel.x(), layout.modeLabel.y(), AbyssUiTheme.TEXT);
        AbyssUiTheme.drawDropdown(ctx, textRenderer, layout.modeDropdown.x(), layout.modeDropdown.y(),
                layout.modeDropdown.w(), layout.modeDropdown.h(), modeLabel(), layout.modeDropdown.contains(mx, my));

        // Row 3: Difficulty dropdown
        drawRowBg(ctx, layout.generalRows[2]);
        ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, "Difficulty", layout.diffLabel.w()),
                layout.diffLabel.x(), layout.diffLabel.y(), AbyssUiTheme.TEXT);
        Difficulty diff = currentDifficulty();
        String diffLabel = diff.getName().substring(0, 1).toUpperCase() + diff.getName().substring(1);
        AbyssUiTheme.drawDropdown(ctx, textRenderer, layout.diffDropdown.x(), layout.diffDropdown.y(),
                layout.diffDropdown.w(), layout.diffDropdown.h(), diffLabel, layout.diffDropdown.contains(mx, my));

        // Row 4: Cheats sliding toggle
        drawRowBg(ctx, layout.generalRows[3]);
        ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, "Cheats", layout.cheatsLabel.w()),
                layout.cheatsLabel.x(), layout.cheatsLabel.y(), AbyssUiTheme.TEXT);
        AbyssUiTheme.drawToggleSwitch(ctx, layout.cheatsToggle.x(), layout.cheatsToggle.y(), allowCheats);

        // Row 5: Privacy dropdown
        drawRowBg(ctx, layout.generalRows[4]);
        ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, "Privacy", layout.privacyLabel.w()),
                layout.privacyLabel.x(), layout.privacyLabel.y(), AbyssUiTheme.TEXT);
        AbyssUiTheme.drawDropdown(ctx, textRenderer, layout.privacyDropdown.x(), layout.privacyDropdown.y(),
                layout.privacyDropdown.w(), layout.privacyDropdown.h(), permission.displayLabel,
                layout.privacyDropdown.contains(mx, my));

        // Primary action row (strictly above noticeBar!)
        HostingLayout.Rect af = layout.generalActionFull;
        if (!local.inSingleplayer()) {
            AbyssUiTheme.drawButton(ctx, textRenderer, af.x(), af.y(), af.w(), af.h(),
                    "Open a Singleplayer World to Host", false, false, false);
        } else if (!local.lanOpen()) {
            boolean confirm = "open-local".equals(confirmAction);
            AbyssUiTheme.drawButton(ctx, textRenderer, af.x(), af.y(), af.w(), af.h(),
                    confirm ? "Confirm Host World?" : "Host World (P2P / LAN)",
                    af.contains(mx, my), !confirm, true);
        } else {
            HostingLayout.Rect al = layout.generalActionLeft;
            HostingLayout.Rect ar = layout.generalActionRight;
            AbyssUiTheme.drawButton(ctx, textRenderer, al.x(), al.y(), al.w(), al.h(),
                    local.joinsPaused() ? "Resume Joins" : "Pause Joins",
                    al.contains(mx, my), false, true);
            AbyssUiTheme.drawButton(ctx, textRenderer, ar.x(), ar.y(), ar.w(), ar.h(),
                    "Invite Friends",
                    ar.contains(mx, my), true, true);
        }
    }

    private void renderMembersTab(DrawContext ctx, WorldHostingHelper.LocalWorldSnapshot local, int mx, int my) {
        String portalHost = session.portalUri().getHost();
        int cap = Math.min(WorldHostingHelper.getMaxPlayers(), WorldHostingHelper.MAX_FREE_P2P_PLAYERS);
        drawRowBg(ctx, layout.membersHeaderRow);
        ctx.drawTextWithShadow(textRenderer,
                AbyssUiTheme.trimToWidth(textRenderer, "Capacity: " + local.playerCount() + "/" + cap + " (Free P2P)", layout.membersHeaderLabel.w()),
                layout.membersHeaderLabel.x(), layout.membersHeaderLabel.y(), AbyssUiTheme.TEXT);
        HostingLayout.Rect invBtn = layout.membersInviteBtn;
        AbyssUiTheme.drawButton(ctx, textRenderer, invBtn.x(), invBtn.y(), invBtn.w(), invBtn.h(),
                "Invite +", invBtn.contains(mx, my), true, true);

        HostingLayout.Rect listBox = layout.membersListBounds;
        int x = listBox.x();
        int w = listBox.w();
        int y = listBox.y();
        int bottomY = listBox.bottom();

        ctx.enableScissor(x - 1, y - 1, x + w + 1, bottomY + 1);
        List<WorldHostingHelper.ConnectedGuest> lanGuests = WorldHostingHelper.getConnectedGuests(client);
        if (!lanGuests.isEmpty()) {
            AbyssUiTheme.drawSectionHeader(ctx, textRenderer, x, w, y, "Connected");
            y += 13;
            for (var g : lanGuests) {
                if (y + 20 > bottomY) break;
                drawRowBg(ctx, x, y, w, 20);
                PlayerHeadRenderer.draw(ctx, textRenderer, null, g.name(), portalHost, x + 5, y + 4, 12, 2);
                ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, g.name(), Math.max(20, w - 72)),
                        x + 22, y + 6, AbyssUiTheme.TEXT);
                String kKey = "kick:" + g.uuid();
                AbyssUiTheme.drawButton(ctx, textRenderer, x + w - 46, y + 2, 42, 16,
                        kKey.equals(confirmAction) ? "Sure?" : "Kick",
                        hit(mx, my, x + w - 46, y + 2, 42, 16), false, true);
                y += 22;
            }
        }

        List<WorldInviteInbox.InviteEntry> dmInvites = WorldInviteInbox.all();
        int totalInv = dmInvites.size() + worldState.incomingInvites.size();
        AbyssUiTheme.drawSectionHeader(ctx, textRenderer, x, w, y, "Friend Worlds (" + totalInv + ")");
        y += 13;
        if (totalInv == 0 && lanGuests.isEmpty()) {
            ctx.drawCenteredTextWithShadow(textRenderer,
                    AbyssUiTheme.trimToWidth(textRenderer, "No friend worlds right now.", w - 10),
                    x + w / 2, y + 18, AbyssUiTheme.TEXT_MUTED);
        } else {
            for (var entry : dmInvites) {
                if (y + 20 > bottomY) break;
                drawRowBg(ctx, x, y, w, 20);
                PlayerHeadRenderer.draw(ctx, textRenderer, entry.hostProfile(), entry.hostName(), portalHost, x + 5, y + 4, 12, 2);
                ctx.drawTextWithShadow(textRenderer,
                        AbyssUiTheme.trimToWidth(textRenderer, entry.hostName() + " • " + entry.worldName(), Math.max(20, w - 76)),
                        x + 22, y + 6, AbyssUiTheme.TEXT);
                AbyssUiTheme.drawButton(ctx, textRenderer, x + w - 46, y + 2, 42, 16, "Join",
                        hit(mx, my, x + w - 46, y + 2, 42, 16), true, true);
                y += 22;
            }
            for (JsonObject inv : worldState.incomingInvites) {
                if (y + 20 > bottomY) break;
                String hostName = string(inv, "fromUsername", "Friend");
                String wName = string(inv, "worldName", "World");
                drawRowBg(ctx, x, y, w, 20);
                PlayerHeadRenderer.draw(ctx, textRenderer, inv, hostName, portalHost, x + 5, y + 4, 12, 2);
                ctx.drawTextWithShadow(textRenderer,
                        AbyssUiTheme.trimToWidth(textRenderer, hostName + " • " + wName, Math.max(20, w - 76)),
                        x + 22, y + 6, AbyssUiTheme.TEXT);
                AbyssUiTheme.drawButton(ctx, textRenderer, x + w - 46, y + 2, 42, 16, "Join",
                        hit(mx, my, x + w - 46, y + 2, 42, 16), true, true);
                y += 22;
            }
        }
        ctx.disableScissor();
    }

    private void renderGameRulesTab(DrawContext ctx) {
        IntegratedServer srv = client != null ? client.getServer() : null;
        if (srv == null) {
            ctx.drawCenteredTextWithShadow(textRenderer,
                    AbyssUiTheme.trimToWidth(textRenderer, "Open a singleplayer world first.", layout.contentArea.w() - 10),
                    layout.contentArea.centerX(), layout.contentArea.centerY() - 4, AbyssUiTheme.TEXT_MUTED);
            return;
        }
        GameRules rules = srv.getOverworld().getGameRules();
        drawRuleRow(ctx, 0, "Keep Inventory", Boolean.TRUE.equals(rules.getValue(GameRules.KEEP_INVENTORY)));
        drawRuleRow(ctx, 1, "Daylight Cycle", Boolean.TRUE.equals(rules.getValue(GameRules.ADVANCE_TIME)));
        drawRuleRow(ctx, 2, "Weather Cycle", Boolean.TRUE.equals(rules.getValue(GameRules.ADVANCE_WEATHER)));
        drawRuleRow(ctx, 3, "Mob Griefing", Boolean.TRUE.equals(rules.getValue(GameRules.DO_MOB_GRIEFING)));
        drawRuleRow(ctx, 4, "Immediate Respawn", Boolean.TRUE.equals(rules.getValue(GameRules.DO_IMMEDIATE_RESPAWN)));
    }

    private void drawRuleRow(DrawContext ctx, int idx, String label, boolean on) {
        HostingLayout.Rect row = layout.ruleRows[idx];
        HostingLayout.Rect lb = layout.ruleLabels[idx];
        HostingLayout.Rect tg = layout.ruleToggles[idx];
        drawRowBg(ctx, row);
        ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, label, lb.w()),
                lb.x(), lb.y(), AbyssUiTheme.TEXT);
        String stateTxt = on ? "ON" : "OFF";
        ctx.drawTextWithShadow(textRenderer, stateTxt,
                tg.x() - textRenderer.getWidth(stateTxt) - 5, lb.y(),
                on ? AbyssUiTheme.STATUS_GREEN : AbyssUiTheme.TEXT_DIM);
        AbyssUiTheme.drawToggleSwitch(ctx, tg.x(), tg.y(), on);
    }

    private void renderConnectionTab(DrawContext ctx, WorldHostingHelper.LocalWorldSnapshot local, int mx, int my) {
        ConnectionDiagnostics.Mode p2pMode = WorldHostingHelper.guestP2pManager().diagnostics().mode();
        int p2pGuests = WorldHostingHelper.hostP2pMux().activeGuestCount();

        HostingLayout.Rect sc = layout.connStatusCard;
        boolean failed = p2pMode == ConnectionDiagnostics.Mode.FAILED;
        AbyssUiTheme.drawBeveledBox(ctx, sc.x(), sc.y(), sc.w(), sc.h(),
                failed ? 0xFF28191A : 0xFF1A2420,
                failed ? 0xFF7F3434 : 0xFF2E5C46,
                0xFF101012, AbyssUiTheme.BORDER_OUTER);
        AbyssUiTheme.drawIcon(ctx, AbyssUiTheme.Icon.SIGNAL, sc.x() + 7, sc.y() + (sc.h() - 10) / 2,
                failed ? 0xFFFF8D7D : AbyssUiTheme.STATUS_GREEN);
        String head = p2pGuests > 0 ? "Direct P2P Active (" + (1 + p2pGuests) + "/5)"
                : worldState.hasActiveSession() ? "Direct P2P Ready (5 max)"
                : failed ? "P2P Unavailable"
                : "Direct P2P + STUN (Free)";
        ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, head, sc.w() - 28),
                sc.x() + 21, sc.y() + (sc.h() >= 34 ? 6 : 4), failed ? 0xFFFF8D7D : AbyssUiTheme.STATUS_GREEN);
        String sub = failed
                ? P2PConnectionManager.NO_FREE_RELAY_MESSAGE
                : local.lanOpen() ? "LAN :" + local.lanPort() + " • Auto-revokes on exit"
                : "Host a world to enable Direct P2P or Tunnel DM.";
        ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, sub, sc.w() - 28),
                sc.x() + 21, sc.y() + (sc.h() >= 34 ? 19 : 16), AbyssUiTheme.TEXT_MUTED);

        // Label strictly above box; shareAddrField sits STRICTLY INSIDE connAddrBox!
        ctx.drawTextWithShadow(textRenderer,
                AbyssUiTheme.trimToWidth(textRenderer, "Free Tunnel / LAN Address (Optional):", layout.connAddrLabel.w()),
                layout.connAddrLabel.x(), layout.connAddrLabel.y(), AbyssUiTheme.TEXT_MUTED);
        AbyssUiTheme.drawBeveledBox(ctx, layout.connAddrBox.x(), layout.connAddrBox.y(),
                layout.connAddrBox.w(), layout.connAddrBox.h(),
                AbyssUiTheme.INPUT_BG, 0xFF3E3E44, 0xFF0A0A0C, AbyssUiTheme.BORDER_OUTER);

        AbyssUiTheme.drawButton(ctx, textRenderer, layout.connSaveBtn.x(), layout.connSaveBtn.y(),
                layout.connSaveBtn.w(), layout.connSaveBtn.h(), "Save",
                layout.connSaveBtn.contains(mx, my), true, true);
        AbyssUiTheme.drawButton(ctx, textRenderer, layout.connCopyBtn.x(), layout.connCopyBtn.y(),
                layout.connCopyBtn.w(), layout.connCopyBtn.h(), "Copy Local",
                layout.connCopyBtn.contains(mx, my), false, local.lanOpen());
        AbyssUiTheme.drawButton(ctx, textRenderer, layout.connStopClearBtn.x(), layout.connStopClearBtn.y(),
                layout.connStopClearBtn.w(), layout.connStopClearBtn.h(),
                worldState.hasActiveSession() ? "Stop Host" : "Clear",
                layout.connStopClearBtn.contains(mx, my), false, true);

        HostingLayout.Rect ex = layout.connExtraBtn;
        if (ServerJoinHelper.canReconnect()) {
            AbyssUiTheme.drawButton(ctx, textRenderer, ex.x(), ex.y(), ex.w(), ex.h(),
                    AbyssUiTheme.trimToWidth(textRenderer, "Reconnect: " + ServerJoinHelper.getLastAddress(), ex.w() - 10),
                    ex.contains(mx, my), false, true);
        } else if (local.lanOpen()) {
            AbyssUiTheme.drawButton(ctx, textRenderer, ex.x(), ex.y(), ex.w(), ex.h(),
                    "Share Tunnel DM to All Friends", ex.contains(mx, my), false, true);
        }
    }

    private void drawRowBg(DrawContext ctx, HostingLayout.Rect r) {
        drawRowBg(ctx, r.x(), r.y(), r.w(), r.h());
    }

    private void drawRowBg(DrawContext ctx, int x, int y, int w, int h) {
        AbyssUiTheme.drawBeveledBox(ctx, x, y, w, h, AbyssUiTheme.ROW_BG, 0xFF353538, 0xFF141416, AbyssUiTheme.BORDER_OUTER);
    }

    @Override public boolean mouseClicked(net.minecraft.client.gui.Click click, boolean doubled) { return mouseClicked(click.x(), click.y(), click.button()); }
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(new net.minecraft.client.gui.Click(mouseX, mouseY, new net.minecraft.client.input.MouseInput(button, 0)), false)) return true;
        if (layout == null) layout = HostingLayout.compute(width, height);

        // Sidebar tabs
        for (int i = 0; i < TABS.length; i++) {
            if (layout.tabRects[i].contains(mouseX, mouseY)) {
                activeTab = TABS[i];
                confirmAction = "";
                syncVisibility();
                return true;
            }
        }

        WorldHostingHelper.LocalWorldSnapshot local = WorldHostingHelper.inspect(client);

        if ("General".equals(activeTab)) {
            if (layout.modeDropdown.contains(mouseX, mouseY)) {
                modeIndex = (modeIndex + 1) % MODES.length;
                return true;
            }
            if (layout.diffDropdown.contains(mouseX, mouseY) && client != null && client.getServer() != null) {
                Difficulty cur = client.getServer().getSaveProperties().getDifficulty();
                int nextIdx = 0;
                for (int i = 0; i < DIFFS.length; i++) if (DIFFS[i] == cur) nextIdx = (i + 1) % DIFFS.length;
                client.getServer().setDifficulty(DIFFS[nextIdx], true);
                return true;
            }
            if (layout.generalRows[3].contains(mouseX, mouseY) && mouseX >= layout.cheatsToggle.x() - 12) {
                allowCheats = !allowCheats;
                return true;
            }
            if (layout.privacyDropdown.contains(mouseX, mouseY)) {
                permission = permission.next();
                EssentialsConfig.get().worldPermission = permission.apiValue;
                EssentialsConfig.save();
                return true;
            }
            if (local.inSingleplayer() && !local.lanOpen() && layout.generalActionFull.contains(mouseX, mouseY)) {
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
                if (layout.generalActionLeft.contains(mouseX, mouseY)) {
                    boolean next = !local.joinsPaused();
                    WorldHostingHelper.setJoinsPaused(next);
                    if (worldState.hasActiveSession()) {
                        runRelayCall(worldApi.setJoinsPaused(worldState.sessionId, next),
                                next ? "New joins paused." : "New joins resumed.");
                    } else notice = next ? "New joins paused." : "New joins resumed.";
                    return true;
                }
                if (layout.generalActionRight.contains(mouseX, mouseY) && client != null) {
                    client.setScreen(new InviteFriendsModal(session, this));
                    return true;
                }
            }
        } else if ("Members".equals(activeTab)) {
            if (layout.membersInviteBtn.contains(mouseX, mouseY) && client != null) {
                client.setScreen(new InviteFriendsModal(session, this));
                return true;
            }
            HostingLayout.Rect listBox = layout.membersListBounds;
            if (!listBox.contains(mouseX, mouseY)) return false;
            int cx = listBox.x(), cw = listBox.w(), y = listBox.y(), bottomY = listBox.bottom();
            List<WorldHostingHelper.ConnectedGuest> lanGuests = WorldHostingHelper.getConnectedGuests(client);
            if (!lanGuests.isEmpty()) {
                y += 13;
                for (var g : lanGuests) {
                    if (y + 20 > bottomY) break;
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
            y += 13;
            for (var entry : dmInvites) {
                if (y + 20 > bottomY) break;
                if (hit(mouseX, mouseY, cx + cw - 46, y + 2, 42, 16) && client != null) {
                    String err = ServerJoinHelper.join(client, entry.hostName(), entry.address());
                    if (err != null) error = err;
                    return true;
                }
                y += 22;
            }
            for (JsonObject inv : worldState.incomingInvites) {
                if (y + 20 > bottomY) break;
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
            GameRules rules = srv.getOverworld().getGameRules();
            @SuppressWarnings("unchecked") GameRule<Boolean>[] keys = new GameRule[]{
                    GameRules.KEEP_INVENTORY, GameRules.ADVANCE_TIME, GameRules.ADVANCE_WEATHER,
                    GameRules.DO_MOB_GRIEFING, GameRules.DO_IMMEDIATE_RESPAWN
            };
            for (int i = 0; i < keys.length; i++) {
                if (layout.ruleRows[i].contains(mouseX, mouseY) && mouseX >= layout.ruleToggles[i].x() - 28) {
                    toggleRule(srv, rules, keys[i]);
                    return true;
                }
            }
        } else if ("Connection".equals(activeTab)) {
            if (layout.connSaveBtn.contains(mouseX, mouseY)) {
                saveTunnelAddressIfValid(true);
                return true;
            }
            if (layout.connCopyBtn.contains(mouseX, mouseY) && local.lanOpen() && client != null) {
                client.keyboard.setClipboard("127.0.0.1:" + local.lanPort());
                notice = "Copied 127.0.0.1:" + local.lanPort();
                return true;
            }
            if (layout.connStopClearBtn.contains(mouseX, mouseY)) {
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
            if (ServerJoinHelper.canReconnect() && layout.connExtraBtn.contains(mouseX, mouseY) && client != null) {
                String err = ServerJoinHelper.reconnect(client);
                if (err != null) error = err;
                return true;
            } else if (local.lanOpen() && layout.connExtraBtn.contains(mouseX, mouseY)) {
                shareTunnelDmToAll(local);
                return true;
            }
        }
        return false;
    }

    private void toggleRule(IntegratedServer srv, GameRules rules, GameRule<Boolean> key) {
        rules.setValue(key, !Boolean.TRUE.equals(rules.getValue(key)), srv);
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
        String name = MODES[modeIndex].getId();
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
