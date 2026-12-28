package com.abysslauncher.essentials.cosmetics;

/**
 * Pure Java living pet & companion motion engine.
 * Computes smooth orbiting / wandering arcs around the player, vertical hop/hover physics,
 * yaw banking into turns, forward walking lean, and speed-coupled animation time multipliers
 * so pets visibly move around the player, trot/walk, and flap their wings dynamically.
 *
 * Zero Minecraft/LWJGL/AWT imports — fully unit-testable and Android-safe.
 */
public final class PetMotionController {
    private PetMotionController() {}

    public record PetOffset(
            float txBlocks,
            float tyBlocks,
            float tzBlocks,
            float yawDeg,
            float pitchDeg,
            float rollDeg,
            float animSpeedMultiplier
    ) {}

    /**
     * Computes live pet movement relative to player model space (16px = 1 block).
     *
     * @param timeSec       continuous clock in seconds
     * @param moveSpeed     normalized movement speed in [0..1+] (from limbAmplitudeMultiplier or preview walk)
     * @param isLeftSide    true for floating companions anchored on the left side, false for shoulder pets
     * @param previewOnly   true for isolated card preview (disables wide orbiting so pet stays centered inside card)
     */
    public static PetOffset sample(float timeSec, float moveSpeed, boolean isLeftSide, boolean previewOnly) {
        if (previewOnly) {
            float bob = (float) Math.sin(timeSec * 3.0f) * 0.045f;
            float roll = (float) Math.sin(timeSec * 2.2f) * 3.5f;
            return new PetOffset(0f, bob, 0f, 0f, 0f, roll, 1.0f);
        }

        float clampedMove = Math.max(0f, Math.min(1.5f, moveSpeed));
        boolean walking = clampedMove > 0.06f;
        float phase = isLeftSide ? Math.PI_FLOAT + 0.9f : 0.0f;

        // Smooth figure-8 / arc orbit around the player so pets genuinely wander beside & behind you!
        float orbitFreq = walking ? 0.95f : 0.52f;
        float ang = timeSec * orbitFreq + phase;

        // Base anchor in the .geo.json sits at x=+10.5px (right pet) or x=-11.0px (left companion).
        // Shifting relative to that anchor creates natural wandering without ever clipping through the player's torso!
        float wanderX = (float) Math.sin(ang) * (isLeftSide ? -3.4f : 3.4f);
        float wanderZ = (float) Math.cos(ang * 1.4f) * 5.2f + (walking ? 3.2f : 0.8f); // Trails slightly behind while walking
        float hopFreq = walking ? 9.2f : 2.8f;
        float hopAmp = walking ? (2.2f + clampedMove * 1.1f) : 1.5f;
        float wanderY = (float) Math.sin(timeSec * hopFreq + phase) * hopAmp
                + (float) Math.sin(ang * 0.7f) * 1.2f;

        // Derivative estimate for natural yaw facing & turn banking
        float vx = (float) Math.cos(ang) * orbitFreq * (isLeftSide ? -3.4f : 3.4f);
        float vz = -(float) Math.sin(ang * 1.4f) * orbitFreq * 1.4f * 5.2f;
        float yawDeg = Math.max(-28f, Math.min(28f, (float) Math.toDegrees(Math.atan2(vx, 8.0f + Math.abs(vz))) * 1.15f));
        float rollDeg = Math.max(-16f, Math.min(16f, -vx * 2.8f));
        float pitchDeg = walking
                ? (10f + clampedMove * 8f + (float) Math.sin(timeSec * hopFreq) * 4f)
                : ((float) Math.sin(timeSec * 2.0f + phase) * 4.5f);

        float speedMult = walking ? (1.35f + clampedMove * 0.75f) : 1.0f;
        return new PetOffset(wanderX / 16f, wanderY / 16f, wanderZ / 16f, yawDeg, pitchDeg, rollDeg, speedMult);
    }

    private static final class Math {
        static final float PI_FLOAT = (float) java.lang.Math.PI;
        static double sin(double a) { return java.lang.Math.sin(a); }
        static double cos(double a) { return java.lang.Math.cos(a); }
        static double atan2(double y, double x) { return java.lang.Math.atan2(y, x); }
        static double toDegrees(double r) { return java.lang.Math.toDegrees(r); }
        static float max(float a, float b) { return java.lang.Math.max(a, b); }
        static float min(float a, float b) { return java.lang.Math.min(a, b); }
        static float abs(float a) { return java.lang.Math.abs(a); }
    }
}
