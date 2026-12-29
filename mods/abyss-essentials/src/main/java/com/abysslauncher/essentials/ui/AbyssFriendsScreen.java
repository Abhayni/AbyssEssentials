package com.abysslauncher.essentials.ui;

import com.abysslauncher.essentials.AbyssEssentialsClient;
import com.abysslauncher.essentials.api.LauncherApi;
import com.abysslauncher.essentials.api.PortalApi;
import com.abysslauncher.essentials.auth.PortalSession;
import com.abysslauncher.essentials.chat.ChatApi;
import com.abysslauncher.essentials.config.EssentialsConfig;
import com.abysslauncher.essentials.friends.FriendsApi;
import com.abysslauncher.essentials.net.ServerJoinHelper;
import com.abysslauncher.essentials.party.PartyApi;
import com.abysslauncher.essentials.party.PartyState;
import com.abysslauncher.essentials.social.SocialModels;
import com.abysslauncher.essentials.social.SocialRealtimeClient;
import com.abysslauncher.essentials.social.SocialStateStore;
import com.abysslauncher.essentials.ui.theme.ThemePalette;
import com.abysslauncher.essentials.ui.theme.ThemeRegistry;
import com.abysslauncher.essentials.ui.widget.AbyssButton;
import com.abysslauncher.essentials.ui.widget.AbyssUiHelper;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

/** Obsidian themed social screen. Portal operations are always dispatched asynchronously. */
public final class AbyssFriendsScreen extends Screen {
    private static final int REFRESH_MS = 25_000;
    private final PortalSession session;
    private final PortalApi api;
    private final LauncherApi launcherApi;
    private final FriendsApi friendsApi;
    private final ChatApi chatApi;
    private final PartyApi partyApi;
    private final PartyState partyState = new PartyState();
    private final SocialStateStore socialStore = new SocialStateStore();
    private String tab = "friends";
    private String notice = "";
    private String error = "";
    private String activePeer = "";
    private String activePeerName = "";
    private JsonObject activePeerObject;
    private String confirmRemove = "";
    private String confirmBlock = "";
    private String confirmJoin = "";
    private String confirmPartyAction = "";
    private boolean onlineOnlyFilter;
    private JsonObject snapshot = new JsonObject();
    private JsonArray searchResults = new JsonArray();
    private TextFieldWidget searchField;
    private TextFieldWidget messageField;
    private ButtonWidget dndButton;
    private int scroll;
    private long nextRefreshAt;
    private int errorBackoff = 1;
    private boolean requestPending;
    private boolean partyRequestPending;

    public AbyssFriendsScreen(PortalSession session) {
        this(session, "friends");
    }

    public AbyssFriendsScreen(PortalSession session, String initialTab) {
        super(Text.literal("Abyss Essentials"));
        this.session = session;
        this.api = new PortalApi(session);
        this.launcherApi = new LauncherApi(api);
        this.friendsApi = new FriendsApi(api);
        this.chatApi = new ChatApi(api);
        this.partyApi = new PartyApi(api);
        if ("requests".equals(initialTab) || "party".equals(initialTab) || "chat".equals(initialTab)) {
            this.tab = initialTab;
        }
    }

    @Override
    protected void init() {
        int center = width / 2;
        int buttonWidth = Math.min(88, Math.max(60, (width - 44) / 4));
        int gap = 6;
        int startX = center - (buttonWidth * 4 + gap * 3) / 2;
        addDrawableChild(AbyssButton.styledDynamic(Text.literal("Friends"), b -> selectTab("friends"),
                startX, 41, buttonWidth, 18, () -> "friends".equals(tab)));
        addDrawableChild(AbyssButton.styledDynamic(Text.literal("Requests"), b -> selectTab("requests"),
                startX + (buttonWidth + gap), 41, buttonWidth, 18, () -> "requests".equals(tab)));
        addDrawableChild(AbyssButton.styledDynamic(Text.literal("Party"), b -> selectTab("party"),
                startX + (buttonWidth + gap) * 2, 41, buttonWidth, 18, () -> "party".equals(tab)));
        addDrawableChild(AbyssButton.styledDynamic(Text.literal("Chat"), b -> selectTab("chat"),
                startX + (buttonWidth + gap) * 3, 41, buttonWidth, 18, () -> "chat".equals(tab)));

        int left = Math.max(10, center - 190);
        int right = Math.min(width - 10, center + 190);
        int innerW = right - left - 24;
        int prefGap = 4;
        int prefW = Math.max(46, Math.min(58, (innerW - prefGap * 4) / 5));
        int alertX = center - (prefW * 5 + prefGap * 4) / 2;
        addPreferenceButton("DND", "doNotDisturb", alertX, prefW);
        addPreferenceButton("Online", "muteFriendOnline", alertX + (prefW + prefGap), prefW);
        addPreferenceButton("Req", "muteFriendRequest", alertX + (prefW + prefGap) * 2, prefW);
        addPreferenceButton("Msg", "muteMessage", alertX + (prefW + prefGap) * 3, prefW);
        addPreferenceButton("Party", "mutePartyInvite", alertX + (prefW + prefGap) * 4, prefW);

        int sendW = 58;
        int fieldW = Math.max(100, innerW - sendW - 6);
        searchField = new TextFieldWidget(textRenderer, left + 12, 62, fieldW, 18, Text.literal("Search players"));
        searchField.setMaxLength(80);
        searchField.setPlaceholder(Text.literal("Search players"));
        addDrawableChild(searchField);
        addDrawableChild(AbyssButton.styled(Text.literal("Search"), b -> search(),
                left + 12 + fieldW + 6, 62, sendW, 18, true));

        messageField = new TextFieldWidget(textRenderer, left + 12, height - 44, fieldW, 20, Text.literal("Message"));
        messageField.setMaxLength(2000);
        messageField.setPlaceholder(Text.literal("Message"));
        addDrawableChild(messageField);
        addDrawableChild(AbyssButton.styled(Text.literal("Send"), b -> sendMessage(),
                left + 12 + fieldW + 6, height - 44, sendW, 20, true));
        refresh(true);
        if ("party".equals(tab)) refreshParty(false);
    }

    @Override
    public void tick() {
        super.tick();
        if (!requestPending && System.currentTimeMillis() >= nextRefreshAt) refresh(false);
    }

