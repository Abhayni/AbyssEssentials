package com.abysslauncher.essentials.animation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class AnimationEngineTest {
    @Test
    void easingCurvesStayBounded() {
        for (Easing e : Easing.values()) {
            assertEquals(0.0f, e.apply(0.0f), 1e-4f, "Start value for " + e);
            assertEquals(1.0f, e.apply(1.0f), 1e-4f, "End value for " + e);
            assertEquals(0.0f, e.apply(-5.0f), 1e-4f);
            assertEquals(1.0f, e.apply(5.0f), 1e-4f);
        }
        assertEquals(0.0f, Easing.STEP.apply(0.5f), 1e-4f);
        assertEquals(0.5f, Easing.LINEAR.apply(0.5f), 1e-4f);
    }

    @Test
    void channelInterpolatesSortedKeyframes() {
        AnimationChannel ch = new AnimationChannel(List.of(
                new AnimationChannel.Keyframe(0.0f, 0f, 0f, 0f, Easing.LINEAR),
                new AnimationChannel.Keyframe(2.0f, 10f, -20f, 40f, Easing.LINEAR)
        ));
        float[] out = new float[3];
        ch.sample(1.0f, out);
        assertEquals(5f, out[0], 1e-3f);
        assertEquals(-10f, out[1], 1e-3f);
        assertEquals(20f, out[2], 1e-3f);
    }

    @Test
    void stateMachineEnforcesPriorityAndCrossfades() {
        assertEquals(AnimationState.EMOTE, AnimationStateMachine.chooseLocomotionState(true, true, true, true, true, true, true, true, true));
        assertEquals(AnimationState.SLEEP, AnimationStateMachine.chooseLocomotionState(false, true, true, true, true, true, true, true, true));
        assertEquals(AnimationState.SIT, AnimationStateMachine.chooseLocomotionState(false, false, true, false, false, false, false, true, true));
        assertEquals(AnimationState.FLY, AnimationStateMachine.chooseLocomotionState(false, false, false, false, true, false, false, false, true));
        assertEquals(AnimationState.RUN, AnimationStateMachine.chooseLocomotionState(false, false, false, false, false, false, false, true, true));
        assertEquals(AnimationState.WALK, AnimationStateMachine.chooseLocomotionState(false, false, false, false, false, false, false, false, true));
        assertEquals(AnimationState.IDLE, AnimationStateMachine.chooseLocomotionState(false, false, false, false, false, false, false, false, false));

        AnimationController ctrl = new AnimationController();
        BuiltinAnimations.bindWingClips(ctrl);
        ctrl.stateMachine().transitionTo(AnimationState.GLIDE, 0.2f);
        assertTrue(ctrl.stateMachine().isBlending());
        ctrl.update(0.05f);
        assertTrue(ctrl.stateMachine().blendWeight() > 0f && ctrl.stateMachine().blendWeight() < 1f);
        BonePose left = ctrl.poseOf("wing_left");
        assertNotNull(left);
        assertTrue(left.active);

        for (int i = 0; i < 6; i++) ctrl.update(0.05f);
        assertFalse(ctrl.stateMachine().isBlending());
        assertEquals(1.0f, ctrl.stateMachine().blendWeight(), 1e-3f);
    }

    @Test
    void deterministicSyncPhaseProducesIdenticalPoses() {
        AnimationController a = new AnimationController();
        AnimationController b = new AnimationController();
        a.bindClip(AnimationState.IDLE, BuiltinAnimations.HALO_SPIN);
        b.bindClip(AnimationState.IDLE, BuiltinAnimations.HALO_SPIN);
        a.stateMachine().syncToElapsed(AnimationState.IDLE, 1.0f, 1.0f);
        b.stateMachine().syncToElapsed(AnimationState.IDLE, 1.0f, 1.0f);
        a.evaluate();
        b.evaluate();
        assertEquals(90.0f, a.poseOf("halo_ring").rotY, 0.1f);
        assertEquals(a.poseOf("halo_ring").rotY, b.poseOf("halo_ring").rotY, 1e-4f);
    }
}
