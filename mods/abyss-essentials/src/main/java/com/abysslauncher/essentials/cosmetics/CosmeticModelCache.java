package com.abysslauncher.essentials.cosmetics;

import com.abysslauncher.essentials.cosmetics.CosmeticModelData.LoadedCosmetic;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Bounded LRU cache for parsed 3D cosmetic models. Prevents unbounded heap growth on
 * memory-constrained Android Java launchers and tracks missing assets to avoid repeated IO.
 */
public final class CosmeticModelCache {
    public static final int DEFAULT_MAX_MODELS = 128;
    public static final int LOW_DETAIL_MAX_MODELS = 48;

    private final int maxEntries;
    private final Map<String, LoadedCosmetic> lru;
    private final Set<String> missingIds = Collections.synchronizedSet(new HashSet<>());
    private final AtomicLong hits = new AtomicLong();
    private final AtomicLong misses = new AtomicLong();

    public CosmeticModelCache() {
        this(DEFAULT_MAX_MODELS);
    }

    public CosmeticModelCache(int maxEntries) {
        this.maxEntries = Math.max(8, maxEntries);
        this.lru = Collections.synchronizedMap(new LinkedHashMap<>(32, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, LoadedCosmetic> eldest) {
                return size() > CosmeticModelCache.this.maxEntries;
            }
        });
    }

    public LoadedCosmetic getOrLoad(String cosmeticId) {
        if (cosmeticId == null || cosmeticId.isBlank()) return null;
        if (missingIds.contains(cosmeticId)) {
            hits.incrementAndGet();
            return null;
        }
        LoadedCosmetic cached = lru.get(cosmeticId);
        if (cached != null) {
            hits.incrementAndGet();
            return cached;
        }
        misses.incrementAndGet();
        LoadedCosmetic loaded = CosmeticModelLoader.loadFromClasspath(cosmeticId);
        if (loaded == null) {
            missingIds.add(cosmeticId);
            return null;
        }
        lru.put(cosmeticId, loaded);
        return loaded;
    }

    public int size() {
        return lru.size();
    }

    public int maxEntries() {
        return maxEntries;
    }

    public long hitCount() {
        return hits.get();
    }

    public long missCount() {
        return misses.get();
    }

    public void clear() {
        lru.clear();
        missingIds.clear();
    }
}
