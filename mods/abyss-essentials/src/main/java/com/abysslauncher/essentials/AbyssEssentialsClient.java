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
                String rawUser = (client.getSession() != null && client.getSession().getUsername() != null)
                        ? client.getSession().getUsername() : "Player";
                String shortUser = rawUser.length() > 11 ? rawUser.substring(0, 10) + "…" : rawUser;
                int btnW = 92;
                int btnH = 20;
                int rx = scaledWidth - btnW - 10;

                // Top-left account dropdown pill (matching 18.27.27.png)
                ((ScreenInvoker) (Object) screen).abyssEssentials$addDrawableChild(
                        com.abysslauncher.essentials.ui.widget.AbyssButton.styled(Text.literal("  " + shortUser + " ▾"),
                                button -> openAccountSwitcher(client), 10, 10, 96, 20, false));

                // Top-right Abyss status pill
                ((ScreenInvoker) (Object) screen).abyssEssentials$addDrawableChild(
                        com.abysslauncher.essentials.ui.widget.AbyssButton.styled(Text.literal("Abyss ◆"),
                                button -> open(client, "friends"), rx, 10, btnW, 20, false));

                // Right vertical icon button stack (cleanly spaced ABOVE copyright — zero overlap!)
                int stackY = Math.max(58, scaledHeight / 2 - 44);
                ((ScreenInvoker) (Object) screen).abyssEssentials$addDrawableChild(
                        com.abysslauncher.essentials.ui.widget.AbyssButton.styled(Text.literal("Host World  "),
                                button -> openWorldHost(client), rx, stackY, btnW, btnH, true));
                ((ScreenInvoker) (Object) screen).abyssEssentials$addDrawableChild(
                        com.abysslauncher.essentials.ui.widget.AbyssButton.styled(Text.literal("Social      "),
                                button -> open(client, "friends"), rx, stackY + 24, btnW, btnH, false));
                ((ScreenInvoker) (Object) screen).abyssEssentials$addDrawableChild(
                        com.abysslauncher.essentials.ui.widget.AbyssButton.styled(Text.literal("Pictures    "),
                                button -> openScreenshots(client), rx, stackY + 48, btnW, btnH, false));
                ((ScreenInvoker) (Object) screen).abyssEssentials$addDrawableChild(
                        com.abysslauncher.essentials.ui.widget.AbyssButton.styled(Text.literal("Emotes      "),
                                button -> openEmoteWheel(client), rx, stackY + 72, btnW, btnH, false));

                // Bottom-right Settings button cleanly above "Copyright Mojang AB"
                int settingsY = scaledHeight - 36;
                ((ScreenInvoker) (Object) screen).abyssEssentials$addDrawableChild(
                        com.abysslauncher.essentials.ui.widget.AbyssButton.styled(Text.literal("Wardrobe    "),
                                button -> openStudio(client), rx, settingsY, btnW, btnH, false));

                ScreenEvents.afterRender(screen).register((s, context, mouseX, mouseY, tickDelta) -> {
                    // Orange/cyan accent bar under top-left profile pill & initial badge
                    context.fill(14, 27, 28, 28, com.abysslauncher.essentials.ui.widget.EssentialUi.ORANGE);
                    context.fill(14, 14, 24, 25, com.abysslauncher.essentials.ui.widget.EssentialUi.BG_CARD_ACTIVE);
                    com.abysslauncher.essentials.ui.widget.AbyssUiHelper.drawBorder(context, 14, 14, 10, 11,
                            com.abysslauncher.essentials.ui.widget.EssentialUi.CYAN);
                    String init = rawUser.isEmpty() ? "A" : String.valueOf(Character.toUpperCase(rawUser.charAt(0)));
                    context.drawCenteredTextWithShadow(client.textRenderer, init, 19, 16,
                            com.abysslauncher.essentials.ui.widget.EssentialUi.TEXT_WHITE);

                    // Glowing cyan diamond dot on top-right Abyss pill
                    context.fill(rx + btnW - 12, 18, rx + btnW - 7, 22,
                            com.abysslauncher.essentials.ui.widget.EssentialUi.CYAN);

                    // Crisp right-aligned pixel icons inside the vertical stack
                    int ix = rx + btnW - 11;
                    com.abysslauncher.essentials.ui.widget.EssentialUi.drawIcon(context,
                            com.abysslauncher.essentials.ui.widget.EssentialUi.Icon.HOST, ix, stackY + 10, 0xFFFFFFFF);
                    com.abysslauncher.essentials.ui.widget.EssentialUi.drawIcon(context,
                            com.abysslauncher.essentials.ui.widget.EssentialUi.Icon.SOCIAL, ix, stackY + 34,
                            com.abysslauncher.essentials.ui.widget.EssentialUi.TEXT_WHITE);
                    com.abysslauncher.essentials.ui.widget.EssentialUi.drawIcon(context,
                            com.abysslauncher.essentials.ui.widget.EssentialUi.Icon.PICTURES, ix, stackY + 58,
                            com.abysslauncher.essentials.ui.widget.EssentialUi.TEXT_WHITE);
                    com.abysslauncher.essentials.ui.widget.EssentialUi.drawIcon(context,
                            com.abysslauncher.essentials.ui.widget.EssentialUi.Icon.EMOTES, ix, stackY + 82,
                            com.abysslauncher.essentials.ui.widget.EssentialUi.TEXT_WHITE);
                    com.abysslauncher.essentials.ui.widget.EssentialUi.drawIcon(context,
                            com.abysslauncher.essentials.ui.widget.EssentialUi.Icon.WARDROBE, ix, settingsY + 10,
                            com.abysslauncher.essentials.ui.widget.EssentialUi.CYAN);

                    // Clean player character preview standing on left side (above bottom mod-count text!)
                    if (scaledWidth >= 340) {
                        int avatarX = Math.max(20, (scaledWidth / 2 - 100) / 2 - 22);
                        int avatarY = Math.max(54, scaledHeight / 2 - 20);
                        if (avatarY + 80 < scaledHeight - 16) {
                            com.abysslauncher.essentials.ui.widget.EssentialUi.drawTitleAvatarBadge(
                                    context, client.textRenderer, avatarX, avatarY, rawUser);
                        }
                    }
                });
            } else if (screen instanceof GameMenuScreen) {
                int buttonWidth = Math.min(276, scaledWidth - 24);
                int x = (scaledWidth - buttonWidth) / 2;
                int w = (buttonWidth - 12) / 4;
                ((ScreenInvoker) (Object) screen).abyssEssentials$addDrawableChild(
                        com.abysslauncher.essentials.ui.widget.AbyssButton.styled(pauseButtonLabel("Friends", openFriendsKey),
                                button -> open(client, "friends"), x, scaledHeight - 36, w, 20, false));
                ((ScreenInvoker) (Object) screen).abyssEssentials$addDrawableChild(
                        com.abysslauncher.essentials.ui.widget.AbyssButton.styled(pauseButtonLabel("World", openWorldHostKey),
                                button -> openWorldHost(client), x + (w + 4), scaledHeight - 36, w, 20, true));
                ((ScreenInvoker) (Object) screen).abyssEssentials$addDrawableChild(
                        com.abysslauncher.essentials.ui.widget.AbyssButton.styled(Text.literal("Wardrobe"),
                                button -> openStudio(client), x + (w + 4) * 2, scaledHeight - 36, w, 20, false));
                ((ScreenInvoker) (Object) screen).abyssEssentials$addDrawableChild(
                        com.abysslauncher.essentials.ui.widget.AbyssButton.styled(Text.literal("Emotes"),
                                button -> openEmoteWheel(client), x + (w + 4) * 3, scaledHeight - 36, buttonWidth - (w + 4) * 3, 20, false));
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
        if (client == null) return;
        PortalSession.read().ifPresentOrElse(
                session -> client.setScreen(new AbyssFriendsScreen(session, tab)),
                () -> {
                    if (client.player != null) {
                        client.player.sendMessage(Text.literal("Sign in through Abyss Launcher to use Friends."), true);
                    }
                }
        );
    }

    public static void openFriendsFromAnywhere(net.minecraft.client.MinecraftClient client) {
        open(client, "friends");
    }

    public static void openWorldHost(net.minecraft.client.MinecraftClient client) {
        if (client == null) return;
        PortalSession.read().ifPresentOrElse(
                session -> client.setScreen(new WorldHostingScreen(session, "invites", client.currentScreen)),
                () -> {
                    if (client.player != null) {
                        client.player.sendMessage(Text.literal("Sign in through Abyss Launcher to use World Hosting."), true);
                    }
                }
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
        if (client == null) return;
        PortalSession.read().ifPresentOrElse(
                session -> client.setScreen(new CosmeticsScreen(session)),
                () -> client.setScreen(new com.abysslauncher.essentials.ui.studio.CustomizationStudioScreen(client.currentScreen))
        );
    }

    public static void openStudio(net.minecraft.client.MinecraftClient client) {
        if (client == null) return;
        client.setScreen(new com.abysslauncher.essentials.ui.studio.CustomizationStudioScreen(client.currentScreen));
    }

    public static void openEmoteWheel(net.minecraft.client.MinecraftClient client) {
        if (client == null) return;
        client.setScreen(new com.abysslauncher.essentials.ui.EmoteWheelScreen(client.currentScreen));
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
