package com.abysslauncher.essentials.mixin;

import com.abysslauncher.essentials.cosmetics.LauncherSkinCapeManager;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** MC 1.20.1 local player live Launcher Skin & Cape mixin. */
@Mixin(AbstractClientPlayerEntity.class)
public abstract class PlayerSkinCapeMixin {
    @Inject(method = "getSkinTexture()Lnet/minecraft/util/Identifier;", at = @At("RETURN"), cancellable = true)
    private void abyssEssentials$skin(CallbackInfoReturnable<Identifier> cir) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null || mc.player == null || (Object) this != mc.player) return;
        Identifier skinId = LauncherSkinCapeManager.activeSkinTexture();
        if (skinId != null) cir.setReturnValue(skinId);
    }

    @Inject(method = "getCapeTexture()Lnet/minecraft/util/Identifier;", at = @At("RETURN"), cancellable = true)
    private void abyssEssentials$cape(CallbackInfoReturnable<Identifier> cir) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null || mc.player == null || (Object) this != mc.player) return;
        Identifier capeId = LauncherSkinCapeManager.activeCapeTexture();
        if (capeId != null) cir.setReturnValue(capeId);
    }

    @Inject(method = "getElytraTexture()Lnet/minecraft/util/Identifier;", at = @At("RETURN"), cancellable = true)
    private void abyssEssentials$elytra(CallbackInfoReturnable<Identifier> cir) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null || mc.player == null || (Object) this != mc.player) return;
        Identifier capeId = LauncherSkinCapeManager.activeCapeTexture();
        if (capeId != null) cir.setReturnValue(capeId);
    }

    @Inject(method = "getModel()Ljava/lang/String;", at = @At("RETURN"), cancellable = true)
    private void abyssEssentials$model(CallbackInfoReturnable<String> cir) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null || mc.player == null || (Object) this != mc.player) return;
        if (LauncherSkinCapeManager.activeSkinTexture() != null) {
            cir.setReturnValue(LauncherSkinCapeManager.isSlimModel() ? "slim" : "default");
        }
    }
}
