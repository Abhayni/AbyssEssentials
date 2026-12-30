package com.abysslauncher.essentials.net;

import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.screen.multiplayer.ConnectScreen;
import net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen;
import net.minecraft.client.network.ServerAddress;
import net.minecraft.client.network.ServerInfo;

/**
 * Safely validates server addresses, tracks connection state transitions,
 * and supports reliable reconnect with backoff for dropped tunnel/LAN sessions.
 */
public final class ServerJoinHelper {
    public enum ConnectionState { IDLE, CONNECTING, CONNECTED, RECONNECTING, DISCONNECTED, FAILED }

    private static final long MIN_RECONNECT_COOLDOWN_MS = 3_000L;
    private static final long MAX_RECONNECT_COOLDOWN_MS = 15_000L;

    private static volatile ConnectionState state = ConnectionState.IDLE;
    private static volatile String lastAddress = "";
    private static volatile String lastFriendName = "";
    private static volatile String lastError = "";
    private static volatile String lastRelayInviteId = "";
    private static volatile java.util.function.BiFunction<MinecraftClient, String, String> relayReconnectHandler;
    private static volatile long lastTransitionMs = 0L;
    private static volatile int reconnectAttempts = 0;

    private ServerJoinHelper() {}

    public static void setRelayReconnectHandler(java.util.function.BiFunction<MinecraftClient, String, String> handler) {
        relayReconnectHandler = handler;
    }

    public static void registerClientHooks() {
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            reconnectAttempts = 0;
            lastError = "";
            transition(ConnectionState.CONNECTED);
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            if (state == ConnectionState.CONNECTED || state == ConnectionState.CONNECTING || state == ConnectionState.RECONNECTING) {
                transition(ConnectionState.DISCONNECTED);
            }
        });
    }

    public static ConnectionState getState() { return state; }
    public static String getLastAddress() { return lastAddress; }
    public static String getLastFriendName() { return lastFriendName; }
    public static String getLastError() { return lastError; }
    public static String getLastRelayInviteId() { return lastRelayInviteId; }
    public static int getReconnectAttempts() { return reconnectAttempts; }
    public static boolean canReconnect() {
        return (!lastRelayInviteId.isBlank() && relayReconnectHandler != null)
                || (!lastAddress.isBlank() && isValidAddress(lastAddress));
    }

    public static long reconnectCooldownRemainingMs() {
        long delay = Math.min(MAX_RECONNECT_COOLDOWN_MS, MIN_RECONNECT_COOLDOWN_MS * Math.max(1, reconnectAttempts));
        long elapsed = System.currentTimeMillis() - lastTransitionMs;
        return state == ConnectionState.RECONNECTING || state == ConnectionState.FAILED || state == ConnectionState.DISCONNECTED
                ? Math.max(0L, delay - elapsed) : 0L;
    }

    public static String extractJoinableAddress(JsonObject friend) {
        if (friend == null) return "";
        for (String key : new String[]{"serverIp", "serverAddress", "server"}) {
            try {
                if (friend.has(key) && !friend.get(key).isJsonNull() && friend.get(key).isJsonPrimitive()) {
                    String candidate = friend.get(key).getAsString().trim();
                    AddressValidator.AddressInfo info = AddressValidator.analyze(candidate);
                    if (info.valid()) {
                        return info.normalized();
                    }
                }
            } catch (RuntimeException ignored) {
                // Ignore malformed optional fields from backend JSON.
            }
        }
        return "";
    }

    public static boolean isValidAddress(String raw) {
        return AddressValidator.isValid(raw);
    }

    /** Disconnects safely from any active world/server and initiates connection to a direct/tunnel address. */
    public static String join(MinecraftClient client, String friendName, String rawAddress) {
        lastRelayInviteId = "";
        return connectInternal(client, friendName, rawAddress, false);
    }

    /** Joins via an Abyss Relay local loopback proxy and remembers the inviteId for fresh-token reconnects. */
    public static String joinRelayed(MinecraftClient client, String friendName, String localProxyAddress, String relayInviteId) {
        lastRelayInviteId = relayInviteId == null ? "" : relayInviteId.trim();
        return connectInternal(client, friendName, localProxyAddress, false);
    }

    /** Reconnects to the last attempted friend world/server with cooldown protection and fresh relay tokens. */
    public static String reconnect(MinecraftClient client) {
        if (!canReconnect()) return "No previous world connection to retry.";
        long waitMs = reconnectCooldownRemainingMs();
        if (waitMs > 0 && reconnectAttempts > 0) {
            return "Please wait " + ((waitMs + 999) / 1000) + "s before reconnecting.";
        }
        reconnectAttempts++;
        if (!lastRelayInviteId.isBlank() && relayReconnectHandler != null) {
            transition(ConnectionState.RECONNECTING);
            return relayReconnectHandler.apply(client, lastRelayInviteId);
        }
        return connectInternal(client, lastFriendName, lastAddress, true);
    }

    private static String connectInternal(MinecraftClient client, String friendName, String rawAddress, boolean isReconnect) {
        AddressValidator.AddressInfo info = AddressValidator.analyze(rawAddress);
        if (!info.valid()) {
            lastError = info.error();
            transition(ConnectionState.FAILED);
            return info.error();
        }
        String normalized = info.normalized();
        if (!ServerAddress.isValid(normalized)) {
            lastError = "Minecraft rejected this server address.";
            transition(ConnectionState.FAILED);
            return lastError;
        }
        lastAddress = normalized;
        lastFriendName = (friendName == null || friendName.isBlank()) ? "Friend" : friendName.trim();
        lastError = "";
        if (!isReconnect) reconnectAttempts = 0;
        transition(isReconnect ? ConnectionState.RECONNECTING : ConnectionState.CONNECTING);

        ServerAddress serverAddress = ServerAddress.parse(normalized);
        ServerInfo serverInfo = new ServerInfo(lastFriendName + "'s World", normalized, ServerInfo.ServerType.OTHER);
        Screen parent = new MultiplayerScreen(new TitleScreen());

        if (client.world != null) {
            client.world.disconnect(net.minecraft.text.Text.empty());
            client.disconnect(parent, false);
        }
        ConnectScreen.connect(parent, client, serverAddress, serverInfo, false, null);
        return null;
    }

    private static void transition(ConnectionState next) {
        state = next;
        lastTransitionMs = System.currentTimeMillis();
    }
}
