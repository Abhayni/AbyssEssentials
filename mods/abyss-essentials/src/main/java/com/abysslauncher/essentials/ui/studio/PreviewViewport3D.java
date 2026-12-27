package com.abysslauncher.essentials.ui.studio;

import com.abysslauncher.essentials.animation.AnimationController;
import com.abysslauncher.essentials.animation.AnimationState;
import com.abysslauncher.essentials.animation.BuiltinAnimations;
import com.abysslauncher.essentials.config.PerformanceProfile;
import com.abysslauncher.essentials.cosmetics.CosmeticDefinition;
import com.abysslauncher.essentials.model.GeoModel;
import com.abysslauncher.essentials.model.ModelCache;
import com.abysslauncher.essentials.model.TextureVault;
import com.abysslauncher.essentials.pets.PetDefinition;
import com.abysslauncher.essentials.render.GeoMeshRenderer;
import com.abysslauncher.essentials.ui.theme.ThemePalette;
import com.abysslauncher.essentials.ui.theme.ThemeRegistry;
import com.abysslauncher.essentials.ui.widget.AbyssUiHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.RotationAxis;

/**
 * Interactive 3D preview viewport rendered via standard MC 1.21.4 DrawContext.draw(...)
 * and GeoMeshRenderer (zero custom GLSL shaders — works offline and with or without a loaded world).
 */
public final class PreviewViewport3D {
    private final PreviewViewportState state = new PreviewViewportState();
    private final AnimationController cosmeticAnim = new AnimationController();
    private final AnimationController petAnim = new AnimationController();

    public PreviewViewport3D() {
        BuiltinAnimations.bindWingClips(cosmeticAnim);
        BuiltinAnimations.bindAllPetClips(petAnim);
    }

    public PreviewViewportState state() {
        return state;
    }

    public void render(DrawContext context, TextRenderer textRenderer, MinecraftClient client,
                       int x, int y, int w, int h,
                       CosmeticDefinition cosmetic, PetDefinition pet,
                       PerformanceProfile profile) {
        ThemePalette p = ThemeRegistry.activePalette();
        context.fill(x, y, x + w, y + h, p.surfaceAlt());
        AbyssUiHelper.drawBorder(context, x, y, w, h, p.border());

        state.advance(System.nanoTime(), profile);
        AnimationState animState = state.previewState();

        String modelId = null;
        String texKey = null;
        int primary = p.card(), secondary = p.accent(), accent = p.accentAlt();
        boolean emissive = false;
        boolean isPet = false;
        String previewLabel = "Select a 3D Cosmetic or Pet";

        if (pet != null) {
            modelId = pet.modelId();
            texKey = pet.id();
            primary = pet.primaryColor();
            secondary = pet.secondaryColor();
            accent = pet.accentColor();
            emissive = pet.emissive();
            isPet = true;
            previewLabel = pet.name() + " • " + animState.name();
        } else if (cosmetic != null) {
            modelId = cosmetic.modelId();
            texKey = cosmetic.id();
            primary = cosmetic.primaryColor();
            secondary = cosmetic.secondaryColor();
            accent = cosmetic.accentColor();
            emissive = cosmetic.emissive();
            previewLabel = cosmetic.name() + " • " + animState.name();
        }

        context.drawCenteredTextWithShadow(textRenderer, previewLabel, x + w / 2, y + 8, p.textPrimary());
        context.drawCenteredTextWithShadow(textRenderer,
                "Drag to orbit • Scroll to zoom • " + profile.studioFpsCap + " FPS cap",
                x + w / 2, y + h - 14, p.textMuted());

        if (modelId == null || client == null) {
            context.drawCenteredTextWithShadow(textRenderer, "3D Studio Ready", x + w / 2, y + h / 2 - 4, p.accent());
            return;
        }

        GeoModel model = ModelCache.shared().getOrLoadResource(modelId, profile);
        if (model == null) return;
        Identifier baseTex = TextureVault.shared().getOrBakeProcedural(
                client, texKey, primary, secondary, accent, false);
        if (baseTex == null) return;

        AnimationController activeCtrl;
        if (isPet) {
            activeCtrl = petAnim;
            activeCtrl.stateMachine().syncToElapsed(animState, state.animTimeSec(), 1.0f);
            activeCtrl.evaluate();
        } else if ("halo".equals(modelId)) {
            cosmeticAnim.bindClip(AnimationState.IDLE, BuiltinAnimations.HALO_SPIN);
            cosmeticAnim.stateMachine().syncToElapsed(AnimationState.IDLE, state.animTimeSec(), 1.0f);
            cosmeticAnim.evaluate();
            activeCtrl = cosmeticAnim;
        } else {
            BuiltinAnimations.bindWingClips(cosmeticAnim);
            cosmeticAnim.stateMachine().syncToElapsed(animState, state.animTimeSec(), 1.0f);
            cosmeticAnim.evaluate();
            activeCtrl = cosmeticAnim;
        }

        final boolean showGlow = emissive && profile.emissivePassEnabled;
        final Identifier glowTex = showGlow
                ? TextureVault.shared().getOrBakeProcedural(client, texKey, primary, secondary, accent, true)
                : null;
        final float baseScale = Math.min(w, h) * (isPet ? 0.58f : 0.42f) * state.zoom();
        final float cx = x + w * 0.5f;
        final float cy = y + h * (isPet ? 0.62f : 0.56f);

        context.enableScissor(x + 2, y + 20, x + w - 2, y + h - 18);
        MatrixStack matrices = context.getMatrices();
        matrices.push();
        matrices.translate(cx, cy, 150.0f);
        matrices.scale(baseScale, baseScale, -baseScale);
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(state.pitchDeg()));
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(state.yawDeg()));

        final AnimationController finalCtrl = activeCtrl;
        context.draw(provider -> {
            VertexConsumer baseConsumer = provider.getBuffer(RenderLayer.getEntityCutoutNoCull(baseTex));
            GeoMeshRenderer.renderModel(model, matrices, baseConsumer,
                    LightmapTextureManager.MAX_LIGHT_COORDINATE, 0xFFFFFFFF, finalCtrl);
            if (glowTex != null) {
                VertexConsumer glowConsumer = provider.getBuffer(RenderLayer.getEyes(glowTex));
                GeoMeshRenderer.renderModel(model, matrices, glowConsumer,
                        LightmapTextureManager.MAX_LIGHT_COORDINATE, 0xFFFFFFFF, finalCtrl);
            }
        });

        matrices.pop();
        context.disableScissor();
    }
}
