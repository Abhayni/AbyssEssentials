package com.abysslauncher.essentials.emotes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EmoteManagerTest {
    @Test
    void enforcesCooldownCancellationAndElapsedPhase() {
        EmoteManager mgr = new EmoteManager();
        long t0 = 10_000L;

        var first = mgr.start(5, "emote_sakura_bow", t0, false);
        assertTrue(first.started());
        assertFalse(mgr.bridge().isExternalBackendAvailable());

        var spam = mgr.start(5, "emote_cosmic_wave", t0 + 500L, false);
        assertFalse(spam.started());

        var active = mgr.activeFor(5, t0 + 1_000L);
        assertNotNull(active);
        assertEquals(1.0f, active.elapsedSec(t0 + 1_000L), 1e-3f);

        // Sakura bow disallows movement -> cancels on move
        mgr.onPlayerMovedOrHurt(5, t0 + 1_100L, false);
        assertNull(mgr.activeFor(5, t0 + 1_100L));

        // After cooldown, can play again; finishes cleanly past duration
        var second = mgr.start(5, "emote_void_backflip", t0 + EmoteManager.PLAY_COOLDOWN_MS + 100L, false);
        assertTrue(second.started());
        assertNull(mgr.activeFor(5, t0 + EmoteManager.PLAY_COOLDOWN_MS + 10_000L));
    }

    @Test
    void registryContainsAllOriginalEmotesAndLoopingDance() {
        assertTrue(EmoteRegistry.exists("emote_cosmic_wave"));
        assertTrue(EmoteRegistry.exists("emote_void_backflip"));
        assertTrue(EmoteRegistry.exists("emote_abyss_dance"));
        assertTrue(EmoteRegistry.byId("emote_abyss_dance").loop());
    }
}
