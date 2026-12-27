package com.abysslauncher.essentials.emotes;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pure-JVM emote playback state tracker with cooldown enforcement, cancellation,
 * and deterministic elapsed phase computation for future Phase 6 multiplayer sync.
 */
public final class EmoteManager {
    public static final long PLAY_COOLDOWN_MS = 1_500L;
    public static final float MAX_EMOTE_SEC = 30.0f;
    private static final EmoteManager SHARED = new EmoteManager();

    private final Map<Integer, ActiveEmote> activeByEntityId = new ConcurrentHashMap<>();
    private final Map<Integer, Long> lastStartMsByEntity = new ConcurrentHashMap<>();
    private volatile EmotePlayerBridge bridge = new EmotePlayerBridge.VanillaFallbackBridge();

    public static EmoteManager shared() {
        return SHARED;
    }

    public void setBridge(EmotePlayerBridge bridge) {
        if (bridge != null) this.bridge = bridge;
    }

    public EmotePlayerBridge bridge() {
        return bridge;
    }

    /** Attempts to start an emote respecting cooldown unless bypassCooldown is true (remote sync). */
    public StartResult start(int entityId, String emoteId, long nowMs, boolean bypassCooldown) {
        EmoteDefinition def = EmoteRegistry.byId(emoteId);
        if (!bypassCooldown) {
            Long prev = lastStartMsByEntity.get(entityId);
            if (prev != null && (nowMs - prev) < PLAY_COOLDOWN_MS) {
                return new StartResult(false, def, "Emote on cooldown.");
            }
        }
        lastStartMsByEntity.put(entityId, nowMs);
        ActiveEmote active = new ActiveEmote(def, nowMs, def.loop());
        activeByEntityId.put(entityId, active);
        bridge.onEmoteStart(entityId, def, nowMs);
        return new StartResult(true, def, "");
    }

    public void stop(int entityId, String reason) {
        if (activeByEntityId.remove(entityId) != null) {
            bridge.onEmoteStop(entityId, reason == null ? "cancelled" : reason);
        }
    }

    public ActiveEmote activeFor(int entityId, long nowMs) {
        ActiveEmote active = activeByEntityId.get(entityId);
        if (active == null) return null;
        float elapsedSec = active.elapsedSec(nowMs);
        float maxDur = active.definition().loop() ? MAX_EMOTE_SEC : Math.min(MAX_EMOTE_SEC, active.definition().durationSec());
        if (elapsedSec > maxDur) {
            activeByEntityId.remove(entityId);
            bridge.onEmoteStop(entityId, "finished");
            return null;
        }
        return active;
    }

    public void onPlayerMovedOrHurt(int entityId, long nowMs, boolean hurt) {
        ActiveEmote active = activeFor(entityId, nowMs);
        if (active == null) return;
        if (hurt || !active.definition().allowMovement()) {
            stop(entityId, hurt ? "hurt" : "moved");
        }
    }

    public void clearAll() {
        activeByEntityId.clear();
        lastStartMsByEntity.clear();
    }

    public record ActiveEmote(EmoteDefinition definition, long startedAtMs, boolean loop) {
        public float elapsedSec(long nowMs) {
            return Math.max(0f, (nowMs - startedAtMs) / 1000.0f);
        }
    }

    public record StartResult(boolean started, EmoteDefinition definition, String error) {}
}
