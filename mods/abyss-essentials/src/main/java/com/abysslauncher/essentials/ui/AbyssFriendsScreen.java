package com.abysslauncher.essentials.ui;

import com.abysslauncher.essentials.api.LauncherApi;
import com.abysslauncher.essentials.api.PortalApi;
import com.abysslauncher.essentials.auth.PortalSession;
import com.abysslauncher.essentials.chat.ChatApi;
import com.abysslauncher.essentials.config.EssentialsConfig;
import com.abysslauncher.essentials.friends.FriendsApi;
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
    private static final int REFRESH_MS = 25_000;
    private final PortalSession session;
    private final PortalApi api;
    private final LauncherApi launcherApi;
    private final FriendsApi friendsApi;
    private final ChatApi chatApi;
    private String tab = "friends";
    private String notice = "";
    private String error = "";
    private String activePeer = "";
    private String activePeerName = "";
    private String confirmRemove = "";
    private JsonObject snapshot = new JsonObject();
    private JsonArray searchResults = new JsonArray();
    private TextFieldWidget searchField;
    private TextFieldWidget messageField;
    private int scroll;
    private long nextRefreshAt;
    private int errorBackoff = 1;
    private boolean requestPending;

    public AbyssFriendsScreen(PortalSession session) {
        super(Text.literal("Abyss Essentials"));
        this.session = session;
        this.api = new PortalApi(session);
        this.launcherApi = new LauncherApi(api);
        this.friendsApi = new FriendsApi(api);
        this.chatApi = new ChatApi(api);
    }

    @Override
    protected void init() {
        int center = width / 2;
        int buttonWidth = Math.min(104, Math.max(76, (width - 40) / 4));
        int startX = center - (buttonWidth * 3 + 12) / 2;
        addDrawableChild(ButtonWidget.builder(Text.literal("Friends"), b -> selectTab("friends"))
                .dimensions(startX, 34, buttonWidth, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Requests"), b -> selectTab("requests"))
                .dimensions(startX + buttonWidth + 6, 34, buttonWidth, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Chat"), b -> selectTab("chat"))
                .dimensions(startX + (buttonWidth + 6) * 2, 34, buttonWidth, 20).build());

        int alertX = center - 122;
        addPreferenceButton("DND", "doNotDisturb", alertX);
        addPreferenceButton("Online", "muteFriendOnline", alertX + 61);
        addPreferenceButton("Requests", "muteFriendRequest", alertX + 122);
        addPreferenceButton("Messages", "muteMessage", alertX + 183);

        searchField = new TextFieldWidget(textRenderer, Math.max(12, center - 145), 62, 220, 20, Text.literal("Search players"));
        searchField.setMaxLength(80);
        searchField.setPlaceholder(Text.literal("Search players"));
        addDrawableChild(searchField);
        addDrawableChild(ButtonWidget.builder(Text.literal("Search"), b -> search())
                .dimensions(Math.min(width - 64, center + 81), 62, 60, 20).build());

        messageField = new TextFieldWidget(textRenderer, Math.max(12, center - 145), height - 44, 220, 20, Text.literal("Message"));
        messageField.setMaxLength(2000);
        messageField.setPlaceholder(Text.literal("Message"));
        addDrawableChild(messageField);
        addDrawableChild(ButtonWidget.builder(Text.literal("Send"), b -> sendMessage())
                .dimensions(Math.min(width - 64, center + 81), height - 44, 60, 20).build());
        refresh(true);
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
                error = "";
                errorBackoff = 1;
                nextRefreshAt = System.currentTimeMillis() + REFRESH_MS;
            } else {
                error = "Portal returned invalid JSON.";
                nextRefreshAt = System.currentTimeMillis() + (long) REFRESH_MS * 2;
            }
        }));
    }

    private void selectTab(String next) { tab = next; scroll = 0; }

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
        String ref = string(result, "abyssId", "");
        if (ref.isBlank()) { error = "This search result has no Abyss ID."; return; }
        friendsApi.sendRequest(ref).whenComplete((ignored, failure) -> client.execute(() -> {
            if (failure != null) error = messageOf(failure);
            else { notice = "Friend request sent."; error = ""; refresh(true); }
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
        String id = string(friend, "id", "");
        if (id.isBlank()) { error = "This friend has no ID."; return; }
        friendsApi.remove(id).whenComplete((ignored, failure) -> client.execute(() -> {
            if (failure != null) error = messageOf(failure);
            else { confirmRemove = ""; notice = "Friend removed."; error = ""; refresh(true); }
        }));
    }

    private void openChat(JsonObject friend) {
        activePeer = string(friend, "id", "");
        activePeerName = string(friend, "username", "Friend");
        tab = "chat";
        if (!activePeer.isBlank()) {
            chatApi.messages(activePeer).whenComplete((result, failure) -> client.execute(() -> {
                if (failure != null) { error = messageOf(failure); return; }
                if (result != null && result.isJsonObject()) {
                    JsonObject messagesByPeer = object(snapshot.get("messagesByPeer"));
                    if (messagesByPeer == null) { messagesByPeer = new JsonObject(); snapshot.add("messagesByPeer", messagesByPeer); }
                    JsonElement messages = result.getAsJsonObject().get("messages");
                    if (messages != null && messages.isJsonArray()) messagesByPeer.add(activePeer, messages.deepCopy());
                }
                chatApi.markRead(activePeer).whenComplete((ignored, readFailure) -> {
                    if (readFailure == null) refresh(true);
                    else client.execute(() -> error = messageOf(readFailure));
                });
            }));
        }
    }

    private void sendMessage() {
        String body = messageField.getText().trim();
        if (activePeer.isBlank()) { error = "Select a friend before sending a message."; return; }
        if (body.isBlank()) return;
        chatApi.send(activePeer, body).whenComplete((ignored, failure) -> client.execute(() -> {
            if (failure != null) error = messageOf(failure);
            else { messageField.setText(""); notice = "Message sent."; error = ""; refresh(true); }
        }));
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        renderBackground(context, mouseX, mouseY, delta);
        context.fill(0, 0, width, height, 0xE90B090A);
        int left = Math.max(10, width / 2 - 190);
        int right = Math.min(width - 10, width / 2 + 190);
        context.fill(left, 8, right, height - 8, 0xF3151112);
        context.fill(left, 8, right, 11, 0xFFFF5B24);
        context.drawCenteredTextWithShadow(textRenderer, "Abyss Essentials", width / 2, 16, 0xFFFF7A36);
        context.drawCenteredTextWithShadow(textRenderer, "Friends  •  Requests  •  Chat", width / 2, 24, 0xFFB8A7A0);

        if ("friends".equals(tab)) renderFriends(context, left, right);
        else if ("requests".equals(tab)) renderRequests(context, left, right);
        else renderChat(context, left, right);
        if (!notice.isBlank()) context.drawCenteredTextWithShadow(textRenderer, notice, width / 2, height - 69, 0xFF78E6A2);
        if (!error.isBlank()) context.drawCenteredTextWithShadow(textRenderer, error, width / 2, height - 57, 0xFFFF8D7D);
        super.render(context, mouseX, mouseY, delta);
    }

    private void renderFriends(DrawContext context, int left, int right) {
        List<JsonObject> friends = objects(snapshot.get("friends"));
        friends.sort(Comparator.comparingInt((JsonObject f) -> statusRank(f)).reversed());
        int y = 111;
        int visible = Math.max(1, (height - 190) / 36);
        for (int i = scroll; i < Math.min(friends.size(), scroll + visible); i++) {
            JsonObject friend = friends.get(i);
            row(context, left + 12, right - 12, y, string(friend, "username", "Player"), status(friend), unread(friend));
            if (confirmRemove.equals(string(friend, "id", ""))) {
                context.drawTextWithShadow(textRenderer, "Click Remove again to confirm", left + 22, y + 22, 0xFFFFB6A5);
            } else {
                context.drawTextWithShadow(textRenderer, "Click row to chat", left + 22, y + 22, 0xFF92817B);
            }
            context.drawTextWithShadow(textRenderer, confirmRemove.equals(string(friend, "id", "")) ? "Confirm" : "Remove", right - 58, y + 12, 0xFFFF8A55);
            y += 36;
        }
        if (friends.isEmpty()) centered(context, "No friends to show yet.", height / 2 - 3);
        if (friends.size() > visible) centered(context, "Scroll to see more friends", height - 84);
    }

    private void renderRequests(DrawContext context, int left, int right) {
        List<JsonObject> incoming = objects(snapshot.get("incoming"));
        int y = 112;
        for (JsonObject request : incoming) {
            JsonObject from = object(request.get("from"));
            String fromName = string(request, "fromUsername", string(from, "username", "Friend"));
            row(context, left + 12, right - 12, y, fromName, "Incoming request", 0);
            context.drawTextWithShadow(textRenderer, "Click left side to accept; right side to reject", left + 22, y + 22, 0xFF92817B);
            y += 38;
        }
        if (incoming.isEmpty()) centered(context, "No incoming requests.", height / 2 - 3);
        int resultsY = Math.max(y + 6, height / 2);
        context.drawTextWithShadow(textRenderer, "Search results", left + 16, resultsY, 0xFFFF7A36);
        resultsY += 18;
        for (int i = 0; i < Math.min(searchResults.size(), 4); i++) {
            JsonElement el = searchResults.get(i);
            if (!el.isJsonObject()) continue;
            JsonObject result = el.getAsJsonObject();
            row(context, left + 12, right - 12, resultsY, string(result, "username", "Player"), "Click to send request", 0);
            resultsY += 36;
        }
    }

    private void renderChat(DrawContext context, int left, int right) {
        List<JsonObject> friends = objects(snapshot.get("friends"));
        int y = 112;
        int sidebarWidth = Math.max(92, Math.min(145, (right - left) / 3));
        for (int i = 0; i < Math.min(friends.size(), Math.max(1, (height - 145) / 32)); i++) {
            JsonObject friend = friends.get(i);
            context.fill(left + 12, y, left + sidebarWidth, y + 28, 0xFF241B1B);
            context.drawTextWithShadow(textRenderer, trim(string(friend, "username", "Player"), 13), left + 18, y + 6, 0xFFF6E7E1);
            if (unread(friend) > 0) context.drawTextWithShadow(textRenderer, String.valueOf(unread(friend)), left + sidebarWidth - 22, y + 6, 0xFFFF7A36);
            y += 32;
        }
        int chatLeft = left + sidebarWidth + 21;
        int chatRight = right - 14;
        context.fill(chatLeft, 88, chatRight, height - 76, 0xFF100E0F);
        context.drawTextWithShadow(textRenderer, activePeerName.isBlank() ? "Choose a friend" : activePeerName, chatLeft + 8, 96, 0xFFFF9B64);
        JsonObject conversations = object(snapshot.get("messagesByPeer"));
        JsonArray messages = conversations != null && conversations.has(activePeer) && conversations.get(activePeer).isJsonArray()
                ? conversations.getAsJsonArray(activePeer) : new JsonArray();
        int msgY = 116;
        int max = Math.max(1, (height - 198) / 16);
        int start = Math.max(0, messages.size() - max);
        for (int i = start; i < messages.size(); i++) {
            JsonElement message = messages.get(i);
            if (!message.isJsonObject()) continue;
            JsonObject item = message.getAsJsonObject();
            String sender = string(item, "fromId", "");
            int color = sender.equals(string(object(snapshot.get("profile")), "uid", "")) ? 0xFFFFB687 : 0xFFE5DAD6;
            context.drawTextWithShadow(textRenderer, trim(string(item, "body", ""), Math.max(12, (chatRight - chatLeft) / 6)), chatLeft + 8, msgY, color);
            msgY += 16;
        }
    }

    private void row(DrawContext context, int left, int right, int y, String name, String status, int unread) {
        context.fill(left, y, right, y + 34, 0xFF211A1B);
        context.fill(left, y, left + 3, y + 34, 0xFFFF5B24);
        context.drawTextWithShadow(textRenderer, trim(name, 24), left + 12, y + 5, 0xFFFFF4EF);
        context.drawTextWithShadow(textRenderer, trim(status, 38), left + 12, y + 19, 0xFFB9AAA4);
        if (unread > 0) context.drawTextWithShadow(textRenderer, "(" + unread + ")", right - 44, y + 12, 0xFFFF904B);
    }

    private void centered(DrawContext context, String text, int y) {
        context.drawCenteredTextWithShadow(textRenderer, text, width / 2, y, 0xFFC5B5AE);
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        int left = Math.max(10, width / 2 - 190);
        int right = Math.min(width - 10, width / 2 + 190);
        boolean handled = super.mouseClicked(x, y, button);
        if (handled) return true;
        if ("friends".equals(tab) && y >= 111 && x >= left + 12 && x <= right - 12) {
            List<JsonObject> friends = objects(snapshot.get("friends"));
            friends.sort(Comparator.comparingInt((JsonObject f) -> statusRank(f)).reversed());
            int index = scroll + ((int) y - 111) / 36;
            if (index < friends.size()) {
                JsonObject friend = friends.get(index);
                String id = string(friend, "id", "");
                if (x >= right - 74) {
                    if (confirmRemove.equals(id)) removeFriend(friend);
                    else { confirmRemove = id; notice = "Click Remove again to confirm."; }
                } else openChat(friend);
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
        } else if ("chat".equals(tab) && y >= 112 && x < width / 2 - 45) {
            List<JsonObject> friends = objects(snapshot.get("friends"));
            int index = ((int) y - 112) / 32;
            if (index >= 0 && index < friends.size()) { openChat(friends.get(index)); return true; }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if ("friends".equals(tab)) {
            scroll = Math.max(0, Math.min(Math.max(0, objects(snapshot.get("friends")).size() - 1), scroll + (verticalAmount < 0 ? 1 : -1)));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public void close() {
        EssentialsConfig.save();
        super.close();
    }

    private String status(JsonObject f) {
        if (bool(f, "inGame")) return "In game";
        if (bool(f, "online")) return "Online";
        return "Offline";
    }
    private void addPreferenceButton(String label, String key, int x) {
        var settings = EssentialsConfig.get();
        boolean enabled = switch (key) {
            case "doNotDisturb" -> settings.doNotDisturb;
            case "muteFriendOnline" -> settings.muteFriendOnline;
            case "muteFriendRequest" -> settings.muteFriendRequest;
            default -> settings.muteMessage;
        };
        String message = label + (enabled ? " ✓" : "");
        addDrawableChild(ButtonWidget.builder(Text.literal(message), button -> {
            var prefs = EssentialsConfig.get();
            boolean next = switch (key) {
                case "doNotDisturb" -> prefs.doNotDisturb = !prefs.doNotDisturb;
                case "muteFriendOnline" -> prefs.muteFriendOnline = !prefs.muteFriendOnline;
                case "muteFriendRequest" -> prefs.muteFriendRequest = !prefs.muteFriendRequest;
                default -> prefs.muteMessage = !prefs.muteMessage;
            };
            EssentialsConfig.save();
            button.setMessage(Text.literal(label + (next ? " ✓" : "")));
        }).dimensions(x, 84, 58, 18).build());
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
