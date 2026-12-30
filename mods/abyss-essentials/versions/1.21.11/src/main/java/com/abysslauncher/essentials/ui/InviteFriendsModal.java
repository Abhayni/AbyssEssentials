package com.abysslauncher.essentials.ui;

import com.abysslauncher.essentials.AbyssEssentialsClient;
import com.abysslauncher.essentials.api.LauncherApi;
import com.abysslauncher.essentials.api.PortalApi;
import com.abysslauncher.essentials.auth.PortalSession;
import com.abysslauncher.essentials.chat.ChatApi;
import com.abysslauncher.essentials.config.EssentialsConfig;
import com.abysslauncher.essentials.net.AddressValidator;
import com.abysslauncher.essentials.world.WorldHostingApi;
import com.abysslauncher.essentials.world.WorldHostingHelper;
import com.abysslauncher.essentials.world.WorldHostingState;
import com.abysslauncher.essentials.world.WorldInviteInbox;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

/**
 * Exact Reference Photo 3 "Invite Friends" modal in flat matte-charcoal style:
 * - Standing player preview on left + [Wardrobe] + green FREE tag
 * - Dimmed right-side action rail visible behind dialog
 * - Centered matte dialog with Search box, Selected section ([↺] [×]), Online/Offline sections ([+])
 * - Bottom equal-width [Back] and primary blue [Done]
 * - Stacked bottom-right "[ ✉ Invite sent to <name> ]" toasts
 */
public final class InviteFriendsModal extends Screen {
    private static final long TOAST_TTL_MS = 4_500L;

    private final PortalSession session;
    private final Screen parent;
    private final LauncherApi launcherApi;
    private final ChatApi chatApi;
    private final WorldHostingApi worldApi;
    private final WorldHostingState worldState = new WorldHostingState();
    private final Map<String, JsonObject> selected = new LinkedHashMap<>();
    private final Deque<InviteToast> sentToasts = new ArrayDeque<>();

    private JsonObject snapshot = new JsonObject();
    private String searchQuery = "";
    private String statusError = "";
    private int scroll;
    private TextFieldWidget searchField;

    private record InviteToast(String text, long untilMs) {}

    public InviteFriendsModal(PortalSession session, Screen parent) {
        super(Text.literal("Invite Friends"));
        this.session = session;
        this.parent = parent;
        PortalApi api = new PortalApi(session);
        this.launcherApi = new LauncherApi(api);
        this.chatApi = new ChatApi(api);
        this.worldApi = new WorldHostingApi(api);
        String activeSid = WorldHostingHelper.activeRelaySessionId();
        if (activeSid != null && !activeSid.isBlank()) {
            this.worldState.sessionId = activeSid;
            this.worldState.backendStatus = WorldHostingState.BackendStatus.AVAILABLE;
        }
    }

    @Override
    protected void init() {
        int modalW = Math.min(248, width - 120);
        int modalH = Math.min(height - 20, 260);
        int mx = (width - modalW) / 2;
        int my = (height - modalH) / 2;

        searchField = new TextFieldWidget(textRenderer, mx + 24, my + 27, modalW - 36, 16, Text.literal("Search"));
        searchField.setDrawsBackground(false);
        searchField.setMaxLength(48);
        searchField.setText(searchQuery);
        searchField.setPlaceholder(Text.literal("Search..."));
        searchField.setChangedListener(text -> {
            searchQuery = text == null ? "" : text;
            scroll = 0;
        });
        addDrawableChild(searchField);

        // Bottom equal-width Back & primary blue Done buttons
        int btnW = (modalW - 28) / 2;
        int by = my + modalH - 26;
        addDrawableChild(AbyssButton.standard(mx + 12, by, btnW, 18, "Back", false, b -> close()));
        addDrawableChild(AbyssButton.standard(mx + 16 + btnW, by, modalW - 28 - btnW, 18, "Done", true, b -> close()));

        // Bottom-left Wardrobe + FREE badge (exact Photo 3)
        addDrawableChild(AbyssButton.wardrobe(8, height - 28, 76, 20,
                b -> { if (client != null) client.setScreen(new CosmeticsScreen(session)); }));

        loadFriendsAndWorld();
    }

