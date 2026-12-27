package com.abysslauncher.essentials.pets;

import com.abysslauncher.essentials.animation.AnimationController;
import com.abysslauncher.essentials.animation.AnimationState;
import com.abysslauncher.essentials.animation.AnimationStateMachine;
import com.abysslauncher.essentials.animation.BuiltinAnimations;
import com.abysslauncher.essentials.config.PerformanceProfile;

/**
 * Pure-JVM runtime state for a single visual companion pet (smooth follow position + animation controller).
 */
public final class PetInstance {
    public static final float MIN_SCALE = 0.5f;
    public static final float MAX_SCALE = 1.5f;

    private final int ownerEntityId;
    private final PetDefinition definition;
    private final AnimationController controller = new AnimationController();
    private float scale;
    private boolean initializedPos;
    private double x;
    private double y;
    private double z;
    private float yawDeg;
    private float throttleAccumSec;

    public PetInstance(int ownerEntityId, PetDefinition definition) {
        this.ownerEntityId = ownerEntityId;
        this.definition = definition;
        this.scale = clampScale(definition.defaultScale());
        BuiltinAnimations.bindAllPetClips(controller);
    }

    public int ownerEntityId() { return ownerEntityId; }
    public PetDefinition definition() { return definition; }
    public AnimationController controller() { return controller; }
    public float scale() { return scale; }
    public double x() { return x; }
    public double y() { return y; }
    public double z() { return z; }
    public float yawDeg() { return yawDeg; }

    public void setScale(float scale) {
        this.scale = clampScale(scale);
    }

    /** Updates smooth follower kinematics and throttled animation state evaluation. */
    public void update(double ownerX, double ownerY, double ownerZ, float ownerYawDeg,
                       double distanceToCameraSq, float deltaSec,
                       boolean ownerSleeping, boolean ownerSitting, boolean ownerFlying,
                       boolean ownerSprinting, boolean ownerMoving, boolean dancing,
                       PerformanceProfile profile) {
        double sideRad = Math.toRadians(ownerYawDeg + 60.0f);
        double targetX = ownerX - Math.sin(sideRad) * 0.95;
        double targetY = ownerY + definition.hoverHeight();
        double targetZ = ownerZ + Math.cos(sideRad) * 0.95;

        float safeDt = Math.max(0f, Math.min(0.05f, Float.isFinite(deltaSec) ? deltaSec : 0f));
        if (!initializedPos) {
            x = targetX;
            y = targetY;
            z = targetZ;
            yawDeg = ownerYawDeg;
            initializedPos = true;
        } else {
            double distSq = (targetX - x) * (targetX - x) + (targetY - y) * (targetY - y) + (targetZ - z) * (targetZ - z);
            if (distSq > 144.0) {
                // Teleport smoothly if owner teleported > 12 blocks away.
                x = targetX;
                y = targetY;
                z = targetZ;
            } else {
                double lerp = Math.min(1.0, safeDt * 6.0);
                x += (targetX - x) * lerp;
                y += (targetY - y) * lerp;
                z += (targetZ - z) * lerp;
            }
            float yawDiff = ((ownerYawDeg - yawDeg + 540.0f) % 360.0f) - 180.0f;
            yawDeg += yawDiff * Math.min(1.0f, safeDt * 8.0f);
        }

        AnimationState nextState = AnimationStateMachine.chooseLocomotionState(
                false, ownerSleeping, ownerSitting, false, ownerFlying, false, dancing, ownerSprinting, ownerMoving
        );
        controller.stateMachine().transitionTo(nextState);

        double fullDist = profile != null ? profile.fullRateAnimDistanceBlocks : 16.0;
        if (distanceToCameraSq <= fullDist * fullDist) {
            throttleAccumSec = 0f;
            controller.update(safeDt);
        } else {
            // Distance-based throttling (~15 Hz) to save mobile CPU.
            throttleAccumSec += safeDt;
            if (throttleAccumSec >= (1.0f / 15.0f)) {
                controller.update(throttleAccumSec);
                throttleAccumSec = 0f;
            }
        }
    }

    public static float clampScale(float raw) {
        if (!Float.isFinite(raw)) return 1.0f;
        return Math.max(MIN_SCALE, Math.min(MAX_SCALE, raw));
    }
}
