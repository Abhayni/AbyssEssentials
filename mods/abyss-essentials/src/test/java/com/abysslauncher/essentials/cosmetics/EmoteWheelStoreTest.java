package com.abysslauncher.essentials.cosmetics;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies EmoteWheelStore persistence, 3x8 wheel wrapping, polar cursor slot selection,
 * EmoteCatalog category grouping, and isolated live preview pose sampling.
 */
final class EmoteWheelStoreTest {

    @TempDir
    Path tempDir;

    @Test
    void defaultWheelsSeedValidEmotesAndWrapCleanly() {
        EmoteWheelStore store = new EmoteWheelStore(tempDir.resolve("wheels.json"));
        assertEquals(0, store.activeWheel());
        assertNotNull(store.getSlot(0, 0));
        assertTrue(EmoteCatalog.exists(store.getSlot(0, 0)));

        for (int w = 0; w < EmoteWheelStore.WHEEL_COUNT; w++) {
            for (int s = 0; s < EmoteWheelStore.SLOTS_PER_WHEEL; s++) {
                String id = store.getSlot(w, s);
                if (id != null) {
                    assertTrue(EmoteCatalog.exists(id), "Invalid seeded emote at wheel " + w + " slot " + s + ": " + id);
                }
            }
        }

        store.prevWheel();
        assertEquals(EmoteWheelStore.WHEEL_COUNT - 1, store.activeWheel());
        store.nextWheel();
        assertEquals(0, store.activeWheel());
    }

    @Test
    void setClearPersistAndReloadRoundTripsCleanly() {
        Path file = tempDir.resolve("emote_wheels.json");
        EmoteWheelStore store = new EmoteWheelStore(file);
        store.setActiveWheel(1);
        store.setSlot(1, 3, "emote_magma_flex");
        store.setSlot(1, 5, "non_existent_emote_xyz"); // must ignore
        store.clearSlot(0, 0);
        store.save();

        EmoteWheelStore reloaded = new EmoteWheelStore(file);
        reloaded.load();
        assertEquals(1, reloaded.activeWheel());
        assertEquals("emote_magma_flex", reloaded.getSlot(1, 3));
        assertNull(reloaded.getSlot(1, 5));
        assertNull(reloaded.getSlot(0, 0));
    }

    @Test
    void polarSlotMappingMatchesAllEightDirectionsAndDeadZone() {
        assertEquals(-1, EmoteWheelStore.slotFromCursor(0, 0, 20));
        assertEquals(-1, EmoteWheelStore.slotFromCursor(10, 10, 20));
        assertEquals(0, EmoteWheelStore.slotFromCursor(0, -50, 20));     // Top
        assertEquals(1, EmoteWheelStore.slotFromCursor(40, -40, 20));    // Top-Right
        assertEquals(2, EmoteWheelStore.slotFromCursor(50, 0, 20));      // Right
        assertEquals(3, EmoteWheelStore.slotFromCursor(40, 40, 20));     // Bottom-Right
        assertEquals(4, EmoteWheelStore.slotFromCursor(0, 50, 20));      // Bottom
        assertEquals(5, EmoteWheelStore.slotFromCursor(-40, 40, 20));    // Bottom-Left
        assertEquals(6, EmoteWheelStore.slotFromCursor(-50, 0, 20));     // Left
        assertEquals(7, EmoteWheelStore.slotFromCursor(-40, -40, 20));   // Top-Left
    }

    @Test
    void emoteCategoriesPartitionAllTwelveFreeEmotes() {
        int sum = 0;
        for (String cat : EmoteCatalog.CATEGORIES) {
            if ("All".equals(cat)) {
                assertEquals(12, EmoteCatalog.byCategory(cat).size());
            } else {
                var list = EmoteCatalog.byCategory(cat);
                assertFalse(list.isEmpty(), "Category must not be empty: " + cat);
                sum += list.size();
            }
        }
        assertEquals(12, sum);
    }

    @Test
    void previewSamplingDoesNotMutateLocalOrRemoteState() {
        EmoteState.stopLocal();
        UUID peer = UUID.randomUUID();
        assertFalse(EmoteState.hasRemote(peer));
        EmoteState.setRemote(peer, "emote_star_dance", 1000L);
        assertTrue(EmoteState.hasRemote(peer));

        var p0 = EmoteState.sampleEmotePreview("emote_void_backflip", 100L);
        var p1 = EmoteState.sampleEmotePreview("emote_void_backflip", 550L);
        assertTrue(p0.weight() > 0.9f && p1.weight() > 0.9f);
        assertTrue(Math.abs(p1.bodyPitch() - p0.bodyPitch()) > 0.2f);
        assertNull(EmoteState.getLocalEmoteId(2000L));
        assertEquals(EmoteState.EmotePose.NONE, EmoteState.sampleEmotePreview("unknown", 100L));

        EmoteState.clearRemote(peer);
        assertFalse(EmoteState.hasRemote(peer));
    }
}
