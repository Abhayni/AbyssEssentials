package com.abysslauncher.essentials.pets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.abysslauncher.essentials.animation.AnimationState;
import com.abysslauncher.essentials.config.PerformanceProfile;
import com.abysslauncher.essentials.model.ModelCache;
import org.junit.jupiter.api.Test;

class PetSystemTest {
    @Test
    void allBuiltInPetsAreFreeAndResolveToValidBundledModels() {
        var pets = PetRegistry.all();
        assertTrue(pets.size() >= 10);
        ModelCache cache = new ModelCache(16);
        for (PetDefinition p : pets) {
            assertTrue(p.isFree(), "Pet must remain 100% free: " + p.id());
            assertNotNull(cache.getOrLoadResource(p.modelId(), PerformanceProfile.LOW_END),
                    "Missing pet geo model under LOW_END cap: " + p.id() + " -> " + p.modelId());
        }
    }

    @Test
    void petInstanceSmoothsPositionTransitionsStatesAndClampsScale() {
        PetDefinition def = PetRegistry.byId("pet_floating_wisp");
        assertNotNull(def);
        PetInstance inst = new PetInstance(10, def);
        inst.setScale(9.9f);
        assertEquals(PetInstance.MAX_SCALE, inst.scale(), 1e-4f);
        inst.setScale(0.1f);
        assertEquals(PetInstance.MIN_SCALE, inst.scale(), 1e-4f);

        inst.update(0, 64, 0, 0f, 4.0, 0.05f, false, false, false, false, false, false, PerformanceProfile.HIGH);
        assertEquals(AnimationState.IDLE, inst.controller().stateMachine().current());

        inst.update(1, 64, 0, 0f, 4.0, 0.05f, false, false, true, false, true, false, PerformanceProfile.HIGH);
        assertEquals(AnimationState.FLY, inst.controller().stateMachine().current());

        inst.update(1, 64, 0, 0f, 4.0, 0.05f, true, false, false, false, false, false, PerformanceProfile.HIGH);
        assertEquals(AnimationState.SLEEP, inst.controller().stateMachine().current());
    }

    @Test
    void petManagerPrioritizesLocalPetAndEnforcesProfileCap() {
        PetManager mgr = new PetManager();
        mgr.setLocalOwnerEntityId(1);
        mgr.setPetForOwner(1, PetRegistry.byId("pet_mini_phoenix"));
        mgr.setPetForOwner(2, PetRegistry.byId("pet_mini_bee"));
        mgr.setPetForOwner(3, PetRegistry.byId("pet_floating_wisp"));

        var low = mgr.visiblePets(PerformanceProfile.LOW_END, true);
        assertEquals(1, low.size());
        assertEquals(1, low.get(0).ownerEntityId());

        var selfOnly = mgr.visiblePets(PerformanceProfile.HIGH, false);
        assertEquals(1, selfOnly.size());
        assertEquals(1, selfOnly.get(0).ownerEntityId());

        var all = mgr.visiblePets(PerformanceProfile.HIGH, true);
        assertEquals(3, all.size());
    }
}
