package com.abysslauncher.essentials.chat;

import com.abysslauncher.essentials.api.PortalApi;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public final class ChatApi {
    private final PortalApi api;
    private final Gson gson = new Gson();
    public ChatApi(PortalApi api) { this.api = api; }

    public CompletableFuture<JsonElement> listConversations() {
        return api.get("/api/conversations");
    }

    public CompletableFuture<JsonElement> openConversation(String peerUid) {
        JsonObject body = new JsonObject();
        body.addProperty("peerUid", peerUid);
        return api.post("/api/conversations/open", gson.toJson(body));
    }

    public CompletableFuture<JsonElement> messages(String peerUid) {
        return api.get("/api/launcher/messages?peerUid=" + URLEncoder.encode(peerUid, StandardCharsets.UTF_8));
    }

    public CompletableFuture<JsonElement> history(String peerUid, String beforeCursor, int limit) {
        StringBuilder sb = new StringBuilder("/api/messages/history?peerUid=")
                .append(URLEncoder.encode(peerUid, StandardCharsets.UTF_8))
                .append("&limit=").append(Math.max(1, Math.min(100, limit)));
        if (beforeCursor != null && !beforeCursor.isBlank()) {
            sb.append("&before=").append(URLEncoder.encode(beforeCursor, StandardCharsets.UTF_8));
        }
        return api.get(sb.toString());
    }

    public CompletableFuture<JsonElement> send(String toUid, String body) {
        return send(toUid, body, null);
    }

    public CompletableFuture<JsonElement> send(String toUid, String body, String clientMsgId) {
        JsonObject json = new JsonObject();
        json.addProperty("toUid", toUid);
        json.addProperty("body", body);
        if (clientMsgId != null && !clientMsgId.isBlank()) {
            json.addProperty("clientMsgId", clientMsgId);
        }
        return api.post("/api/messages/send", gson.toJson(json));
    }

    public CompletableFuture<JsonElement> markDelivered(List<String> messageIds) {
        JsonObject json = new JsonObject();
        JsonArray arr = new JsonArray();
        if (messageIds != null) {
            for (String id : messageIds) {
                if (id != null && !id.isBlank()) arr.add(id);
            }
        }
        json.add("messageIds", arr);
        return api.post("/api/messages/delivered", gson.toJson(json));
    }

    public CompletableFuture<JsonElement> markRead(String peerUid) {
        JsonObject json = new JsonObject();
        json.addProperty("peerUid", peerUid);
        return api.post("/api/messages/read", gson.toJson(json));
    }

    public CompletableFuture<JsonElement> deleteMessage(String messageId) {
        JsonObject json = new JsonObject();
        json.addProperty("messageId", messageId);
        return api.post("/api/messages/delete", gson.toJson(json));
    }
}

