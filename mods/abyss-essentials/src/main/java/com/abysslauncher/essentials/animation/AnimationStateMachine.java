package com.abysslauncher.essentials.animation;

/**
 * Pure-JVM animation state machine handling priority transitions and smooth crossfade blending.
 */
public final class AnimationStateMachine {
    private AnimationState current = AnimationState.IDLE;
    private AnimationState previous = AnimationState.IDLE;
    private float currentTimeSec;
    private float previousTimeSec;
    private float blendDurationSec = 0.2f;
    private float blendElapsedSec = 0.2f;
    private float speed = 1.0f;

    public AnimationState current() { return current; }
    public AnimationState previous() { return previous; }
    public float currentTimeSec() { return currentTimeSec; }
    public float previousTimeSec() { return previousTimeSec; }
    public float speed() { return speed; }

    public void setSpeed(float speed) {
        this.speed = Math.max(0.25f, Math.min(2.5f, Float.isFinite(speed) ? speed : 1.0f));
    }

    /** Transitions to next state with optional custom crossfade duration. */
    public void transitionTo(AnimationState next, float customBlendSec) {
        if (next == null || next == current) return;
        this.previous = this.current;
        this.previousTimeSec = this.currentTimeSec;
        this.current = next;
        this.currentTimeSec = 0f;
        this.blendDurationSec = Math.max(0.0f, customBlendSec >= 0f ? customBlendSec : next.defaultBlendSec);
        this.blendElapsedSec = 0f;
    }

    public void transitionTo(AnimationState next) {
        transitionTo(next, -1f);
    }

    /** Evaluates the highest-priority active locomotion state from entity flags. */
    public static AnimationState chooseLocomotionState(boolean emoting, boolean sleeping, boolean sitting,
                                                       boolean gliding, boolean flying, boolean swimming,
                                                       boolean dancing, boolean sprinting, boolean moving) {
        if (emoting) return AnimationState.EMOTE;
        if (sleeping) return AnimationState.SLEEP;
        if (sitting) return AnimationState.SIT;
        if (gliding) return AnimationState.GLIDE;
        if (flying) return AnimationState.FLY;
        if (swimming) return AnimationState.SWIM;
        if (dancing) return AnimationState.DANCE;
        if (sprinting) return AnimationState.RUN;
        if (moving) return AnimationState.WALK;
        return AnimationState.IDLE;
    }

    /** Advances timers with clamped delta time (<= 0.05s) to prevent hitching pops. */
    public void tick(float rawDeltaSec) {
        float dt = Math.max(0f, Math.min(0.05f, Float.isFinite(rawDeltaSec) ? rawDeltaSec : 0f)) * speed;
        currentTimeSec += dt;
        previousTimeSec += dt;
        if (blendElapsedSec < blendDurationSec) {
            blendElapsedSec = Math.min(blendDurationSec, blendElapsedSec + dt);
        }
    }

    /** Returns blend weight [0..1] for current state (1.0 when crossfade completed). */
    public float blendWeight() {
        if (blendDurationSec <= 1e-4f) return 1.0f;
        return Easing.EASE_IN_OUT_SINE.apply(blendElapsedSec / blendDurationSec);
    }

    public boolean isBlending() {
        return blendElapsedSec < blendDurationSec;
    }

    /** Sets deterministic phase from synchronized epoch timestamps for multiplayer sync. */
    public void syncToElapsed(AnimationState state, float elapsedSec, float syncSpeed) {
        setSpeed(syncSpeed);
        if (state != null && state != current) {
            this.previous = this.current;
            this.previousTimeSec = this.currentTimeSec;
            this.current = state;
            this.blendDurationSec = state.defaultBlendSec;
            this.blendElapsedSec = 0f;
        }
        this.currentTimeSec = Math.max(0f, elapsedSec) * this.speed;
    }
}
