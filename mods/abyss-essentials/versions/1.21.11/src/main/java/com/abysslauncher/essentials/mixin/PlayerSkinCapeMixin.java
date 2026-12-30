package com.abysslauncher.essentials.mixin;

import com.abysslauncher.essentials.cosmetics.LauncherSkinCapeManager;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.entity.player.PlayerSkinType;
import net.minecraft.entity.player.SkinTextures;
import net.minecraft.util.AssetInfo;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** MC 1.21.11 local player live Launcher Skin & Cape mixin. */
@Mixin(AbstractClientPlayerEntity.class)
public abstract class PlayerSkinCapeMixin {
    @Inject(method = "getSkin()Lnet/minecraft/entity/player/SkinTextures;", at = @At("RETURN"), cancellable = true)
    private void abyssEssentials$applyLauncherSkinCape(CallbackInfoReturnable<SkinTextures> cir) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null || mc.player == null || (Object) this != mc.player) return;
        Identifier skinId = LauncherSkinCapeManager.activeSkinTexture();
        Identifier capeId = LauncherSkinCapeManager.activeCapeTexture();
        if (skinId == null && capeId == null) return;
        SkinTextures orig = cir.getReturnValue();
        if (orig == null) return;
        AssetInfo.TextureAsset body = skinId != null ? new AssetInfo.TextureAssetInfo(skinId, skinId) : orig.body();
        AssetInfo.TextureAsset cape = capeId != null ? new AssetInfo.TextureAssetInfo(capeId, capeId) : orig.cape();
        AssetInfo.TextureAsset elytra = capeId != null ? new AssetInfo.TextureAssetInfo(capeId, capeId) : orig.elytra();
        PlayerSkinType model = skinId != null
                ? (LauncherSkinCapeManager.isSlimModel() ? PlayerSkinType.SLIM : PlayerSkinType.WIDE)
                : orig.model();
        cir.setReturnValue(new SkinTextures(body, cape, elytra, model, orig.secure()));
    }
}
