package com.abysslauncher.essentials.animation;

/**
 * Shared animation states used across cosmetics, pets, and player emotes.
 * Higher priority values override lower states in AnimationStateMachine.
 */
public enum AnimationState {
    IDLE(0, 0.25f),
    WALK(10, 0.20f),
    RUN(20, 0.15f),
    DANCE(25, 0.20f),
    SWIM(30, 0.25f),
    FLY(40, 0.20f),
    GLIDE(45, 0.15f),
    SIT(50, 0.25f),
    SLEEP(60, 0.35f),
    EMOTE(80, 0.15f);

    public final int priority;
    public final float defaultBlendSec;

    AnimationState(int priority, float defaultBlendSec) {
        this.priority = priority;
        this.defaultBlendSec = defaultBlendSec;
    }
}
