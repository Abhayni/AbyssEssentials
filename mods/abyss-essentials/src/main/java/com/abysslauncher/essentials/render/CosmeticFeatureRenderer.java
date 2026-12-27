package com.abysslauncher.essentials.render;

import com.abysslauncher.essentials.config.PerformanceProfile;
import com.abysslauncher.essentials.cosmetics.CosmeticDefinition;
import com.abysslauncher.essentials.model.GeoModel;
import com.abysslauncher.essentials.model.ModelCache;
import com.abysslauncher.essentials.model.TextureVault;
import java.util.List;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.feature.FeatureRenderer;
import net.minecraft.client.render.entity.feature.FeatureRendererContext;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;

/**
 * MC 1.21.4 FeatureRenderer attaching Abyss 3D cosmetics directly onto PlayerEntityRenderer
 * via Fabric API LivingEntityFeatureRendererRegistrationCallback (zero renderer mixins needed).
 * Reads exclusively from PlayerEntityRenderState + CosmeticRenderState snapshots.
 */
public final class CosmeticFeatureRenderer extends FeatureRenderer<PlayerEntityRenderState, PlayerEntityModel> {
    public CosmeticFeatureRenderer(FeatureRendererContext<PlayerEntityRenderState, PlayerEntityModel> context) {
        super(context);
    }

    private final com.abysslauncher.essentials.animation.AnimationController wingController =
            createWingController();
    private final com.abysslauncher.essentials.animation.AnimationController haloController =
            createHaloController();

    private static com.abysslauncher.essentials.animation.AnimationController createWingController() {
        var c = new com.abysslauncher.essentials.animation.AnimationController();
        com.abysslauncher.essentials.animation.BuiltinAnimations.bindWingClips(c);
        return c;
    }

    private static com.abysslauncher.essentials.animation.AnimationController createHaloController() {
        var c = new com.abysslauncher.essentials.animation.AnimationController();
        c.bindClip(com.abysslauncher.essentials.animation.AnimationState.IDLE,
                com.abysslauncher.essentials.animation.BuiltinAnimations.HALO_SPIN);
        return c;
    }

    @Override
    public void render(MatrixStack matrices, VertexConsumerProvider vertexConsumers, int light,
                       PlayerEntityRenderState state, float limbAngle, float limbDistance) {
        if (state.spectator || state.invisible) return;
        List<CosmeticDefinition> cosmetics = CosmeticRenderState.forEntity(state.id);
        if (cosmetics.isEmpty()) return;

        MinecraftClient client = MinecraftClient.getInstance();
        PerformanceProfile profile = PerformanceProfile.active();
        ModelCache.shared().setMaxEntries(profile.maxCachedModels);
        TextureVault.shared().setMaxEntries(profile.maxCachedTextures);

        RenderBudgetTracker budget = RenderBudgetTracker.shared();
        float elapsedSec = state.age / 20.0f;
        float glide = state.getGlidingProgress();
        boolean running = limbDistance > 0.5f;

        com.abysslauncher.essentials.animation.AnimationState wingState =
                glide > 0.1f ? com.abysslauncher.essentials.animation.AnimationState.GLIDE
                        : running ? com.abysslauncher.essentials.animation.AnimationState.RUN
                        : com.abysslauncher.essentials.animation.AnimationState.IDLE;
        wingController.stateMachine().syncToElapsed(wingState, elapsedSec, 1.0f);
        wingController.evaluate();
        haloController.stateMachine().syncToElapsed(com.abysslauncher.essentials.animation.AnimationState.IDLE, elapsedSec, 1.0f);
        haloController.evaluate();

        for (CosmeticDefinition def : cosmetics) {
            GeoModel model = ModelCache.shared().getOrLoadResource(def.modelId(), profile);
            if (model == null) continue;

            Identifier baseTex = TextureVault.shared().getOrBakeProcedural(
                    client, def.id(), def.primaryColor(), def.secondaryColor(), def.accentColor(), false);
            if (baseTex == null) continue;

            matrices.push();
            applyAnchorTransform(matrices, getContextModel(), def.anchor(), def.scale());

            GeoMeshRenderer.BoneRotationOverride animOverride = null;
            if (def.animated()) {
                if ("wings".equals(def.modelId())) animOverride = wingController;
                else if ("halo".equals(def.modelId())) animOverride = haloController;
            }

            RenderLayer baseLayer = (def.translucent() && budget.allowTranslucentAura(profile))
                    ? RenderLayer.getEntityTranslucent(baseTex)
                    : RenderLayer.getEntityCutoutNoCull(baseTex);
            VertexConsumer baseConsumer = vertexConsumers.getBuffer(baseLayer);
            GeoMeshRenderer.renderModel(model, matrices, baseConsumer, light, 0xFFFFFFFF, animOverride);

            if (def.emissive() && budget.allowEmissivePass(profile)) {
                Identifier glowTex = TextureVault.shared().getOrBakeProcedural(
                        client, def.id(), def.primaryColor(), def.secondaryColor(), def.accentColor(), true);
                if (glowTex != null) {
                    VertexConsumer glowConsumer = vertexConsumers.getBuffer(RenderLayer.getEyes(glowTex));
                    GeoMeshRenderer.renderModel(model, matrices, glowConsumer,
                            LightmapTextureManager.MAX_LIGHT_COORDINATE, 0xFFFFFFFF, animOverride);
                }
            }

            matrices.pop();
            budget.recordCosmeticRendered();
        }
    }

    private static void applyAnchorTransform(MatrixStack matrices, PlayerEntityModel model,
                                             AttachmentAnchor anchor, float scale) {
        ModelPart part = switch (anchor.partName) {
            case "head" -> model.head;
            case "leftLeg" -> model.leftLeg;
            case "rightLeg" -> model.rightLeg;
            case "body" -> model.body;
            default -> null;
        };
        if (part != null) {
            part.rotate(matrices);
        }
        matrices.translate(anchor.offsetX / 16.0f, anchor.offsetY / 16.0f, anchor.offsetZ / 16.0f);
        float finalScale = scale * anchor.defaultScale;
        if (finalScale != 1.0f) {
            matrices.scale(finalScale, finalScale, finalScale);
        }
    }
}
