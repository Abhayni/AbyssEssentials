package com.abysslauncher.essentials.cosmetics;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Verifies living pet motion, symmetrical wing_left/wing_right flapping, walking leg gaits,
 * 128x128 emissive quadrant parsing, and all 12 animated Abyss Emotes.
 */
final class PetMotionAndEmoteTest {

    @Test
    void wingedPetsAndCompanionsHaveSymmetricalWingBonesAndWalkClips() {
        List<String> winged = List.of(
                "pet_star_drone", "pet_mini_chick", "pet_baby_dragon", "pet_snowy_owl",
                "comp_crystal_wisp", "comp_clockwork_owlbot"
        );
        for (String id : winged) {
            var loaded = CosmeticModelLoader.loadFromClasspath(id);
            assertNotNull(loaded, "Missing model: " + id);
            assertEquals(128, loaded.geometry().textureWidth(), "Expected 128x128 atlas on " + id);
            assertEquals(128, loaded.geometry().textureHeight(), "Expected 128x128 atlas on " + id);
            assertTrue(loaded.geometry().bones().stream().anyMatch(b -> "wing_left".equals(b.name())), id + " missing wing_left");
            assertTrue(loaded.geometry().bones().stream().anyMatch(b -> "wing_right".equals(b.name())), id + " missing wing_right");

            var walk = loaded.clipForPreset("walk");
            assertNotNull(walk, id + " missing walk clip");
            var wl = walk.bones().get("wing_left");
            var wr = walk.bones().get("wing_right");
            assertNotNull(wl, id + " walk clip missing wing_left track");
            assertNotNull(wr, id + " walk clip missing wing_right track");

            var l0 = wl.sampleRotation(0f, walk.lengthSec(), true);
            var r0 = wr.sampleRotation(0f, walk.lengthSec(), true);
            var lMid = wl.sampleRotation(walk.lengthSec() * 0.25f, walk.lengthSec(), true);
            assertTrue(Math.abs(l0.z() + r0.z()) < 0.01f, id + " wings must flap symmetrically oppositely");
            assertTrue(Math.abs(lMid.z() - l0.z()) > 20f, id + " wing flap amplitude too small");
        }
    }

    @Test
    void walkingPetsHaveArticulatedLegBonesAndStrideAnimation() {
        List<String> quadrupeds = List.of("pet_fox_kit", "pet_baby_dragon", "pet_mini_axolotl", "pet_red_panda", "pet_robo_crab", "pet_ember_gecko");
        for (String id : quadrupeds) {
            var loaded = CosmeticModelLoader.loadFromClasspath(id);
            assertNotNull(loaded);
            var bones = loaded.geometry().bones();
            assertTrue(bones.stream().anyMatch(b -> "leg_fl".equals(b.name())), id + " missing leg_fl");
            assertTrue(bones.stream().anyMatch(b -> "leg_fr".equals(b.name())), id + " missing leg_fr");
            assertTrue(bones.stream().anyMatch(b -> "leg_bl".equals(b.name())), id + " missing leg_bl");
            assertTrue(bones.stream().anyMatch(b -> "leg_br".equals(b.name())), id + " missing leg_br");
            var walk = loaded.clipForPreset("walk");
            assertNotNull(walk);
            var leg = walk.bones().get("leg_fl");
            assertNotNull(leg);
            assertTrue(Math.abs(leg.sampleRotation(0f, walk.lengthSec(), true).x()
                    - leg.sampleRotation(walk.lengthSec() * 0.5f, walk.lengthSec(), true).x()) > 40f);
        }
    }

    @Test
    void emissiveDetectionWorksOn128x128Atlas() {
        var dragon = CosmeticModelLoader.loadFromClasspath("pet_baby_dragon");
        assertNotNull(dragon);
        boolean foundEmissive = dragon.geometry().bones().stream()
                .flatMap(b -> b.cubes().stream())
                .anyMatch(CosmeticModelData.CubeDef::emissive);
        assertTrue(foundEmissive, "Expected emissive cubes detected on 128x128 pet_baby_dragon");
    }

    @Test
    void petMotionOrbitsAroundPlayerAndAcceleratesWhenWalking() {
        var idle0 = PetMotionController.sample(0f, 0f, false, false);
        var idle1 = PetMotionController.sample(2.0f, 0f, false, false);
        assertTrue(Math.abs(idle1.txBlocks() - idle0.txBlocks()) > 0.05f
                || Math.abs(idle1.tzBlocks() - idle0.tzBlocks()) > 0.05f, "Pet must orbit/move around player over time");

        var walk = PetMotionController.sample(1.2f, 0.9f, false, false);
        assertTrue(walk.animSpeedMultiplier() > 1.5f, "Walking must boost pet wing-flap/leg speed");
        assertTrue(walk.pitchDeg() > 5f, "Walking pet must lean forward");

        var card = PetMotionController.sample(1.2f, 0.9f, false, true);
        assertEquals(0f, card.txBlocks(), 0.001f);
        assertEquals(0f, card.tzBlocks(), 0.001f);
    }

    @Test
    void all12EmotesProduceFinitePosesLoopAndExpireCorrectly() {
        assertEquals(12, EmoteCatalog.ALL.size(), "Expected 12 Abyss emotes");
        long t0 = 10_000L;
        for (var em : EmoteCatalog.ALL) {
            EmoteState.playLocal(em.id(), t0);
            var mid = EmoteState.sampleLocal(t0 + 450L);
            assertTrue(mid.weight() > 0.5f, em.id() + " should have strong active blend weight");
            assertTrue(Float.isFinite(mid.rArmPitch()) && Float.isFinite(mid.lArmPitch())
                    && Float.isFinite(mid.bodyPitch()) && Float.isFinite(mid.bodyOffsetY()));

            if (em.loop()) {
                assertNotNull(EmoteState.getLocalEmoteId(t0 + 30_000L), em.id() + " loop emote must stay active");
            } else {
                assertNull(EmoteState.getLocalEmoteId(t0 + (long) (em.durationSec() * 1000f) + 200L),
                        em.id() + " one-shot emote must auto-expire");
            }
        }
        EmoteState.stopLocal();
        assertNull(EmoteState.getLocalEmoteId(t0));

        // Remote multiplayer UUID isolation
        UUID friend = UUID.randomUUID();
        EmoteState.setRemote(friend, "emote_star_dance", t0);
        assertTrue(EmoteState.sampleRemote(friend, t0 + 300L).weight() > 0.5f);
        EmoteState.clearRemote(friend);
        assertEquals(0f, EmoteState.sampleRemote(friend, t0 + 300L).weight(), 0.001f);
    }
}
