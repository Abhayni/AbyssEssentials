package com.abysslauncher.essentials.animation;

import java.util.Map;

/**
 * Immutable animation clip containing per-bone position, rotation, and scale tracks.
 */
public record AnimationClip(
        String id,
        float lengthSec,
        LoopMode loopMode,
        Map<String, BoneTrack> tracks
) {
    public enum LoopMode { LOOP, ONCE, HOLD_ON_LAST }

    public record BoneTrack(
            AnimationChannel position,
            AnimationChannel rotation,
            AnimationChannel scale
    ) {}

    public float resolveTime(float elapsedSec) {
        float safe = Math.max(0f, elapsedSec);
        if (lengthSec <= 1e-4f) return 0f;
        return switch (loopMode) {
            case LOOP -> safe % lengthSec;
            case HOLD_ON_LAST -> Math.min(safe, lengthSec);
            case ONCE -> safe >= lengthSec ? lengthSec : safe;
        };
    }

    public boolean isFinished(float elapsedSec) {
        return loopMode == LoopMode.ONCE && elapsedSec >= lengthSec;
    }
}
