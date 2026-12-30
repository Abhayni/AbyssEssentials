package com.abysslauncher.essentials.mixin;

import com.abysslauncher.essentials.cosmetics.AbyssCosmeticsFeatureRenderer;
import com.abysslauncher.essentials.cosmetics.EmoteState;
import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** MC 1.21.1 (pre-RenderState) Abyss nametag emblem mixin. */
@Mixin(PlayerEntityRenderer.class)
public abstract class PlayerNameTagMixin
        extends LivingEntityRenderer<AbstractClientPlayerEntity, PlayerEntityModel<AbstractClientPlayerEntity>> {

    @Unique
    private static final Identifier ABYSS_TAG_ICON = Identifier.of("abyss", "gui/abyss_tag_icon");
    @Unique
    private static volatile boolean abyssIconRegistered;

    protected PlayerNameTagMixin(EntityRendererFactory.Context ctx,
                                 PlayerEntityModel<AbstractClientPlayerEntity> model,
                                 float shadowRadius) {
        super(ctx, model, shadowRadius);
    }

    @Unique
    private static boolean abyssEssentials$ensureTagIcon(MinecraftClient mc) {
        if (abyssIconRegistered) return true;
        if (mc == null) return false;
        abyssIconRegistered = true;
        try (InputStream in = PlayerNameTagMixin.class.getResourceAsStream("/assets/abyss/textures/gui/abyss_tag_icon.png")) {
            if (in == null) {
                abyssIconRegistered = false;
                return false;
            }
            NativeImage img = NativeImage.read(in);
            mc.getTextureManager().registerTexture(ABYSS_TAG_ICON, new NativeImageBackedTexture(img));
            return true;
        } catch (IOException | RuntimeException ignored) {
            abyssIconRegistered = false;
            return false;
        }
    }

    @Unique
    private static boolean abyssEssentials$isAbyssUser(MinecraftClient mc, AbstractClientPlayerEntity player) {
        if (mc == null || player == null) return false;
        if (mc.player != null && mc.player.getId() == player.getId()) return true;
        UUID uuid = player.getUuid();
        return AbyssCosmeticsFeatureRenderer.SYNC.getRemoteState(uuid) != null || EmoteState.hasRemote(uuid);
    }

    @Inject(
            method = "renderLabelIfPresent(Lnet/minecraft/client/network/AbstractClientPlayerEntity;Lnet/minecraft/text/Text;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;IF)V",
            at = @At("TAIL")
    )
    private void abyssEssentials$drawAbyssNameTagIcon(AbstractClientPlayerEntity player, Text text,
                                                      MatrixStack matrices, VertexConsumerProvider vertexConsumers,
                                                      int light, float tickDelta, CallbackInfo ci) {
        if (player == null || text == null || player.isInvisible()) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!abyssEssentials$isAbyssUser(mc, player)) return;
        if (!abyssEssentials$ensureTagIcon(mc)) return;

        TextRenderer tr = this.getTextRenderer();
        int textW = tr.getWidth(text);
        float yOff = "deadmau5".equals(text.getString()) ? -10f : 0f;
        float iconSize = 8.5f;
        float leftX = (-textW * 0.5f) - iconSize - 2.0f;
        int alpha = player.isSneaky() ? 110 : 255;

        net.minecraft.util.math.Vec3d pos = player.getAttachments().getPointNullable(
                net.minecraft.entity.EntityAttachmentType.NAME_TAG, 0, player.getYaw(tickDelta));
        if (pos == null) return;
        matrices.push();
        matrices.translate(pos.x, pos.y + 0.5, pos.z);
        matrices.multiply(this.dispatcher.getRotation());
        matrices.scale(0.025f, -0.025f, 0.025f);
        MatrixStack.Entry entry = matrices.peek();
        VertexConsumer vc = vertexConsumers.getBuffer(RenderLayer.getTextSeeThrough(ABYSS_TAG_ICON));
        vc.vertex(entry, leftX, yOff + iconSize, 0f).color(255, 255, 255, alpha).texture(0f, 1f).light(0x00F000F0);
        vc.vertex(entry, leftX + iconSize, yOff + iconSize, 0f).color(255, 255, 255, alpha).texture(1f, 1f).light(0x00F000F0);
        vc.vertex(entry, leftX + iconSize, yOff, 0f).color(255, 255, 255, alpha).texture(1f, 0f).light(0x00F000F0);
        vc.vertex(entry, leftX, yOff, 0f).color(255, 255, 255, alpha).texture(0f, 0f).light(0x00F000F0);
        matrices.pop();
    }
}
