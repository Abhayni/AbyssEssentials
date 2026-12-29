package com.abysslauncher.essentials;

import com.abysslauncher.essentials.config.EssentialsConfig;
import com.abysslauncher.essentials.auth.PortalSession;
import com.abysslauncher.essentials.cosmetics.CosmeticsManager;
import com.abysslauncher.essentials.net.ServerJoinHelper;
import com.abysslauncher.essentials.ui.AbyssFriendsScreen;
import com.abysslauncher.essentials.ui.AccountSwitcherScreen;
import com.abysslauncher.essentials.ui.CosmeticsScreen;
import com.abysslauncher.essentials.ui.ScreenshotManagerScreen;
import com.abysslauncher.essentials.ui.WorldHostingScreen;
import com.abysslauncher.essentials.world.WorldHostingHelper;
import com.abysslauncher.essentials.world.WorldInviteInbox;
import com.abysslauncher.essentials.mixin.ScreenInvoker;
import com.abysslauncher.essentials.notify.NotificationService;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.gui.screen.GameMenuScreen;
import net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

public final class AbyssEssentialsClient implements ClientModInitializer {
    public static final String CATEGORY = "category.abyss_essentials";
    private static KeyBinding openFriendsKey;
    private static KeyBinding openRequestsKey;
    private static KeyBinding openPartyKey;
    private static KeyBinding openChatKey;
    private static KeyBinding openWorldHostKey;
    private static KeyBinding joinWorldInviteKey;
    private static KeyBinding openCosmeticsKey;
    private static KeyBinding playEmoteKey;
    private static KeyBinding openScreenshotsKey;
    private static KeyBinding openAccountSwitcherKey;
    private static KeyBinding toggleDndKey;

