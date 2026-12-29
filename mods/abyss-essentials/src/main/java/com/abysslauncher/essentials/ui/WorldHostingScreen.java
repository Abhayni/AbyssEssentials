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
import com.abysslauncher.essentials.connection.PlatformSupport;
import com.abysslauncher.essentials.net.AddressValidator;
import com.abysslauncher.essentials.net.ServerJoinHelper;
import com.abysslauncher.essentials.notify.NotificationService;
import com.abysslauncher.essentials.party.PartyApi;
import com.abysslauncher.essentials.party.PartyState;
import com.abysslauncher.essentials.ui.theme.ThemePalette;
import com.abysslauncher.essentials.ui.theme.ThemeRegistry;
import com.abysslauncher.essentials.ui.widget.AbyssUiHelper;
import com.abysslauncher.essentials.ui.widget.EssentialUi;
import com.abysslauncher.essentials.world.WorldHostingApi;
import com.abysslauncher.essentials.world.WorldHostingHelper;
import com.abysslauncher.essentials.world.WorldHostingState;
import com.abysslauncher.essentials.world.WorldInviteInbox;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import net.minecraft.world.GameMode;

/**
 * Phase 3.1 Obsidian-themed World Hosting & Friends' Worlds screen.
 * Preserves local LAN hosting, Free Tunnel + DM Invite, bottom-right popup support,
 * and relay-ready bindings while adding:
 * - Free tunnel address classification, validation & saved-address persistence
 * - Host controls: Pause/Resume Joins, Guest Kick, Invite Revocation & disconnect cleanup
 * - Configurable player limits (2..16, default 8) with accurate capacity display
 * - 3 permission modes: Invite Only, Friends Only, Public Friends
 * - Connection state display & Reconnect button
 * - Clear 401 auth-expiry banner
 */
public final class WorldHostingScreen extends Screen {
    private static final GameMode[] MODES = { GameMode.SURVIVAL, GameMode.CREATIVE, GameMode.ADVENTURE, GameMode.SPECTATOR };
    private static final int[] PLAYER_LIMIT_PRESETS = { 2, 4, 6, 8, 10, 12, 16 };
    private static final long INVITE_COOLDOWN_MS = 10_000L;

    private final PortalSession session;
    private final Screen parent;
    private final PortalApi api;
    private final LauncherApi launcherApi;
    private final ChatApi chatApi;
    private final PartyApi partyApi;
    private final PartyState partyState = new PartyState();
    private final WorldHostingApi worldApi;
    private final WorldHostingState worldState = new WorldHostingState();
    private final Map<String, Long> inviteCooldowns = new HashMap<>();

    private JsonObject snapshot = new JsonObject();
    private int modeIndex;
    private boolean allowCheats;
    private WorldInviteInbox.PermissionScope permission;
    private String bottomMode = "invites"; // "invites" | "dm" | "guests"
    private boolean bottomModePicked;
    private String notice = "";
    private String error = "";
    private String confirmAction = "";
    private boolean requestPending;
    private boolean partyRequestPending;
    private volatile boolean relayServerHealthy = true;
    private volatile boolean relayConnecting;
    private volatile String relayHealthDetail = "";