    private void refresh(boolean immediate) {
        if (requestPending) return;
        requestPending = true;
        launcherApi.bootstrap().whenComplete((data, failure) -> client.execute(() -> {
            requestPending = false;
            if (failure != null) {
                error = messageOf(failure);
                notice = "";
                errorBackoff = Math.min(errorBackoff * 2, 12);
                nextRefreshAt = System.currentTimeMillis() + (long) REFRESH_MS * errorBackoff;
            } else if (data != null && data.isJsonObject()) {
                snapshot = data.getAsJsonObject();
                partyState.updateFromBootstrapIfPresent(snapshot);
                error = "";
                errorBackoff = 1;
                nextRefreshAt = System.currentTimeMillis() + REFRESH_MS;
            } else {
                error = "Portal returned invalid JSON.";
                nextRefreshAt = System.currentTimeMillis() + (long) REFRESH_MS * 2;
            }
        }));
    }

    private void refreshParty(boolean force) {
        if (partyRequestPending) return;
        if (!force && partyState.backendStatus == PartyState.BackendStatus.UNAVAILABLE) return;
        partyRequestPending = true;
        partyApi.getParty().whenComplete((data, failure) -> client.execute(() -> {
            partyRequestPending = false;
            if (failure != null) {
                if (PartyApi.isEndpointMissing(failure)) {
                    partyState.markUnavailable();
                    error = "";
                    notice = "Party API is not deployed on the portal yet.";
                } else {
                    error = messageOf(failure);
                }
            } else if (data != null && data.isJsonObject()) {
                partyState.updateFromResponse(data.getAsJsonObject());
                error = "";
                if (force) notice = "Party synced.";
            }
        }));
    }

    private void selectTab(String next) {
        tab = next;
        scroll = 0;
        confirmPartyAction = "";
        confirmJoin = "";
        confirmRemove = "";
        if ("requests".equals(next)) refreshRequestsAndBlocks();
        if ("party".equals(next)) refreshParty(false);
    }

    private void refreshRequestsAndBlocks() {
        friendsApi.listRequests().whenComplete((data, failure) -> {
            if (failure == null && data != null && data.isJsonObject() && client != null) {
                client.execute(() -> {
                    var out = new ArrayList<SocialModels.FriendRequestEntry>();
                    for (JsonObject o : SocialModels.objects(data.getAsJsonObject().get("outgoing"))) {
                        out.add(SocialModels.FriendRequestEntry.fromJson(o, true));
                    }
                    socialStore.setOutgoingRequests(out);
                });
            }
        });
        friendsApi.listBlocked().whenComplete((data, failure) -> {
            if (failure == null && data != null && data.isJsonObject() && client != null) {
                client.execute(() -> {
                    var blk = new ArrayList<SocialModels.BlockedUserEntry>();
                    for (JsonObject o : SocialModels.objects(data.getAsJsonObject().get("blocked"))) {
                        blk.add(SocialModels.BlockedUserEntry.fromJson(o));
                    }
                    socialStore.setBlockedUsers(blk);
                });
            }
        });
    }

    private void cancelOutgoingRequest(String requestId) {
        if (requestId == null || requestId.isBlank()) return;
        friendsApi.cancelRequest(requestId).whenComplete((ignored, failure) -> client.execute(() -> {
            if (failure != null) error = messageOf(failure);
            else { notice = "Friend request canceled."; error = ""; refreshRequestsAndBlocks(); refresh(true); }
        }));
    }

    private void blockFriend(JsonObject friend) {
        String id = friendId(friend);
        if (id.isBlank()) return;
        friendsApi.block(id, "").whenComplete((ignored, failure) -> client.execute(() -> {
            if (failure != null) error = messageOf(failure);
            else {
                confirmBlock = "";
                confirmRemove = "";
                notice = "Player blocked.";
                error = "";
                refreshRequestsAndBlocks();
                refresh(true);
            }
        }));
    }

    private void unblockUser(String uid) {
        if (uid == null || uid.isBlank()) return;
        friendsApi.unblock(uid).whenComplete((ignored, failure) -> client.execute(() -> {
            if (failure != null) error = messageOf(failure);
            else { notice = "Player unblocked."; error = ""; refreshRequestsAndBlocks(); refresh(true); }
        }));
    }

    private void search() {
        String query = searchField.getText().trim();
        if (query.length() < 2) { error = "Enter at least two characters to search."; return; }
        friendsApi.search(query).whenComplete((data, failure) -> client.execute(() -> {
            if (failure != null) { error = messageOf(failure); return; }
            searchResults = data != null && data.isJsonObject() && data.getAsJsonObject().has("results")
                    && data.getAsJsonObject().get("results").isJsonArray()
                    ? data.getAsJsonObject().getAsJsonArray("results") : new JsonArray();
            error = "";
            notice = "Search complete.";
            tab = "requests";
            refreshRequestsAndBlocks();
        }));
    }

    private void sendRequest(JsonObject result) {
        String ref = string(result, "abyssId", "");
        if (ref.isBlank()) { error = "This search result has no Abyss ID."; return; }
        friendsApi.sendRequest(ref).whenComplete((ignored, failure) -> client.execute(() -> {
            if (failure != null) error = messageOf(failure);
            else { notice = "Friend request sent."; error = ""; refreshRequestsAndBlocks(); refresh(true); }
        }));
    }

    private void respond(JsonObject request, String action) {
        JsonElement id = request.get("id");
        if (id == null) { error = "This request has no ID."; return; }
        friendsApi.respond(id, action).whenComplete((ignored, failure) -> client.execute(() -> {
            if (failure != null) error = messageOf(failure);
            else { notice = action.equals("accept") ? "Friend added." : "Request rejected."; error = ""; refreshRequestsAndBlocks(); refresh(true); }
        }));
    }

    private void removeFriend(JsonObject friend) {
        String id = friendId(friend);
        if (id.isBlank()) { error = "This friend has no ID."; return; }
        friendsApi.remove(id).whenComplete((ignored, failure) -> client.execute(() -> {
            if (failure != null) error = messageOf(failure);
            else { confirmRemove = ""; notice = "Friend removed."; error = ""; refresh(true); }
        }));
    }

    private void openChat(JsonObject friend) {
        activePeer = friendId(friend);
        activePeerName = string(friend, "username", "Friend");
        activePeerObject = friend;
        confirmJoin = "";
        tab = "chat";
        if (!activePeer.isBlank()) {
            chatApi.history(activePeer, null, 30).whenComplete((result, failure) -> client.execute(() -> {
                if (failure != null) {
                    // Fallback to legacy endpoint if Phase 8 history route is not deployed yet
                    if (PortalApi.isEndpointMissing(failure)) {
                        chatApi.messages(activePeer).whenComplete((legacyRes, legacyErr) -> client.execute(() -> {
                            if (legacyErr != null) { error = messageOf(legacyErr); return; }
                            mergeChatResponse(activePeer, legacyRes, true);
                        }));
                    } else {
                        error = messageOf(failure);
                    }
                    return;
                }
                mergeChatResponse(activePeer, result, true);
                chatApi.markRead(activePeer).whenComplete((ignored, readFailure) -> {
                    if (readFailure == null) refresh(true);
                    else if (!PortalApi.isEndpointMissing(readFailure)) client.execute(() -> error = messageOf(readFailure));
                });
            }));
        }
    }

