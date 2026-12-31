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
    public static final KeyBinding.Category CATEGORY = KeyBinding.Category.create(net.minecraft.util.Identifier.of("abyss_essentials", "main"));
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
        ServerJoinHelper.registerClientHooks();
        com.abysslauncher.essentials.auth.AbyssServerAuthClient.registerClientHooks();
        WorldHostingHelper.registerServerHooks();
        com.abysslauncher.essentials.cosmetics.AbyssCosmeticsFeatureRenderer.register();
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
            com.abysslauncher.essentials.cosmetics.LauncherSkinCapeManager.release(client);
            com.abysslauncher.essentials.cosmetics.AbyssCosmeticsFeatureRenderer.releaseCaches();
            EssentialsConfig.save();
        });
        NotificationService.registerHud();
        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            AccountSwitcherScreen.captureInitialSession(client.getSession());
            if (screen instanceof net.minecraft.client.gui.screen.TitleScreen || screen instanceof GameMenuScreen) {
                com.abysslauncher.essentials.cosmetics.LauncherSkinCapeManager.refreshNow(client);
                com.abysslauncher.essentials.ui.MenuOverlayController.install(client, screen, scaledWidth, scaledHeight);
            } else if (screen instanceof MultiplayerScreen) {
                ((ScreenInvoker) (Object) screen).abyssEssentials$addDrawableChild(
                        com.abysslauncher.essentials.ui.AbyssButton.standard(8, 6, 76, 20, "Accounts", false,
                                button -> openAccountSwitcher(client)));
                int count = WorldInviteInbox.totalCount();
                boolean hasSession = PortalSession.read().isPresent() && !com.abysslauncher.essentials.api.PortalApi.isAuthExpired();
                String label = !hasSession ? "Abyss Login" : (count > 0 ? "Friend Worlds (" + count + ")" : "Friend Worlds");
                ((ScreenInvoker) (Object) screen).abyssEssentials$addDrawableChild(
                        com.abysslauncher.essentials.ui.AbyssButton.standard(scaledWidth - 118, 6, 110, 20, label, count > 0,
                                button -> openFriendWorldsFromMenu(client, screen)));
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            AccountSwitcherScreen.captureInitialSession(client.getSession());
            com.abysslauncher.essentials.cosmetics.LauncherSkinCapeManager.poll(client);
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
                if (client.isShiftPressed()) {
                    openEmotesStudio(client, client.currentScreen);
                } else {
                    openEmotes(client, client.currentScreen);
                }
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
        if (openFriendsKey != null && openFriendsKey.matchesKey(new net.minecraft.client.input.KeyInput(keyCode, scanCode, 0))) return "friends";
        if (openRequestsKey != null && openRequestsKey.matchesKey(new net.minecraft.client.input.KeyInput(keyCode, scanCode, 0))) return "requests";
        if (openPartyKey != null && openPartyKey.matchesKey(new net.minecraft.client.input.KeyInput(keyCode, scanCode, 0))) return "party";
        if (openChatKey != null && openChatKey.matchesKey(new net.minecraft.client.input.KeyInput(keyCode, scanCode, 0))) return "chat";
        return null;
    }

    public static boolean matchesOpenWorldHost(int keyCode, int scanCode) {
        return openWorldHostKey != null && openWorldHostKey.matchesKey(new net.minecraft.client.input.KeyInput(keyCode, scanCode, 0));
    }

    public static boolean matchesJoinWorldInvite(int keyCode, int scanCode) {
        return joinWorldInviteKey != null && joinWorldInviteKey.matchesKey(new net.minecraft.client.input.KeyInput(keyCode, scanCode, 0));
    }

    public static boolean matchesOpenCosmetics(int keyCode, int scanCode) {
        return openCosmeticsKey != null && openCosmeticsKey.matchesKey(new net.minecraft.client.input.KeyInput(keyCode, scanCode, 0));
    }

    public static boolean matchesOpenScreenshots(int keyCode, int scanCode) {
        return openScreenshotsKey != null && openScreenshotsKey.matchesKey(new net.minecraft.client.input.KeyInput(keyCode, scanCode, 0));
    }

    public static boolean matchesOpenAccountSwitcher(int keyCode, int scanCode) {
        return openAccountSwitcherKey != null && openAccountSwitcherKey.matchesKey(new net.minecraft.client.input.KeyInput(keyCode, scanCode, 0));
    }

    public static boolean matchesToggleDnd(int keyCode, int scanCode) {
        return toggleDndKey != null && toggleDndKey.matchesKey(new net.minecraft.client.input.KeyInput(keyCode, scanCode, 0));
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

    public static void openLogin(net.minecraft.client.MinecraftClient client, net.minecraft.client.gui.screen.Screen parent,
                                 String reason, java.util.function.Consumer<PortalSession> onSuccess) {
        if (client == null) return;
        client.setScreen(new com.abysslauncher.essentials.ui.AbyssLoginScreen(parent, reason, onSuccess));
    }

    private static void open(net.minecraft.client.MinecraftClient client, String tab) {
        if (client.player == null) return;
        var opt = PortalSession.read();
        if (opt.isPresent() && !com.abysslauncher.essentials.api.PortalApi.isAuthExpired()) {
            client.setScreen(new AbyssFriendsScreen(opt.get(), tab));
        } else {
            String reason = opt.isPresent() ? "Session expired — sign in again." : "Sign in to your Abyss account.";
            openLogin(client, client.currentScreen, reason, s -> client.setScreen(new AbyssFriendsScreen(s, tab)));
        }
    }

    public static void openWorldHost(net.minecraft.client.MinecraftClient client) {
        if (client.player == null) return;
        var opt = PortalSession.read();
        if (opt.isPresent() && !com.abysslauncher.essentials.api.PortalApi.isAuthExpired()) {
            client.setScreen(new WorldHostingScreen(opt.get()));
        } else {
            String reason = opt.isPresent() ? "Session expired — sign in again." : "Sign in to host worlds.";
            openLogin(client, client.currentScreen, reason, s -> client.setScreen(new WorldHostingScreen(s)));
        }
    }

    public static void openFriendWorldsFromMenu(net.minecraft.client.MinecraftClient client, net.minecraft.client.gui.screen.Screen parent) {
        var opt = PortalSession.read();
        if (opt.isPresent() && !com.abysslauncher.essentials.api.PortalApi.isAuthExpired()) {
            client.setScreen(new WorldHostingScreen(opt.get(), "invites", parent));
        } else {
            String reason = opt.isPresent() ? "Session expired — sign in again." : "Sign in to view Friend Worlds.";
            openLogin(client, parent, reason, s -> client.setScreen(new WorldHostingScreen(s, "invites", parent)));
        }
    }

    public static void openCosmetics(net.minecraft.client.MinecraftClient client) {
        if (client == null) return;
        client.setScreen(new CosmeticsScreen(PortalSession.read().orElse(null), "cosmetics", client.currentScreen));
    }

    public static void openScreenshots(net.minecraft.client.MinecraftClient client) {
        if (client == null) return;
        client.setScreen(new ScreenshotManagerScreen(client.currentScreen));
    }

    public static void openSocialFromMenu(net.minecraft.client.MinecraftClient client, net.minecraft.client.gui.screen.Screen parent, String tab) {
        if (client == null) return;
        var opt = PortalSession.read();
        if (opt.isPresent() && !com.abysslauncher.essentials.api.PortalApi.isAuthExpired()) {
            client.setScreen(new AbyssFriendsScreen(opt.get(), tab));
        } else {
            String reason = opt.isPresent() ? "Session expired — sign in again." : "Sign in to your Abyss account.";
            openLogin(client, parent, reason, s -> client.setScreen(new AbyssFriendsScreen(s, tab)));
        }
    }

    public static void openCosmeticsFromMenu(net.minecraft.client.MinecraftClient client, net.minecraft.client.gui.screen.Screen parent) {
        if (client == null) return;
        client.setScreen(new CosmeticsScreen(PortalSession.read().orElse(null), "cosmetics", parent));
    }

    public static void openEmotes(net.minecraft.client.MinecraftClient client, net.minecraft.client.gui.screen.Screen parent) {
        if (client == null) return;
        client.setScreen(new com.abysslauncher.essentials.ui.EmoteWheelScreen(parent));
    }

    public static void openEmotesStudio(net.minecraft.client.MinecraftClient client, net.minecraft.client.gui.screen.Screen parent) {
        if (client == null) return;
        client.setScreen(new CosmeticsScreen(PortalSession.read().orElse(null), "emotes", parent));
    }

    public static void openInviteFriends(net.minecraft.client.MinecraftClient client, net.minecraft.client.gui.screen.Screen parent) {
        if (client == null) return;
        var opt = PortalSession.read();
        if (opt.isPresent() && !com.abysslauncher.essentials.api.PortalApi.isAuthExpired()) {
            client.setScreen(new com.abysslauncher.essentials.ui.InviteFriendsModal(opt.get(), parent));
        } else {
            String reason = opt.isPresent() ? "Session expired — sign in again." : "Sign in to invite friends.";
            openLogin(client, parent, reason, s -> client.setScreen(new com.abysslauncher.essentials.ui.InviteFriendsModal(s, parent)));
        }
    }

    public static void openSettings(net.minecraft.client.MinecraftClient client, net.minecraft.client.gui.screen.Screen parent) {
        if (client == null) return;
        client.setScreen(new com.abysslauncher.essentials.ui.AbyssSettingsScreen(parent));
    }

    public static void openAccountSwitcher(net.minecraft.client.MinecraftClient client) {
        if (client == null) return;
        AccountSwitcherScreen.captureInitialSession(client.getSession());
        client.setScreen(new AccountSwitcherScreen(client.currentScreen));
    }
}