    @Override
    public void onInitializeClient() {
        EssentialsConfig.load();
        new CosmeticsManager().loadLocalManifest();
        ServerJoinHelper.registerClientHooks();
        WorldHostingHelper.registerServerHooks();
        net.fabricmc.fabric.api.client.rendering.v1.LivingEntityFeatureRendererRegistrationCallback.EVENT.register(
                (entityType, entityRenderer, registrationHelper, context) -> {
                    if (entityRenderer instanceof net.minecraft.client.render.entity.PlayerEntityRenderer playerRenderer) {
                        registrationHelper.register(new com.abysslauncher.essentials.render.CosmeticFeatureRenderer(playerRenderer));
                        registrationHelper.register(new com.abysslauncher.essentials.pets.PetRenderer.ShoulderFeature(playerRenderer));
                    }
                });
        com.abysslauncher.essentials.pets.PetRenderer.registerWorldRenderer();
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            com.abysslauncher.essentials.render.CosmeticRenderState.clearRemote();
            com.abysslauncher.essentials.render.CosmeticRenderState.setLocalPlayerEntityId(-1);
            com.abysslauncher.essentials.pets.PetManager.shared().clearRemote();
            com.abysslauncher.essentials.pets.PetManager.shared().setLocalOwnerEntityId(-1);
            com.abysslauncher.essentials.emotes.EmoteManager.shared().clearAll();
            com.abysslauncher.essentials.sync.VisualSyncClient.shared().disconnect();
            com.abysslauncher.essentials.social.SocialRealtimeClient.shared().stop();
            PortalSession.read().ifPresent(s -> new com.abysslauncher.essentials.api.LauncherApi(new com.abysslauncher.essentials.api.PortalApi(s)).setPresenceOffline());
            com.abysslauncher.essentials.model.TextureVault.shared().clear(client);
            com.abysslauncher.essentials.model.GpuResourceRegistry.destroyAll(client);
        });
        openFriendsKey = registerKey("key.abyss_essentials.open_friends", GLFW.GLFW_KEY_O);
        openRequestsKey = registerKey("key.abyss_essentials.open_requests", GLFW.GLFW_KEY_I);
        openPartyKey = registerKey("key.abyss_essentials.open_party", GLFW.GLFW_KEY_J);
        openChatKey = registerKey("key.abyss_essentials.open_chat", GLFW.GLFW_KEY_U);
        openWorldHostKey = registerKey("key.abyss_essentials.open_world_host", GLFW.GLFW_KEY_H);
        joinWorldInviteKey = registerKey("key.abyss_essentials.join_world_invite", GLFW.GLFW_KEY_Y);
        openCosmeticsKey = registerKey("key.abyss_essentials.open_cosmetics", GLFW.GLFW_KEY_G);
        playEmoteKey = registerKey("key.abyss_essentials.play_emote", GLFW.GLFW_KEY_B);
        openScreenshotsKey = registerKey("key.abyss_essentials.open_screenshots", GLFW.GLFW_KEY_K);
        openAccountSwitcherKey = registerKey("key.abyss_essentials.open_account_switcher", GLFW.GLFW_KEY_LEFT_BRACKET);
        toggleDndKey = registerKey("key.abyss_essentials.toggle_dnd", GLFW.GLFW_KEY_RIGHT_BRACKET);
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            EssentialsConfig.save();
            com.abysslauncher.essentials.sync.VisualSyncClient.shared().disconnect();
            com.abysslauncher.essentials.social.SocialRealtimeClient.shared().stop();
            com.abysslauncher.essentials.model.TextureVault.shared().clear(client);
            com.abysslauncher.essentials.model.GpuResourceRegistry.destroyAll(client);
            com.abysslauncher.essentials.model.ModelCache.shared().clear();
            com.abysslauncher.essentials.render.CosmeticRenderState.clearAll();
            com.abysslauncher.essentials.pets.PetManager.shared().clearAll();
            com.abysslauncher.essentials.emotes.EmoteManager.shared().clearAll();
        });
        NotificationService.registerHud();
        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            AccountSwitcherScreen.captureInitialSession(client.getSession());
            if (screen instanceof net.minecraft.client.gui.screen.TitleScreen) {
                boolean wardrobeLoaded = net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("abysswardrobe");
                int cardW = 136;
                int x = wardrobeLoaded ? 10 : scaledWidth - cardW - 10;
                int y = 10;
                int btnW = (cardW - 14) / 2;
                ((ScreenInvoker) (Object) screen).abyssEssentials$addDrawableChild(
                        com.abysslauncher.essentials.ui.widget.AbyssButton.styled(Text.literal("Friends"),
                                button -> open(client, "friends"), x + 5, y + 40, btnW, 18, false));
                ((ScreenInvoker) (Object) screen).abyssEssentials$addDrawableChild(
                        com.abysslauncher.essentials.ui.widget.AbyssButton.styled(Text.literal("World"),
                                button -> openWorldHost(client), x + 9 + btnW, y + 40, btnW, 18, true));
                ((ScreenInvoker) (Object) screen).abyssEssentials$addDrawableChild(
                        com.abysslauncher.essentials.ui.widget.AbyssButton.styled(Text.literal("Studio"),
                                button -> openStudio(client), x + 5, y + 62, btnW, 18, false));
                ((ScreenInvoker) (Object) screen).abyssEssentials$addDrawableChild(
                        com.abysslauncher.essentials.ui.widget.AbyssButton.styled(Text.literal("Shots"),
                                button -> openScreenshots(client), x + 9 + btnW, y + 62, btnW, 18, false));
                ScreenEvents.afterRender(screen).register((s, context, mouseX, mouseY, tickDelta) -> {
                    int cardH = 86;
                    // Header band above buttons (never covers button labels!)
                    context.fill(x - 2, y - 1, x + cardW + 2, y + 38, 0x77000000);
                    context.fill(x, y, x + cardW, y + 38, 0xEE11090C);
                    // Side & bottom Obsidian frame strips hugging the 4 buttons
                    context.fill(x, y + 38, x + 5, y + cardH, 0xEE11090C);
                    context.fill(x + cardW - 5, y + 38, x + cardW, y + cardH, 0xEE11090C);
                    context.fill(x, y + 58, x + cardW, y + 62, 0xEE11090C);
                    context.fill(x + 5 + btnW, y + 38, x + 9 + btnW, y + cardH, 0xEE11090C);
                    context.fill(x, y + 80, x + cardW, y + cardH, 0xEE11090C);
                    context.fillGradient(x, y, x + cardW, y + 2, 0xFFF43F5E, 0xFFFBBF24);
                    com.abysslauncher.essentials.ui.widget.AbyssUiHelper.drawBorder(context, x, y, cardW, cardH, 0xFF3E1E1A);
                    String user = (client.getSession() != null && client.getSession().getUsername() != null)
                            ? client.getSession().getUsername() : "Player";
                    String disp = user.length() > 14 ? user.substring(0, 13) + "…" : user;
                    context.drawTextWithShadow(client.textRenderer, Text.literal("§6✦ §f" + disp), x + 8, y + 9, 0xFFFFF4EF);
                    context.drawTextWithShadow(client.textRenderer, Text.literal("§7Abyss Essentials Hub"), x + 8, y + 21, 0xFF92817B);
                    context.fill(x + 8, y + 34, x + cardW - 8, y + 35, 0xFF331B20);
                });
            } else if (screen instanceof GameMenuScreen) {
                int buttonWidth = Math.min(234, scaledWidth - 24);
                int x = (scaledWidth - buttonWidth) / 2;
                int third = (buttonWidth - 8) / 3;
                ((ScreenInvoker) (Object) screen).abyssEssentials$addDrawableChild(
                        com.abysslauncher.essentials.ui.widget.AbyssButton.styled(pauseButtonLabel("Friends", openFriendsKey),
                                button -> open(client, "friends"), x, scaledHeight - 36, third, 20, false));
                ((ScreenInvoker) (Object) screen).abyssEssentials$addDrawableChild(
                        com.abysslauncher.essentials.ui.widget.AbyssButton.styled(pauseButtonLabel("World", openWorldHostKey),
                                button -> openWorldHost(client), x + third + 4, scaledHeight - 36, third, 20, true));
                ((ScreenInvoker) (Object) screen).abyssEssentials$addDrawableChild(
                        com.abysslauncher.essentials.ui.widget.AbyssButton.styled(Text.literal("Studio"),
                                button -> openStudio(client), x + (third + 4) * 2, scaledHeight - 36, buttonWidth - (third + 4) * 2, 20, false));
            } else if (screen instanceof MultiplayerScreen) {
                ((ScreenInvoker) (Object) screen).abyssEssentials$addDrawableChild(
                        com.abysslauncher.essentials.ui.widget.AbyssButton.styled(Text.literal("Accounts"),
                                button -> openAccountSwitcher(client), 8, 6, 78, 20, false));
                int count = WorldInviteInbox.totalCount();
                String label = count > 0 ? "Friend Worlds (" + count + ")" : "Friend Worlds";
                ((ScreenInvoker) (Object) screen).abyssEssentials$addDrawableChild(
                        com.abysslauncher.essentials.ui.widget.AbyssButton.styled(Text.literal(label),
                                button -> openFriendWorldsFromMenu(client, screen), scaledWidth - 118, 6, 110, 20, count > 0));
            }
        });
        final int[] syncTickCounter = {0};
        final com.abysslauncher.essentials.social.PresenceHeartbeat presenceHb =
                new com.abysslauncher.essentials.social.PresenceHeartbeat();
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player != null) {
                com.abysslauncher.essentials.render.CosmeticRenderState.setLocalPlayerEntityId(client.player.getId());
                com.abysslauncher.essentials.pets.PetManager.shared().setLocalOwnerEntityId(client.player.getId());
                if (++syncTickCounter[0] >= 5 && client.world != null) {
                    syncTickCounter[0] = 0;
                    var sync = com.abysslauncher.essentials.sync.VisualSyncClient.shared();
                    if (sync.remoteStore().size() > 0) {
                        java.util.Map<String, Integer> uidMap = new java.util.HashMap<>();
                        for (var other : client.world.getPlayers()) {
                            if (other != client.player) {
                                uidMap.put(other.getUuidAsString(), other.getId());
                            }
                        }
                        var cfg = EssentialsConfig.get();
                        sync.remoteStore().applyToRenderState(
                                uidMap,
                                com.abysslauncher.essentials.sync.VisibilityPolicy.Mode.fromString(cfg.visualVisibility),
                                cfg.showOtherPets,
                                System.currentTimeMillis(),
                                sync.serverClockOffsetMs()
                        );
                    }
                }
            }
            long nowMs = System.currentTimeMillis();
            String status = client.player != null
                    ? (client.isInSingleplayer() && client.getServer() != null && client.getServer().isRemote() ? "in_world" : "in_minecraft")
                    : "online";
            if (!com.abysslauncher.essentials.api.PortalApi.isAuthExpired() && presenceHb.shouldSend(status, "1.21.4", nowMs)) {
                PortalSession.read().ifPresent(s -> {
                    presenceHb.markSent(status, "1.21.4", nowMs);
                    new com.abysslauncher.essentials.api.LauncherApi(new com.abysslauncher.essentials.api.PortalApi(s))
                            .setPresence(status, "1.21.4");
                });
            }
            AccountSwitcherScreen.captureInitialSession(client.getSession());
            NotificationService.tick(client);
            while (openFriendsKey.wasPressed()) {
                open(client, "friends");
            }
            while (openRequestsKey.wasPressed()) {
                open(client, "requests");
            }
            while (openPartyKey.wasPressed()) {
                open(client, "party");
            }
            while (openChatKey.wasPressed()) {
                open(client, "chat");
            }
            while (openWorldHostKey.wasPressed()) {
                openWorldHost(client);
            }
            while (joinWorldInviteKey.wasPressed()) {
                joinLatestWorldInvite(client);
            }
            while (openCosmeticsKey.wasPressed()) {
                openCosmetics(client);
            }
            while (playEmoteKey.wasPressed()) {
                CosmeticsManager.playEmote(client, EssentialsConfig.get().quickEmoteId);
            }
            while (openScreenshotsKey.wasPressed()) {
                openScreenshots(client);
            }
            while (openAccountSwitcherKey.wasPressed()) {
                openAccountSwitcher(client);
            }
            while (toggleDndKey.wasPressed()) {
                toggleDnd(client);
            }
        });
    }

    private static KeyBinding registerKey(String translationKey, int defaultKey) {
        return KeyBindingHelper.registerKeyBinding(new KeyBinding(
                translationKey,
                InputUtil.Type.KEYSYM,
                defaultKey,
                CATEGORY
        ));
    }

    private static Text pauseButtonLabel(String base, KeyBinding key) {
        if (key == null || key.isUnbound()) {
            return Text.literal(base);
        }
        return Text.literal(base + " [")
                .append(key.getBoundKeyLocalizedText())
                .append("]");
    }

    public static String joinInviteKeyLabel() {
        if (joinWorldInviteKey == null || joinWorldInviteKey.isUnbound()) return "Unbound";
        return joinWorldInviteKey.getBoundKeyLocalizedText().getString();
    }

    public static String screenshotsKeyLabel() {
        if (openScreenshotsKey == null || openScreenshotsKey.isUnbound()) return "Unbound";
        return openScreenshotsKey.getBoundKeyLocalizedText().getString();
    }

    public static String accountSwitcherKeyLabel() {
        if (openAccountSwitcherKey == null || openAccountSwitcherKey.isUnbound()) return "Unbound";
        return openAccountSwitcherKey.getBoundKeyLocalizedText().getString();
    }

    public static String matchedTab(int keyCode, int scanCode) {
        if (openFriendsKey != null && openFriendsKey.matchesKey(keyCode, scanCode)) return "friends";
        if (openRequestsKey != null && openRequestsKey.matchesKey(keyCode, scanCode)) return "requests";
        if (openPartyKey != null && openPartyKey.matchesKey(keyCode, scanCode)) return "party";
        if (openChatKey != null && openChatKey.matchesKey(keyCode, scanCode)) return "chat";
        return null;
    }

    public static boolean matchesOpenWorldHost(int keyCode, int scanCode) {
        return openWorldHostKey != null && openWorldHostKey.matchesKey(keyCode, scanCode);
    }

    public static boolean matchesJoinWorldInvite(int keyCode, int scanCode) {
        return joinWorldInviteKey != null && joinWorldInviteKey.matchesKey(keyCode, scanCode);
    }

    public static boolean matchesOpenCosmetics(int keyCode, int scanCode) {
        return openCosmeticsKey != null && openCosmeticsKey.matchesKey(keyCode, scanCode);
    }

    public static boolean matchesOpenScreenshots(int keyCode, int scanCode) {
        return openScreenshotsKey != null && openScreenshotsKey.matchesKey(keyCode, scanCode);
    }

    public static boolean matchesOpenAccountSwitcher(int keyCode, int scanCode) {
        return openAccountSwitcherKey != null && openAccountSwitcherKey.matchesKey(keyCode, scanCode);
    }

    public static boolean matchesToggleDnd(int keyCode, int scanCode) {
        return toggleDndKey != null && toggleDndKey.matchesKey(keyCode, scanCode);
    }

    public static void joinLatestWorldInvite(net.minecraft.client.MinecraftClient client) {
        var latest = WorldInviteInbox.latestAny();
        if (latest == null) {
            if (client.player != null) {
                client.player.sendMessage(Text.literal("No active friend world invite to join."), true);
            }
            return;
        }
        if (latest.relayInvite() != null) {
            var relayInv = latest.relayInvite();
            if (ServerJoinHelper.isValidAddress(relayInv.directAddress())) {
                String err = ServerJoinHelper.join(client, relayInv.hostName(), relayInv.directAddress());
                if (err != null && client.player != null) client.player.sendMessage(Text.literal(err), true);
            } else {
                WorldHostingHelper.joinRelayInvite(
                        client,
                        relayInv.id(),
                        relayInv.hostName(),
                        msg -> { if (client.player != null) client.player.sendMessage(Text.literal(msg), true); },
                        err -> { if (client.player != null) client.player.sendMessage(Text.literal(err), true); }
                );
            }
            return;
        }
        var dm = latest.dmInvite();
        String err = ServerJoinHelper.join(client, dm.hostName(), dm.address());
        if (err != null && client.player != null) {
            client.player.sendMessage(Text.literal(err), true);
        }
    }

    public static boolean toggleDnd(net.minecraft.client.MinecraftClient client) {
        var prefs = EssentialsConfig.get();
        prefs.doNotDisturb = !prefs.doNotDisturb;
        EssentialsConfig.save();
        if (client.player != null) {
            client.player.sendMessage(
                    Text.literal("Abyss Essentials: Do Not Disturb " + (prefs.doNotDisturb ? "ON" : "OFF")),
                    true
            );
        }
        return prefs.doNotDisturb;
    }

    private static void open(net.minecraft.client.MinecraftClient client, String tab) {
        if (client.player == null) return;
        PortalSession.read().ifPresentOrElse(
                session -> client.setScreen(new AbyssFriendsScreen(session, tab)),
                () -> client.player.sendMessage(Text.literal("Sign in through Abyss Launcher to use Friends."), true)
        );
    }

    public static void openWorldHost(net.minecraft.client.MinecraftClient client) {
        if (client.player == null) return;
        PortalSession.read().ifPresentOrElse(
                session -> client.setScreen(new WorldHostingScreen(session)),
                () -> client.player.sendMessage(Text.literal("Sign in through Abyss Launcher to use World Hosting."), true)
        );
    }

    public static void openFriendWorldsFromMenu(net.minecraft.client.MinecraftClient client, net.minecraft.client.gui.screen.Screen parent) {
        PortalSession.read().ifPresentOrElse(
                session -> client.setScreen(new WorldHostingScreen(session, "invites", parent)),
                () -> {
                    // Nothing to show without a launcher session; leave Multiplayer screen active.
                }
        );
    }

    public static void openCosmetics(net.minecraft.client.MinecraftClient client) {
        if (client.player == null) return;
        PortalSession.read().ifPresentOrElse(
                session -> client.setScreen(new CosmeticsScreen(session)),
                () -> client.setScreen(new com.abysslauncher.essentials.ui.studio.CustomizationStudioScreen(client.currentScreen))
        );
    }

    public static void openStudio(net.minecraft.client.MinecraftClient client) {
        if (client == null) return;
        client.setScreen(new com.abysslauncher.essentials.ui.studio.CustomizationStudioScreen(client.currentScreen));
    }

    public static void openScreenshots(net.minecraft.client.MinecraftClient client) {
        if (client == null) return;
        client.setScreen(new ScreenshotManagerScreen(client.currentScreen));
    }

    public static void openAccountSwitcher(net.minecraft.client.MinecraftClient client) {
        if (client == null) return;
        AccountSwitcherScreen.captureInitialSession(client.getSession());
        client.setScreen(new AccountSwitcherScreen(client.currentScreen));
    }
}
