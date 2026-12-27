package com.abysslauncher.essentials.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import org.junit.jupiter.api.Test;

class ModelCacheTest {
    @Test
    void evictsLeastRecentlyUsedEntry() {
        ModelCache cache = new ModelCache(2);
        GeoModel m1 = new GeoModel("m1", 64, 64, List.of(), 0);
        GeoModel m2 = new GeoModel("m2", 64, 64, List.of(), 0);
        GeoModel m3 = new GeoModel("m3", 64, 64, List.of(), 0);

        cache.put("a", m1);
        cache.put("b", m2);
        assertNotNull(cache.get("a")); // touch 'a' so 'b' becomes LRU
        cache.put("c", m3);

        assertEquals(2, cache.size());
        assertNotNull(cache.get("a"));
        assertNull(cache.get("b"));
        assertNotNull(cache.get("c"));
    }
}
