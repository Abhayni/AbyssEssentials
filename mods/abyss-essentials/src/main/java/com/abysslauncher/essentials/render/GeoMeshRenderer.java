package com.abysslauncher.essentials.render;

import com.abysslauncher.essentials.model.GeoModel;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.RotationAxis;

/**
 * Emits pre-baked GeoModel geometry through standard Minecraft VertexConsumer pipelines.
 * Compatible with vanilla, Sodium, Iris shaders, and Android OpenGL ES translation layers (no custom GLSL).
 */
public final class GeoMeshRenderer {
    private static final float UNIT_SCALE = 1.0f / 16.0f;

    @FunctionalInterface
    public interface BoneRotationOverride {
        /** Writes additive [rotXDeg, rotYDeg, rotZDeg] into out (or returns false if unmodified). */
        boolean apply(String boneName, float[] outRotDeg);
    }

    private GeoMeshRenderer() {}

    public static void renderModel(GeoModel model, MatrixStack matrices, VertexConsumer consumer,
                                   int light, int colorArgb, BoneRotationOverride animOverride) {
        if (model == null || consumer == null) return;
        int n = model.bones().size();
        if (n == 0) return;

        // Pre-allocate small scratch array once per call for Phase 4 animation hook.
        float[] extraRot = animOverride != null ? new float[3] : null;
        matrices.push();
        // Convert Blockbench Y-up pixel units to Minecraft entity Y-down block units.
        matrices.scale(UNIT_SCALE, -UNIT_SCALE, UNIT_SCALE);

        renderChildrenRecursive(model, -1, matrices, consumer, light, colorArgb, animOverride, extraRot, 0);
        matrices.pop();
    }

    private static void renderChildrenRecursive(GeoModel model, int parentIndex, MatrixStack matrices,
                                                VertexConsumer consumer, int light, int colorArgb,
                                                BoneRotationOverride animOverride, float[] extraRot, int depth) {
        if (depth > 8) return;
        var bones = model.bones();
        for (int i = 0; i < bones.size(); i++) {
            GeoModel.Bone bone = bones.get(i);
            if (bone.parentIndex() != parentIndex) continue;

            matrices.push();
            matrices.translate(bone.pivotX(), bone.pivotY(), bone.pivotZ());
            float rx = bone.rotXDeg();
            float ry = bone.rotYDeg();
            float rz = bone.rotZDeg();
            if (animOverride != null && extraRot != null) {
                extraRot[0] = 0f;
                extraRot[1] = 0f;
                extraRot[2] = 0f;
                if (animOverride.apply(bone.name(), extraRot)) {
                    rx += extraRot[0];
                    ry += extraRot[1];
                    rz += extraRot[2];
                }
            }
            applyEulerDeg(matrices, rx, ry, rz);
            matrices.translate(-bone.pivotX(), -bone.pivotY(), -bone.pivotZ());

            MatrixStack.Entry entry = matrices.peek();
            for (GeoModel.BakedCube cube : bone.cubes()) {
                if (cube.hasPivotOverride()) {
                    matrices.push();
                    matrices.translate(cube.pivotX(), cube.pivotY(), cube.pivotZ());
                    applyEulerDeg(matrices, cube.rotXDeg(), cube.rotYDeg(), cube.rotZDeg());
                    matrices.translate(-cube.pivotX(), -cube.pivotY(), -cube.pivotZ());
                    emitCubeQuads(cube, matrices.peek(), consumer, light, colorArgb);
                    matrices.pop();
                } else {
                    emitCubeQuads(cube, entry, consumer, light, colorArgb);
                }
            }

            renderChildrenRecursive(model, i, matrices, consumer, light, colorArgb, animOverride, extraRot, depth + 1);
            matrices.pop();
        }
    }

    private static void emitCubeQuads(GeoModel.BakedCube cube, MatrixStack.Entry entry,
                                      VertexConsumer consumer, int light, int colorArgb) {
        int a = (colorArgb >>> 24) & 0xFF;
        int r = (colorArgb >>> 16) & 0xFF;
        int g = (colorArgb >>> 8) & 0xFF;
        int b = colorArgb & 0xFF;
        for (GeoModel.Quad q : cube.quads()) {
            consumer.vertex(entry, q.x0(), q.y0(), q.z0()).color(r, g, b, a).texture(q.u0(), q.v0())
                    .overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, q.nx(), q.ny(), q.nz());
            consumer.vertex(entry, q.x1(), q.y1(), q.z1()).color(r, g, b, a).texture(q.u1(), q.v1())
                    .overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, q.nx(), q.ny(), q.nz());
            consumer.vertex(entry, q.x2(), q.y2(), q.z2()).color(r, g, b, a).texture(q.u2(), q.v2())
                    .overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, q.nx(), q.ny(), q.nz());
            consumer.vertex(entry, q.x3(), q.y3(), q.z3()).color(r, g, b, a).texture(q.u3(), q.v3())
                    .overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, q.nx(), q.ny(), q.nz());
        }
    }

    private static void applyEulerDeg(MatrixStack matrices, float rx, float ry, float rz) {
        if (rz != 0f) matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(rz));
        if (ry != 0f) matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(ry));
        if (rx != 0f) matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(rx));
    }
}
