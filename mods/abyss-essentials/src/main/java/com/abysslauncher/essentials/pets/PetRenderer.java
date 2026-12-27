package com.abysslauncher.essentials.pets;

import com.abysslauncher.essentials.config.EssentialsConfig;
import com.abysslauncher.essentials.config.PerformanceProfile;
import com.abysslauncher.essentials.emotes.EmoteManager;
import com.abysslauncher.essentials.model.GeoModel;
import com.abysslauncher.essentials.model.ModelCache;
import com.abysslauncher.essentials.model.TextureVault;
import com.abysslauncher.essentials.render.GeoMeshRenderer;
import com.abysslauncher.essentials.render.RenderBudgetTracker;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.feature.FeatureRenderer;
import net.minecraft.client.render.entity.feature.FeatureRendererContext;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;

/**
 * Renders animated Abyss companion pets using GeoMeshRenderer + AnimationController.
 * - SHOULDER pets render via FeatureRenderer attached to PlayerEntityRenderer.
 * - FOLLOWER pets render smoothly in world space via WorldRenderEvents.AFTER_ENTITIES.
 * Zero custom GLSL shaders; safe on PC and Android OpenGL ES translation layers.
 */
public final class PetRenderer {
    private static long lastFrameNanos = System.nanoTime();

    private PetRenderer() {}

