package com.abysslauncher.essentials.mixin;

import com.abysslauncher.essentials.cosmetics.AbyssCosmeticsFeatureRenderer;
import com.abysslauncher.essentials.cosmetics.EmoteState;
import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Renders the crisp original Abyss-style cyan diamond emblem directly in front of the
 * nametag of every player using Abyss Essentials (local player + synced remote players).
 * Uses a real 16x16 RGBA texture quad — zero Unicode tofu boxes on Windows or Android!
 */
@Mixin(PlayerEntityRenderer.class)
public abstract class PlayerNameTagMixin
        extends LivingEntityRenderer<AbstractClientPlayerEntity, PlayerEntityRenderState, PlayerEntityModel> {

    @Unique
    private static final Identifier ABYSS_TAG_ICON = Identifier.of("abyss", "gui/abyss_tag_icon");
    @Unique
    private static volatile boolean abyssIconRegistered;

    protected PlayerNameTagMixin(EntityRendererFactory.Context ctx, PlayerEntityModel model, float shadowRadius) {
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
            mc.getTextureManager().registerTexture(ABYSS_TAG_ICON, new NativeImageBackedTexture(() -> "abyss_tex", img));
            return true;
        } catch (IOException | RuntimeException ignored) {
            abyssIconRegistered = false;
            return false;
        }
    }

    @Unique
    private static boolean abyssEssentials$isAbyssUser(MinecraftClient mc, int entityId) {
        if (mc == null) return false;
        if (mc.player != null && mc.player.getId() == entityId) return true;
        if (mc.world != null) {
            Entity ent = mc.world.getEntityById(entityId);
            if (ent != null) {
                UUID uuid = ent.getUuid();
                return AbyssCosmeticsFeatureRenderer.SYNC.getRemoteState(uuid) != null
                        || EmoteState.hasRemote(uuid);
            }
        }
        return false;
    }

    @Inject(
            method = "renderLabelIfPresent(Lnet/minecraft/client/render/entity/state/PlayerEntityRenderState;Lnet/minecraft/text/Text;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;I)V",
            at = @At("TAIL")
    )
    private void abyssEssentials$drawAbyssNameTagIcon(PlayerEntityRenderState state, Text text, MatrixStack matrices,
                                                      VertexConsumerProvider vertexConsumers, int light, CallbackInfo ci) {
        if (state == null || text == null || state.nameLabelPos == null || state.invisible) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!abyssEssentials$isAbyssUser(mc, state.id)) return;
        if (!abyssEssentials$ensureTagIcon(mc)) return;

        Vec3d pos = state.nameLabelPos;
        TextRenderer tr = this.getTextRenderer();
        int textW = tr.getWidth(text);
        float yOff = state.playerName != null ? -10f : 0f;
        if ("deadmau5".equals(text.getString())) yOff -= 10f;
        float iconSize = 8.5f;
        float leftX = (-textW * 0.5f) - iconSize - 2.0f;
        int alpha = state.sneaking ? 110 : 255;

        matrices.push();
        matrices.translate(pos.x, pos.y + 0.5, pos.z);
        matrices.multiply(this.dispatcher.getRotation());
        matrices.scale(0.025f, -0.025f, 0.025f);
        MatrixStack.Entry entry = matrices.peek();
        VertexConsumer vc = vertexConsumers.getBuffer(RenderLayer.getTextSeeThrough(ABYSS_TAG_ICON));
        // Fullbright crisp emblem positioned cleanly before the player name
        vc.vertex(entry, leftX, yOff + iconSize, 0f).color(255, 255, 255, alpha).texture(0f, 1f).light(0x00F000F0);
        vc.vertex(entry, leftX + iconSize, yOff + iconSize, 0f).color(255, 255, 255, alpha).texture(1f, 1f).light(0x00F000F0);
        vc.vertex(entry, leftX + iconSize, yOff, 0f).color(255, 255, 255, alpha).texture(1f, 0f).light(0x00F000F0);
        vc.vertex(entry, leftX, yOff, 0f).color(255, 255, 255, alpha).texture(0f, 0f).light(0x00F000F0);
        matrices.pop();
    }
}