    private void loadOlderMessages() {
        if (activePeer.isBlank() || !socialStore.hasMore(activePeer)) return;
        String cursor = socialStore.nextCursor(activePeer);
        chatApi.history(activePeer, cursor, 30).whenComplete((result, failure) -> client.execute(() -> {
            if (failure != null) { error = messageOf(failure); return; }
            mergeChatResponse(activePeer, result, true);
        }));
    }

    private void mergeChatResponse(String peerUid, JsonElement result, boolean replaceCursor) {
        if (result == null || !result.isJsonObject()) return;
        JsonObject obj = result.getAsJsonObject();
        JsonArray arr = obj.has("messages") && obj.get("messages").isJsonArray()
                ? obj.getAsJsonArray("messages") : new JsonArray();
        List<SocialModels.ChatMessageEntry> parsed = new ArrayList<>();
        List<String> incomingIds = new ArrayList<>();
        String myUid = selfUid();
        for (JsonElement el : arr) {
            if (!el.isJsonObject()) continue;
            var msg = SocialModels.ChatMessageEntry.fromJson(el.getAsJsonObject());
            parsed.add(msg);
            if (!myUid.isBlank() && !msg.fromUid().equals(myUid) && "sent".equals(msg.status())) {
                incomingIds.add(msg.id());
            }
        }
        String nextCursor = SocialModels.str(obj, "nextCursor", null);
        boolean hasMore = SocialModels.bool(obj, "hasMore");
        socialStore.mergeMessages(peerUid, parsed, nextCursor, hasMore, replaceCursor);
        JsonObject messagesByPeer = object(snapshot.get("messagesByPeer"));
        if (messagesByPeer == null) { messagesByPeer = new JsonObject(); snapshot.add("messagesByPeer", messagesByPeer); }
        messagesByPeer.add(peerUid, arr.deepCopy());
        if (!incomingIds.isEmpty()) {
            chatApi.markDelivered(incomingIds);
        }
    }

    private void sendMessage() {
        String body = messageField.getText().trim();
        if (activePeer.isBlank()) { error = "Select a friend before sending a message."; return; }
        if (body.isBlank()) return;
        String clientMsgId = UUID.randomUUID().toString();
        chatApi.send(activePeer, body, clientMsgId).whenComplete((res, failure) -> client.execute(() -> {
            if (failure != null) {
                error = messageOf(failure);
            } else {
                messageField.setText("");
                notice = "Message sent.";
                error = "";
                if (res != null && res.isJsonObject() && res.getAsJsonObject().has("message")
                        && res.getAsJsonObject().get("message").isJsonObject()) {
                    var msg = SocialModels.ChatMessageEntry.fromJson(res.getAsJsonObject().getAsJsonObject("message"));
                    socialStore.mergeMessages(activePeer, List.of(msg), null, false, false);
                }
                refresh(true);
            }
        }));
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
            com.abysslauncher.essentials.ui.widget.EssentialUi.drawRightDock(context, right + 6, Math.max(40, height / 2 - 58), mouseX, mouseY, "social");
        }
        int pendingReq = objects(snapshot.get("incoming")).size();
        String sseTag = switch (SocialRealtimeClient.shared().state()) {
            case CONNECTED -> "LIVE";
            case CONNECTING, BACKOFF_WAIT -> "SYNC";
            default -> "POLL";
        };
        context.drawCenteredTextWithShadow(textRenderer, "Abyss Essentials • " + sseTag, width / 2, 14, p.accent());
        context.drawCenteredTextWithShadow(textRenderer,
                "Friends  •  Requests" + (pendingReq > 0 ? " (" + pendingReq + ")" : "") + "  •  Party  •  Chat",
                width / 2, 25, p.textSecondary());
        drawPill(context, left + 12, 14, 68, 16, p.surfaceAlt(), p.accent(), "Screenshots", p.textPrimary());
        drawPill(context, right - 74, 14, 62, 16, p.surfaceAlt(), p.info(), "Host World", p.info());

