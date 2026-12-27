package com.abysslauncher.essentials.ui.studio;

import com.abysslauncher.essentials.animation.AnimationState;
import com.abysslauncher.essentials.config.PerformanceProfile;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class PreviewViewportStateTest {
    @Test
    void dragDisablesAutoRotateAndClampsPitch() {
        PreviewViewportState state = new PreviewViewportState();
        assertTrue(state.autoRotate());
        float initialYaw = state.yawDeg();

        state.drag(50.0, 1000.0);
        assertFalse(state.autoRotate());
        assertNotEquals(initialYaw, state.yawDeg());
        assertEquals(PreviewViewportState.MAX_PITCH, state.pitchDeg(), 0.0001f);

        state.drag(-10.0, -1000.0);
        assertEquals(PreviewViewportState.MIN_PITCH, state.pitchDeg(), 0.0001f);
    }

    @Test
    void zoomClampsAndResetCameraRestoresDefaults() {
        PreviewViewportState state = new PreviewViewportState();
        state.adjustZoom(100.0);
        assertEquals(PreviewViewportState.MAX_ZOOM, state.zoom(), 0.0001f);

        state.adjustZoom(-100.0);
        assertEquals(PreviewViewportState.MIN_ZOOM, state.zoom(), 0.0001f);

        state.drag(40.0, 20.0);
        state.resetCamera();
        assertTrue(state.autoRotate());
        assertEquals(1.0f, state.zoom(), 0.0001f);
        assertEquals(205.0f, state.yawDeg(), 0.0001f);
        assertEquals(-10.0f, state.pitchDeg(), 0.0001f);
    }

    @Test
    void cyclesThroughAllPreviewStatesAndResetsTime() {
        PreviewViewportState state = new PreviewViewportState();
        assertEquals(AnimationState.IDLE, state.previewState());
        state.advance(1_000_000_000L, PerformanceProfile.HIGH);
        assertTrue(state.animTimeSec() > 0f);

        AnimationState[] expected = {
                AnimationState.WALK,
                AnimationState.RUN,
                AnimationState.FLY,
                AnimationState.SIT,
                AnimationState.SLEEP,
                AnimationState.DANCE,
                AnimationState.IDLE
        };
        for (AnimationState next : expected) {
            state.cyclePreviewState();
            assertEquals(next, state.previewState());
            assertEquals(0f, state.animTimeSec(), 0.0001f);
        }
    }

    @Test
    void advanceThrottlesAccordingToPerformanceProfileStudioFpsCap() {
        PreviewViewportState state = new PreviewViewportState();
        long t0 = 1_000_000_000L;
        assertTrue(state.advance(t0, PerformanceProfile.LOW_END));

        // 5ms later: throttled under LOW_END (and BALANCED/HIGH)
        assertFalse(state.advance(t0 + 5_000_000L, PerformanceProfile.LOW_END));

        // 100ms later: guaranteed to pass even at 15 FPS cap
        long minInterval = 1_000_000_000L / Math.max(10, PerformanceProfile.LOW_END.studioFpsCap);
        assertTrue(state.advance(t0 + minInterval + 1_000_000L, PerformanceProfile.LOW_END));
    }
}