    private void loadFriendsAndWorld() {
        launcherApi.bootstrap().whenComplete((data, err) -> {
            if (client == null) return;
            client.execute(() -> {
                if (err != null) {
                    statusError = PortalApi.isAuthFailure(err) ? "Session expired — sign in again." : "Could not load friends.";
                    return;
                }
                if (data != null && data.isJsonObject()) {
                    snapshot = data.getAsJsonObject();
                    worldState.updateFromBootstrapIfPresent(snapshot);
                    statusError = "";
                }
            });
        });
        worldApi.getStatus().whenComplete((data, err) -> {
            if (client == null) return;
            client.execute(() -> {
                if (err == null && data != null && data.isJsonObject()) {
                    worldState.updateFromResponse(data.getAsJsonObject());
                }
            });
        });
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
        // Rendered once in render() to prevent MC 1.21.4 double-blur.
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.renderBackground(ctx, mouseX, mouseY, delta);
        ctx.fill(0, 0, width, height, AbyssUiTheme.DIM_OVERLAY);

        // Standing player preview on the left (scales with Player 3D Size setting!)
        int charX = Math.max(46, Math.min(78, width / 7));
        int baseCharScale = Math.max(22, Math.min(38, height / 6));
        int charScale = Math.min(Math.max(22, (height - 76) / 2), AbyssUiScale.playerScale(baseCharScale));
        AbyssUiTheme.drawCharacterPreview(ctx, client, charX, height - 44, charScale, mouseX, mouseY);

        // Subtle dimmed right-side action rail silhouette matching Photo 3 depth
        drawDimmedRightRail(ctx);

        int modalW = Math.min(248, width - 120);
        int modalH = Math.min(height - 20, 260);
        int mx = (width - modalW) / 2;
        int my = (height - modalH) / 2;

        AbyssUiTheme.drawPanel(ctx, mx, my, modalW, modalH);
        ctx.drawCenteredTextWithShadow(textRenderer, "Invite Friends", mx + modalW / 2, my + 10, AbyssUiTheme.TEXT);

        // Dark Search box with magnifying glass icon
        AbyssUiTheme.drawBeveledBox(ctx, mx + 12, my + 24, modalW - 24, 18,
                AbyssUiTheme.INPUT_BG, 0xFF3A3A3A, 0xFF0A0A0A, AbyssUiTheme.BORDER_OUTER);
        AbyssUiTheme.drawIcon(ctx, AbyssUiTheme.Icon.SEARCH, mx + 15, my + 28, AbyssUiTheme.TEXT_MUTED);

        // Scrollable sections: Selected / Online / Offline
        int listTop = my + 48;
        int listBottom = my + modalH - 34;
        String portalHost = session.portalUri().getHost();
        List<Row> rows = buildRows();
        int rowH = 22;
        int y = listTop - scroll * rowH;

        ctx.enableScissor(mx + 8, listTop, mx + modalW - 8, listBottom);
        for (Row row : rows) {
            if (y + rowH >= listTop && y <= listBottom) {
                if (row.header != null) {
                    AbyssUiTheme.drawSectionHeader(ctx, textRenderer, mx + 12, modalW - 24, y + 6, row.header);
                } else {
                    String uid = friendUid(row.friend);
                    String name = string(row.friend, "username", "Player");
                    boolean online = bool(row.friend, "online") || bool(row.friend, "inGame");
                    boolean hovered = mouseX >= mx + 12 && mouseX <= mx + modalW - 12 && mouseY >= y && mouseY <= y + 20;
                    AbyssUiTheme.drawBeveledBox(ctx, mx + 12, y, modalW - 24, 20,
                            hovered ? AbyssUiTheme.ROW_HOVER : AbyssUiTheme.ROW_BG,
                            0xFF3E3E3E, 0xFF141414, AbyssUiTheme.BORDER_OUTER);
                    PlayerHeadRenderer.draw(ctx, textRenderer, row.friend, name, portalHost,
                            mx + 16, y + 4, 12, bool(row.friend, "inGame") ? 2 : online ? 1 : 0);
                    int textCol = row.isSelected || online ? AbyssUiTheme.TEXT : AbyssUiTheme.TEXT_MUTED;
                    ctx.drawTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, name, modalW - 84),
                            mx + 33, y + 6, textCol);

                    if (row.isSelected) {
                        // [↺] resend & [×] remove buttons (exact Photo 3)
                        boolean hResend = mouseX >= mx + modalW - 46 && mouseX <= mx + modalW - 30 && mouseY >= y + 2 && mouseY <= y + 18;
                        boolean hRemove = mouseX >= mx + modalW - 28 && mouseX <= mx + modalW - 14 && mouseY >= y + 2 && mouseY <= y + 18;
                        AbyssUiTheme.drawIconSquare(ctx, mx + modalW - 46, y + 2, 16, AbyssUiTheme.Icon.REFRESH, hResend, false);
                        AbyssUiTheme.drawIconSquare(ctx, mx + modalW - 28, y + 2, 16, AbyssUiTheme.Icon.CLOSE, hRemove, false);
                    } else {
                        // [+] invite button (exact Photo 3)
                        boolean hAdd = mouseX >= mx + modalW - 30 && mouseX <= mx + modalW - 14 && mouseY >= y + 2 && mouseY <= y + 18;
                        AbyssUiTheme.drawIconSquare(ctx, mx + modalW - 30, y + 2, 16, AbyssUiTheme.Icon.PLUS, hAdd, false);
                    }
                    // Unused uid ref guard
                    if (uid.isEmpty()) {}
                }
            }
            y += rowH;
        }
        ctx.disableScissor();

        if (!statusError.isBlank()) {
            ctx.drawCenteredTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, statusError, modalW - 24),
                    mx + modalW / 2, listBottom - 10, 0xFFFF8D7D);
        } else if (rows.isEmpty()) {
            ctx.drawCenteredTextWithShadow(textRenderer, "No friends found.", mx + modalW / 2, listTop + 26, AbyssUiTheme.TEXT_MUTED);
        }

        super.render(ctx, mouseX, mouseY, delta);

        // Bottom-right stacked toasts "[ ✉ Invite sent to <name> ]" (exact Photo 3)
        long now = System.currentTimeMillis();
        sentToasts.removeIf(t -> t.untilMs < now);
        int ty = height - 26;
        for (InviteToast toast : sentToasts) {
            AbyssUiTheme.drawToast(ctx, textRenderer, width - 8, ty, toast.text);
            ty -= 24;
        }
    }

    private void drawDimmedRightRail(DrawContext ctx) {
        int railW = Math.min(92, Math.max(76, width / 6));
        int rx = width - railW - 8;
        int midY = Math.max(52, height / 2 - 36);
        int alpha = 0x552E2E2E;
        ctx.fill(rx, 16, rx + railW, 36, alpha);
        ctx.fill(rx, midY, rx + railW, midY + 20, alpha);
        ctx.fill(rx, midY + 25, rx + railW, midY + 45, alpha);
        ctx.fill(rx, midY + 50, rx + railW, midY + 70, alpha);
        ctx.fill(rx, height - 54, rx + railW, height - 34, alpha);
    }

    @Override public boolean mouseClicked(net.minecraft.client.gui.Click click, boolean doubled) { return mouseClicked(click.x(), click.y(), click.button()); }
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(new net.minecraft.client.gui.Click(mouseX, mouseY, new net.minecraft.client.input.MouseInput(button, 0)), false)) return true;
        int modalW = Math.min(248, width - 120);
        int modalH = Math.min(height - 20, 260);
        int mx = (width - modalW) / 2;
        int my = (height - modalH) / 2;
        int listTop = my + 48;
        int listBottom = my + modalH - 34;
        if (!statusError.isBlank() && statusError.contains("Abyss Login")
                && mouseX >= mx + 12 && mouseX <= mx + modalW - 12
                && mouseY >= listBottom - 14 && mouseY <= listBottom + 2 && client != null) {
            AbyssEssentialsClient.openLogin(client, this, "Sign in at https://abhayni.github.io/abyss-accounts/", s -> client.setScreen(new InviteFriendsModal(s, parent)));
            return true;
        }
        if (mouseY < listTop || mouseY > listBottom || mouseX < mx + 12 || mouseX > mx + modalW - 12) return false;

        int rowH = 22;
        int y = listTop - scroll * rowH;
        for (Row row : buildRows()) {
            if (row.header == null && mouseY >= y && mouseY <= y + 20) {
                String uid = friendUid(row.friend);
                String name = string(row.friend, "username", "Player");
                if (row.isSelected) {
                    if (mouseX >= mx + modalW - 46 && mouseX <= mx + modalW - 30) {
                        sendInvite(row.friend, uid, name);
                        return true;
                    }
                    if (mouseX >= mx + modalW - 28 && mouseX <= mx + modalW - 14) {
                        selected.remove(uid);
                        return true;
                    }
                } else if (mouseX >= mx + modalW - 30 && mouseX <= mx + modalW - 14) {
                    selected.put(uid, row.friend);
                    sendInvite(row.friend, uid, name);
                    return true;
                }
            }
            y += rowH;
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double hAmount, double vAmount) {
        int maxRows = Math.max(0, buildRows().size() - 5);
        scroll = Math.max(0, Math.min(maxRows, scroll - (int) Math.signum(vAmount)));
        return true;
    }

    private void sendInvite(JsonObject friend, String uid, String name) {
        if (uid.isBlank()) {
            statusError = "Friend ID missing.";
            return;
        }
        if (worldState.hasActiveSession()) {
            worldApi.invite(worldState.sessionId, uid).whenComplete((ignored, err) -> {
                if (client == null) return;
                client.execute(() -> {
                    if (err != null) {
                        statusError = "Invite failed: " + messageOf(err);
                    } else {
                        statusError = "";
                        pushSentToast("Invite sent to " + name);
                    }
                });
            });
            return;
        }
        // Fallback: Free Tunnel + DM invite if a valid saved tunnel address exists
        String savedAddr = EssentialsConfig.get().savedTunnelAddress;
        var info = AddressValidator.analyze(savedAddr == null ? "" : savedAddr);
        WorldHostingHelper.LocalWorldSnapshot local = WorldHostingHelper.inspect(client);
        if (local.inSingleplayer() && info.valid()) {
            String msg = WorldInviteInbox.formatInviteMessage(
                    local.worldName(), info.normalized(),
                    WorldInviteInbox.PermissionScope.fromApiValue(EssentialsConfig.get().worldPermission),
                    Math.min(local.maxPlayers(), WorldHostingHelper.MAX_FREE_P2P_PLAYERS),
                    System.currentTimeMillis());
            chatApi.send(uid, msg).whenComplete((ignored, err) -> {
                if (client == null) return;
                client.execute(() -> {
                    if (err != null) {
                        statusError = "DM invite failed: " + messageOf(err);
                    } else {
                        WorldHostingHelper.trackActiveInvite(local.worldName(), info.normalized(), uid);
                        statusError = "";
                        pushSentToast("Invite sent to " + name);
                    }
                });
            });
            return;
        }
        // Otherwise, if inside a singleplayer world, automatically start P2P hosting + invite in 1 click!
        if (local.inSingleplayer()) {
            int port = local.lanPort();
            if (!local.lanOpen() || port <= 0) {
                var opened = WorldHostingHelper.openLocalWorld(client, local.gameMode(), false);
                if (!opened.ok()) {
                    statusError = opened.error() == null ? "Could not open local world port." : opened.error();
                    return;
                }
                port = opened.port();
            }
            final int finalPort = port;
            String mcVer = client != null ? client.getGameVersion() : "1.21.4";
            String privacy = EssentialsConfig.get().worldPermission;
            int maxPlayers = Math.min(local.maxPlayers(), WorldHostingHelper.MAX_FREE_P2P_PLAYERS);
            statusError = "";
            pushSentToast("Starting P2P & inviting " + name + "...");
            worldApi.createSession(local.worldName(), mcVer, finalPort, privacy, false, "Survival", maxPlayers)
                    .whenComplete((data, err) -> {
                        if (client == null) return;
                        client.execute(() -> {
                            if (err != null) {
                                if (PortalApi.isAuthFailure(err)) {
                                    statusError = "Session expired — click here for Abyss Login.";
                                    pushSentToast("Click error to Login");
                                } else if (WorldHostingApi.isEndpointMissing(err)) {
                                    statusError = "World API 404 — check Abyss Login URL.";
                                    pushSentToast("Check URL in Login");
                                } else {
                                    statusError = "P2P failed: " + messageOf(err);
                                }
                                return;
                            }
                            if (data == null || !data.isJsonObject()) {
                                statusError = "Invalid P2P session response.";
                                return;
                            }
                            JsonObject obj = data.getAsJsonObject();
                            worldState.updateFromResponse(obj);
                            String sid = worldState.sessionId;
                            if (sid.isBlank()) {
                                statusError = "P2P session ID missing from server.";
                                return;
                            }
                            WorldHostingHelper.trackActiveRelaySession(sid, finalPort);
                            PortalSession.read().ifPresent(ps ->
                                    WorldHostingHelper.startDirectP2pHostResponder(ps, sid, finalPort, msg -> {
                                        if (client != null && msg != null && !msg.isBlank()) {
                                            client.execute(() -> pushSentToast(msg));
                                        }
                                    }));
                            worldApi.invite(sid, uid).whenComplete((ig, invErr) -> {
                                if (client == null) return;
                                client.execute(() -> {
                                    if (invErr != null) {
                                        statusError = "Invite failed: " + messageOf(invErr);
                                    } else {
                                        statusError = "";
                                        pushSentToast("Invite sent to " + name);
                                    }
                                });
                            });
                        });
                    });
            return;
        }
        statusError = "Open a singleplayer world first to invite friends.";
        pushSentToast("Open a world first");
    }

    private void pushSentToast(String text) {
        sentToasts.addFirst(new InviteToast(text, System.currentTimeMillis() + TOAST_TTL_MS));
        while (sentToasts.size() > 3) sentToasts.removeLast();
    }

    private List<Row> buildRows() {
        String q = searchQuery.trim().toLowerCase(Locale.ROOT);
        List<Row> out = new ArrayList<>();
        List<JsonObject> selList = new ArrayList<>();
        for (JsonObject f : selected.values()) {
            if (matches(f, q)) selList.add(f);
        }
        if (!selList.isEmpty()) {
            out.add(Row.header("Selected"));
            for (JsonObject f : selList) out.add(Row.item(f, true));
        }

        List<JsonObject> online = new ArrayList<>();
        List<JsonObject> offline = new ArrayList<>();
        JsonArray arr = snapshot.has("friends") && snapshot.get("friends").isJsonArray()
                ? snapshot.getAsJsonArray("friends") : new JsonArray();
        for (JsonElement el : arr) {
            if (!el.isJsonObject()) continue;
            JsonObject f = el.getAsJsonObject();
            String uid = friendUid(f);
            if (selected.containsKey(uid) || !matches(f, q)) continue;
            if (bool(f, "online") || bool(f, "inGame")) online.add(f);
            else offline.add(f);
        }
        online.sort(Comparator.comparing((JsonObject f) -> string(f, "username", "")));
        offline.sort(Comparator.comparing((JsonObject f) -> string(f, "username", "")));

        if (!online.isEmpty()) {
            out.add(Row.header("Online"));
            for (JsonObject f : online) out.add(Row.item(f, false));
        }
        if (!offline.isEmpty()) {
            out.add(Row.header("Offline"));
            for (JsonObject f : offline) out.add(Row.item(f, false));
        }
        return out;
    }

    private static boolean matches(JsonObject f, String q) {
        if (q.isEmpty()) return true;
        return string(f, "username", "").toLowerCase(Locale.ROOT).contains(q);
    }

    private static String friendUid(JsonObject f) {
        String id = string(f, "id", "");
        return id.isBlank() ? string(f, "uid", "") : id;
    }

    private static String string(JsonObject o, String k, String fb) {
        try { return o != null && o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString().trim() : fb; }
        catch (RuntimeException ignored) { return fb; }
    }

    private static boolean bool(JsonObject o, String k) {
        try { return o != null && o.has(k) && o.get(k).getAsBoolean(); } catch (RuntimeException ignored) { return false; }
    }

    private static String messageOf(Throwable t) {
        Throwable cur = t;
        while (cur.getCause() != null) cur = cur.getCause();
        return cur.getMessage() == null ? "Request failed." : cur.getMessage();
    }

    private record Row(String header, JsonObject friend, boolean isSelected) {
        static Row header(String h) { return new Row(h, null, false); }
        static Row item(JsonObject f, boolean selected) { return new Row(null, f, selected); }
    }
}
