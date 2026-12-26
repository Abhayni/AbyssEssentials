package com.abysslauncher.essentials;

import com.abysslauncher.essentials.config.EssentialsConfig;
import com.abysslauncher.essentials.auth.PortalSession;
import com.abysslauncher.essentials.ui.AbyssFriendsScreen;
import com.abysslauncher.essentials.mixin.ScreenInvoker;
import com.abysslauncher.essentials.notify.NotificationService;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.gui.screen.GameMenuScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

public final class AbyssEssentialsClient implements ClientModInitializer {
    private static KeyBinding openFriendsKey;

    @Override
    public void onInitializeClient() {
        EssentialsConfig.load();
        openFriendsKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.abyss_essentials.open_friends",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_O,
                "category.abyss_essentials"
        ));
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> EssentialsConfig.save());
        NotificationService.registerHud();
        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            if (screen instanceof GameMenuScreen) {
                int buttonWidth = Math.min(190, scaledWidth - 24);
                ((ScreenInvoker) (Object) screen).abyssEssentials$addDrawableChild(
                        ButtonWidget.builder(Text.literal("Abyss Friends"), button -> open(client))
                                .dimensions((scaledWidth - buttonWidth) / 2, scaledHeight - 36, buttonWidth, 20).build());
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            NotificationService.tick(client);
            while (openFriendsKey.wasPressed()) {
                open(client);
            }
        });
    }

    private static void open(net.minecraft.client.MinecraftClient client) {
        if (client.player == null) return;
        PortalSession.read().ifPresentOrElse(
                session -> client.setScreen(new AbyssFriendsScreen(session)),
                () -> client.player.sendMessage(Text.literal("Sign in through Abyss Launcher to use Friends."), true)
        );
    }
}
