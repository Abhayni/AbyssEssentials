package com.abysslauncher.essentials.cosmetics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.abysslauncher.essentials.config.PerformanceProfile;
import com.abysslauncher.essentials.model.ModelCache;
import com.abysslauncher.essentials.render.CosmeticRenderState;
import com.abysslauncher.essentials.render.RenderBudgetTracker;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CosmeticRegistryTest {
    @Test
    void allBuiltInCosmeticsAreFreeAndResolveToValidModels() {
        var all = CosmeticRegistry.all();
        assertTrue(all.size() >= 20);
        ModelCache cache = new ModelCache(32);
        for (CosmeticDefinition def : all) {
            assertTrue(def.isFree(), "Cosmetic must remain 100% free: " + def.id());
            assertNotNull(cache.getOrLoadResource(def.modelId(), PerformanceProfile.HIGH),
                    "Missing geo model for cosmetic: " + def.id() + " -> " + def.modelId());
        }
    }

    @Test
    void fallbackResolvesUnknownRemoteIdsBySlotAndUpdatesRenderState() {
        var wings = CosmeticRegistry.resolveOrFallback("wings", "wings_future_drop");
        assertNotNull(wings);
        assertEquals("wings", wings.modelId());
        assertNull(CosmeticRegistry.resolveOrFallback("unknown_slot", "foo"));

        CosmeticRenderState.clearAll();
        CosmeticRenderState.setLocalPlayerEntityId(77);
        CosmeticRenderState.updateLocalPlayerEquipped(Map.of("wings", "wings_magma_inferno", "head", "hat_solar_halo"));
        assertEquals(2, CosmeticRenderState.forEntity(77).size());
        CosmeticRenderState.clearAll();
        assertEquals(0, CosmeticRenderState.forEntity(77).size());
    }

    @Test
    void renderBudgetTrackerEnforcesProfileLimits() {
        RenderBudgetTracker budget = new RenderBudgetTracker();
        budget.beginFrame();
        assertTrue(budget.tryClaimPetSlot(PerformanceProfile.LOW_END));
        assertFalse(budget.tryClaimPetSlot(PerformanceProfile.LOW_END));
        assertTrue(budget.withinDistance(100.0, PerformanceProfile.LOW_END));
        assertFalse(budget.withinDistance(900.0, PerformanceProfile.LOW_END));
        assertTrue(budget.withinDistance(900.0, PerformanceProfile.HIGH));
    }
}
