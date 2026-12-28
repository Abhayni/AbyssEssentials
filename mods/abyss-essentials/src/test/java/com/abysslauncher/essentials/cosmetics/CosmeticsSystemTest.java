package com.abysslauncher.essentials.cosmetics;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Comprehensive headless test suite for the Abyss Essentials 105-item 3D Cosmetics System:
 * catalog counts, category minimums, preserved legacy IDs, real .geo.json/.animation.json/
 * .material.json loading, keyframe interpolation, LRU cache bounds, customization clamping,
 * loadout persistence, multiplayer sync codec/validation/rate-limiting, and missing-asset fallback.
 */
final class CosmeticsSystemTest {

    private static final Map<String, Integer> REQUIRED_MINS = Map.of(
            "hats_headwear", 15,
            "wings", 12,
            "back_accessories", 12,
            "shoulder_pets", 10,
            "masks_face", 12,
            "capes", 8,
            "auras_effects", 10,
            "fantasy_helmets", 8,
            "companions", 8,
            "special_accessories", 10
    );

    private static final List<String> PRESERVED_30 = List.of(
            "hat_abyss_cap", "hat_propeller", "hat_royal_crown", "hat_grand_crown",
            "hat_plant_sprout", "hat_frog_hood", "hat_wizard",
            "head_angel_halo", "head_void_halo", "head_cat_ears", "head_demon_horns",
            "face_visor", "face_shades", "face_kitsune_mask",
            "wings_celestial", "wings_cyber", "wings_dragon", "wings_fairy",
            "back_backpack", "back_katana", "back_jetpack",
            "cape_abyss_wave", "cape_magma", "cape_sakura",
            "pet_star_drone", "pet_mini_chick", "pet_void_slime",
            "fx_frost_orbit", "fx_sakura_drift", "fx_ember_ring"
    );

    @Test
    void catalogContains105UniqueFreeCosmeticsMeetingEveryMinimum() {
        assertTrue(CosmeticsCatalog.ITEMS.size() >= 105, "Expected >= 105 cosmetics");
        Set<String> ids = new HashSet<>();
        Set<String> geoHashes = new HashSet<>();

        for (var item : CosmeticsCatalog.ITEMS) {
            assertTrue(ids.add(item.id()), "Duplicate cosmetic id: " + item.id());
            assertFalse(item.geometryHash().isBlank(), "Missing geometryHash on " + item.id());
            assertTrue(geoHashes.add(item.geometryHash()), "Duplicate 3D geometry hash on " + item.id());
            assertTrue(item.cubeCount() >= 5, "Too few cubes on " + item.id() + ": " + item.cubeCount());
        }

        Map<String, Integer> counts = CosmeticsCatalog.categoryCounts();
        for (var e : REQUIRED_MINS.entrySet()) {
            assertTrue(counts.getOrDefault(e.getKey(), 0) >= e.getValue(),
                    "Category " + e.getKey() + " below minimum " + e.getValue());
        }
        for (String legacy : PRESERVED_30) {
            assertNotNull(CosmeticsCatalog.findById(legacy), "Missing preserved legacy cosmetic: " + legacy);
        }
    }

    @Test
    void all105ModelsAnimationsMaterialsAndTexturesExistAndParseCleanly() {
        for (var item : CosmeticsCatalog.ITEMS) {
            var loaded = CosmeticModelLoader.loadFromClasspath(item.id());
            assertNotNull(loaded, "Failed to load cosmetic model: " + item.id());
            assertFalse(loaded.geometry().bones().isEmpty(), "No bones in " + item.id());
            assertTrue(loaded.geometry().totalCubeCount() >= 5, "Fewer than 5 cubes in " + item.id());
            assertNotNull(loaded.material(), "Missing material for " + item.id());
            assertNotNull(loaded.clipForPreset("idle"), "Missing idle animation for " + item.id());
            try (var tex = getClass().getResourceAsStream("/assets/abyss/" + loaded.textureResourcePath())) {
                assertNotNull(tex, "Missing PNG texture for " + item.id());
                byte[] header = tex.readNBytes(8);
                assertEquals((byte) 0x89, header[0]);
                assertEquals('P', (char) header[1]);
                assertEquals('N', (char) header[2]);
                assertEquals('G', (char) header[3]);
            } catch (Exception ex) {
                fail("Texture read failed for " + item.id() + ": " + ex.getMessage());
            }
        }
    }

    @Test
    void wingAnimationInterpolatesSmoothlyAndMissingAssetFailsSafe() {
        var wings = CosmeticModelLoader.loadFromClasspath("wings_celestial");
        assertNotNull(wings);
        var idle = wings.clipForPreset("idle");
        assertNotNull(idle);
        var left = idle.bones().get("wing_left");
        assertNotNull(left);
        var r0 = left.sampleRotation(0f, idle.lengthSec(), true);
        var rMid = left.sampleRotation(idle.lengthSec() * 0.5f, idle.lengthSec(), true);
        assertTrue(Math.abs(rMid.y() - r0.y()) > 10f, "Expected wing flap rotation delta");

        // Safe fallback on missing or malicious IDs
        assertNull(CosmeticModelLoader.loadFromClasspath("../../etc/passwd"));
        assertNull(CosmeticModelLoader.loadFromClasspath("nonexistent_cosmetic_999"));
    }

