package com.abysslauncher.essentials.ui.studio;

import com.abysslauncher.essentials.animation.AnimationState;
import com.abysslauncher.essentials.config.PerformanceProfile;

/**
 * Pure-JVM orbit camera, zoom, animation-preview state, and FPS throttle logic
 * backing PreviewViewport3D.
 */
public final class PreviewViewportState {
    public static final float MIN_PITCH = -45.0f;
    public static final float MAX_PITCH = 45.0f;
    public static final float MIN_ZOOM = 0.6f;
    public static final float MAX_ZOOM = 2.0f;

    private static final AnimationState[] PREVIEW_STATES = {
            AnimationState.IDLE,
            AnimationState.WALK,
            AnimationState.RUN,
            AnimationState.FLY,
            AnimationState.SIT,
            AnimationState.SLEEP,
            AnimationState.DANCE
    };

    private float yawDeg = 205.0f;
    private float pitchDeg = -10.0f;
    private float zoom = 1.0f;
    private boolean autoRotate = true;
    private int animStateIndex = 0;
    private long lastTickNanos = 0L;
    private float animTimeSec = 0f;

    public float yawDeg() { return yawDeg; }
    public float pitchDeg() { return pitchDeg; }
    public float zoom() { return zoom; }
    public boolean autoRotate() { return autoRotate; }
    public float animTimeSec() { return animTimeSec; }

    public AnimationState previewState() {
        return PREVIEW_STATES[animStateIndex];
    }

    public void cyclePreviewState() {
        animStateIndex = (animStateIndex + 1) % PREVIEW_STATES.length;
        animTimeSec = 0f;
    }

    public void setAutoRotate(boolean autoRotate) {
        this.autoRotate = autoRotate;
    }

    public void drag(double dx, double dy) {
        autoRotate = false;
        yawDeg = (yawDeg + (float) dx * 0.9f) % 360.0f;
        pitchDeg = Math.max(MIN_PITCH, Math.min(MAX_PITCH, pitchDeg + (float) dy * 0.6f));
    }

    public void adjustZoom(double delta) {
        zoom = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, zoom + (float) delta * 0.15f));
    }

    public void resetCamera() {
        yawDeg = 205.0f;
        pitchDeg = -10.0f;
        zoom = 1.0f;
        autoRotate = true;
    }

    /** Advances preview time honoring PerformanceProfile.studioFpsCap (returns true when frame updated). */
    public boolean advance(long nowNanos, PerformanceProfile profile) {
        int cap = profile != null ? Math.max(10, profile.studioFpsCap) : 60;
        long minIntervalNanos = 1_000_000_000L / cap;
        if (lastTickNanos > 0L && (nowNanos - lastTickNanos) < minIntervalNanos) {
            return false;
        }
        float dt = lastTickNanos == 0L ? 0.016f : Math.max(0f, Math.min(0.1f, (nowNanos - lastTickNanos) / 1_000_000_000.0f));
        lastTickNanos = nowNanos;
        animTimeSec += dt;
        if (autoRotate) {
            yawDeg = (yawDeg + dt * 28.0f) % 360.0f;
        }
        return true;
    }
}
