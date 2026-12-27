package com.abysslauncher.essentials.mixin;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.session.Session;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Allows AccountSwitcherScreen to swap the active Minecraft Session safely while disconnected.
 * Only ever used with verified launcher sessions or user-created local offline profiles.
 */
@Mixin(MinecraftClient.class)
public interface MinecraftClientAccessor {
    @Mutable
    @Accessor("session")
    void abyssEssentials$setSession(Session session);
}