        if ("friends".equals(tab)) renderFriends(context, p, left, right);
        else if ("requests".equals(tab)) renderRequests(context, p, left, right);
        else if ("party".equals(tab)) renderParty(context, left, right);
        else renderChat(context, p, left, right);
        if (!notice.isBlank()) context.drawCenteredTextWithShadow(textRenderer, notice, width / 2, height - 69, p.success());
        if (!error.isBlank()) context.drawCenteredTextWithShadow(textRenderer, error, width / 2, height - 57, p.danger());
        super.render(context, mouseX, mouseY, delta);
    }

    private List<JsonObject> filteredFriends() {
        List<JsonObject> friends = objects(snapshot.get("friends"));
        if (onlineOnlyFilter) {
            friends.removeIf(f -> statusRank(f) <= 0);
        }
        friends.sort(Comparator.comparingInt((JsonObject f) -> statusRank(f)).reversed());
        return friends;
    }

    private void renderFriends(DrawContext context, ThemePalette p, int left, int right) {
        drawPill(context, left + 12, 105, 74, 16,
                onlineOnlyFilter ? p.cardActive() : p.surfaceAlt(),
                onlineOnlyFilter ? p.success() : p.border(),
                onlineOnlyFilter ? "Online: ON" : "Online: ALL",
                onlineOnlyFilter ? p.success() : p.textSecondary());
        List<JsonObject> friends = filteredFriends();
        String portalHost = session.portalUri().getHost();
        int y = 125;
        int visible = Math.max(1, (height - 204) / 36);
        scroll = Math.max(0, Math.min(scroll, Math.max(0, friends.size() - visible)));
        for (int i = scroll; i < Math.min(friends.size(), scroll + visible); i++) {
            JsonObject friend = friends.get(i);
            String id = friendId(friend);
            String joinAddr = ServerJoinHelper.extractJoinableAddress(friend);
            boolean hasJoin = !joinAddr.isBlank();
            String sub = confirmBlock.equals(id)
                    ? "Click Block again to confirm"
                    : confirmRemove.equals(id)
                    ? "Click Remove again to confirm"
                    : confirmJoin.equals(id)
                    ? "Click Join again: " + joinAddr
                    : status(friend, joinAddr);
            int maxText = hasJoin ? 20 : 28;
            row(context, left + 12, right - 12, y, friend, portalHost,
                    string(friend, "username", "Player"), sub, unread(friend), statusRank(friend), maxText, hasJoin);

            if (hasJoin) {
                boolean confirmingJoin = confirmJoin.equals(id);
                drawPill(context, right - 158, y + 9, 44, 16,
                        confirmingJoin ? p.cardActive() : p.surfaceAlt(),
                        confirmingJoin ? p.warning() : p.success(),
                        confirmingJoin ? "Join?" : "Join",
                        confirmingJoin ? p.warning() : p.success());
            }
            boolean confirmingBlock = confirmBlock.equals(id);
            drawPill(context, right - 110, y + 9, 42, 16,
                    confirmingBlock ? p.cardActive() : p.surfaceAlt(),
                    p.danger(),
                    confirmingBlock ? "Sure?" : "Block",
                    p.danger());
            boolean confirmingRemove = confirmRemove.equals(id);
            drawPill(context, right - 64, y + 9, 46, 16,
                    confirmingRemove ? p.cardActive() : p.surfaceAlt(),
                    confirmingRemove ? p.danger() : p.accent(),
                    confirmingRemove ? "Confirm" : "Remove",
                    confirmingRemove ? p.danger() : p.textPrimary());
            y += 36;
        }
        if (friends.isEmpty()) centered(context, requestPending ? "Loading friends..." : "No friends match this filter.", height / 2 - 3);
        if (friends.size() > visible) centered(context, "Scroll to see more friends", height - 84);
    }

    private void renderRequests(DrawContext context, ThemePalette p, int left, int right) {
        String portalHost = session.portalUri().getHost();
        List<JsonObject> incoming = objects(snapshot.get("incoming"));
        int y = 112;
        for (JsonObject request : incoming) {
            JsonObject from = object(request.get("from"));
            JsonObject avatarSource = from != null ? from : request;
            String fromName = string(request, "fromUsername", string(from, "username", "Friend"));
            row(context, left + 12, right - 12, y, avatarSource, portalHost,
                    fromName, "Left: Accept  •  Right: Reject", 0, 1, 36, false);
            y += 38;
        }
        if (incoming.isEmpty()) context.drawTextWithShadow(textRenderer, "No incoming requests.", left + 16, y + 4, p.textMuted());

        List<SocialModels.FriendRequestEntry> outgoing = socialStore.outgoingRequests();
        int outY = Math.max(y + 18, 152);
        if (!outgoing.isEmpty()) {
            context.drawTextWithShadow(textRenderer, "Outgoing (" + outgoing.size() + ")", left + 16, outY, p.info());
            outY += 12;
            for (int i = 0; i < Math.min(outgoing.size(), 2); i++) {
                var o = outgoing.get(i);
                AbyssUiHelper.drawCard(context, left + 12, outY, right - left - 24, 22, false, p.warning());
                context.drawTextWithShadow(textRenderer, trim(o.peerUsername(), 20) + " • Pending", left + 20, outY + 7, p.textPrimary());
                drawPill(context, right - 64, outY + 3, 46, 16, p.surfaceAlt(), p.danger(), "Cancel", p.danger());
                outY += 26;
            }
        }

        int resultsY = Math.max(outY + 6, height / 2);
        context.drawTextWithShadow(textRenderer, "Search results", left + 16, resultsY, p.accent());
        resultsY += 14;
        for (int i = 0; i < Math.min(searchResults.size(), 2); i++) {
            JsonElement el = searchResults.get(i);
            if (!el.isJsonObject()) continue;
            JsonObject result = el.getAsJsonObject();
            row(context, left + 12, right - 12, resultsY, result, portalHost,
                    string(result, "username", "Player"), "Click to send request", 0, 0, 36, false);
            resultsY += 36;
        }

        List<SocialModels.BlockedUserEntry> blocked = socialStore.blockedUsers();
        if (!blocked.isEmpty() && resultsY < height - 92) {
            context.drawTextWithShadow(textRenderer, "Blocked (" + blocked.size() + ")", left + 16, resultsY + 2, p.danger());
            resultsY += 14;
            for (int i = 0; i < Math.min(blocked.size(), 2) && resultsY < height - 86; i++) {
                var b = blocked.get(i);
                AbyssUiHelper.drawCard(context, left + 12, resultsY, right - left - 24, 20, false, p.danger());
                context.drawTextWithShadow(textRenderer, trim(b.username(), 22), left + 20, resultsY + 6, p.textSecondary());
                drawPill(context, right - 72, resultsY + 2, 54, 16, p.surfaceAlt(), p.success(), "Unblock", p.success());
                resultsY += 22;
            }
        }
    }

    private void renderChat(DrawContext context, ThemePalette p, int left, int right) {
        String portalHost = session.portalUri().getHost();
        List<JsonObject> friends = objects(snapshot.get("friends"));
        int y = 112;
        int sidebarWidth = Math.max(96, Math.min(148, (right - left) / 3));
        for (int i = 0; i < Math.min(friends.size(), Math.max(1, (height - 145) / 32)); i++) {
            JsonObject friend = friends.get(i);
            String id = friendId(friend);
            if (id.equals(activePeer)) activePeerObject = friend;
            boolean active = !id.isBlank() && id.equals(activePeer);
            context.fill(left + 12, y, left + sidebarWidth, y + 28, active ? p.cardActive() : p.card());
            if (active) context.fill(left + 12, y, left + 14, y + 28, p.accent());
            PlayerHeadRenderer.draw(context, textRenderer, friend, string(friend, "username", "Player"),
                    portalHost, left + 18, y + 6, 16, statusRank(friend));
            context.drawTextWithShadow(textRenderer, trim(string(friend, "username", "Player"), 11), left + 38, y + 10, p.textPrimary());
            if (unread(friend) > 0) context.drawTextWithShadow(textRenderer, String.valueOf(unread(friend)), left + sidebarWidth - 16, y + 10, p.accent());
            y += 32;
        }
        int chatLeft = left + sidebarWidth + 14;
        int chatRight = right - 14;
        context.fill(chatLeft, 106, chatRight, height - 76, p.surfaceAlt());
        if (!activePeer.isBlank()) {
            PlayerHeadRenderer.draw(context, textRenderer, activePeerObject, activePeerName,
                    portalHost, chatLeft + 8, 110, 16, statusRank(activePeerObject));
            context.drawTextWithShadow(textRenderer, trim(activePeerName, 16), chatLeft + 29, 114, p.accent());
            if (socialStore.hasMore(activePeer)) {
                drawPill(context, chatRight - 102, 110, 44, 16, p.surfaceAlt(), p.info(), "Older", p.info());
            }
            String joinAddr = ServerJoinHelper.extractJoinableAddress(activePeerObject);
            if (!joinAddr.isBlank()) {
                boolean confirmingJoin = confirmJoin.equals(activePeer);
                drawPill(context, chatRight - 54, 110, 48, 16,
                        confirmingJoin ? p.cardActive() : p.surfaceAlt(),
                        confirmingJoin ? p.warning() : p.success(),
                        confirmingJoin ? "Join?" : "Join",
                        confirmingJoin ? p.warning() : p.success());
            }
        } else {
            context.drawTextWithShadow(textRenderer, "Choose a friend", chatLeft + 8, 114, p.accent());
        }
        List<SocialModels.ChatMessageEntry> storeMsgs = socialStore.messagesForPeer(activePeer);
        if (storeMsgs.isEmpty()) {
            JsonObject conversations = object(snapshot.get("messagesByPeer"));
            JsonArray messages = conversations != null && conversations.has(activePeer) && conversations.get(activePeer).isJsonArray()
                    ? conversations.getAsJsonArray(activePeer) : new JsonArray();
            List<SocialModels.ChatMessageEntry> fallback = new ArrayList<>();
            for (JsonElement m : messages) if (m.isJsonObject()) fallback.add(SocialModels.ChatMessageEntry.fromJson(m.getAsJsonObject()));
            storeMsgs = fallback;
        }
        int msgY = 130;
        int max = Math.max(1, (height - 212) / 16);
        int start = Math.max(0, storeMsgs.size() - max);
        String myUid = selfUid();
        if (storeMsgs.isEmpty() && !activePeer.isBlank()) {
            context.drawTextWithShadow(textRenderer, "No messages yet. Say hello!", chatLeft + 8, msgY, p.textMuted());
        }
        for (int i = start; i < storeMsgs.size(); i++) {
            var item = storeMsgs.get(i);
            boolean mine = !myUid.isBlank() && item.fromUid().equals(myUid);
            String tick = mine ? ("read".equals(item.status()) ? " [✓✓]" : "delivered".equals(item.status()) ? " [✓]" : " [•]") : "";
            int color = mine ? p.accent() : p.textPrimary();
            int maxChars = Math.max(10, (chatRight - chatLeft) / 6 - tick.length());
            context.drawTextWithShadow(textRenderer, trim(item.body(), maxChars) + tick, chatLeft + 8, msgY, color);
            msgY += 16;
        }
    }

    private void row(DrawContext context, int left, int right, int y, JsonObject player, String portalHost,
                     String name, String status, int unread, int statusRank, int maxChars, boolean hasJoin) {
        ThemePalette p = ThemeRegistry.activePalette();
        int stripe = statusRank == 2 ? p.info() : statusRank == 1 ? p.success() : p.accent();
        AbyssUiHelper.drawCard(context, left, y, right - left, 34, false, stripe);
        PlayerHeadRenderer.draw(context, textRenderer, player, name, portalHost, left + 8, y + 7, 20, statusRank);
        context.drawTextWithShadow(textRenderer, trim(name, Math.min(24, maxChars)), left + 35, y + 6, p.textPrimary());
        context.drawTextWithShadow(textRenderer, trim(status, maxChars), left + 35, y + 19, p.textSecondary());
        if (unread > 0) {
            int badgeX = hasJoin ? right - 182 : right - 130;
            context.drawTextWithShadow(textRenderer, "(" + unread + ")", badgeX, y + 12, p.accent());
        }
    }

    private void drawPill(DrawContext context, int x, int y, int w, int h, int bg, int border, String label, int textColor) {
        AbyssUiHelper.drawPill(context, textRenderer, x, y, w, h, bg, border, label, textColor);
    }

    private void centered(DrawContext context, String text, int y) {
        context.drawCenteredTextWithShadow(textRenderer, text, width / 2, y, ThemeRegistry.activePalette().textSecondary());
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        int left = Math.max(10, width / 2 - 190);
        int right = Math.min(width - 10, width / 2 + 190);
        boolean handled = super.mouseClicked(x, y, button);
        if (handled) return true;
        if (right + 28 <= width && com.abysslauncher.essentials.ui.widget.EssentialUi.clickRightDock(
                client, this, right + 6, Math.max(40, height / 2 - 58), x, y, "social")) {
            return true;
        }
        if (y >= 14 && y <= 30 && x >= left + 12 && x <= left + 80 && client != null) {
            client.setScreen(new ScreenshotManagerScreen(this));
            return true;
        }
        if (y >= 14 && y <= 30 && x >= right - 74 && x <= right - 12 && client != null) {
            client.setScreen(new WorldHostingScreen(session));
            return true;
        }
        if ("friends".equals(tab)) {
            if (y >= 105 && y <= 121 && x >= left + 12 && x <= left + 86) {
                onlineOnlyFilter = !onlineOnlyFilter;
                scroll = 0;
                return true;
            }
            if (y >= 125 && x >= left + 12 && x <= right - 12) {
                List<JsonObject> friends = filteredFriends();
                int index = scroll + ((int) y - 125) / 36;
                if (index < friends.size()) {
                    JsonObject friend = friends.get(index);
                    String id = friendId(friend);
                    String joinAddr = ServerJoinHelper.extractJoinableAddress(friend);
                    if (x >= right - 64 && x <= right - 18) {
                        confirmJoin = ""; confirmBlock = "";
                        if (confirmRemove.equals(id)) removeFriend(friend);
                        else { confirmRemove = id; notice = "Click Remove again to confirm."; }
                    } else if (x >= right - 110 && x <= right - 68) {
                        confirmJoin = ""; confirmRemove = "";
                        if (confirmBlock.equals(id)) blockFriend(friend);
                        else { confirmBlock = id; notice = "Click Block again to confirm."; }
                    } else if (!joinAddr.isBlank() && x >= right - 158 && x <= right - 114) {
                        confirmRemove = ""; confirmBlock = "";
                        handleJoinClick(friend, id, joinAddr);
                    } else {
                        confirmRemove = ""; confirmBlock = ""; confirmJoin = "";
                        openChat(friend);
                    }
                    return true;
                }
            }
        } else if ("requests".equals(tab) && y >= 112 && x >= left + 12 && x <= right - 12) {
            List<JsonObject> incoming = objects(snapshot.get("incoming"));
            int index = ((int) y - 112) / 38;
            if (index < incoming.size()) { respond(incoming.get(index), x < width / 2 ? "accept" : "reject"); return true; }
            int baseOutY = Math.max(112 + incoming.size() * 38 + 18, 152);
            List<SocialModels.FriendRequestEntry> outgoing = socialStore.outgoingRequests();
            int outY = baseOutY;
            if (!outgoing.isEmpty()) {
                outY += 12;
                for (int i = 0; i < Math.min(outgoing.size(), 2); i++) {
                    if (y >= outY && y <= outY + 22 && x >= right - 64 && x <= right - 18) {
                        cancelOutgoingRequest(outgoing.get(i).id());
                        return true;
                    }
                    outY += 26;
                }
            }
            int resultsY = Math.max(outY + 6, height / 2) + 14;
            int resultIndex = ((int) y - resultsY) / 36;
            if (y >= resultsY && resultIndex >= 0 && resultIndex < Math.min(searchResults.size(), 2) && searchResults.get(resultIndex).isJsonObject()) {
                sendRequest(searchResults.get(resultIndex).getAsJsonObject()); return true;
            }
            int blkY = resultsY + Math.min(searchResults.size(), 2) * 36;
            List<SocialModels.BlockedUserEntry> blocked = socialStore.blockedUsers();
            if (!blocked.isEmpty() && blkY < height - 92) {
                blkY += 14;
                for (int i = 0; i < Math.min(blocked.size(), 2); i++) {
                    if (y >= blkY && y <= blkY + 20 && x >= right - 72 && x <= right - 18) {
                        unblockUser(blocked.get(i).uid());
                        return true;
                    }
                    blkY += 22;
                }
            }
        } else if ("party".equals(tab)) {
            if (handlePartyClick(x, y, left, right)) return true;
        } else if ("chat".equals(tab)) {
            int sidebarWidth = Math.max(96, Math.min(148, (right - left) / 3));
            int chatRight = right - 14;
            if (!activePeer.isBlank() && y >= 110 && y <= 126) {
                if (socialStore.hasMore(activePeer) && x >= chatRight - 102 && x <= chatRight - 58) {
                    loadOlderMessages();
                    return true;
                }
                if (x >= chatRight - 54 && x <= chatRight - 6) {
                    String joinAddr = ServerJoinHelper.extractJoinableAddress(activePeerObject);
                    if (!joinAddr.isBlank()) {
                        handleJoinClick(activePeerObject, activePeer, joinAddr);
                        return true;
                    }
                }
            }
            if (y >= 112 && x >= left + 12 && x <= left + sidebarWidth) {
                List<JsonObject> friends = objects(snapshot.get("friends"));
                int index = ((int) y - 112) / 32;
                if (index >= 0 && index < friends.size()) { openChat(friends.get(index)); return true; }
            }
        }
        return false;
    }

    private void renderParty(DrawContext context, int left, int right) {
        ThemePalette p = ThemeRegistry.activePalette();
        String portalHost = session.portalUri().getHost();
        String myUid = selfUid();
        boolean isLeader = partyState.isLeader(myUid);

        // Header banner
        AbyssUiHelper.drawCard(context, left + 12, 110, right - left - 24, 24, false,
                partyState.backendStatus == PartyState.BackendStatus.UNAVAILABLE ? p.warning() : p.info());

        if (partyState.backendStatus == PartyState.BackendStatus.UNAVAILABLE) {
            context.drawTextWithShadow(textRenderer, "Party backend pending on portal", left + 22, 115, 0xFFFDE68A);
            context.drawTextWithShadow(textRenderer, "Add /api/party routes to go live", left + 22, 125, 0xFFB9AAA4);
            drawPill(context, right - 64, 114, 48, 16, 0xFF2E2212, 0xFFF59E0B, "Retry", 0xFFFDE68A);
        } else if (!partyState.inParty()) {
            context.drawTextWithShadow(textRenderer, "Not in a party", left + 22, 115, 0xFFFFF4EF);
            context.drawTextWithShadow(textRenderer, "Create a party to group up & join", left + 22, 125, 0xFFB9AAA4);
            drawPill(context, right - 68, 114, 52, 16, 0xFF12382D, 0xFF34D399, "Create", 0xFF86EFAC);
        } else {
            String role = isLeader ? "LEADER" : "MEMBER";
            String partyStatus = partyState.status.toUpperCase();
            context.drawTextWithShadow(textRenderer,
                    "Party (" + partyState.members.size() + "/" + partyState.maxMembers + ") • " + partyStatus + " • " + role,
                    left + 22, 115, 0xFFFFF4EF);
            String serverText = partyState.serverIp.isBlank() ? "No server set" : "Server: " + partyState.serverIp;
            context.drawTextWithShadow(textRenderer, trim(serverText, 30), left + 22, 125, 0xFF9DECF9);

            boolean validServer = ServerJoinHelper.isValidAddress(partyState.serverIp);
            if (validServer) {
                boolean confirmingJoin = confirmJoin.equals("party");
                drawPill(context, right - 122, 114, 46, 16,
                        confirmingJoin ? 0xFF4A2E0D : 0xFF12382D,
                        confirmingJoin ? 0xFFF59E0B : 0xFF34D399,
                        confirmingJoin ? "Join?" : "Join",
                        confirmingJoin ? 0xFFFDE68A : 0xFF86EFAC);
            }
            String leaveKey = isLeader ? "disband" : "leave";
            boolean confirming = confirmPartyAction.equals(leaveKey);
            drawPill(context, right - 72, 114, 56, 16,
                    confirming ? 0xFF4C1D1D : 0xFF2B1C1D,
                    confirming ? 0xFFF87171 : 0xFFFF8A55,
                    confirming ? "Confirm" : (isLeader ? "Disband" : "Leave"),
                    confirming ? 0xFFFECACA : 0xFFFFA97A);
        }

        int y = 142;
        if (!partyState.inParty()) {
            context.drawTextWithShadow(textRenderer, "Incoming party invites", left + 16, y, 0xFF22D3EE);
            y += 14;
            if (partyState.incomingInvites.isEmpty()) {
                context.drawTextWithShadow(textRenderer, "No pending party invites.", left + 20, y + 6, 0xFFA3948E);
            } else {
                for (int i = 0; i < Math.min(partyState.incomingInvites.size(), 4); i++) {
                    JsonObject invite = partyState.incomingInvites.get(i);
                    String fromName = string(invite, "fromUsername", "Friend");
                    row(context, left + 12, right - 12, y, invite, portalHost,
                            fromName, "Party invitation", 0, 1, 26, false);
                    drawPill(context, right - 118, y + 9, 48, 16, 0xFF12382D, 0xFF34D399, "Accept", 0xFF86EFAC);
                    drawPill(context, right - 66, y + 9, 48, 16, 0xFF3B1919, 0xFFF87171, "Decline", 0xFFFECACA);
                    y += 38;
                }
            }
            return;
        }

        // Members list
        int maxMembers = Math.min(partyState.members.size(), 4);
        for (int i = 0; i < maxMembers; i++) {
            JsonObject member = partyState.members.get(i);
            String mUid = PartyState.memberUid(member);
            String mName = string(member, "username", "Member");
            boolean mLeader = !partyState.leaderUid.isBlank() && mUid.equals(partyState.leaderUid);
            boolean isSelf = !myUid.isBlank() && mUid.equals(myUid);
            String sub = mLeader ? "Party Leader" : isSelf ? "You" : "Member";
            row(context, left + 12, right - 12, y, member, portalHost,
                    mName, sub, 0, mLeader ? 2 : 1, isLeader && !isSelf ? 20 : 34, false);
            if (isLeader && !isSelf && !mUid.isBlank()) {
                boolean confirmPromote = confirmPartyAction.equals("promote:" + mUid);
                boolean confirmKick = confirmPartyAction.equals("kick:" + mUid);
                drawPill(context, right - 118, y + 9, 52, 16,
                        confirmPromote ? 0xFF3A2D0C : 0xFF1B2735,
                        confirmPromote ? 0xFFF59E0B : 0xFF38BDF8,
                        confirmPromote ? "Sure?" : "Promote",
                        confirmPromote ? 0xFFFDE68A : 0xFFBAE6FD);
                drawPill(context, right - 62, y + 9, 44, 16,
                        confirmKick ? 0xFF4C1D1D : 0xFF2B1C1D,
                        confirmKick ? 0xFFF87171 : 0xFFFF8A55,
                        confirmKick ? "Sure?" : "Kick",
                        confirmKick ? 0xFFFECACA : 0xFFFFA97A);
            }
            y += 36;
        }

        // Invite online friends not yet in the party
        List<JsonObject> invitable = invitableFriends();
        if (y < height - 115) {
            context.drawTextWithShadow(textRenderer, "Invite online friends", left + 16, y + 2, 0xFFFF7A36);
            y += 16;
            int maxInvite = Math.max(0, (height - 82 - y) / 36);
            if (invitable.isEmpty()) {
                context.drawTextWithShadow(textRenderer, "No online friends available to invite.", left + 20, y + 4, 0xFFA3948E);
            } else {
                for (int i = 0; i < Math.min(invitable.size(), maxInvite); i++) {
                    JsonObject friend = invitable.get(i);
                    row(context, left + 12, right - 12, y, friend, portalHost,
                            string(friend, "username", "Player"), status(friend, ServerJoinHelper.extractJoinableAddress(friend)),
                            0, statusRank(friend), 26, false);
                    drawPill(context, right - 66, y + 9, 48, 16, 0xFF1E293B, 0xFF38BDF8, "Invite", 0xFFBAE6FD);
                    y += 36;
                }
            }
        }
    }

    private boolean handlePartyClick(double x, double y, int left, int right) {
        String myUid = selfUid();
        boolean isLeader = partyState.isLeader(myUid);

        if (y >= 114 && y <= 130) {
            if (partyState.backendStatus == PartyState.BackendStatus.UNAVAILABLE && x >= right - 64 && x <= right - 16) {
                refreshParty(true);
                return true;
            }
            if (!partyState.inParty() && partyState.backendStatus != PartyState.BackendStatus.UNAVAILABLE
                    && x >= right - 68 && x <= right - 16) {
                runPartyMutation(partyApi.create(), "Party created.");
                return true;
            }
            if (partyState.inParty()) {
                if (ServerJoinHelper.isValidAddress(partyState.serverIp) && x >= right - 122 && x <= right - 76) {
                    handleJoinClick(partyState.party, "party", partyState.serverIp);
                    return true;
                }
                if (x >= right - 72 && x <= right - 16) {
                    String action = isLeader ? "disband" : "leave";
                    if (confirmPartyAction.equals(action)) {
                        confirmPartyAction = "";
                        runPartyMutation(isLeader ? partyApi.disband() : partyApi.leave(),
                                isLeader ? "Party disbanded." : "Left party.");
                    } else {
                        confirmPartyAction = action;
                        notice = "Click again to " + action + " party.";
                    }
                    return true;
                }
            }
        }

        int rowY = 142;
        if (!partyState.inParty()) {
            rowY += 14;
            for (int i = 0; i < Math.min(partyState.incomingInvites.size(), 4); i++) {
                JsonObject invite = partyState.incomingInvites.get(i);
                String inviteId = PartyState.inviteId(invite);
                if (y >= rowY && y <= rowY + 34 && !inviteId.isBlank()) {
                    if (x >= right - 118 && x <= right - 70) {
                        runPartyMutation(partyApi.respond(inviteId, "accept"), "Joined party.");
                        return true;
                    }
                    if (x >= right - 66 && x <= right - 18) {
                        runPartyMutation(partyApi.respond(inviteId, "decline"), "Invite declined.");
                        return true;
                    }
                }
                rowY += 38;
            }
            return false;
        }

        int maxMembers = Math.min(partyState.members.size(), 4);
        for (int i = 0; i < maxMembers; i++) {
            JsonObject member = partyState.members.get(i);
            String mUid = PartyState.memberUid(member);
            boolean isSelf = !myUid.isBlank() && mUid.equals(myUid);
            if (isLeader && !isSelf && !mUid.isBlank() && y >= rowY && y <= rowY + 34) {
                if (x >= right - 118 && x <= right - 66) {
                    String key = "promote:" + mUid;
                    if (confirmPartyAction.equals(key)) {
                        confirmPartyAction = "";
                        runPartyMutation(partyApi.promote(mUid), "Leader transferred.");
                    } else {
                        confirmPartyAction = key;
                        notice = "Click Promote again to transfer leadership.";
                    }
                    return true;
                }
                if (x >= right - 62 && x <= right - 18) {
                    String key = "kick:" + mUid;
                    if (confirmPartyAction.equals(key)) {
                        confirmPartyAction = "";
                        runPartyMutation(partyApi.kick(mUid), "Member removed.");
                    } else {
                        confirmPartyAction = key;
                        notice = "Click Kick again to remove member.";
                    }
                    return true;
                }
            }
            rowY += 36;
        }

        if (rowY < height - 115) {
            rowY += 16;
            List<JsonObject> invitable = invitableFriends();
            int maxInvite = Math.max(0, (height - 82 - rowY) / 36);
            for (int i = 0; i < Math.min(invitable.size(), maxInvite); i++) {
                JsonObject friend = invitable.get(i);
                String fUid = friendId(friend);
                if (!fUid.isBlank() && y >= rowY && y <= rowY + 34 && x >= right - 66 && x <= right - 18) {
                    runPartyMutation(partyApi.invite(fUid), "Invited " + string(friend, "username", "friend") + ".");
                    return true;
                }
                rowY += 36;
            }
        }
        return false;
    }

    private List<JsonObject> invitableFriends() {
        List<JsonObject> list = new ArrayList<>();
        for (JsonObject friend : objects(snapshot.get("friends"))) {
            String uid = friendId(friend);
            if (!uid.isBlank() && !partyState.hasMember(uid) && statusRank(friend) > 0) {
                list.add(friend);
            }
        }
        list.sort(Comparator.comparingInt((JsonObject f) -> statusRank(f)).reversed());
        return list;
    }

    private void runPartyMutation(java.util.concurrent.CompletableFuture<JsonElement> call, String successMsg) {
        call.whenComplete((data, failure) -> client.execute(() -> {
            if (failure != null) {
                if (PartyApi.isEndpointMissing(failure)) {
                    partyState.markUnavailable();
                    error = "";
                    notice = "Party API is not deployed on the portal yet.";
                } else {
                    error = messageOf(failure);
                }
                return;
            }
            error = "";
            notice = successMsg;
            if (data != null && data.isJsonObject() && (data.getAsJsonObject().has("party") || data.getAsJsonObject().has("invites"))) {
                partyState.updateFromResponse(data.getAsJsonObject());
            } else {
                refreshParty(true);
            }
        }));
    }

    private void handleJoinClick(JsonObject friend, String id, String joinAddr) {
        if (confirmJoin.equals(id)) {
            confirmJoin = "";
            if (client == null) return;
            String err = ServerJoinHelper.join(client, string(friend, "username", "Friend"), joinAddr);
            if (err != null) error = err;
        } else {
            confirmJoin = id;
            notice = "Click Join again to connect to " + joinAddr;
            error = "";
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if ("friends".equals(tab)) {
            int visible = Math.max(1, (height - 204) / 36);
            int maxScroll = Math.max(0, filteredFriends().size() - visible);
            scroll = Math.max(0, Math.min(maxScroll, scroll + (verticalAmount < 0 ? 1 : -1)));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        boolean typing = (searchField != null && searchField.isFocused())
                || (messageField != null && messageField.isFocused());
        if (!typing) {
            String targetTab = AbyssEssentialsClient.matchedTab(keyCode, scanCode);
            if (targetTab != null) {
                if (targetTab.equals(tab)) close();
                else selectTab(targetTab);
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
            if (AbyssEssentialsClient.matchesOpenCosmetics(keyCode, scanCode) && client != null) {
                client.setScreen(new CosmeticsScreen(session));
                return true;
            }
            if (AbyssEssentialsClient.matchesToggleDnd(keyCode, scanCode) && client != null) {
                boolean enabled = AbyssEssentialsClient.toggleDnd(client);
                if (dndButton != null) dndButton.setMessage(Text.literal("DND" + (enabled ? " ✓" : "")));
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void close() {
        EssentialsConfig.save();
        super.close();
    }

    private String status(JsonObject f, String joinAddr) {
        if (bool(f, "inGame")) return joinAddr.isBlank() ? "In game" : "In game • " + joinAddr;
        if (!joinAddr.isBlank()) return "Server • " + joinAddr;
        if (bool(f, "online")) return "Online";
        return "Offline";
    }
    private String selfUid() {
        JsonObject profile = object(snapshot.get("profile"));
        String uid = string(profile, "uid", "");
        return uid.isBlank() ? string(profile, "id", "") : uid;
    }
    private static String friendId(JsonObject friend) {
        String id = string(friend, "id", "");
        return id.isBlank() ? string(friend, "uid", "") : id;
    }
    private static String senderId(JsonObject message) {
        String fromId = string(message, "fromId", "");
        return fromId.isBlank() ? string(message, "fromUid", "") : fromId;
    }
    private void addPreferenceButton(String label, String key, int x, int btnWidth) {
        var settings = EssentialsConfig.get();
        boolean enabled = isPreferenceEnabled(settings, key);
        String message = label + (enabled ? " ✓" : "");
        ButtonWidget widget = AbyssButton.styledDynamic(Text.literal(message), button -> {
            var prefs = EssentialsConfig.get();
            boolean next = switch (key) {
                case "doNotDisturb" -> prefs.doNotDisturb = !prefs.doNotDisturb;
                case "muteFriendOnline" -> prefs.muteFriendOnline = !prefs.muteFriendOnline;
                case "muteFriendRequest" -> prefs.muteFriendRequest = !prefs.muteFriendRequest;
                case "mutePartyInvite" -> prefs.mutePartyInvite = !prefs.mutePartyInvite;
                default -> prefs.muteMessage = !prefs.muteMessage;
            };
            EssentialsConfig.save();
            button.setMessage(Text.literal(label + (next ? " ✓" : "")));
        }, x, 84, btnWidth, 18, () -> isPreferenceEnabled(EssentialsConfig.get(), key));
        if ("doNotDisturb".equals(key)) dndButton = widget;
        addDrawableChild(widget);
    }
    private static boolean isPreferenceEnabled(EssentialsConfig.Settings settings, String key) {
        return switch (key) {
            case "doNotDisturb" -> settings.doNotDisturb;
            case "muteFriendOnline" -> settings.muteFriendOnline;
            case "muteFriendRequest" -> settings.muteFriendRequest;
            case "mutePartyInvite" -> settings.mutePartyInvite;
            default -> settings.muteMessage;
        };
    }
    private int statusRank(JsonObject f) { return bool(f, "inGame") ? 2 : bool(f, "online") ? 1 : 0; }
    private int unread(JsonObject f) { try { return f.get("unreadCount").getAsInt(); } catch (RuntimeException ignored) { return 0; } }
    private static String string(JsonObject obj, String key, String fallback) {
        try {
            return obj != null && obj.has(key) && !obj.get(key).isJsonNull()
                    ? PlainText.sanitize(obj.get(key).getAsString()) : fallback;
        }
        catch (RuntimeException ignored) { return fallback; }
    }
    private static boolean bool(JsonObject obj, String key) {
        try { return obj != null && obj.has(key) && obj.get(key).getAsBoolean(); } catch (RuntimeException ignored) { return false; }
    }
    private static JsonObject object(JsonElement value) { return value != null && value.isJsonObject() ? value.getAsJsonObject() : null; }
    private static List<JsonObject> objects(JsonElement value) {
        List<JsonObject> result = new ArrayList<>();
        if (value != null && value.isJsonArray()) for (JsonElement item : value.getAsJsonArray()) if (item.isJsonObject()) result.add(item.getAsJsonObject());
        return result;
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
