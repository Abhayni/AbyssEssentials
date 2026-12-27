package com.abysslauncher.essentials.animation;

import java.util.List;
import java.util.Map;

/**
 * Built-in safe numeric keyframe clips for Abyss cosmetics and pets (zero external file requirement).
 */
public final class BuiltinAnimations {
    public static final AnimationClip WINGS_IDLE = wingClip("abyss:wings_idle", 2.0f, 12f, 8f);
    public static final AnimationClip WINGS_GLIDE = wingClip("abyss:wings_glide", 0.7f, 24f, 14f);
    public static final AnimationClip WINGS_RUN = wingClip("abyss:wings_run", 1.0f, 18f, 11f);

    public static final AnimationClip HALO_SPIN = new AnimationClip(
            "abyss:halo_spin",
            4.0f,
            AnimationClip.LoopMode.LOOP,
            Map.of("halo_ring", new AnimationClip.BoneTrack(
                    null,
                    new AnimationChannel(List.of(
                            kf(0.0f, 0f, 0f, 0f, Easing.LINEAR),
                            kf(2.0f, 0f, 180f, 0f, Easing.LINEAR),
                            kf(4.0f, 0f, 360f, 0f, Easing.LINEAR)
                    )),
                    null
            ))
    );

    public static final AnimationClip PET_IDLE = new AnimationClip(
            "abyss:pet_idle",
            1.8f,
            AnimationClip.LoopMode.LOOP,
            Map.of(
                    "body", bobTrack(1.8f, 1.2f),
                    "wing_left", rotYTrack(1.8f, 14f),
                    "wing_right", rotYTrack(1.8f, -14f),
                    "halo_ring", spinYTrack(1.8f, 180f)
            )
    );

    public static final AnimationClip PET_WALK = new AnimationClip(
            "abyss:pet_walk",
            0.9f,
            AnimationClip.LoopMode.LOOP,
            Map.of(
                    "body", bobTrack(0.9f, 2.0f),
                    "wing_left", rotYTrack(0.9f, 24f),
                    "wing_right", rotYTrack(0.9f, -24f),
                    "halo_ring", spinYTrack(0.9f, 360f)
            )
    );

    public static final AnimationClip PET_RUN = new AnimationClip(
            "abyss:pet_run",
            0.55f,
            AnimationClip.LoopMode.LOOP,
            Map.of(
                    "body", new AnimationClip.BoneTrack(
                            new AnimationChannel(List.of(
                                    kf(0.0f, 0f, 0f, 0f, Easing.EASE_IN_OUT_SINE),
                                    kf(0.275f, 0f, 2.6f, 0f, Easing.EASE_IN_OUT_SINE),
                                    kf(0.55f, 0f, 0f, 0f, Easing.EASE_IN_OUT_SINE)
                            )),
                            new AnimationChannel(List.of(kf(0f, 14f, 0f, 0f, Easing.LINEAR))),
                            null
                    ),
                    "wing_left", rotYTrack(0.55f, 36f),
                    "wing_right", rotYTrack(0.55f, -36f),
                    "halo_ring", spinYTrack(0.55f, 360f)
            )
    );

    public static final AnimationClip PET_FLY = new AnimationClip(
            "abyss:pet_fly",
            0.45f,
            AnimationClip.LoopMode.LOOP,
            Map.of(
                    "body", bobTrack(0.45f, 1.8f),
                    "wing_left", rotYTrack(0.45f, 42f),
                    "wing_right", rotYTrack(0.45f, -42f),
                    "halo_ring", spinYTrack(0.45f, 360f)
            )
    );

    public static final AnimationClip PET_SIT = new AnimationClip(
            "abyss:pet_sit",
            2.4f,
            AnimationClip.LoopMode.LOOP,
            Map.of(
                    "body", new AnimationClip.BoneTrack(
                            new AnimationChannel(List.of(kf(0f, 0f, -2.5f, 0f, Easing.LINEAR))),
                            new AnimationChannel(List.of(
                                    kf(0f, -6f, 0f, 0f, Easing.EASE_IN_OUT_SINE),
                                    kf(1.2f, 2f, 0f, 0f, Easing.EASE_IN_OUT_SINE),
                                    kf(2.4f, -6f, 0f, 0f, Easing.EASE_IN_OUT_SINE)
                            )),
                            null
                    )
            )
    );

    public static final AnimationClip PET_SLEEP = new AnimationClip(
            "abyss:pet_sleep",
            3.0f,
            AnimationClip.LoopMode.LOOP,
            Map.of(
                    "body", new AnimationClip.BoneTrack(
                            new AnimationChannel(List.of(kf(0f, 0f, -3.2f, 0f, Easing.LINEAR))),
                            new AnimationChannel(List.of(
                                    kf(0f, 0f, 0f, 18f, Easing.EASE_IN_OUT_SINE),
                                    kf(1.5f, 0f, 0f, 22f, Easing.EASE_IN_OUT_SINE),
                                    kf(3.0f, 0f, 0f, 18f, Easing.EASE_IN_OUT_SINE)
                            )),
                            null
                    )
            )
    );

