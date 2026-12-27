package com.abysslauncher.essentials.ui.studio;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

final class StudioLoadoutStoreTest {
    @TempDir
    Path tempDir;

    @Test
    void saveAndLoadRoundTripPreservesLoadouts() {
        Path file = tempDir.resolve("loadouts.json");
        List<StudioLoadoutStore.Loadout> list = new ArrayList<>();
        Map<String, String> equipped = new LinkedHashMap<>();
        equipped.put("wings", "abyss_void_wings");
        equipped.put("halo", "abyss_crown_halo");

        var res = StudioLoadoutStore.upsert(list, "Night §cRider\n", equipped, "neon_abyss", 123456L);
        assertTrue(res.ok());
        assertEquals("Night Rider", res.loadout().name());
        assertTrue(StudioLoadoutStore.save(file, list));

        List<StudioLoadoutStore.Loadout> loaded = StudioLoadoutStore.load(file);
        assertEquals(1, loaded.size());
        assertEquals("Night Rider", loaded.get(0).name());
        assertEquals("neon_abyss", loaded.get(0).themeId());
        assertEquals("abyss_void_wings", loaded.get(0).equipped().get("wings"));
        assertEquals("abyss_crown_halo", loaded.get(0).equipped().get("halo"));
    }

    @Test
    void upsertOverwritesCaseInsensitiveMatchAndFiltersUnsafeIds() {
        List<StudioLoadoutStore.Loadout> list = new ArrayList<>();
        Map<String, String> bad = new LinkedHashMap<>();
        bad.put("wings", "https://evil.example/a.json");
        bad.put("../escape", "abyss_halo");
        bad.put("head", "abyss_crown");

        var first = StudioLoadoutStore.upsert(list, "Explorer", bad, "INVALID THEME!", 100L);
        assertTrue(first.ok());
        assertEquals(1, first.loadout().equipped().size());
        assertEquals("abyss_crown", first.loadout().equipped().get("head"));
        assertEquals("obsidian_magma", first.loadout().themeId());

        Map<String, String> updated = Map.of("back", "abyss_pack");
        var second = StudioLoadoutStore.upsert(list, "explorer", updated, "frost_deep", 200L);
        assertTrue(second.ok());
        assertEquals(1, list.size());
        assertEquals("frost_deep", list.get(0).themeId());
        assertEquals("abyss_pack", list.get(0).equipped().get("back"));
    }

    @Test
    void enforcesMaxLoadoutsAndMaxFileBytesAndRemove() throws Exception {
        List<StudioLoadoutStore.Loadout> list = new ArrayList<>();
        for (int i = 0; i < StudioLoadoutStore.MAX_LOADOUTS; i++) {
            assertTrue(StudioLoadoutStore.upsert(list, "Set " + i, Map.of("head", "abyss_crown"), "obsidian_magma", i).ok());
        }
        var overflow = StudioLoadoutStore.upsert(list, "Extra", Map.of(), "obsidian_magma", 999L);
        assertFalse(overflow.ok());
        assertEquals(StudioLoadoutStore.MAX_LOADOUTS, list.size());

        assertTrue(StudioLoadoutStore.removeByName(list, "set 0"));
        assertEquals(StudioLoadoutStore.MAX_LOADOUTS - 1, list.size());

        Path oversized = tempDir.resolve("big.json");
        Files.writeString(oversized, "x".repeat((int) StudioLoadoutStore.MAX_FILE_BYTES + 1), StandardCharsets.UTF_8);
        assertTrue(StudioLoadoutStore.load(oversized).isEmpty());
    }
}
