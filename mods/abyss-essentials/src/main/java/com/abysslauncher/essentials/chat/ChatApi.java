package com.abysslauncher.essentials.chat;

import com.abysslauncher.essentials.api.PortalApi;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;

public final class ChatApi {
    private final PortalApi api;
    private final Gson gson = new Gson();
    public ChatApi(PortalApi api) { this.api = api; }
    public CompletableFuture<JsonElement> messages(String peerUid) { return api.get("/api/launcher/messages?peerUid=" + URLEncoder.encode(peerUid, StandardCharsets.UTF_8)); }
    public CompletableFuture<JsonElement> send(String toUid, String body) { return api.post("/api/messages/send", gson.toJson(java.util.Map.of("toUid", toUid, "body", body))); }
    public CompletableFuture<JsonElement> markRead(String peerUid) { return api.post("/api/messages/read", gson.toJson(java.util.Map.of("peerUid", peerUid))); }
}
