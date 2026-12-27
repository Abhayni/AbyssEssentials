package com.abysslauncher.essentials.animation;

/**
 * Mutable pooled bone transform buffer to eliminate per-frame heap allocations.
 */
public final class BonePose {
    public float posX;
    public float posY;
    public float posZ;
    public float rotX;
    public float rotY;
    public float rotZ;
    public float scaleX = 1.0f;
    public float scaleY = 1.0f;
    public float scaleZ = 1.0f;
    public boolean active;

    public void reset() {
        posX = 0f;
        posY = 0f;
        posZ = 0f;
        rotX = 0f;
        rotY = 0f;
        rotZ = 0f;
        scaleX = 1f;
        scaleY = 1f;
        scaleZ = 1f;
        active = false;
    }

    public void copyFrom(BonePose other) {
        if (other == null) {
            reset();
            return;
        }
        this.posX = other.posX;
        this.posY = other.posY;
        this.posZ = other.posZ;
        this.rotX = other.rotX;
        this.rotY = other.rotY;
        this.rotZ = other.rotZ;
        this.scaleX = other.scaleX;
        this.scaleY = other.scaleY;
        this.scaleZ = other.scaleZ;
        this.active = other.active;
    }

    /** Linearly blends this pose toward target by weight in [0, 1]. */
    public void blendToward(BonePose target, float weight) {
        if (target == null) return;
        float w = Easing.clamp01(weight);
        float inv = 1.0f - w;
        this.posX = this.posX * inv + target.posX * w;
        this.posY = this.posY * inv + target.posY * w;
        this.posZ = this.posZ * inv + target.posZ * w;
        this.rotX = lerpAngleDeg(this.rotX, target.rotX, w);
        this.rotY = lerpAngleDeg(this.rotY, target.rotY, w);
        this.rotZ = lerpAngleDeg(this.rotZ, target.rotZ, w);
        this.scaleX = this.scaleX * inv + target.scaleX * w;
        this.scaleY = this.scaleY * inv + target.scaleY * w;
        this.scaleZ = this.scaleZ * inv + target.scaleZ * w;
        this.active = this.active || target.active;
    }

    private static float lerpAngleDeg(float a, float b, float w) {
        float diff = ((b - a + 540.0f) % 360.0f) - 180.0f;
        return a + diff * w;
    }
}
