package com.abysslauncher.essentials.mixin;

import com.abysslauncher.essentials.cosmetics.EmoteState;
import java.util.UUID;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Applies smooth Abyss 3D Emote poses directly onto Minecraft 1.21.4 PlayerEntityModel
 * for both the local player (third-person, inventory preview) and synced remote players.
 */
@Mixin(PlayerEntityModel.class)
public abstract class PlayerEntityModelMixin extends BipedEntityModel<PlayerEntityRenderState> {
    protected PlayerEntityModelMixin(net.minecraft.client.model.ModelPart root) {
        super(root);
    }

    @Inject(method = "setAngles(Lnet/minecraft/client/render/entity/state/PlayerEntityRenderState;)V", at = @At("TAIL"))
    private void abyssEssentials$applyEmotePose(PlayerEntityRenderState state, CallbackInfo ci) {
        if (state == null || state.isGliding || state.isSwimming || state.hasVehicle) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        long now = System.currentTimeMillis();
        EmoteState.EmotePose pose = EmoteState.EmotePose.NONE;

        if (mc != null && mc.player != null && state.id == mc.player.getId()) {
            pose = EmoteState.sampleLocal(now);
        } else if (mc != null && mc.world != null) {
            Entity ent = mc.world.getEntityById(state.id);
            if (ent != null) {
                UUID uuid = ent.getUuid();
                pose = EmoteState.sampleRemote(uuid, now);
            }
        }

        if (pose.weight() <= 0.001f) return;
        float w = pose.weight();

        this.head.pitch = EmoteState.lerp(this.head.pitch, pose.headPitch(), w);
        this.head.yaw = EmoteState.lerp(this.head.yaw, pose.headYaw(), w);
        this.head.roll = EmoteState.lerp(this.head.roll, pose.headRoll(), w);

        this.body.pitch = EmoteState.lerp(this.body.pitch, pose.bodyPitch(), w);
        this.body.yaw = EmoteState.lerp(this.body.yaw, pose.bodyYaw(), w);
        this.body.roll = EmoteState.lerp(this.body.roll, pose.bodyRoll(), w);

        this.rightArm.pitch = EmoteState.lerp(this.rightArm.pitch, pose.rArmPitch(), w);
        this.rightArm.yaw = EmoteState.lerp(this.rightArm.yaw, pose.rArmYaw(), w);
        this.rightArm.roll = EmoteState.lerp(this.rightArm.roll, pose.rArmRoll(), w);

        this.leftArm.pitch = EmoteState.lerp(this.leftArm.pitch, pose.lArmPitch(), w);
        this.leftArm.yaw = EmoteState.lerp(this.leftArm.yaw, pose.lArmYaw(), w);
        this.leftArm.roll = EmoteState.lerp(this.leftArm.roll, pose.lArmRoll(), w);

        this.rightLeg.pitch = EmoteState.lerp(this.rightLeg.pitch, pose.rLegPitch(), w);
        this.rightLeg.roll = EmoteState.lerp(this.rightLeg.roll, pose.rLegRoll(), w);

        this.leftLeg.pitch = EmoteState.lerp(this.leftLeg.pitch, pose.lLegPitch(), w);
        this.leftLeg.roll = EmoteState.lerp(this.leftLeg.roll, pose.lLegRoll(), w);

        float dy = pose.bodyOffsetY() * w;
        if (Math.abs(dy) > 0.01f) {
            this.head.originY += dy;
            this.body.originY += dy;
            this.rightArm.originY += dy;
            this.leftArm.originY += dy;
            this.rightLeg.originY += dy;
            this.leftLeg.originY += dy;
        }

        // In MC 1.21.4, hat/jacket/rightSleeve/leftSleeve/rightPants/leftPants are child ModelParts
        // of head/body/rightArm/leftArm/rightLeg/leftLeg, so they inherit parent transforms automatically.
    }
}
