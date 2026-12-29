package com.abysslauncher.essentials.cosmetics;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class PackCosmeticsTest {

    @Test
    void loadsAll54PackCosmeticsAnd3ArmorSetsCleanly() {
        assertEquals(74, PackCosmeticCatalog.ITEMS.size(), "Expected 74 imported pack cosmetics (54 deluxe + 14 hats + 6 elytra)");
        assertEquals(3, PackCosmeticCatalog.ARMOR_SETS.size(), "Expected 3 full armor layer sets");

        Set<String> ids = new HashSet<>();
        int totalElements = 0;
        int animated = 0;
        int emissive = 0;
        for (var def : PackCosmeticCatalog.ITEMS) {
            assertTrue(ids.add(def.id()), "Duplicate pack ID: " + def.id());
            var model = PackCosmeticCatalog.getOrLoadModel(def.id());
            assertNotNull(model, "Failed to parse pack model: " + def.id());
            assertFalse(model.elements().isEmpty(), "Empty elements in " + def.id());
            assertFalse(model.textures().isEmpty(), "No textures in " + def.id());
            for (var texPath : model.textures().values()) {
                assertNotNull(PackCosmeticCatalog.class.getResourceAsStream(PackCosmeticCatalog.BASE + texPath),
                        "Missing pack texture " + texPath + " for " + def.id());
            }
            totalElements += model.elements().size();
            if (def.animated()) animated++;
            if (def.emissive()) emissive++;
        }
        assertTrue(totalElements >= 2390, "Expected >= 2390 total pack elements, got " + totalElements);
        assertTrue(animated >= 45, "Expected >= 45 animated pack items, got " + animated);
        assertTrue(emissive >= 12, "Expected >= 12 emissive pack items, got " + emissive);
    }

    @Test
    void armorSetsAndFiltersWorkProperly() {
        for (var a : PackCosmeticCatalog.ARMOR_SETS) {
            assertNotNull(PackCosmeticCatalog.class.getResourceAsStream(PackCosmeticCatalog.BASE + a.layer1()));
            assertNotNull(PackCosmeticCatalog.class.getResourceAsStream(PackCosmeticCatalog.BASE + a.layer2()));
        }
        assertEquals(15, PackCosmeticCatalog.filter("darkwitherset", "").size());
        assertEquals(14, PackCosmeticCatalog.filter("cosmo_pack", "").size());
        assertEquals(13, PackCosmeticCatalog.filter("dragonstone_guardians", "").size());
        assertEquals(12, PackCosmeticCatalog.filter("galaxy_set", "").size());
        assertEquals(20, PackCosmeticCatalog.filter("classic_assets", "").size());
        assertTrue(PackCosmeticCatalog.filter("all", "wings").size() >= 3);
    }

    @Test
    void flipbookMetaComputesSmoothFrameIndices() {
        var meta = new PackCosmeticData.FlipbookMeta(8, 2, true);
        assertEquals(0, meta.currentFrame(0));
        assertEquals(1, meta.currentFrame(120));
        assertEquals(4, meta.currentFrame(420));
        float prog = meta.frameProgress(150);
        assertTrue(prog >= 1.0f && prog < 2.0f);
        assertEquals(0, PackCosmeticData.FlipbookMeta.STATIC.currentFrame(9999));
    }
}
