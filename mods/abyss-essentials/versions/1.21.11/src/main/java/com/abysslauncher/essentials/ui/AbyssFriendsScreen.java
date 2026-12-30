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
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

/** Obsidian themed social screen. Portal operations are always dispatched asynchronously. */
public final class AbyssFriendsScreen extends Screen {
    private static final int REFRESH_MS = 5_000;
    private static final int CHAT_POLL_MS = 2_500;
    private final PortalSession session;
    private final PortalApi api;
    private final LauncherApi launcherApi;
    private final FriendsApi friendsApi;
    private final ChatApi chatApi;
    private final PartyApi partyApi;
    private final PartyState partyState = new PartyState();
    private String tab = "friends";
    private String notice = "";
    private String error = "";
    private String activePeer = "";
    private String activePeerName = "";
    private JsonObject activePeerObject;
    private String confirmRemove = "";
    private String confirmJoin = "";
    private String confirmPartyAction = "";
    private JsonObject snapshot = new JsonObject();
    private JsonArray searchResults = new JsonArray();
    private TextFieldWidget searchField;
    private TextFieldWidget messageField;
    private ButtonWidget dndButton;
    private int scroll;
    private long nextRefreshAt;
    private long nextChatPollAt;
    private int errorBackoff = 1;
    private boolean requestPending;
    private boolean chatPollPending;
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
        addDrawableChild(ButtonWidget.builder(Text.literal("Friends"), b -> selectTab("friends"))
                .dimensions(startX, 34, buttonWidth, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Requests"), b -> selectTab("requests"))
                .dimensions(startX + (buttonWidth + gap), 34, buttonWidth, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Party"), b -> selectTab("party"))
                .dimensions(startX + (buttonWidth + gap) * 2, 34, buttonWidth, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Chat"), b -> selectTab("chat"))
                .dimensions(startX + (buttonWidth + gap) * 3, 34, buttonWidth, 20).build());

        int modalLeft = Math.max(10, center - 190);
        int modalRight = Math.min(width - 10, center + 190);
        int innerW = Math.max(180, modalRight - modalLeft - 24);
        int prefW = Math.min(58, (innerW - 12) / 5);
        int alertX = center - (prefW * 5 + 12) / 2;
        addPreferenceButton("DND", "doNotDisturb", alertX);
        addPreferenceButton("Online", "muteFriendOnline", alertX + prefW + 3);
        addPreferenceButton("Requests", "muteFriendRequest", alertX + (prefW + 3) * 2);
        addPreferenceButton("Messages", "muteMessage", alertX + (prefW + 3) * 3);
        addPreferenceButton("Party", "mutePartyInvite", alertX + (prefW + 3) * 4);

        int inputW = Math.max(80, innerW - 66);
        searchField = new TextFieldWidget(textRenderer, modalLeft + 12, 62, inputW, 20, Text.literal("Search players"));
        searchField.setMaxLength(80);
        searchField.setPlaceholder(Text.literal("Search players"));
        addDrawableChild(searchField);
        addDrawableChild(ButtonWidget.builder(Text.literal("Search"), b -> search())
                .dimensions(modalLeft + 12 + inputW + 6, 62, 60, 20).build());

        messageField = new TextFieldWidget(textRenderer, modalLeft + 12, height - 44, inputW, 20, Text.literal("Message"));
        messageField.setMaxLength(2000);
        messageField.setPlaceholder(Text.literal("Message"));
        addDrawableChild(messageField);
        addDrawableChild(ButtonWidget.builder(Text.literal("Send"), b -> sendMessage())
                .dimensions(modalLeft + 12 + inputW + 6, height - 44, 60, 20).build());
        refresh(true);
        if ("party".equals(tab)) refreshParty(false);
    }

    @Override
    public void tick() {
        super.tick();
        long now = System.currentTimeMillis();
        if (!requestPending && now >= nextRefreshAt) refresh(false);
        if ("chat".equals(tab) && !activePeer.isBlank() && !chatPollPending && now >= nextChatPollAt) {
            fetchActiveChatMessages(false);
        }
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
                    notice = "Party API unavailable — check Supabase URL in Abyss Login (abhayni.github.io/abyss-accounts).";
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
        if ("party".equals(next)) refreshParty(false);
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
        }));
    }

    private void sendRequest(JsonObject result) {
        String name = string(result, "username", "player");
        if (bool(result, "isFriend")) {
            error = "";
            notice = "You are already friends with " + name + ".";
            return;
        }
        if (bool(result, "pendingOut")) {
            error = "";
            notice = "Friend request already sent to " + name + ".";
            return;
        }
        if (bool(result, "pendingIn")) {
            String rid = string(result, "requestId", "");
            if (!rid.isBlank()) {
                JsonObject reqObj = new JsonObject();
                reqObj.addProperty("id", rid);
                respond(reqObj, "accept");
                return;
            }
            notice = name + " already sent you a request — check above.";
            return;
        }
        String ref = string(result, "abyssId", "");
        if (ref.isBlank()) ref = string(result, "username", "");
        if (ref.isBlank()) { error = "This search result has no Abyss ID."; return; }
        friendsApi.sendRequest(ref).whenComplete((ignored, failure) -> client.execute(() -> {
            if (failure != null) error = messageOf(failure);
            else {
                result.addProperty("pendingOut", true);
                notice = "Friend request sent to " + name + ".";
                error = "";
                refresh(true);
            }
        }));
    }

    private void respond(JsonObject request, String action) {
        JsonElement id = request.get("id");
        if (id == null) { error = "This request has no ID."; return; }
        friendsApi.respond(id, action).whenComplete((ignored, failure) -> client.execute(() -> {
            if (failure != null) error = messageOf(failure);
            else { notice = action.equals("accept") ? "Friend added." : "Request rejected."; error = ""; refresh(true); }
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
        nextChatPollAt = 0L;
        if (!activePeer.isBlank()) {
            fetchActiveChatMessages(true);
        }
    }

    private void fetchActiveChatMessages(boolean markReadAfter) {
        final String peer = activePeer;
        if (peer.isBlank() || chatPollPending) return;
        chatPollPending = true;
        chatApi.messages(peer).whenComplete((result, failure) -> client.execute(() -> {
            chatPollPending = false;
            nextChatPollAt = System.currentTimeMillis() + CHAT_POLL_MS;
            if (failure != null) {
                if (markReadAfter) error = messageOf(failure);
                return;
            }
            if (result != null && result.isJsonObject()) {
                JsonObject messagesByPeer = object(snapshot.get("messagesByPeer"));
                if (messagesByPeer == null) { messagesByPeer = new JsonObject(); snapshot.add("messagesByPeer", messagesByPeer); }
                JsonElement messages = result.getAsJsonObject().get("messages");
                if (messages != null && messages.isJsonArray()) messagesByPeer.add(peer, messages.deepCopy());
            }
            if (markReadAfter) {
                chatApi.markRead(peer).whenComplete((ignored, readFailure) -> {
                    if (readFailure == null) client.execute(() -> refresh(true));
                });
            }
        }));
    }

    private void sendMessage() {
        String body = messageField.getText().trim();
        if (activePeer.isBlank()) { error = "Select a friend before sending a message."; return; }
        if (body.isBlank()) return;
        final String peer = activePeer;
        chatApi.send(peer, body).whenComplete((result, failure) -> client.execute(() -> {
            if (failure != null) {
                error = messageOf(failure);
                return;
            }
            messageField.setText("");
            notice = "Message sent.";
            error = "";
            // Append immediately into active thread so sender sees it right away (never dropped if refresh is in flight!)
            JsonObject messagesByPeer = object(snapshot.get("messagesByPeer"));
            if (messagesByPeer == null) { messagesByPeer = new JsonObject(); snapshot.add("messagesByPeer", messagesByPeer); }
            JsonArray arr = messagesByPeer.has(peer) && messagesByPeer.get(peer).isJsonArray()
                    ? messagesByPeer.getAsJsonArray(peer) : new JsonArray();
            if (result != null && result.isJsonObject() && result.getAsJsonObject().has("message")
                    && result.getAsJsonObject().get("message").isJsonObject()) {
                arr.add(result.getAsJsonObject().getAsJsonObject("message").deepCopy());
            } else {
                JsonObject echo = new JsonObject();
                echo.addProperty("fromUid", selfUid());
                echo.addProperty("body", body);
                arr.add(echo);
            }
            messagesByPeer.add(peer, arr);
            nextChatPollAt = 0L;
            fetchActiveChatMessages(false);
        }));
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
        context.drawCenteredTextWithShadow(textRenderer, "Abyss Essentials", width / 2, 16, 0xFF3BA4FF);
        context.drawCenteredTextWithShadow(textRenderer, "Friends  •  Requests  •  Party  •  Chat", width / 2, 24, 0xFFA0A0A0);
        drawPill(context, left + 12, 14, 68, 16, 0xFF2E2E2E, 0xFF4A4A4A, "Screenshots", 0xFFF2F2F2);
        drawPill(context, right - 74, 14, 62, 16, 0xFF1E78D8, 0xFF3BA4FF, "Host World", 0xFF3BA4FF);

        if ("friends".equals(tab)) renderFriends(context, left, right);
        else if ("requests".equals(tab)) renderRequests(context, left, right);
        else if ("party".equals(tab)) renderParty(context, left, right);
        else renderChat(context, left, right);
        if (!notice.isBlank()) context.drawCenteredTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, notice, Math.max(80, right - left - 20)), width / 2, height - 69, 0xFF3FD466);
        if (!error.isBlank()) context.drawCenteredTextWithShadow(textRenderer, AbyssUiTheme.trimToWidth(textRenderer, error, Math.max(80, right - left - 20)), width / 2, height - 57, 0xFFFF8D7D);
        super.render(context, mouseX, mouseY, delta);
    }

    private void renderFriends(DrawContext context, int left, int right) {
        List<JsonObject> friends = objects(snapshot.get("friends"));
        friends.sort(Comparator.comparingInt((JsonObject f) -> statusRank(f)).reversed());
        String portalHost = session.portalUri().getHost();
        int y = 111;
        int visible = Math.max(1, (height - 190) / 36);
        for (int i = scroll; i < Math.min(friends.size(), scroll + visible); i++) {
            JsonObject friend = friends.get(i);
            String id = friendId(friend);
            String joinAddr = ServerJoinHelper.extractJoinableAddress(friend);
            boolean hasJoin = !joinAddr.isBlank();
            String sub = confirmRemove.equals(id)
                    ? "Click Remove again to confirm"
                    : confirmJoin.equals(id)
                    ? "Click Join again: " + joinAddr
                    : status(friend, joinAddr);
            int maxText = hasJoin ? 26 : 36;
            row(context, left + 12, right - 12, y, friend, portalHost,
                    string(friend, "username", "Player"), sub, unread(friend), statusRank(friend), maxText, hasJoin);

            if (hasJoin) {
                boolean confirmingJoin = confirmJoin.equals(id);
                drawPill(context, right - 116, y + 9, 48, 16,
                        confirmingJoin ? 0xFF4A2E0D : 0xFF1E8E46,
                        confirmingJoin ? 0xFFF59E0B : 0xFF3FD466,
                        confirmingJoin ? "Join?" : "Join",
                        confirmingJoin ? 0xFFFDE68A : 0xFF6CE889);
            }
            boolean confirmingRemove = confirmRemove.equals(id);
            drawPill(context, right - 64, y + 9, 46, 16,
                    confirmingRemove ? 0xFF4C1D1D : 0xFF2E2E2E,
                    confirmingRemove ? 0xFFD12F2F : 0xFF4A4A4A,
                    confirmingRemove ? "Confirm" : "Remove",
                    confirmingRemove ? 0xFFFECACA : 0xFFFFA97A);
            y += 36;
        }
        if (friends.isEmpty()) centered(context, "No friends to show yet.", height / 2 - 3);
        if (friends.size() > visible) centered(context, "Scroll to see more friends", height - 84);
    }

    private void renderRequests(DrawContext context, int left, int right) {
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
        if (incoming.isEmpty()) centered(context, "No incoming requests.", height / 2 - 3);
        int resultsY = Math.max(y + 6, height / 2);
        context.drawTextWithShadow(textRenderer, "Search results", left + 16, resultsY, 0xFF3BA4FF);
        resultsY += 18;
        for (int i = 0; i < Math.min(searchResults.size(), 4); i++) {
            JsonElement el = searchResults.get(i);
            if (!el.isJsonObject()) continue;
            JsonObject result = el.getAsJsonObject();
            boolean isF = bool(result, "isFriend");
            boolean pOut = bool(result, "pendingOut");
            boolean pIn = bool(result, "pendingIn");
            String sub = isF ? "Already friends"
                    : pOut ? "Request already sent"
                    : pIn ? "Sent you a request — click Accept above"
                    : "Click to send request";
            row(context, left + 12, right - 12, resultsY, result, portalHost,
                    string(result, "username", "Player"), sub, 0, isF ? 2 : (pOut || pIn ? 1 : 0), 36, false);
            resultsY += 36;
        }
    }

    private void renderChat(DrawContext context, int left, int right) {
        String portalHost = session.portalUri().getHost();
        List<JsonObject> friends = objects(snapshot.get("friends"));
        int y = 112;
        int sidebarWidth = Math.max(96, Math.min(148, (right - left) / 3));
        for (int i = 0; i < Math.min(friends.size(), Math.max(1, (height - 145) / 32)); i++) {
            JsonObject friend = friends.get(i);
            String id = friendId(friend);
            if (id.equals(activePeer)) activePeerObject = friend;
            boolean active = !id.isBlank() && id.equals(activePeer);
            context.fill(left + 12, y, left + sidebarWidth, y + 28, active ? 0xFF33211E : 0xFF241B1B);
            if (active) context.fill(left + 12, y, left + 14, y + 28, 0xFF3BA4FF);
            PlayerHeadRenderer.draw(context, textRenderer, friend, string(friend, "username", "Player"),
                    portalHost, left + 18, y + 6, 16, statusRank(friend));
            context.drawTextWithShadow(textRenderer, trim(string(friend, "username", "Player"), 11), left + 38, y + 10, 0xFFF6E7E1);
            if (unread(friend) > 0) context.drawTextWithShadow(textRenderer, String.valueOf(unread(friend)), left + sidebarWidth - 16, y + 10, 0xFF3BA4FF);
            y += 32;
        }
        int chatLeft = left + sidebarWidth + 14;
        int chatRight = right - 14;
        context.fill(chatLeft, 110, chatRight, height - 76, 0xFF100E0F);
        context.fill(chatLeft, 132, chatRight, 133, 0xFF2B2223);
        if (!activePeer.isBlank()) {
            PlayerHeadRenderer.draw(context, textRenderer, activePeerObject, activePeerName,
                    portalHost, chatLeft + 8, 114, 16, statusRank(activePeerObject));
            context.drawTextWithShadow(textRenderer, trim(activePeerName, 20), chatLeft + 29, 118, 0xFFFF9B64);
            String joinAddr = ServerJoinHelper.extractJoinableAddress(activePeerObject);
            if (!joinAddr.isBlank()) {
                boolean confirmingJoin = confirmJoin.equals(activePeer);
                drawPill(context, chatRight - 54, 114, 48, 16,
                        confirmingJoin ? 0xFF4A2E0D : 0xFF1E8E46,
                        confirmingJoin ? 0xFFF59E0B : 0xFF3FD466,
                        confirmingJoin ? "Join?" : "Join",
                        confirmingJoin ? 0xFFFDE68A : 0xFF6CE889);
            }
        } else {
            context.drawTextWithShadow(textRenderer, "Choose a friend", chatLeft + 8, 118, 0xFFFF9B64);
        }
        JsonObject conversations = object(snapshot.get("messagesByPeer"));
        JsonArray messages = conversations != null && conversations.has(activePeer) && conversations.get(activePeer).isJsonArray()
                ? conversations.getAsJsonArray(activePeer) : new JsonArray();
        int msgY = 138;
        int max = Math.max(1, (height - 220) / 16);
        int start = Math.max(0, messages.size() - max);
        String myUid = selfUid();
        for (int i = start; i < messages.size(); i++) {
            JsonElement message = messages.get(i);
            if (!message.isJsonObject()) continue;
            JsonObject item = message.getAsJsonObject();
            String sender = senderId(item);
            int color = !myUid.isBlank() && sender.equals(myUid) ? 0xFFFFB687 : 0xFFE5DAD6;
            String bodyText = string(item, "body", "");
            if (bodyText.isBlank()) bodyText = string(item, "text", "");
            if (bodyText.isBlank()) bodyText = string(item, "message", "");
            context.drawTextWithShadow(textRenderer, trim(bodyText, Math.max(12, (chatRight - chatLeft) / 6)), chatLeft + 8, msgY, color);
            msgY += 16;
        }
    }

    private void row(DrawContext context, int left, int right, int y, JsonObject player, String portalHost,
                     String name, String status, int unread, int statusRank, int maxChars, boolean hasJoin) {
        context.fill(left, y, right, y + 34, 0xFF232323);
        context.fill(left, y, left + 3, y + 34, statusRank == 2 ? 0xFF3BA4FF : statusRank == 1 ? 0xFF3FD466 : 0xFF3BA4FF);
        PlayerHeadRenderer.draw(context, textRenderer, player, name, portalHost, left + 8, y + 7, 20, statusRank);
        context.drawTextWithShadow(textRenderer, trim(name, Math.min(24, maxChars)), left + 35, y + 6, 0xFFF2F2F2);
        context.drawTextWithShadow(textRenderer, trim(status, maxChars), left + 35, y + 19, 0xFFA0A0A0);
        if (unread > 0) {
            int badgeX = hasJoin ? right - 140 : right - 88;
            context.drawTextWithShadow(textRenderer, "(" + unread + ")", badgeX, y + 12, 0xFFFF904B);
        }
    }

    private void drawPill(DrawContext context, int x, int y, int w, int h, int bg, int border, String label, int textColor) {
        context.fill(x, y, x + w, y + h, bg);
        context.fill(x, y, x + w, y + 1, border);
        context.fill(x, y + h - 1, x + w, y + h, border);
        context.fill(x, y, x + 1, y + h, border);
        context.fill(x + w - 1, y, x + w, y + h, border);
        int textX = x + (w - textRenderer.getWidth(label)) / 2;
        context.drawTextWithShadow(textRenderer, label, textX, y + (h - 8) / 2, textColor);
    }

    private void centered(DrawContext context, String text, int y) {
        context.drawCenteredTextWithShadow(textRenderer, text, width / 2, y, 0xFFC5B5AE);
    }

    @Override public boolean mouseClicked(net.minecraft.client.gui.Click click, boolean doubled) { return mouseClicked(click.x(), click.y(), click.button()); }
    public boolean mouseClicked(double x, double y, int button) {
        int left = Math.max(10, width / 2 - 190);
        int right = Math.min(width - 10, width / 2 + 190);
        boolean handled = super.mouseClicked(new net.minecraft.client.gui.Click(x, y, new net.minecraft.client.input.MouseInput(button, 0)), false);
        if (handled) return true;
        if (y >= 14 && y <= 30 && x >= left + 12 && x <= left + 80 && client != null) {
            client.setScreen(new ScreenshotManagerScreen(this));
            return true;
        }
        if (y >= 14 && y <= 30 && x >= right - 74 && x <= right - 12 && client != null) {
            client.setScreen(new WorldHostingScreen(session));
            return true;
        }
        if ("friends".equals(tab) && y >= 111 && x >= left + 12 && x <= right - 12) {
            List<JsonObject> friends = objects(snapshot.get("friends"));
            friends.sort(Comparator.comparingInt((JsonObject f) -> statusRank(f)).reversed());
            int index = scroll + ((int) y - 111) / 36;
            if (index < friends.size()) {
                JsonObject friend = friends.get(index);
                String id = friendId(friend);
                String joinAddr = ServerJoinHelper.extractJoinableAddress(friend);
                if (x >= right - 64 && x <= right - 18) {
                    confirmJoin = "";
                    if (confirmRemove.equals(id)) removeFriend(friend);
                    else { confirmRemove = id; notice = "Click Remove again to confirm."; }
                } else if (!joinAddr.isBlank() && x >= right - 116 && x <= right - 68) {
                    confirmRemove = "";
                    handleJoinClick(friend, id, joinAddr);
                } else {
                    confirmRemove = "";
                    confirmJoin = "";
                    openChat(friend);
                }
                return true;
            }
        } else if ("requests".equals(tab) && y >= 112 && x >= left + 12 && x <= right - 12) {
            List<JsonObject> incoming = objects(snapshot.get("incoming"));
            int index = ((int) y - 112) / 38;
            if (index < incoming.size()) { respond(incoming.get(index), x < width / 2 ? "accept" : "reject"); return true; }
            int resultsY = Math.max(112 + incoming.size() * 38 + 6, height / 2) + 18;
            int resultIndex = ((int) y - resultsY) / 36;
            if (y >= resultsY && resultIndex >= 0 && resultIndex < searchResults.size() && searchResults.get(resultIndex).isJsonObject()) {
                sendRequest(searchResults.get(resultIndex).getAsJsonObject()); return true;
            }
        } else if ("party".equals(tab)) {
            if (handlePartyClick(x, y, left, right)) return true;
        } else if ("chat".equals(tab)) {
            int sidebarWidth = Math.max(96, Math.min(148, (right - left) / 3));
            int chatRight = right - 14;
            if (!activePeer.isBlank() && y >= 114 && y <= 130 && x >= chatRight - 54 && x <= chatRight - 6) {
                String joinAddr = ServerJoinHelper.extractJoinableAddress(activePeerObject);
                if (!joinAddr.isBlank()) {
                    handleJoinClick(activePeerObject, activePeer, joinAddr);
                    return true;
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
        String portalHost = session.portalUri().getHost();
        String myUid = selfUid();
        boolean isLeader = partyState.isLeader(myUid);

        // Header banner
        context.fill(left + 12, 110, right - 12, 134, 0xFF232323);
        context.fill(left + 12, 110, left + 15, 134,
                partyState.backendStatus == PartyState.BackendStatus.UNAVAILABLE ? 0xFFF59E0B : 0xFF3BA4FF);

        if (partyState.backendStatus == PartyState.BackendStatus.UNAVAILABLE) {
            context.drawTextWithShadow(textRenderer, "Party backend pending on portal", left + 22, 115, 0xFFFDE68A);
            context.drawTextWithShadow(textRenderer, "Add /api/party routes to go live", left + 22, 125, 0xFFA0A0A0);
            drawPill(context, right - 64, 114, 48, 16, 0xFF2E2212, 0xFFF59E0B, "Retry", 0xFFFDE68A);
        } else if (!partyState.inParty()) {
            context.drawTextWithShadow(textRenderer, "Not in a party", left + 22, 115, 0xFFF2F2F2);
            context.drawTextWithShadow(textRenderer, "Create a party to group up & join", left + 22, 125, 0xFFA0A0A0);
            drawPill(context, right - 68, 114, 52, 16, 0xFF1E8E46, 0xFF3FD466, "Create", 0xFF6CE889);
        } else {
            String role = isLeader ? "LEADER" : "MEMBER";
            context.drawTextWithShadow(textRenderer, "Party (" + partyState.members.size() + ") • " + role, left + 22, 115, 0xFFF2F2F2);
            String serverText = partyState.serverIp.isBlank() ? "No server set" : "Server: " + partyState.serverIp;
            context.drawTextWithShadow(textRenderer, trim(serverText, 30), left + 22, 125, 0xFF3BA4FF);

            boolean validServer = ServerJoinHelper.isValidAddress(partyState.serverIp);
            if (validServer) {
                boolean confirmingJoin = confirmJoin.equals("party");
                drawPill(context, right - 122, 114, 46, 16,
                        confirmingJoin ? 0xFF4A2E0D : 0xFF1E8E46,
                        confirmingJoin ? 0xFFF59E0B : 0xFF3FD466,
                        confirmingJoin ? "Join?" : "Join",
                        confirmingJoin ? 0xFFFDE68A : 0xFF6CE889);
            }
            String leaveKey = isLeader ? "disband" : "leave";
            boolean confirming = confirmPartyAction.equals(leaveKey);
            drawPill(context, right - 72, 114, 56, 16,
                    confirming ? 0xFF4C1D1D : 0xFF2E2E2E,
                    confirming ? 0xFFD12F2F : 0xFF4A4A4A,
                    confirming ? "Confirm" : (isLeader ? "Disband" : "Leave"),
                    confirming ? 0xFFFECACA : 0xFFFFA97A);
        }

        int y = 142;
        if (!partyState.inParty()) {
            context.drawTextWithShadow(textRenderer, "Incoming party invites", left + 16, y, 0xFF3BA4FF);
            y += 14;
            if (partyState.incomingInvites.isEmpty()) {
                context.drawTextWithShadow(textRenderer, "No pending party invites.", left + 20, y + 6, 0xFF8C8C8C);
            } else {
                for (int i = 0; i < Math.min(partyState.incomingInvites.size(), 4); i++) {
                    JsonObject invite = partyState.incomingInvites.get(i);
                    String fromName = string(invite, "fromUsername", "Friend");
                    row(context, left + 12, right - 12, y, invite, portalHost,
                            fromName, "Party invitation", 0, 1, 26, false);
                    drawPill(context, right - 118, y + 9, 48, 16, 0xFF1E8E46, 0xFF3FD466, "Accept", 0xFF6CE889);
                    drawPill(context, right - 66, y + 9, 48, 16, 0xFF3B1919, 0xFFD12F2F, "Decline", 0xFFFECACA);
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
                        confirmPromote ? 0xFF3A2D0C : 0xFF2E2E2E,
                        confirmPromote ? 0xFFF59E0B : 0xFF3BA4FF,
                        confirmPromote ? "Sure?" : "Promote",
                        confirmPromote ? 0xFFFDE68A : 0xFFFFFFFF);
                drawPill(context, right - 62, y + 9, 44, 16,
                        confirmKick ? 0xFF4C1D1D : 0xFF2E2E2E,
                        confirmKick ? 0xFFD12F2F : 0xFF4A4A4A,
                        confirmKick ? "Sure?" : "Kick",
                        confirmKick ? 0xFFFECACA : 0xFFFFA97A);
            }
            y += 36;
        }

        // Invite online friends not yet in the party
        List<JsonObject> invitable = invitableFriends();
        if (y < height - 115) {
            context.drawTextWithShadow(textRenderer, "Invite online friends", left + 16, y + 2, 0xFF3BA4FF);
            y += 16;
            int maxInvite = Math.max(0, (height - 82 - y) / 36);
            if (invitable.isEmpty()) {
                context.drawTextWithShadow(textRenderer, "No online friends available to invite.", left + 20, y + 4, 0xFF8C8C8C);
            } else {
                for (int i = 0; i < Math.min(invitable.size(), maxInvite); i++) {
                    JsonObject friend = invitable.get(i);
                    row(context, left + 12, right - 12, y, friend, portalHost,
                            string(friend, "username", "Player"), status(friend, ServerJoinHelper.extractJoinableAddress(friend)),
                            0, statusRank(friend), 26, false);
                    drawPill(context, right - 66, y + 9, 48, 16, 0xFF2E2E2E, 0xFF3BA4FF, "Invite", 0xFFFFFFFF);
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
                    notice = "Party API unavailable — check Supabase URL in Abyss Login (abhayni.github.io/abyss-accounts).";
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
            scroll = Math.max(0, Math.min(Math.max(0, objects(snapshot.get("friends")).size() - 1), scroll + (verticalAmount < 0 ? 1 : -1)));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override public boolean keyPressed(net.minecraft.client.input.KeyInput keyInput) { return keyPressed(keyInput.key(), keyInput.scancode(), keyInput.modifiers()); }
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        boolean typing = (searchField != null && searchField.isFocused())
                || (messageField != null && messageField.isFocused());
        if (typing && (keyCode == 257 || keyCode == 335)) {
            if (messageField != null && messageField.isFocused()) {
                sendMessage();
                return true;
            }
            if (searchField != null && searchField.isFocused()) {
                search();
                return true;
            }
        }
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
        return super.keyPressed(new net.minecraft.client.input.KeyInput(keyCode, scanCode, modifiers));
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
        if (fromId.isBlank()) fromId = string(message, "fromUid", "");
        if (fromId.isBlank()) fromId = string(message, "senderUid", "");
        if (fromId.isBlank()) fromId = string(message, "senderId", "");
        return fromId;
    }
    private void addPreferenceButton(String label, String key, int x) {
        var settings = EssentialsConfig.get();
        boolean enabled = switch (key) {
            case "doNotDisturb" -> settings.doNotDisturb;
            case "muteFriendOnline" -> settings.muteFriendOnline;
            case "muteFriendRequest" -> settings.muteFriendRequest;
            case "mutePartyInvite" -> settings.mutePartyInvite;
            default -> settings.muteMessage;
        };
        String message = label + (enabled ? " ✓" : "");
        ButtonWidget widget = ButtonWidget.builder(Text.literal(message), button -> {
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
        }).dimensions(x, 84, 58, 18).build();
        if ("doNotDisturb".equals(key)) dndButton = widget;
        addDrawableChild(widget);
    }
    private int statusRank(JsonObject f) { return bool(f, "inGame") ? 2 : bool(f, "online") ? 1 : 0; }
    private int unread(JsonObject f) { try { return f.get("unreadCount").getAsInt(); } catch (RuntimeException ignored) { return 0; } }
    private static String string(JsonObject obj, String key, String fallback) {
        try { return obj != null && obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsString() : fallback; }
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
    private static String trim(String value, int max) { return value.length() <= max ? value : value.substring(0, Math.max(1, max - 1)) + "…"; }
    private static String messageOf(Throwable failure) {
        Throwable item = failure;
        while (item.getCause() != null) item = item.getCause();
        return item.getMessage() == null ? "Portal request failed." : item.getMessage();
    }
}
