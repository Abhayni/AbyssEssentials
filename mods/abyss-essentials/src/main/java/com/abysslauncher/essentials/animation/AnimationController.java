package com.abysslauncher.essentials.animation;

import com.abysslauncher.essentials.render.GeoMeshRenderer;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;

/**
 * Reusable animation controller evaluating state-mapped AnimationClips into pooled BonePose buffers.
 * Works identically for cosmetics, pets, and player emotes with zero per-frame allocations.
 */
public final class AnimationController implements GeoMeshRenderer.BoneRotationOverride {
    private final AnimationStateMachine stateMachine = new AnimationStateMachine();
    private final Map<AnimationState, AnimationClip> stateClips = new EnumMap<>(AnimationState.class);
    private final Map<String, BonePose> poses = new HashMap<>();
    private final BonePose scratchPrev = new BonePose();
    private final BonePose scratchCurr = new BonePose();
    private final float[] scratchVec = new float[3];

    public AnimationStateMachine stateMachine() {
        return stateMachine;
    }

    public void bindClip(AnimationState state, AnimationClip clip) {
        if (state == null) return;
        if (clip == null) stateClips.remove(state);
        else stateClips.put(state, clip);
    }

    public AnimationClip clipFor(AnimationState state) {
        return state == null ? null : stateClips.get(state);
    }

    /** Advances state machine and evaluates current/blended clip tracks into pooled BonePose map. */
    public void update(float deltaSec) {
        stateMachine.tick(deltaSec);
        evaluate();
    }

    /** Re-evaluates poses immediately (e.g. after deterministic remote sync jump). */
    public void evaluate() {
        for (BonePose pose : poses.values()) {
            pose.reset();
        }
        AnimationClip currClip = stateClips.get(stateMachine.current());
        if (currClip == null) {
            currClip = stateClips.get(AnimationState.IDLE);
        }
        AnimationClip prevClip = stateMachine.isBlending() ? stateClips.get(stateMachine.previous()) : null;
        float weight = stateMachine.blendWeight();

        if (currClip == null && prevClip == null) return;

        if (currClip != null) {
            float currT = currClip.resolveTime(stateMachine.currentTimeSec());
            for (Map.Entry<String, AnimationClip.BoneTrack> entry : currClip.tracks().entrySet()) {
                String bone = entry.getKey();
                BonePose target = poses.computeIfAbsent(bone, k -> new BonePose());
                sampleTrack(entry.getValue(), currT, scratchCurr);
                if (prevClip != null && prevClip.tracks().containsKey(bone)) {
                    float prevT = prevClip.resolveTime(stateMachine.previousTimeSec());
                    sampleTrack(prevClip.tracks().get(bone), prevT, scratchPrev);
                    target.copyFrom(scratchPrev);
                    target.blendToward(scratchCurr, weight);
                } else if (prevClip != null) {
                    target.reset();
                    target.blendToward(scratchCurr, weight);
                } else {
                    target.copyFrom(scratchCurr);
                }
            }
        }
    }

    public BonePose poseOf(String boneName) {
        return poses.get(boneName);
    }

    @Override
    public boolean apply(String boneName, float[] outRotDeg) {
        BonePose pose = poses.get(boneName);
        if (pose == null || !pose.active) return false;
        outRotDeg[0] = pose.rotX;
        outRotDeg[1] = pose.rotY;
        outRotDeg[2] = pose.rotZ;
        return true;
    }

    private void sampleTrack(AnimationClip.BoneTrack track, float timeSec, BonePose dest) {
        dest.reset();
        if (track == null) return;
        if (track.position() != null && !track.position().isEmpty()) {
            track.position().sample(timeSec, scratchVec);
            dest.posX = scratchVec[0];
            dest.posY = scratchVec[1];
            dest.posZ = scratchVec[2];
            dest.active = true;
        }
        if (track.rotation() != null && !track.rotation().isEmpty()) {
            track.rotation().sample(timeSec, scratchVec);
            dest.rotX = scratchVec[0];
            dest.rotY = scratchVec[1];
            dest.rotZ = scratchVec[2];
            dest.active = true;
        }
        if (track.scale() != null && !track.scale().isEmpty()) {
            track.scale().sample(timeSec, scratchVec);
            dest.scaleX = scratchVec[0];
            dest.scaleY = scratchVec[1];
            dest.scaleZ = scratchVec[2];
            dest.active = true;
        }
    }
}
