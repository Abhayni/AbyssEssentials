package com.abysslauncher.essentials.sync;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Pure-JVM bounded token-bucket rate limiter matching the abyss_sync_v1 spec:
 * - state_patch: burst 3, refill 1 / 2s
 * - emote_start: burst 1, cooldown 1.5s
 * - snapshot_req: burst 1, cooldown 5s
 * - visibility: burst 1, cooldown 2s
 */
public final class SyncRateLimiter {
    private static final int MAX_TRACKED_KEYS = 512;
    private final Map<String, Bucket> buckets = new LinkedHashMap<>(64, 0.75f, true);

    public synchronized boolean tryAcquire(String key, String messageType, long nowMs) {
        Rule rule = ruleFor(messageType);
        if (rule == null) return true;
        String bucketKey = (key == null ? "local" : key) + ":" + messageType;
        Bucket bucket = buckets.get(bucketKey);
        if (bucket == null) {
            evictIfNeeded();
            bucket = new Bucket(rule.burst - 1.0, nowMs);
            buckets.put(bucketKey, bucket);
            return true;
        }
        long elapsed = Math.max(0L, nowMs - bucket.lastRefillMs);
        double refilled = Math.min(rule.burst, bucket.tokens + (elapsed / (double) rule.intervalMs));
        bucket.lastRefillMs = nowMs;
        if (refilled >= 1.0) {
            bucket.tokens = refilled - 1.0;
            return true;
        }
        bucket.tokens = refilled;
        return false;
    }

    public synchronized void clear() {
        buckets.clear();
    }

    public synchronized int trackedCount() {
        return buckets.size();
    }

    private void evictIfNeeded() {
        while (buckets.size() >= MAX_TRACKED_KEYS) {
            Iterator<String> it = buckets.keySet().iterator();
            if (!it.hasNext()) break;
            it.next();
            it.remove();
        }
    }

    public static Rule ruleFor(String messageType) {
        return switch (messageType) {
            case "state_patch" -> new Rule(3, 2_000L);
            case "emote_start" -> new Rule(1, 1_500L);
            case "snapshot_req" -> new Rule(1, 5_000L);
            case "visibility" -> new Rule(1, 2_000L);
            default -> null;
        };
    }

    public record Rule(int burst, long intervalMs) {}

    private static final class Bucket {
        double tokens;
        long lastRefillMs;

        Bucket(double tokens, long lastRefillMs) {
            this.tokens = tokens;
            this.lastRefillMs = lastRefillMs;
        }
    }
}
