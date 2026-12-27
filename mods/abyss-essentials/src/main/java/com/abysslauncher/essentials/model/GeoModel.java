package com.abysslauncher.essentials.model;

import java.util.List;

/**
 * Immutable pure-JVM representation of a validated Blockbench Bedrock (.geo.json) model.
 * Geometry vertices and UVs are pre-baked at parse time so per-frame rendering avoids allocations.
 * Coordinates stay in Blockbench pixel units (16 units = 1 block, Y-up).
 */
public record GeoModel(
        String id,
        int textureWidth,
        int textureHeight,
        List<Bone> bones,
        int totalCubes
) {
    /**
     * A single bone in topological parent-first order (parentIndex == -1 for root bones).
     */
    public record Bone(
            String name,
            int parentIndex,
            float pivotX,
            float pivotY,
            float pivotZ,
            float rotXDeg,
            float rotYDeg,
            float rotZDeg,
            List<BakedCube> cubes
    ) {}

    /**
     * A pre-baked cube holding up to 6 quads (zero-area faces on flat planes are skipped).
     */
    public record BakedCube(
            boolean hasPivotOverride,
            float pivotX,
            float pivotY,
            float pivotZ,
            float rotXDeg,
            float rotYDeg,
            float rotZDeg,
            List<Quad> quads
    ) {}

    /**
     * Single quad with 4 corner positions (in model units) and outward unit normal.
     */
    public record Quad(
            float x0, float y0, float z0, float u0, float v0,
            float x1, float y1, float z1, float u1, float v1,
            float x2, float y2, float z2, float u2, float v2,
            float x3, float y3, float z3, float u3, float v3,
            float nx, float ny, float nz
    ) {}
}
