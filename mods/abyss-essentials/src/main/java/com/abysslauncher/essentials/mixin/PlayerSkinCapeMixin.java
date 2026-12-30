package com.abysslauncher.essentials.mixin;

import com.abysslauncher.essentials.cosmetics.LauncherSkinCapeManager;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.util.SkinTextures;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Applies the active Launcher Skin & Cape (<gameDir>/abyss_wardrobe/active_skin.png & active_cape.png)
 * live onto the local player in-game (third-person, Pause Screen, Inventory preview, first-person arm,
 * and Minecraft's native flowing cape physics). Remote players remain completely untouched.
 */
@Mixin(AbstractClientPlayerEntity.class)
public abstract class PlayerSkinCapeMixin {
    @Inject(method = "getSkinTextures()Lnet/minecraft/client/util/SkinTextures;", at = @At("RETURN"), cancellable = true)
    private void abyssEssentials$applyLauncherSkinCape(CallbackInfoReturnable<SkinTextures> cir) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null || mc.player == null || (Object) this != mc.player) return;
        Identifier skinId = LauncherSkinCapeManager.activeSkinTexture();
        Identifier capeId = LauncherSkinCapeManager.activeCapeTexture();
        if (skinId == null && capeId == null) return;
        SkinTextures orig = cir.getReturnValue();
        if (orig == null) return;
        Identifier finalSkin = skinId != null ? skinId : orig.texture();
        Identifier finalCape = capeId != null ? capeId : orig.capeTexture();
        Identifier finalElytra = capeId != null ? capeId : orig.elytraTexture();
        SkinTextures.Model finalModel = skinId != null
                ? (LauncherSkinCapeManager.isSlimModel() ? SkinTextures.Model.SLIM : SkinTextures.Model.WIDE)
                : orig.model();
        cir.setReturnValue(new SkinTextures(finalSkin, orig.textureUrl(), finalCape, finalElytra, finalModel, orig.secure()));
    }
}