    @Test
    void modelCacheBoundsEvictionAndMemoizesMissing() {
        CosmeticModelCache cache = new CosmeticModelCache(10);
        for (int i = 0; i < 15; i++) {
            assertNotNull(cache.getOrLoad(CosmeticsCatalog.ITEMS.get(i).id()));
        }
        assertTrue(cache.size() <= 10, "LRU cache exceeded maxEntries");
        assertNull(cache.getOrLoad("missing_item_xyz"));
        long prevMisses = cache.missCount();
        assertNull(cache.getOrLoad("missing_item_xyz"));
        assertEquals(prevMisses, cache.missCount(), "Missing asset should be memoized");
    }

    @Test
    void customizationClampsScaleParticlesAndChoices() {
        CosmeticCustomization clamped = new CosmeticCustomization("  GOLD ", "INVALID", "WEIRD", 999, 5.0f);
        assertEquals("gold", clamped.tintId());
        assertEquals("standard", clamped.materialVariant());
        assertEquals("idle", clamped.animationPreset());
        assertEquals(100, clamped.particlePercent());
        assertEquals(CosmeticCustomization.MAX_SCALE, clamped.scale(), 0.001f);

        CosmeticCustomization low = clamped.withScale(0.1f).withParticles(-10).withMaterial("emissive").withAnimation("special");
        assertEquals(CosmeticCustomization.MIN_SCALE, low.scale(), 0.001f);
        assertEquals(0, low.particlePercent());
        assertEquals("emissive", low.materialVariant());
        assertEquals("special", low.animationPreset());
    }

    @Test
    void loadoutStorePersistsValidatesAndDeletesCleanly(@TempDir Path tmp) {
        Path file = tmp.resolve("cosmetic_loadouts.json");
        CosmeticLoadoutStore store = new CosmeticLoadoutStore(file);
        store.saveLoadout(
                "Arena Set",
                Map.of("hat", "hat_royal_crown", "wings", "wings_phoenix_plume", "back", "bogus_fake_id"),
                Map.of("hat_royal_crown", new CosmeticCustomization("gold", "metallic", "idle", 50, 1.1f))
        );

        CosmeticLoadoutStore reloaded = new CosmeticLoadoutStore(file);
        reloaded.load();
        assertEquals(1, reloaded.list().size());
        var loaded = reloaded.list().get(0);
        assertEquals("Arena Set", loaded.name());
        assertEquals("hat_royal_crown", loaded.equipped().get("hat"));
        assertEquals("wings_phoenix_plume", loaded.equipped().get("wings"));
        assertNull(loaded.equipped().get("back"), "Unknown cosmetic ID must be stripped on save");
        assertEquals("metallic", loaded.customizations().get("hat_royal_crown").materialVariant());
        assertTrue(reloaded.deleteByName("Arena Set"));
        assertTrue(reloaded.list().isEmpty());
    }

    @Test
    void syncProtocolValidatesIdsLimitsSizeAndRateLimitsPlayers() {
        UUID player = UUID.randomUUID();
        String encoded = CosmeticSyncProtocol.encode(
                player,
                Map.of("helmet", "helm_valkyrie", "wings", "wings_dragon", "cape", "unknown_hack"),
                Map.of("wings_dragon", new CosmeticCustomization("amethyst", "emissive", "special", 75, 1.05f)),
                1000L
        );
        assertTrue(encoded.length() < CosmeticSyncProtocol.MAX_PAYLOAD_BYTES);

        CosmeticSyncProtocol sync = new CosmeticSyncProtocol();
        assertTrue(sync.applyRemotePayload(encoded, 1000L));
        var snap = sync.getRemoteState(player);
        assertNotNull(snap);
        assertEquals("helm_valkyrie", snap.equipped().get("helmet"));
        assertEquals("wings_dragon", snap.equipped().get("wings"));
        assertNull(snap.equipped().get("cape"));
        assertEquals("amethyst", snap.customizations().get("wings_dragon").tintId());

        // Rate limit rejects immediate spam (< 500ms)
        assertFalse(sync.applyRemotePayload(encoded, 1200L));
        assertTrue(sync.applyRemotePayload(encoded, 1600L));

        // Wrong protocol version & oversized payloads rejected
        assertNull(CosmeticSyncProtocol.decode("{\"v\":99,\"uuid\":\"" + player + "\"}"));
        assertNull(CosmeticSyncProtocol.decode("x".repeat(CosmeticSyncProtocol.MAX_PAYLOAD_BYTES + 10)));

        sync.removePlayer(player);
        assertNull(sync.getRemoteState(player));
    }

    @Test
    void filterByCategoryAndRarityWorks() {
        var mythics = CosmeticsCatalog.filterByCategoryAndRarity("all", "mythic", "");
        assertTrue(mythics.size() >= 8, "Expected multiple mythic 3D cosmetics");
        var wingsSearch = CosmeticsCatalog.filterByCategoryAndRarity("wings", "all", "phoenix");
        assertEquals(1, wingsSearch.size());
        assertEquals("wings_phoenix_plume", wingsSearch.get(0).id());
    }
}