    public static void registerWorldRenderer() {
        WorldRenderEvents.AFTER_ENTITIES.register(context -> {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client == null || client.world == null || client.player == null) return;
            VertexConsumerProvider consumers = context.consumers();
            MatrixStack matrices = context.matrixStack();
            if (consumers == null || matrices == null) return;

            long nowNanos = System.nanoTime();
            float deltaSec = Math.max(0f, Math.min(0.05f, (nowNanos - lastFrameNanos) / 1_000_000_000.0f));
            lastFrameNanos = nowNanos;

            PerformanceProfile profile = PerformanceProfile.active();
            RenderBudgetTracker budget = RenderBudgetTracker.shared();
            budget.beginFrame();
            Vec3d camPos = context.camera().getPos();
            long nowMs = System.currentTimeMillis();

            boolean showOthers = EssentialsConfig.get().showOtherPets;
            for (PetInstance pet : PetManager.shared().visiblePets(profile, showOthers)) {
                if (pet.definition().anchorMode() != PetDefinition.AnchorMode.FOLLOWER) continue;
                Entity owner = client.world.getEntityById(pet.ownerEntityId());
                if (!(owner instanceof PlayerEntity player)) continue;
                if (player.isSpectator() || player.isInvisible()) continue;

                double distSq = player.squaredDistanceTo(camPos.x, camPos.y, camPos.z);
                if (!budget.withinDistance(distSq, profile)) continue;
                if (!budget.tryClaimPetSlot(profile)) break;

                boolean moving = player.getVelocity().horizontalLengthSquared() > 0.0025;
                boolean sprinting = player.isSprinting();
                boolean flying = player.isGliding() || player.getAbilities().flying;
                boolean dancing = EmoteManager.shared().activeFor(player.getId(), nowMs) != null;

                pet.update(player.getX(), player.getY(), player.getZ(), player.getYaw(),
                        distSq, deltaSec, player.isSleeping(), player.isSneaking(),
                        flying, sprinting, moving, dancing, profile);

                GeoModel model = ModelCache.shared().getOrLoadResource(pet.definition().modelId(), profile);
                if (model == null) continue;
                Identifier tex = TextureVault.shared().getOrBakeProcedural(
                        client, pet.definition().id(),
                        pet.definition().primaryColor(), pet.definition().secondaryColor(),
                        pet.definition().accentColor(), false);
                if (tex == null) continue;

                matrices.push();
                matrices.translate(pet.x() - camPos.x, pet.y() - camPos.y, pet.z() - camPos.z);
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-pet.yawDeg() + 180f));
                float sc = pet.scale();
                matrices.scale(sc, sc, sc);

                // Flip Y back up so GeoMeshRenderer (which converts Y-up -> Y-down) matches world space.
                matrices.scale(1f, -1f, 1f);
                renderPetModel(client, pet, model, tex, matrices, consumers,
                        LightmapTextureManager.MAX_LIGHT_COORDINATE, profile, budget);
                matrices.pop();
            }
        });
    }

    /** FeatureRenderer handling SHOULDER-anchored animated pets on players. */
    public static final class ShoulderFeature extends FeatureRenderer<PlayerEntityRenderState, PlayerEntityModel> {
        public ShoulderFeature(FeatureRendererContext<PlayerEntityRenderState, PlayerEntityModel> context) {
            super(context);
        }

        @Override
        public void render(MatrixStack matrices, VertexConsumerProvider vertexConsumers, int light,
                           PlayerEntityRenderState state, float limbAngle, float limbDistance) {
            if (state.spectator || state.invisible) return;
            PetInstance pet = PetManager.shared().petForOwner(state.id);
            if (pet == null || pet.definition().anchorMode() != PetDefinition.AnchorMode.SHOULDER) return;

            MinecraftClient client = MinecraftClient.getInstance();
            PerformanceProfile profile = PerformanceProfile.active();
            RenderBudgetTracker budget = RenderBudgetTracker.shared();

            // Drive pet animation deterministically from render-state age (zero entity reference).
            boolean moving = limbDistance > 0.08f;
            boolean flying = state.getGlidingProgress() > 0.1f;
            boolean dancing = EmoteManager.shared().activeFor(state.id, System.currentTimeMillis()) != null;
            pet.controller().stateMachine().syncToElapsed(
                    com.abysslauncher.essentials.animation.AnimationStateMachine.chooseLocomotionState(
                            false, false, false, false, flying, false, dancing, false, moving),
                    state.age / 20.0f,
                    1.0f
            );
            pet.controller().evaluate();

            GeoModel model = ModelCache.shared().getOrLoadResource(pet.definition().modelId(), profile);
            if (model == null) return;
            Identifier tex = TextureVault.shared().getOrBakeProcedural(
                    client, pet.definition().id(),
                    pet.definition().primaryColor(), pet.definition().secondaryColor(),
                    pet.definition().accentColor(), false);
            if (tex == null) return;

            matrices.push();
            getContextModel().body.rotate(matrices);
            matrices.translate(-0.42f, -0.05f, -0.02f);
            float sc = pet.scale();
            matrices.scale(sc, sc, sc);
            renderPetModel(client, pet, model, tex, matrices, vertexConsumers, light, profile, budget);
            matrices.pop();
        }
    }

    private static void renderPetModel(MinecraftClient client, PetInstance pet, GeoModel model,
                                       Identifier baseTex, MatrixStack matrices,
                                       VertexConsumerProvider consumers, int light,
                                       PerformanceProfile profile, RenderBudgetTracker budget) {
        VertexConsumer baseConsumer = consumers.getBuffer(RenderLayer.getEntityCutoutNoCull(baseTex));
        GeoMeshRenderer.renderModel(model, matrices, baseConsumer, light, 0xFFFFFFFF, pet.controller());

        if (pet.definition().emissive() && budget.allowEmissivePass(profile)) {
            Identifier glowTex = TextureVault.shared().getOrBakeProcedural(
                    client, pet.definition().id(),
                    pet.definition().primaryColor(), pet.definition().secondaryColor(),
                    pet.definition().accentColor(), true);
            if (glowTex != null) {
                VertexConsumer glow = consumers.getBuffer(RenderLayer.getEyes(glowTex));
                GeoMeshRenderer.renderModel(model, matrices, glow,
                        LightmapTextureManager.MAX_LIGHT_COORDINATE, 0xFFFFFFFF, pet.controller());
            }
        }
    }
}