    public static final AnimationClip PET_DANCE = new AnimationClip(
            "abyss:pet_dance",
            0.8f,
            AnimationClip.LoopMode.LOOP,
            Map.of(
                    "body", new AnimationClip.BoneTrack(
                            new AnimationChannel(List.of(
                                    kf(0.0f, 0f, 0f, 0f, Easing.BOUNCE_OUT),
                                    kf(0.2f, 0f, 3.0f, 0f, Easing.BOUNCE_OUT),
                                    kf(0.4f, 0f, 0f, 0f, Easing.BOUNCE_OUT),
                                    kf(0.6f, 0f, 3.0f, 0f, Easing.BOUNCE_OUT),
                                    kf(0.8f, 0f, 0f, 0f, Easing.BOUNCE_OUT)
                            )),
                            new AnimationChannel(List.of(
                                    kf(0.0f, 0f, 0f, -15f, Easing.EASE_IN_OUT_SINE),
                                    kf(0.4f, 0f, 180f, 15f, Easing.EASE_IN_OUT_SINE),
                                    kf(0.8f, 0f, 360f, -15f, Easing.EASE_IN_OUT_SINE)
                            )),
                            null
                    ),
                    "wing_left", rotYTrack(0.8f, 34f),
                    "wing_right", rotYTrack(0.8f, -34f),
                    "halo_ring", spinYTrack(0.8f, 360f)
            )
    );

    private BuiltinAnimations() {}

    public static void bindAllPetClips(AnimationController controller) {
        controller.bindClip(AnimationState.IDLE, PET_IDLE);
        controller.bindClip(AnimationState.WALK, PET_WALK);
        controller.bindClip(AnimationState.RUN, PET_RUN);
        controller.bindClip(AnimationState.FLY, PET_FLY);
        controller.bindClip(AnimationState.GLIDE, PET_FLY);
        controller.bindClip(AnimationState.SWIM, PET_FLY);
        controller.bindClip(AnimationState.SIT, PET_SIT);
        controller.bindClip(AnimationState.SLEEP, PET_SLEEP);
        controller.bindClip(AnimationState.DANCE, PET_DANCE);
        controller.bindClip(AnimationState.EMOTE, PET_DANCE);
    }

    public static void bindWingClips(AnimationController controller) {
        controller.bindClip(AnimationState.IDLE, WINGS_IDLE);
        controller.bindClip(AnimationState.WALK, WINGS_IDLE);
        controller.bindClip(AnimationState.RUN, WINGS_RUN);
        controller.bindClip(AnimationState.FLY, WINGS_GLIDE);
        controller.bindClip(AnimationState.GLIDE, WINGS_GLIDE);
    }

    private static AnimationClip wingClip(String id, float len, float baseAmp, float tipAmp) {
        float half = len * 0.5f;
        return new AnimationClip(id, len, AnimationClip.LoopMode.LOOP, Map.of(
                "wing_left", rotYTrack(len, baseAmp),
                "wing_right", rotYTrack(len, -baseAmp),
                "wing_left_tip", new AnimationClip.BoneTrack(null, new AnimationChannel(List.of(
                        kf(0f, 0f, -tipAmp * 0.4f, 0f, Easing.EASE_IN_OUT_SINE),
                        kf(half, 0f, tipAmp, 0f, Easing.EASE_IN_OUT_SINE),
                        kf(len, 0f, -tipAmp * 0.4f, 0f, Easing.EASE_IN_OUT_SINE)
                )), null),
                "wing_right_tip", new AnimationClip.BoneTrack(null, new AnimationChannel(List.of(
                        kf(0f, 0f, tipAmp * 0.4f, 0f, Easing.EASE_IN_OUT_SINE),
                        kf(half, 0f, -tipAmp, 0f, Easing.EASE_IN_OUT_SINE),
                        kf(len, 0f, tipAmp * 0.4f, 0f, Easing.EASE_IN_OUT_SINE)
                )), null)
        ));
    }

    private static AnimationClip.BoneTrack bobTrack(float len, float amp) {
        return new AnimationClip.BoneTrack(
                new AnimationChannel(List.of(
                        kf(0f, 0f, 0f, 0f, Easing.EASE_IN_OUT_SINE),
                        kf(len * 0.5f, 0f, amp, 0f, Easing.EASE_IN_OUT_SINE),
                        kf(len, 0f, 0f, 0f, Easing.EASE_IN_OUT_SINE)
                )),
                null, null
        );
    }

    private static AnimationClip.BoneTrack rotYTrack(float len, float amp) {
        return new AnimationClip.BoneTrack(null,
                new AnimationChannel(List.of(
                        kf(0f, 0f, -amp * 0.4f, 0f, Easing.EASE_IN_OUT_SINE),
                        kf(len * 0.5f, 0f, amp, 0f, Easing.EASE_IN_OUT_SINE),
                        kf(len, 0f, -amp * 0.4f, 0f, Easing.EASE_IN_OUT_SINE)
                )),
                null
        );
    }

    private static AnimationClip.BoneTrack spinYTrack(float len, float deg) {
        return new AnimationClip.BoneTrack(null,
                new AnimationChannel(List.of(
                        kf(0f, 0f, 0f, 0f, Easing.LINEAR),
                        kf(len, 0f, deg, 0f, Easing.LINEAR)
                )),
                null
        );
    }

    private static AnimationChannel.Keyframe kf(float t, float x, float y, float z, Easing e) {
        return new AnimationChannel.Keyframe(t, x, y, z, e);
    }
}