    private ButtonWidget alertsButton;
    private ButtonWidget modeButton;
    private ButtonWidget cheatsButton;
    private ButtonWidget privacyButton;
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
        this.partyApi = new PartyApi(api);
        this.worldApi = new WorldHostingApi(api);
        this.permission = WorldInviteInbox.PermissionScope.fromApiValue(EssentialsConfig.get().worldPermission);
        if ("dm".equals(initialBottomMode) || "invites".equals(initialBottomMode) || "guests".equals(initialBottomMode)) {
            this.bottomMode = initialBottomMode;
            this.bottomModePicked = parent != null;
        }
    }

    @Override
    protected void init() {
        int center = width / 2;
        addDrawableChild(com.abysslauncher.essentials.ui.widget.AbyssButton.styled(Text.literal("Friends"), b -> {
            if (client != null) client.setScreen(new AbyssFriendsScreen(session, "friends"));
        }, center - 150, 41, 70, 18));

        alertsButton = com.abysslauncher.essentials.ui.widget.AbyssButton.styled(Text.literal(alertsLabel()), b -> {
            var prefs = EssentialsConfig.get();
            prefs.muteWorldInvite = !prefs.muteWorldInvite;
            EssentialsConfig.save();
            b.setMessage(Text.literal(alertsLabel()));
        }, center - 74, 41, 102, 18);
        addDrawableChild(alertsButton);

        addDrawableChild(com.abysslauncher.essentials.ui.widget.AbyssButton.styled(Text.literal("Refresh"), b -> {
            PortalApi.clearAuthExpired();
            refreshFriends();
            refreshParty(false);
            refreshRelay(true);
        }, center + 34, 41, 62, 18, true));

        addDrawableChild(com.abysslauncher.essentials.ui.widget.AbyssButton.styled(Text.literal("Close"), b -> close(),
                center + 102, 41, 48, 18));

        WorldHostingHelper.LocalWorldSnapshot local = WorldHostingHelper.inspect(client);
        if (local.inSingleplayer()) {
            for (int i = 0; i < MODES.length; i++) {
                if (MODES[i] == local.gameMode()) modeIndex = i;
            }
        }

        modeButton = com.abysslauncher.essentials.ui.widget.AbyssButton.styled(Text.literal("Mode: " + modeLabel()), b -> {
            modeIndex = (modeIndex + 1) % MODES.length;
            b.setMessage(Text.literal("Mode: " + modeLabel()));
        }, center - 166, 128, 102, 18);

        cheatsButton = com.abysslauncher.essentials.ui.widget.AbyssButton.styled(Text.literal("Cheats: " + (allowCheats ? "ON" : "OFF")), b -> {
            allowCheats = !allowCheats;
            b.setMessage(Text.literal("Cheats: " + (allowCheats ? "ON" : "OFF")));
        }, center - 60, 128, 86, 18);

        privacyButton = com.abysslauncher.essentials.ui.widget.AbyssButton.styled(Text.literal("Perm: " + permission.displayLabel), b -> {
            permission = permission.next();
            EssentialsConfig.get().worldPermission = permission.apiValue;
            EssentialsConfig.save();
            b.setMessage(Text.literal("Perm: " + permission.displayLabel));
        }, center + 30, 128, 136, 18);

        shareAddrField = new TextFieldWidget(textRenderer, center - 168, 124, 240, 18, Text.literal("Shareable address"));
        shareAddrField.setMaxLength(AddressValidator.MAX_ADDRESS_LENGTH);
        shareAddrField.setPlaceholder(Text.literal("Playit / Tailscale / ZeroTier / LAN IP:port"));
        String saved = EssentialsConfig.get().savedTunnelAddress;
        if (saved != null && !saved.isBlank()) {
            shareAddrField.setText(saved);
        }

        addDrawableChild(modeButton);
        addDrawableChild(cheatsButton);
        addDrawableChild(privacyButton);
        addDrawableChild(shareAddrField);
        updateOptionVisibility(local);

        if (local.lanOpen() && !bottomModePicked && WorldInviteInbox.count() == 0 && worldState.incomingInvites.isEmpty()) {
            bottomMode = "dm";
        }

        refreshFriends();
        refreshParty(false);
        refreshRelay(false);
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

    private void updateOptionVisibility(WorldHostingHelper.LocalWorldSnapshot local) {
        boolean showOpenOptions = local.inSingleplayer() && !local.lanOpen();
        if (modeButton != null) modeButton.visible = showOpenOptions;
        if (cheatsButton != null) cheatsButton.visible = showOpenOptions;
        if (privacyButton != null) privacyButton.visible = showOpenOptions;
        if (shareAddrField != null) shareAddrField.visible = local.inSingleplayer() && local.lanOpen() && !worldState.hasActiveSession();
    }

    private void refreshFriends() {
        launcherApi.bootstrap().whenComplete((data, failure) -> {
            if (client == null) return;
            client.execute(() -> {
                if (failure != null) {
                    if (PortalApi.isAuthFailure(failure)) {
                        error = "Session expired. Sign in again in Abyss Launcher.";
                    }
                    return;
                }
                if (data != null && data.isJsonObject()) {
                    snapshot = data.getAsJsonObject();
                    partyState.updateFromBootstrapIfPresent(snapshot);
                    worldState.updateFromBootstrapIfPresent(snapshot);
                    NotificationService.observeSnapshot(snapshot);
                }
            });
        });
    }

    private void refreshParty(boolean force) {
        if (partyRequestPending) return;
        if (!force && partyState.backendStatus == PartyState.BackendStatus.UNAVAILABLE) return;
        partyRequestPending = true;
        partyApi.getParty().whenComplete((data, failure) -> {
            if (client == null) return;
            client.execute(() -> {
                partyRequestPending = false;
                if (failure != null) {
                    if (PartyApi.isEndpointMissing(failure)) partyState.markUnavailable();
                } else if (data != null && data.isJsonObject()) {
                    partyState.updateFromResponse(data.getAsJsonObject());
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
                        notice = "Free Tunnel + DM mode active. Popup key: [" + AbyssEssentialsClient.joinInviteKeyLabel() + "]";
                    } else {
                        error = messageOf(failure);
                    }
                } else if (data != null && data.isJsonObject()) {
                    worldState.updateFromResponse(data.getAsJsonObject());
                    if (worldState.hasActiveSession()) {
                        WorldHostingHelper.trackActiveRelaySession(worldState.sessionId);
                    }
                    error = "";
                    if (force) notice = "World hosting status synced.";
                    checkRelayHealth();
                }
            });
        });
    }

    private void checkRelayHealth() {
        worldApi.health().whenComplete((data, failure) -> {
            if (client == null) return;
            client.execute(() -> {
                if (failure != null) {
                    if (!WorldHostingApi.isEndpointMissing(failure)) {
                        relayServerHealthy = false;
                        relayHealthDetail = "Relay health check failed — Free Tunnel + DM available.";
                    }
                    return;
                }
                if (data != null && data.isJsonObject()) {
                    JsonObject obj = data.getAsJsonObject();
                    boolean available = !obj.has("relayAvailable") || bool(obj, "relayAvailable");
                    relayServerHealthy = available;
                    relayHealthDetail = available ? "" : "Relay offline — Free Tunnel + DM available.";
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
            com.abysslauncher.essentials.ui.widget.EssentialUi.drawRightDock(context, right + 6, Math.max(40, height / 2 - 58), mouseX, mouseY, "worlds");
        }
        context.drawCenteredTextWithShadow(textRenderer, "Friends' Worlds & Hosting", width / 2, 13, p.accent());
        context.drawCenteredTextWithShadow(textRenderer,
                "Perm: " + permission.displayLabel + "  •  Max " + WorldHostingHelper.getMaxPlayers() + " Players",
                width / 2, 24, p.textSecondary());

        WorldHostingHelper.LocalWorldSnapshot local = WorldHostingHelper.inspect(client);
        updateOptionVisibility(local);

        // 1. Local World Card
        AbyssUiHelper.drawCard(context, left + 12, 62, right - left - 24, 90, false,
                local.lanOpen() ? (local.joinsPaused() ? p.warning() : p.success()) : p.accent());

        if (!local.inSingleplayer()) {
            context.drawTextWithShadow(textRenderer, "Friend Worlds Viewer (" + ServerJoinHelper.getState() + ")", left + 22, 70, p.textPrimary());
            context.drawTextWithShadow(textRenderer, "Only friends' invited or shared worlds appear below.", left + 22, 84, p.textSecondary());
            context.drawTextWithShadow(textRenderer, "Default limit: " + local.maxPlayers() + " players (2–16 configurable).", left + 22, 97, p.textMuted());
            if (ServerJoinHelper.canReconnect()) {
                drawPill(context, right - 92, 70, 74, 16, p.surfaceAlt(), p.info(), "Reconnect", p.info());
                context.drawTextWithShadow(textRenderer, "Last: " + trim(ServerJoinHelper.getLastAddress(), 30), left + 22, 114, p.info());
            }
            if (PortalApi.isAuthExpired()) {
                context.drawTextWithShadow(textRenderer, "Session expired — sign in again in Abyss Launcher.", left + 22, 130, 0xFFF87171);
            }
        } else {
            context.drawTextWithShadow(textRenderer, "World: " + trim(local.worldName(), 22), left + 22, 69, 0xFFFFF4EF);
            String stateText = local.lanOpen()
                    ? (local.joinsPaused() ? "PAUSED" : "OPEN") + " • :" + local.lanPort() + " • " + local.playerCount() + "/" + local.maxPlayers()
                    : "CLOSED • " + local.gameMode().getName().toUpperCase() + " • " + local.playerCount() + "/" + local.maxPlayers();
            int stateCol = local.lanOpen() ? (local.joinsPaused() ? 0xFFFDE68A : 0xFF86EFAC) : 0xFFB9AAA4;
            context.drawTextWithShadow(textRenderer, stateText, left + 22, 82, stateCol);

            // Max player stepper (-  8  +)
            drawPill(context, right - 178, 69, 16, 16, EssentialUi.BTN_DARK, EssentialUi.BORDER_LIGHT, "-", EssentialUi.TEXT_WHITE);
            context.drawCenteredTextWithShadow(textRenderer, String.valueOf(local.maxPlayers()), right - 148, 73, EssentialUi.CYAN);
            drawPill(context, right - 134, 69, 16, 16, EssentialUi.BTN_DARK, EssentialUi.BORDER_LIGHT, "+", EssentialUi.TEXT_WHITE);

            if (!local.lanOpen()) {
                boolean confirming = "open-local".equals(confirmAction);
                drawPill(context, right - 104, 69, 86, 16,
                        confirming ? 0xFF3E2D0F : EssentialUi.GREEN,
                        confirming ? EssentialUi.YELLOW : EssentialUi.GREEN_TOP,
                        confirming ? "Confirm Host?" : "Host World",
                        0xFFFFFFFF);
                context.drawTextWithShadow(textRenderer, "Explicit consent required. Auto-revokes on exit.", left + 22, 102, EssentialUi.TEXT_MUTED);
            } else {
                // Pause/Resume Joins toggle
                drawPill(context, right - 104, 69, 86, 16,
                        local.joinsPaused() ? EssentialUi.GREEN : 0xFF3E2D0F,
                        local.joinsPaused() ? EssentialUi.GREEN_TOP : EssentialUi.YELLOW,
                        local.joinsPaused() ? "Resume Joins" : "Pause Joins",
                        0xFFFFFFFF);

                // Permission status + live address classification badge (y = 110 — ZERO collision with y=90 pills!)
                String rawAddr = shareAddrField != null ? shareAddrField.getText().trim() : "";
                if (!rawAddr.isBlank()) {
                    AddressValidator.AddressInfo info = AddressValidator.analyze(rawAddr);
                    String badge = info.valid() ? info.label() : info.error();
                    context.drawTextWithShadow(textRenderer, trim(badge, 40), left + 22, 110, info.valid() ? EssentialUi.CYAN : EssentialUi.DANGER);
                } else {
                    context.drawTextWithShadow(textRenderer, "Tunnel / LAN address (optional):", left + 22, 110, EssentialUi.TEXT_MUTED);
                }

                // Action pills right of text field (y = 124)
                if (!worldState.hasActiveSession()) {
                    drawPill(context, right - 102, 124, 42, 18, EssentialUi.BLUE, EssentialUi.BLUE_TOP, "Save", 0xFFFFFFFF);
                    drawPill(context, right - 56, 124, 38, 18, EssentialUi.BTN_DARK, EssentialUi.BORDER_LIGHT, "Clear", EssentialUi.TEXT_SOFT);
                }

                // Cleanly spaced right-side Share / Copy Local pills at y = 90..106
                boolean confirmPublic = "public-friends".equals(confirmAction);
                drawPill(context, right - 182, 90, 86, 16,
                        confirmPublic ? 0xFF3E2D0F : EssentialUi.BG_CARD_ACTIVE,
                        confirmPublic ? EssentialUi.YELLOW : EssentialUi.CYAN,
                        confirmPublic ? "Share All?" : "Share Friends",
                        confirmPublic ? EssentialUi.YELLOW : EssentialUi.CYAN);
                drawPill(context, right - 92, 90, 74, 16, EssentialUi.BTN_DARK, EssentialUi.CYAN, "Copy Local", EssentialUi.TEXT_WHITE);
            }
        }

        // 2. Relay / Tunnel / Auth Status Strip
        int relayY = 158;
        ConnectionSessionManager connState = WorldHostingHelper.connectionManager().session();
        ConnectionSessionManager.Phase connPhase = connState.phase();
        int stripColor = PortalApi.isAuthExpired() || connPhase == ConnectionSessionManager.Phase.FAILED ? p.danger()
                : connPhase == ConnectionSessionManager.Phase.CONNECTING_RELAY
                || connPhase == ConnectionSessionManager.Phase.RECONNECTING
                || connPhase == ConnectionSessionManager.Phase.JOINING ? p.warning()
                : worldState.backendStatus == WorldHostingState.BackendStatus.UNAVAILABLE || !relayServerHealthy ? p.info()
                : p.success();
        AbyssUiHelper.drawCard(context, left + 12, relayY, right - left - 24, 38, false, stripColor);

        if (PortalApi.isAuthExpired()) {
            context.drawTextWithShadow(textRenderer, "Auth Expired (HTTP 401)", left + 22, relayY + 7, p.danger());
            context.drawTextWithShadow(textRenderer, "Sign in again in Abyss Launcher to sync invites.", left + 22, relayY + 20, p.textSecondary());
        } else if (connPhase == ConnectionSessionManager.Phase.CONNECTING_RELAY
                || connPhase == ConnectionSessionManager.Phase.JOINING
                || connPhase == ConnectionSessionManager.Phase.RECONNECTING
                || relayConnecting) {
            String title = connPhase == ConnectionSessionManager.Phase.RECONNECTING ? "Reconnecting to Abyss Relay..."
                    : connPhase == ConnectionSessionManager.Phase.JOINING ? "Joining friend's world..."
                    : "Connecting to Abyss Relay...";
            context.drawTextWithShadow(textRenderer, title, left + 22, relayY + 7, p.warning());
            context.drawTextWithShadow(textRenderer, trim(connState.statusDetail(), 44), left + 22, relayY + 20, p.textSecondary());
        } else if (worldState.backendStatus == WorldHostingState.BackendStatus.UNAVAILABLE) {
            int tracked = WorldHostingHelper.trackedRecipientCount();
            String keyLabel = AbyssEssentialsClient.joinInviteKeyLabel();
            context.drawTextWithShadow(textRenderer, "Free Tunnel + DM Mode • Join Key: [" + keyLabel + "]", left + 22, relayY + 7, p.info());
            String sub = PlatformSupport.detect() == PlatformSupport.Platform.ANDROID_JAVA
                    ? trim(PlatformSupport.hostingAdvisory(PlatformSupport.Platform.ANDROID_JAVA), 44)
                    : (tracked > 0 ? tracked + " active DM invite(s) • Revokes on exit" : "Perm: " + permission.displayLabel + " • 30m invite expiry");
            context.drawTextWithShadow(textRenderer, sub, left + 22, relayY + 20, p.textSecondary());
            if (tracked > 0) {
                boolean confirmRevoke = "revoke-all".equals(confirmAction);
                drawPill(context, right - 126, relayY + 11, 58, 16,
                        confirmRevoke ? p.cardActive() : p.surfaceAlt(),
                        confirmRevoke ? p.danger() : p.accent(),
                        confirmRevoke ? "Sure?" : "Revoke",
                        confirmRevoke ? p.danger() : p.textPrimary());
            }
            drawPill(context, right - 64, relayY + 11, 48, 16, p.surfaceAlt(), p.warning(), "Retry", p.warning());
        } else if (worldState.hasActiveSession()) {
            var smSnap = WorldHostingHelper.stateMachine().snapshot();
            String dur = com.abysslauncher.essentials.connection.WorldShareStateMachine.formatDuration(smSnap.durationMs(System.currentTimeMillis()));
            String relayBadge = connPhase == ConnectionSessionManager.Phase.HOSTING_RELAY ? "HOSTING"
                    : connPhase == ConnectionSessionManager.Phase.FAILED ? "FAILED"
                    : smSnap.state().name();
            context.drawTextWithShadow(textRenderer,
                    relayBadge + " • " + worldState.guests.size() + "/" + worldState.maxPlayers + " • " + dur + (worldState.joinsPaused ? " (PAUSED)" : ""),
                    left + 22, relayY + 7, connPhase == ConnectionSessionManager.Phase.FAILED ? p.danger() : p.success());
            String codeOrAddr = !worldState.inviteCode.isBlank() ? "Code: " + worldState.inviteCode
                    : connPhase == ConnectionSessionManager.Phase.HOSTING_RELAY ? "Invites: " + WorldHostingHelper.trackedRecipientCount() + " • 1-click active"
                    : worldState.joinAddress;
            if (connPhase == ConnectionSessionManager.Phase.FAILED) {
                codeOrAddr = connState.lastError();
            }
            context.drawTextWithShadow(textRenderer, trim(codeOrAddr, 26), left + 22, relayY + 20,
                    connPhase == ConnectionSessionManager.Phase.FAILED ? p.danger() : p.info());
            if (!invitablePartyMemberUids().isEmpty()) {
                drawPill(context, right - 262, relayY + 11, 68, 16, p.surfaceAlt(), p.info(), "Inv Party", p.info());
            }
            boolean confirmRevAll = "revoke-all-relay".equals(confirmAction);
            drawPill(context, right - 190, relayY + 11, 68, 16,
                    confirmRevAll ? p.cardActive() : p.surfaceAlt(),
                    confirmRevAll ? p.warning() : p.accent(),
                    confirmRevAll ? "Sure?" : "Revoke All",
                    confirmRevAll ? p.warning() : p.textPrimary());
            String copyCandidate = !worldState.inviteCode.isBlank() ? worldState.inviteCode : worldState.joinAddress;
            if (!copyCandidate.isBlank()) {
                drawPill(context, right - 116, relayY + 11, 46, 16, p.surfaceAlt(), p.info(), "Copy", p.info());
            }
            boolean confirmStop = "stop-relay".equals(confirmAction);
            drawPill(context, right - 66, relayY + 11, 48, 16,
                    confirmStop ? p.cardActive() : p.surfaceAlt(),
                    confirmStop ? p.danger() : p.accent(),
                    confirmStop ? "Sure?" : "Stop",
                    confirmStop ? p.danger() : p.textPrimary());
        } else if (local.lanOpen()) {
            String title = !relayServerHealthy ? "Relay unavailable" : "Auto Relay ready";
            String subtitle = !relayServerHealthy ? relayHealthDetail
                    : PlatformSupport.detect() == PlatformSupport.Platform.ANDROID_JAVA
                    ? trim(PlatformSupport.hostingAdvisory(PlatformSupport.Platform.ANDROID_JAVA), 40)
                    : "Host via Abyss Relay or Free Tunnel DM.";
            context.drawTextWithShadow(textRenderer, title, left + 22, relayY + 7,
                    !relayServerHealthy ? p.warning() : p.textPrimary());
            context.drawTextWithShadow(textRenderer, trim(subtitle, 40), left + 22, relayY + 20, p.textSecondary());
            boolean confirmShare = "start-relay".equals(confirmAction);
            drawPill(context, right - 102, relayY + 11, 84, 16,
                    confirmShare ? p.cardActive() : p.surfaceAlt(),
                    confirmShare ? p.warning() : p.success(),
                    confirmShare ? "Confirm?" : "Host Relay",
                    confirmShare ? p.warning() : p.success());
        } else {
            String sub = PlatformSupport.detect() == PlatformSupport.Platform.ANDROID_JAVA
                    ? trim(PlatformSupport.hostingAdvisory(PlatformSupport.Platform.ANDROID_JAVA), 46)
                    : "Friends-only access • Auto-expiry & revocation";
            context.drawTextWithShadow(textRenderer, "Free Tunnel + DM Invite ready", left + 22, relayY + 7, p.info());
            context.drawTextWithShadow(textRenderer, sub, left + 22, relayY + 20, p.textSecondary());
        }

        // 3. Bottom section
        int sectionY = relayY + 46;
        String portalHost = session.portalUri().getHost();
        if (worldState.hasActiveSession()) {
            renderRelayBottomSection(context, left, right, sectionY, portalHost);
        } else {
            renderNonRelayBottomSection(context, left, right, sectionY, portalHost, local);
        }

        if (!notice.isBlank()) context.drawCenteredTextWithShadow(textRenderer, trim(notice, 64), width / 2, height - 30, p.success());
        if (!error.isBlank()) context.drawCenteredTextWithShadow(textRenderer, trim(error, 64), width / 2, height - 19, p.danger());
        super.render(context, mouseX, mouseY, delta);
    }

    private void renderNonRelayBottomSection(DrawContext context, int left, int right, int y,
                                             String portalHost, WorldHostingHelper.LocalWorldSnapshot local) {
        List<WorldInviteInbox.InviteEntry> dmInvites = WorldInviteInbox.all();
        int totalWorlds = dmInvites.size() + worldState.incomingInvites.size();
        List<JsonObject> friends = onlineFriends();
        List<WorldHostingHelper.ConnectedGuest> lanGuests = WorldHostingHelper.getConnectedGuests(client);

        boolean isInvites = "invites".equals(bottomMode);
        boolean isDm = "dm".equals(bottomMode);
        boolean isGuests = "guests".equals(bottomMode);

        drawPill(context, left + 12, y, 108, 16,
                isInvites ? EssentialUi.BG_CARD_ACTIVE : EssentialUi.BTN_DARK,
                isInvites ? EssentialUi.CYAN : EssentialUi.BORDER,
                "Worlds (" + totalWorlds + ")", isInvites ? EssentialUi.CYAN : EssentialUi.TEXT_SOFT);
        drawPill(context, left + 124, y, 112, 16,
                isDm ? EssentialUi.BG_CARD_ACTIVE : EssentialUi.BTN_DARK,
                isDm ? EssentialUi.BLUE_TOP : EssentialUi.BORDER,
                "DM Invite (" + friends.size() + ")", isDm ? EssentialUi.TEXT_WHITE : EssentialUi.TEXT_SOFT);
        drawPill(context, left + 240, y, 108, 16,
                isGuests ? EssentialUi.GREEN : EssentialUi.BTN_DARK,
                isGuests ? EssentialUi.GREEN_TOP : EssentialUi.BORDER,
                "Guests (" + lanGuests.size() + ")", isGuests ? 0xFFFFFFFF : EssentialUi.TEXT_SOFT);
        y += 22;

        int maxRows = Math.max(0, (height - 42 - y) / 36);
        if (isGuests) {
            if (!local.lanOpen()) {
                context.drawTextWithShadow(textRenderer, "Open your local world to manage connected guests.", left + 16, y + 6, 0xFFB9AAA4);
                return;
            }
            if (lanGuests.isEmpty()) {
                context.drawTextWithShadow(textRenderer, "No guests connected right now.", left + 20, y + 6, 0xFFA3948E);
                return;
            }
            for (int i = 0; i < Math.min(lanGuests.size(), maxRows); i++) {
                var guest = lanGuests.get(i);
                String key = "kick-local:" + guest.uuid();
                boolean confirming = key.equals(confirmAction);
                drawAvatarRow(context, left + 12, right - 12, y, null, portalHost, guest.name(), "Connected guest", 2);
                drawPill(context, right - 66, y + 9, 48, 16,
                        confirming ? 0xFF4C1D1D : 0xFF2B1C1D,
                        confirming ? 0xFFF87171 : 0xFFFF8A55,
                        confirming ? "Sure?" : "Kick",
                        confirming ? 0xFFFECACA : 0xFFFFA97A);
                y += 36;
            }
            return;
        }

        if (isInvites) {
            if (totalWorlds == 0) {
                context.drawTextWithShadow(textRenderer, "No friend worlds shared right now.", left + 20, y + 6, 0xFFA3948E);
                context.drawTextWithShadow(textRenderer, "Invites pop up bottom-right & appear here.", left + 20, y + 20, 0xFF92817B);
                return;
            }
            long now = System.currentTimeMillis();
            int drawn = 0;
            for (WorldInviteInbox.InviteEntry entry : dmInvites) {
                if (drawn >= maxRows) break;
                long minsLeft = Math.max(1L, (entry.expiresAtMs() - now + 59_999L) / 60_000L);
                String sub = entry.scope().badge + " • " + entry.worldName() + " • Max " + entry.maxPlayers() + " • " + minsLeft + "m";
                drawAvatarRow(context, left + 12, right - 12, y, entry.hostProfile(), portalHost, entry.hostName(), sub, entry.publicToFriends() ? 2 : 1);
                drawPill(context, right - 92, y + 9, 48, 16, 0xFF12382D, 0xFF34D399, "Join", 0xFF86EFAC);
                drawPill(context, right - 40, y + 9, 22, 16, 0xFF3B1919, 0xFFF87171, "×", 0xFFFECACA);
                y += 36;
                drawn++;
            }
            for (int i = 0; i < worldState.incomingInvites.size() && drawn < maxRows; i++) {
                JsonObject invite = worldState.incomingInvites.get(i);
                String hostName = string(invite, "fromUsername", "Friend");
                String wName = string(invite, "worldName");
                String sub = "RELAY • " + (wName.isBlank() ? "World invite" : wName);
                drawAvatarRow(context, left + 12, right - 12, y, invite, portalHost, hostName, sub, 2);
                String addr = WorldHostingState.inviteJoinAddress(invite);
                drawPill(context, right - 118, y + 9, 48, 16, 0xFF12382D, 0xFF34D399,
                        ServerJoinHelper.isValidAddress(addr) ? "Join" : "Accept", 0xFF86EFAC);
                drawPill(context, right - 66, y + 9, 48, 16, 0xFF3B1919, 0xFFF87171, "Decline", 0xFFFECACA);
                y += 36;
                drawn++;
            }
        } else {
            if (!local.lanOpen()) {
                context.drawTextWithShadow(textRenderer, "Open local world first, then enter your tunnel address above.", left + 16, y + 6, 0xFFB9AAA4);
                return;
            }
            if (friends.isEmpty()) {
                context.drawTextWithShadow(textRenderer, "No online friends to invite right now.", left + 20, y + 6, 0xFFA3948E);
                return;
            }
            for (int i = 0; i < Math.min(friends.size(), maxRows); i++) {
                JsonObject f = friends.get(i);
                String uid = friendUid(f);
                boolean cooling = isCoolingDown(uid);
                drawAvatarRow(context, left + 12, right - 12, y, f, portalHost,
                        string(f, "username", "Player"), bool(f, "inGame") ? "In game" : "Online", bool(f, "inGame") ? 2 : 1);
                drawPill(context, right - 82, y + 9, 64, 16,
                        cooling ? 0xFF1F2937 : 0xFF12382D,
                        cooling ? 0xFF64748B : 0xFF34D399,
                        cooling ? "Sent" : "DM Invite",
                        cooling ? 0xFF94A3B8 : 0xFF86EFAC);
                y += 36;
            }
        }
    }

    private void renderRelayBottomSection(DrawContext context, int left, int right, int y, String portalHost) {
        if (!worldState.guests.isEmpty()) {
            context.drawTextWithShadow(textRenderer, "Active guests (" + worldState.guests.size() + "/" + worldState.maxPlayers + ")", left + 16, y, 0xFF34D399);
            y += 14;
            int maxGuests = Math.min(worldState.guests.size(), 2);
            for (int i = 0; i < maxGuests; i++) {
                JsonObject guest = worldState.guests.get(i);
                String gUid = WorldHostingState.guestUid(guest);
                drawAvatarRow(context, left + 12, right - 12, y, guest, portalHost, string(guest, "username", "Guest"), "Connected guest", 2);
                if (!gUid.isBlank()) {
                    boolean confirming = ("kick:" + gUid).equals(confirmAction);
                    drawPill(context, right - 66, y + 9, 48, 16,
                            confirming ? 0xFF4C1D1D : 0xFF2B1C1D,
                            confirming ? 0xFFF87171 : 0xFFFF8A55,
                            confirming ? "Sure?" : "Kick",
                            confirming ? 0xFFFECACA : 0xFFFFA97A);
                }
                y += 36;
            }
            y += 4;
        }
        context.drawTextWithShadow(textRenderer, "Invite online friends (1-click)", left + 16, y, 0xFFFF7A36);
        y += 14;
        List<JsonObject> friends = onlineFriends();
        int maxRows = Math.max(0, (height - 42 - y) / 36);
        if (friends.isEmpty()) {
            context.drawTextWithShadow(textRenderer, "No online friends available to invite.", left + 20, y + 6, 0xFFA3948E);
            return;
        }
        for (int i = 0; i < Math.min(friends.size(), maxRows); i++) {
            JsonObject f = friends.get(i);
            String uid = friendUid(f);
            boolean cooling = isCoolingDown(uid);
            drawAvatarRow(context, left + 12, right - 12, y, f, portalHost,
                    string(f, "username", "Player"), bool(f, "inGame") ? "In game" : "Online", bool(f, "inGame") ? 2 : 1);
            drawPill(context, right - 66, y + 9, 48, 16,
                    cooling ? 0xFF1F2937 : 0xFF1E293B,
                    cooling ? 0xFF64748B : 0xFF38BDF8,
                    cooling ? "Sent" : "Invite",
                    cooling ? 0xFF94A3B8 : 0xFFBAE6FD);
            y += 36;
        }
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (super.mouseClicked(x, y, button)) return true;
        int left = Math.max(10, width / 2 - 190);
        int right = Math.min(width - 10, width / 2 + 190);
        if (right + 28 <= width && com.abysslauncher.essentials.ui.widget.EssentialUi.clickRightDock(
                client, this, right + 6, Math.max(40, height / 2 - 58), x, y, "worlds")) {
            return true;
        }
        WorldHostingHelper.LocalWorldSnapshot local = WorldHostingHelper.inspect(client);

        // Reconnect pill when not in singleplayer
        if (!local.inSingleplayer() && ServerJoinHelper.canReconnect() && y >= 70 && y <= 86 && x >= right - 92 && x <= right - 18 && client != null) {
            String err = ServerJoinHelper.reconnect(client);
            if (err != null) error = err;
            return true;
        }

        // Local card controls
        if (local.inSingleplayer()) {
            if (y >= 69 && y <= 85) {
                if (x >= right - 178 && x <= right - 162) {
                    stepMaxPlayers(-1);
                    return true;
                }
                if (x >= right - 134 && x <= right - 118) {
                    stepMaxPlayers(1);
                    return true;
                }
                if (!local.lanOpen() && x >= right - 104 && x <= right - 18) {
                    if ("open-local".equals(confirmAction)) {
                        confirmAction = "";
                        var res = WorldHostingHelper.openLocalWorld(client, MODES[modeIndex], allowCheats);
                        if (res.ok()) {
                            error = "";
                            WorldHostingHelper.LocalWorldSnapshot updated = WorldHostingHelper.inspect(client);
                            if (worldState.backendStatus != WorldHostingState.BackendStatus.UNAVAILABLE && relayServerHealthy) {
                                notice = "World opened (:" + res.port() + ") — connecting to Abyss Relay...";
                                startRelaySession(updated);
                            } else {
                                notice = "Local world opened on port " + res.port() + " (max " + WorldHostingHelper.getMaxPlayers() + ").";
                                if (!bottomModePicked && WorldInviteInbox.totalCount() == 0 && worldState.incomingInvites.isEmpty()) bottomMode = "dm";
                            }
                        } else {
                            error = res.error() == null ? "Failed to open local world." : res.error();
                        }
                    } else {
                        confirmAction = "open-local";
                        notice = worldState.backendStatus == WorldHostingState.BackendStatus.UNAVAILABLE
                                ? "Click Confirm Host? to open world (Free Tunnel + DM mode)."
                                : "Click Confirm Host? to open world & start Abyss Relay.";
                        error = "";
                    }
                    return true;
                }
                if (local.lanOpen() && x >= right - 104 && x <= right - 18) {
                    boolean next = !local.joinsPaused();
                    WorldHostingHelper.setJoinsPaused(next);
                    if (worldState.hasActiveSession()) {
                        runRelayCall(worldApi.setJoinsPaused(worldState.sessionId, next),
                                next ? "New joins paused (local + relay)." : "New joins resumed (local + relay).");
                    } else {
                        notice = next ? "New joins paused temporarily." : "New joins resumed.";
                    }
                    return true;
                }
            }
            if (local.lanOpen() && y >= 90 && y <= 106) {
                if (x >= right - 182 && x <= right - 96) {
                    if ("public-friends".equals(confirmAction)) {
                        confirmAction = "";
                        shareToFriends(local);
                    } else {
                        confirmAction = "public-friends";
                        notice = "Click Share All? to broadcast (" + permission.displayLabel + ") ONLY to your friends.";
                        error = "";
                    }
                    return true;
                }
                if (x >= right - 92 && x <= right - 18 && client != null) {
                    client.keyboard.setClipboard("127.0.0.1:" + local.lanPort());
                    notice = "Copied 127.0.0.1:" + local.lanPort() + " to clipboard.";
                    error = "";
                    return true;
                }
            }
            if (local.lanOpen() && !worldState.hasActiveSession() && y >= 124 && y <= 142) {
                if (x >= right - 102 && x <= right - 60) {
                    saveTunnelAddressIfValid(true);
                    return true;
                }
                if (x >= right - 56 && x <= right - 18) {
                    if (shareAddrField != null) shareAddrField.setText("");
                    EssentialsConfig.get().savedTunnelAddress = "";
                    EssentialsConfig.save();
                    notice = "Cleared saved tunnel address.";
                    return true;
                }
            }
        }

        // Relay / status strip
        int relayY = 158;
        if (y >= relayY + 11 && y <= relayY + 27) {
            if (worldState.backendStatus == WorldHostingState.BackendStatus.UNAVAILABLE) {
                if (WorldHostingHelper.trackedRecipientCount() > 0 && x >= right - 126 && x <= right - 68) {
                    if ("revoke-all".equals(confirmAction)) {
                        confirmAction = "";
                        WorldHostingHelper.cleanupAndRevokeActiveSession();
                        notice = "Revoked active DM invites.";
                    } else {
                        confirmAction = "revoke-all";
                        notice = "Click Sure? to send revoke notices to invited friends.";
                    }
                    return true;
                }
                if (x >= right - 64 && x <= right - 16) {
                    refreshRelay(true);
                    return true;
                }
            }
            if (worldState.hasActiveSession()) {
                if (!invitablePartyMemberUids().isEmpty() && x >= right - 262 && x <= right - 194) {
                    inviteAllParty();
                    return true;
                }
                if (x >= right - 190 && x <= right - 122) {
                    if ("revoke-all-relay".equals(confirmAction)) {
                        confirmAction = "";
                        runRelayCall(worldApi.revokeAll(worldState.sessionId), "Revoked all pending invitations.");
                    } else {
                        confirmAction = "revoke-all-relay";
                        notice = "Click Sure? to revoke all pending invitations.";
                    }
                    return true;
                }
                String copyVal = !worldState.inviteCode.isBlank() ? worldState.inviteCode : worldState.joinAddress;
                if (!copyVal.isBlank() && x >= right - 116 && x <= right - 70 && client != null) {
                    client.keyboard.setClipboard(copyVal);
                    notice = "Copied relay invite to clipboard.";
                    return true;
                }
                if (x >= right - 66 && x <= right - 18) {
                    if ("stop-relay".equals(confirmAction)) {
                        confirmAction = "";
                        WorldHostingHelper.setRelayOnlyMode(false);
                        WorldHostingHelper.trackActiveRelaySession("", 0);
                        WorldHostingHelper.stateMachine().cancel();
                        WorldHostingHelper.connectionManager().stop();
                        runRelayCall(worldApi.stop(worldState.sessionId), "World hosting session stopped.");
                    } else {
                        confirmAction = "stop-relay";
                        notice = "Click Sure? to stop hosting.";
                    }
                    return true;
                }
            } else if (local.lanOpen() && worldState.backendStatus != WorldHostingState.BackendStatus.UNAVAILABLE
                    && x >= right - 102 && x <= right - 18) {
                if ("start-relay".equals(confirmAction)) {
                    confirmAction = "";
                    startRelaySession(local);
                } else {
                    confirmAction = "start-relay";
                    notice = "Click Confirm? to start automatic Abyss Relay hosting.";
                }
                return true;
            }
        }

        // Bottom section
        int sectionY = relayY + 46;
        if (worldState.hasActiveSession()) {
            return handleRelayBottomClick(x, y, right, sectionY);
        }
        if (y >= sectionY && y <= sectionY + 16) {
            if (x >= left + 12 && x <= left + 120) { bottomMode = "invites"; bottomModePicked = true; return true; }
            if (x >= left + 124 && x <= left + 236) { bottomMode = "dm"; bottomModePicked = true; return true; }
            if (x >= left + 240 && x <= left + 348) { bottomMode = "guests"; bottomModePicked = true; return true; }
        }
        int rowY = sectionY + 22;
        int maxRows = Math.max(0, (height - 42 - rowY) / 36);
        if ("guests".equals(bottomMode)) {
            List<WorldHostingHelper.ConnectedGuest> lanGuests = WorldHostingHelper.getConnectedGuests(client);
            for (int i = 0; i < Math.min(lanGuests.size(), maxRows); i++) {
                var guest = lanGuests.get(i);
                if (y >= rowY && y <= rowY + 34 && x >= right - 66 && x <= right - 18) {
                    String key = "kick-local:" + guest.uuid();
                    if (key.equals(confirmAction)) {
                        confirmAction = "";
                        boolean kicked = WorldHostingHelper.kickGuest(client, guest.uuid(), "Removed from world by host.");
                        notice = kicked ? "Removed " + guest.name() + "." : "Guest already disconnected.";
                    } else {
                        confirmAction = key;
                        notice = "Click Sure? to kick " + guest.name() + ".";
                    }
                    return true;
                }
                rowY += 36;
            }
            return false;
        }
        if ("invites".equals(bottomMode)) {
            int drawn = 0;
            for (WorldInviteInbox.InviteEntry entry : WorldInviteInbox.all()) {
                if (drawn >= maxRows) break;
                if (y >= rowY && y <= rowY + 34) {
                    if (x >= right - 92 && x <= right - 44 && client != null) {
                        String err = ServerJoinHelper.join(client, entry.hostName(), entry.address());
                        if (err != null) error = err;
                        return true;
                    }
                    if (x >= right - 40 && x <= right - 18) {
                        WorldInviteInbox.dismiss(entry.id());
                        notice = "Dismissed invite from " + entry.hostName() + ".";
                        return true;
                    }
                }
                rowY += 36;
                drawn++;
            }
            for (int i = 0; i < worldState.incomingInvites.size() && drawn < maxRows; i++) {
                JsonObject invite = worldState.incomingInvites.get(i);
                String inviteId = WorldHostingState.inviteId(invite);
                if (y >= rowY && y <= rowY + 34 && !inviteId.isBlank()) {
                    if (x >= right - 118 && x <= right - 70) {
                        String addr = WorldHostingState.inviteJoinAddress(invite);
                        if (ServerJoinHelper.isValidAddress(addr) && client != null) {
                            String err = ServerJoinHelper.join(client, string(invite, "fromUsername", "Friend"), addr);
                            if (err != null) error = err;
                        } else {
                            joinRelayInvite(inviteId, string(invite, "fromUsername", "Friend"));
                        }
                        return true;
                    }
                    if (x >= right - 66 && x <= right - 18) {
                        runRelayCall(worldApi.respond(inviteId, "decline"), "World invite declined.");
                        return true;
                    }
                }
                rowY += 36;
                drawn++;
            }
        } else if (local.lanOpen()) {
            List<JsonObject> friends = onlineFriends();
            for (int i = 0; i < Math.min(friends.size(), maxRows); i++) {
                JsonObject f = friends.get(i);
                if (y >= rowY && y <= rowY + 34 && x >= right - 82 && x <= right - 18) {
                    sendDmWorldInvite(f, local, WorldInviteInbox.PermissionScope.INVITE_ONLY);
                    return true;
                }
                rowY += 36;
            }
        }
        return false;
    }

    private void stepMaxPlayers(int delta) {
        int current = WorldHostingHelper.getMaxPlayers();
        int idx = 0;
        for (int i = 0; i < PLAYER_LIMIT_PRESETS.length; i++) {
            if (PLAYER_LIMIT_PRESETS[i] >= current) { idx = i; break; }
            idx = i;
        }
        int nextIdx = Math.max(0, Math.min(PLAYER_LIMIT_PRESETS.length - 1, idx + delta));
        WorldHostingHelper.setMaxPlayers(PLAYER_LIMIT_PRESETS[nextIdx]);
        notice = "Max players set to " + PLAYER_LIMIT_PRESETS[nextIdx] + ".";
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
        if (announce) {
            error = "";
            notice = "Saved " + info.label() + " address.";
        }
    }

    private void shareToFriends(WorldHostingHelper.LocalWorldSnapshot local) {
        String raw = shareAddrField != null ? shareAddrField.getText().trim() : "";
        AddressValidator.AddressInfo info = AddressValidator.analyze(raw);
        if (!info.valid()) {
            error = info.error();
            return;
        }
        saveTunnelAddressIfValid(false);
        WorldInviteInbox.PermissionScope scope = permission == WorldInviteInbox.PermissionScope.INVITE_ONLY
                ? WorldInviteInbox.PermissionScope.FRIENDS_ONLY : permission;
        List<JsonObject> targets = scope == WorldInviteInbox.PermissionScope.PUBLIC_FRIENDS ? allFriends() : onlineFriends();
        if (targets.isEmpty()) {
            notice = "No friends available to notify right now.";
            return;
        }
        String body = WorldInviteInbox.formatInviteMessage(local.worldName(), info.normalized(), scope, local.maxPlayers(), System.currentTimeMillis());
        AtomicInteger ok = new AtomicInteger();
        AtomicInteger fail = new AtomicInteger();
        long until = System.currentTimeMillis() + INVITE_COOLDOWN_MS;
        List<CompletableFuture<Void>> futures = new ArrayList<>();
        for (JsonObject f : targets) {
            String uid = friendUid(f);
            if (uid.isBlank() || isCoolingDown(uid)) continue;
            inviteCooldowns.put(uid, until);
            futures.add(chatApi.send(uid, body).handle((ignored, err) -> {
                if (err == null) {
                    ok.incrementAndGet();
                    WorldHostingHelper.trackActiveInvite(local.worldName(), info.normalized(), uid);
                } else {
                    fail.incrementAndGet();
                    inviteCooldowns.remove(uid);
                }
                return null;
            }));
        }
        if (futures.isEmpty()) {
            notice = "Already shared with friends a moment ago.";
            return;
        }
        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).whenComplete((ignored, unused) -> {
            if (client == null) return;
            client.execute(() -> {
                error = "";
                notice = fail.get() == 0
                        ? "Shared (" + scope.displayLabel + ") with " + ok.get() + " friends (max " + local.maxPlayers() + ")!"
                        : "Shared with " + ok.get() + " friends (" + fail.get() + " failed).";
            });
        });
    }

    private void sendDmWorldInvite(JsonObject friend, WorldHostingHelper.LocalWorldSnapshot local, WorldInviteInbox.PermissionScope scope) {
        String uid = friendUid(friend);
        if (uid.isBlank()) { error = "This friend has no ID."; return; }
        if (isCoolingDown(uid)) { notice = "Already sent an invite a moment ago."; return; }
        String raw = shareAddrField != null ? shareAddrField.getText().trim() : "";
        AddressValidator.AddressInfo info = AddressValidator.analyze(raw);
        if (!info.valid()) {
            error = info.error();
            return;
        }
        saveTunnelAddressIfValid(false);
        inviteCooldowns.put(uid, System.currentTimeMillis() + INVITE_COOLDOWN_MS);
        String body = WorldInviteInbox.formatInviteMessage(local.worldName(), info.normalized(), scope, local.maxPlayers(), System.currentTimeMillis());
        chatApi.send(uid, body).whenComplete((ignored, failure) -> {
            if (client == null) return;
            client.execute(() -> {
                if (failure != null) {
                    inviteCooldowns.remove(uid);
                    error = messageOf(failure);
                } else {
                    WorldHostingHelper.trackActiveInvite(local.worldName(), info.normalized(), uid);
                    error = "";
                    notice = "Sent world invite DM to " + string(friend, "username", "friend") + "!";
                }
            });
        });
    }

    private boolean handleRelayBottomClick(double x, double y, int right, int startY) {
        int curY = startY;
        if (!worldState.guests.isEmpty()) {
            curY += 14;
            int maxGuests = Math.min(worldState.guests.size(), 2);
            for (int i = 0; i < maxGuests; i++) {
                JsonObject guest = worldState.guests.get(i);
                String gUid = WorldHostingState.guestUid(guest);
                if (!gUid.isBlank() && y >= curY && y <= curY + 34 && x >= right - 66 && x <= right - 18) {
                    String key = "kick:" + gUid;
                    if (key.equals(confirmAction)) {
                        confirmAction = "";
                        String gName = string(guest, "username", "");
                        if (!gName.isBlank()) {
                            WorldHostingHelper.kickGuestByName(client, gName, "Removed from world by host.");
                        }
                        runRelayCall(worldApi.kick(worldState.sessionId, gUid), "Guest removed from world.");
                    } else {
                        confirmAction = key;
                        notice = "Click Sure? to remove " + string(guest, "username", "guest") + ".";
                    }
                    return true;
                }
                curY += 36;
            }
            curY += 4;
        }
        curY += 14;
        List<JsonObject> friends = onlineFriends();
        int maxRows = Math.max(0, (height - 42 - curY) / 36);
        for (int i = 0; i < Math.min(friends.size(), maxRows); i++) {
            JsonObject f = friends.get(i);
            String uid = friendUid(f);
            if (!uid.isBlank() && !isCoolingDown(uid) && y >= curY && y <= curY + 34 && x >= right - 66 && x <= right - 18) {
                inviteCooldowns.put(uid, System.currentTimeMillis() + INVITE_COOLDOWN_MS);
                runRelayCall(worldApi.invite(worldState.sessionId, uid), "Invited " + string(f, "username", "friend") + " to your world.");
                return true;
            }
            curY += 36;
        }
        return false;
    }

    private void inviteAllParty() {
        List<String> targets = invitablePartyMemberUids();
        if (targets.isEmpty() || !worldState.hasActiveSession()) {
            notice = "No other party members available to invite.";
            return;
        }
        AtomicInteger ok = new AtomicInteger();
        AtomicInteger fail = new AtomicInteger();
        long until = System.currentTimeMillis() + INVITE_COOLDOWN_MS;
        List<CompletableFuture<Void>> futures = new ArrayList<>();
        for (String uid : targets) {
            inviteCooldowns.put(uid, until);
            futures.add(worldApi.invite(worldState.sessionId, uid)
                    .handle((ignored, err) -> {
                        if (err == null) ok.incrementAndGet();
                        else fail.incrementAndGet();
                        return null;
                    }));
        }
        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).whenComplete((ignored, unused) -> {
            if (client == null) return;
            client.execute(() -> {
                error = "";
                notice = fail.get() == 0
                        ? "Invited all " + ok.get() + " party members!"
                        : "Invited " + ok.get() + " party members (" + fail.get() + " failed).";
            });
        });
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        boolean typing = shareAddrField != null && shareAddrField.isFocused();
        if (!typing) {
            if (AbyssEssentialsClient.matchesOpenWorldHost(keyCode, scanCode)) {
                close();
                return true;
            }
            if (AbyssEssentialsClient.matchesJoinWorldInvite(keyCode, scanCode) && client != null) {
                AbyssEssentialsClient.joinLatestWorldInvite(client);
                return true;
            }
            if (AbyssEssentialsClient.matchesOpenCosmetics(keyCode, scanCode) && client != null) {
                client.setScreen(new CosmeticsScreen(session));
                return true;
            }
            String tab = AbyssEssentialsClient.matchedTab(keyCode, scanCode);
            if (tab != null && client != null) {
                client.setScreen(new AbyssFriendsScreen(session, tab));
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void startRelaySession(WorldHostingHelper.LocalWorldSnapshot local) {
        if (relayConnecting) return;
        relayConnecting = true;
        error = "";
        notice = "Starting Abyss Relay session...";
        String mcVer = client != null ? client.getGameVersion() : "1.21.4";
        worldApi.createSession(local.worldName(), mcVer, local.lanPort(),
                permission.apiValue, allowCheats, modeLabel(), local.maxPlayers())
                .whenComplete((data, failure) -> {
                    if (client == null) { relayConnecting = false; return; }
                    client.execute(() -> {
                        if (failure != null) {
                            relayConnecting = false;
                            if (WorldHostingApi.isEndpointMissing(failure)) {
                                worldState.markUnavailable();
                                error = "";
                                notice = "Relay backend unavailable — Free Tunnel + DM Invite active!";
                            } else {
                                error = messageOf(failure);
                            }
                            return;
                        }
                        if (data == null || !data.isJsonObject()) {
                            relayConnecting = false;
                            error = "Invalid relay session response.";
                            return;
                        }
                        JsonObject obj = data.getAsJsonObject();
                        worldState.updateFromResponse(obj);
                        final String sid = worldState.sessionId;
                        if (!sid.isBlank()) {
                            WorldHostingHelper.trackActiveRelaySession(sid, local.lanPort());
                        }
                        ConnectionProvider.RelayCredentials creds =
                                WorldHostingApi.parseRelayCredentials(obj, sid, "hostToken");
                        if (creds == null) {
                            relayConnecting = false;
                            error = "";
                            notice = "Session registered (no relay token returned — legacy mode).";
                            return;
                        }
                        Thread t = new Thread(() -> {
                            AbyssConnectionManager mgr = WorldHostingHelper.connectionManager();
                            try {
                                ConnectionProvider.HostEndpoint ep = mgr.startHost(
                                        local.lanPort(),
                                        creds,
                                        () -> {
                                            if (!sid.isBlank()) worldApi.heartbeat(sid);
                                        },
                                        () -> {
                                            // BUG-3 fix: Refresh hostToken and reopen relay tunnel on network switch.
                                            WorldHostingHelper.attemptHostRelayRecovery(client, sid, local.lanPort(),
                                                    msg -> notice = msg);
                                        }
                                );
                                WorldHostingHelper.setRelayOnlyMode(true);
                                if (client != null) {
                                    client.execute(() -> {
                                        relayConnecting = false;
                                        error = "";
                                        notice = "Relay active (" + ep.providerName() + ") — LAN protected, invite friends now!";
                                    });
                                }
                            } catch (Exception ex) {
                                WorldHostingHelper.setRelayOnlyMode(false);
                                WorldHostingHelper.trackActiveRelaySession("", 0);
                                // Never leave a dead session registered on the backend.
                                if (!sid.isBlank()) worldApi.stop(sid);
                                if (client != null) {
                                    client.execute(() -> {
                                        relayConnecting = false;
                                        worldState.session = null;
                                        worldState.sessionId = "";
                                        relayServerHealthy = false;
                                        relayHealthDetail = "Relay unreachable — Free Tunnel + DM available.";
                                        error = "Relay unreachable: " + messageOf(ex);
                                    });
                                }
                            }
                        }, "abyss-relay-start-host");
                        t.setDaemon(true);
                        t.start();
                    });
                });
    }

    private void joinRelayInvite(String inviteId, String fallbackHostName) {
        if (relayConnecting) return;
        relayConnecting = true;
        error = "";
        notice = "Validating invite & connecting...";
        WorldHostingHelper.joinRelayInvite(
                client,
                inviteId,
                fallbackHostName,
                msg -> notice = msg,
                err -> {
                    relayConnecting = false;
                    if (err != null && err.contains("404")) {
                        runRelayCall(worldApi.respond(inviteId, "accept"), "World invite accepted.");
                    } else {
                        error = err;
                    }
                }
        );
    }

    private void runRelayCall(CompletableFuture<JsonElement> call, String successMsg) {
        call.whenComplete((data, failure) -> {
            if (client == null) return;
            client.execute(() -> {
                if (failure != null) {
                    if (WorldHostingApi.isEndpointMissing(failure)) {
                        worldState.markUnavailable();
                        error = "";
                        notice = "Free Tunnel + DM Invite active!";
                    } else {
                        error = messageOf(failure);
                    }
                    return;
                }
                error = "";
                notice = successMsg;
                if (data != null && data.isJsonObject() && (data.getAsJsonObject().has("session") || data.getAsJsonObject().has("invites"))) {
                    worldState.updateFromResponse(data.getAsJsonObject());
                    if (worldState.hasActiveSession()) {
                        WorldHostingHelper.trackActiveRelaySession(worldState.sessionId);
                    }
                } else {
                    refreshRelay(true);
                }
            });
        });
    }

    private List<String> invitablePartyMemberUids() {
        List<String> list = new ArrayList<>();
        if (!partyState.inParty()) return list;
        String myUid = selfUid();
        for (JsonObject m : partyState.members) {
            String uid = PartyState.memberUid(m);
            if (!uid.isBlank() && !uid.equals(myUid) && !isCoolingDown(uid)) list.add(uid);
        }
        return list;
    }

    private boolean isCoolingDown(String uid) {
        Long until = inviteCooldowns.get(uid);
        return until != null && System.currentTimeMillis() < until;
    }

    private String selfUid() {
        JsonObject profile = snapshot.has("profile") && snapshot.get("profile").isJsonObject()
                ? snapshot.getAsJsonObject("profile") : null;
        String uid = string(profile, "uid");
        return uid.isBlank() ? string(profile, "id") : uid;
    }

    private static String friendUid(JsonObject f) {
        String id = string(f, "id");
        return id.isBlank() ? string(f, "uid") : id;
    }

    private void drawAvatarRow(DrawContext context, int left, int right, int y, JsonObject player,
                               String portalHost, String name, String sub, int rank) {
        ThemePalette p = ThemeRegistry.activePalette();
        AbyssUiHelper.drawCard(context, left, y, right - left, 34, false, rank == 2 ? p.info() : p.success());
        PlayerHeadRenderer.draw(context, textRenderer, player, name, portalHost, left + 8, y + 7, 20, rank);
        context.drawTextWithShadow(textRenderer, trim(name, 22), left + 35, y + 6, p.textPrimary());
        context.drawTextWithShadow(textRenderer, trim(sub, 34), left + 35, y + 19, p.textSecondary());
    }

    private void drawPill(DrawContext context, int x, int y, int w, int h, int bg, int border, String label, int textColor) {
        AbyssUiHelper.drawPill(context, textRenderer, x, y, w, h, bg, border, label, textColor);
    }

    private List<JsonObject> allFriends() {
        List<JsonObject> list = new ArrayList<>();
        JsonArray arr = snapshot.has("friends") && snapshot.get("friends").isJsonArray()
                ? snapshot.getAsJsonArray("friends") : new JsonArray();
        for (JsonElement el : arr) {
            if (el.isJsonObject()) list.add(el.getAsJsonObject());
        }
        return list;
    }

    private List<JsonObject> onlineFriends() {
        List<JsonObject> list = new ArrayList<>();
        for (JsonObject f : allFriends()) {
            if (bool(f, "online") || bool(f, "inGame")) list.add(f);
        }
        list.sort(Comparator.comparingInt((JsonObject f) -> bool(f, "inGame") ? 2 : 1).reversed());
        return list;
    }

    private String alertsLabel() {
        return "World Alerts" + (EssentialsConfig.get().muteWorldInvite ? " OFF" : " ON");
    }

    private String modeLabel() {
        String name = MODES[modeIndex].getName();
        return Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    private static String string(JsonObject obj, String key) { return string(obj, key, ""); }

    private static String string(JsonObject obj, String key, String fallback) {
        try {
            return obj != null && obj.has(key) && !obj.get(key).isJsonNull()
                    ? PlainText.sanitize(obj.get(key).getAsString().trim()) : fallback;
        }
        catch (RuntimeException ignored) { return fallback; }
    }

    private static boolean bool(JsonObject obj, String key) {
        try { return obj != null && obj.has(key) && obj.get(key).getAsBoolean(); } catch (RuntimeException ignored) { return false; }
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
