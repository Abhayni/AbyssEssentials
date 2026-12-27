package com.abysslauncher.essentials.model;

import com.abysslauncher.essentials.config.PerformanceProfile;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Bounded access-ordered LRU cache for parsed GeoModel instances.
 * Shared read-only across all players wearing the same cosmetic.
 */
public final class ModelCache {
    private static final ModelCache SHARED = new ModelCache(PerformanceProfile.HIGH.maxCachedModels);

    private final Map<String, GeoModel> lru = new LinkedHashMap<>(32, 0.75f, true);
    private volatile int maxEntries;

    public ModelCache(int maxEntries) {
        this.maxEntries = Math.max(1, maxEntries);
    }

    public static ModelCache shared() {
        return SHARED;
    }

    public synchronized void setMaxEntries(int maxEntries) {
        this.maxEntries = Math.max(1, maxEntries);
        evictIfNeeded();
    }

    public synchronized GeoModel get(String key) {
        if (key == null || key.isBlank()) return null;
        return lru.get(key);
    }

    public synchronized void put(String key, GeoModel model) {
        if (key == null || key.isBlank() || model == null) return;
        lru.put(key, model);
        evictIfNeeded();
    }

    /** Parses and caches a model from JSON text if not already cached. */
    public synchronized GeoModel getOrParse(String key, String jsonText, PerformanceProfile budget) {
        if (key == null || key.isBlank()) return null;
        GeoModel existing = lru.get(key);
        if (existing != null) return existing;
        GeoModelParser.ParseResult res = GeoModelParser.parse(jsonText, budget);
        if (!res.ok()) return null;
        lru.put(key, res.model());
        evictIfNeeded();
        return res.model();
    }

    /** Loads a bundled classpath resource model (e.g. /assets/abyss_essentials/models/cosmetics/wings.geo.json). */
    public synchronized GeoModel getOrLoadResource(String modelId, PerformanceProfile budget) {
        if (modelId == null || modelId.isBlank()) return null;
        GeoModel existing = lru.get(modelId);
        if (existing != null) return existing;
        String resourcePath = "/assets/abyss_essentials/models/cosmetics/" + modelId + ".geo.json";
        try (InputStream in = ModelCache.class.getResourceAsStream(resourcePath)) {
            if (in == null) return null;
            byte[] bytes = in.readNBytes(GeoModelParser.MAX_BYTES + 1);
            if (bytes.length > GeoModelParser.MAX_BYTES) return null;
            String json = new String(bytes, StandardCharsets.UTF_8);
            return getOrParse(modelId, json, budget);
        } catch (IOException ex) {
            return null;
        }
    }

    public synchronized int size() {
        return lru.size();
    }

    public synchronized void clear() {
        lru.clear();
    }

    private void evictIfNeeded() {
        var it = lru.entrySet().iterator();
        while (lru.size() > maxEntries && it.hasNext()) {
            it.next();
            it.remove();
        }
    }
}
