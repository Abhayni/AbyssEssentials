package com.abysslauncher.essentials.cosmetics;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pure Java active emote state & deterministic 3D bone pose evaluator.
 * Shared across:
 *   - In-game local player (via PlayerEntityModelMixin)
 *   - Remote multiplayer players (UUID-keyed state map)
 *   - Title Screen / Pause Menu / Wardrobe Studio / EmotesScreen 3D preview
 */
public final class EmoteState {
    private static final float BLEND_IN_SEC = 0.18f;
    private static final float BLEND_OUT_SEC = 0.22f;

    public record EmotePose(
            float weight,
            float headPitch, float headYaw, float headRoll,
            float bodyPitch, float bodyYaw, float bodyRoll,
            float rArmPitch, float rArmYaw, float rArmRoll,
            float lArmPitch, float lArmYaw, float lArmRoll,
            float rLegPitch, float rLegRoll,
            float lLegPitch, float lLegRoll,
            float bodyOffsetY
    ) {
        public static final EmotePose NONE = new EmotePose(
                0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f
        );
    }

    public record ActiveEmote(String emoteId, long startTimeMs) {}

    private static volatile ActiveEmote localActive;
    private static final Map<UUID, ActiveEmote> REMOTE_ACTIVE = new ConcurrentHashMap<>();

    private EmoteState() {}

    public static void playLocal(String emoteId) {
        playLocal(emoteId, System.currentTimeMillis());
    }

    public static void playLocal(String emoteId, long nowMs) {
        EmoteCatalog.EmoteDef def = EmoteCatalog.findById(emoteId);
        localActive = new ActiveEmote(def.id(), nowMs);
    }

    public static void stopLocal() {
        localActive = null;
    }

    public static ActiveEmote getLocalActive() {
        return localActive;
    }

    public static String getLocalEmoteId(long nowMs) {
        ActiveEmote act = localActive;
        if (act == null) return null;
        EmoteCatalog.EmoteDef def = EmoteCatalog.findById(act.emoteId());
        float elapsed = (nowMs - act.startTimeMs()) / 1000f;
        if (!def.loop() && elapsed >= def.durationSec()) {
            localActive = null;
            return null;
        }
        return act.emoteId();
    }

    public static void setRemote(UUID uuid, String emoteId, long nowMs) {
        if (uuid == null) return;
        if (emoteId == null || emoteId.isBlank()) {
            REMOTE_ACTIVE.remove(uuid);
            return;
        }
        if (EmoteCatalog.exists(emoteId)) {
            REMOTE_ACTIVE.put(uuid, new ActiveEmote(emoteId, nowMs));
        }
    }

    public static void clearRemote(UUID uuid) {
        if (uuid != null) REMOTE_ACTIVE.remove(uuid);
    }

    public static boolean hasRemote(UUID uuid) {
        return uuid != null && REMOTE_ACTIVE.containsKey(uuid);
    }

    /** Samples a looping preview pose for any emote ID (used in Studio cards & Circular Wheel without affecting active player state). */
    public static EmotePose sampleEmotePreview(String emoteId, long nowMs) {
        if (emoteId == null || !EmoteCatalog.exists(emoteId)) return EmotePose.NONE;
        EmoteCatalog.EmoteDef def = EmoteCatalog.findById(emoteId);
        float dur = Math.max(0.2f, def.durationSec());
        float t = ((nowMs % Math.round(dur * 1000f)) / 1000f);
        float p = Math.max(0f, Math.min(1f, t / dur));
        return evaluate(def.id(), t, p, 1.0f);
    }

    public static EmotePose sampleLocal(long nowMs) {
        ActiveEmote act = localActive;
        if (act == null) return EmotePose.NONE;
        EmotePose p = sample(act, nowMs);
        if (p.weight() <= 0.0001f) {
            localActive = null;
        }
        return p;
    }

    public static EmotePose sampleRemote(UUID uuid, long nowMs) {
        if (uuid == null) return EmotePose.NONE;
        ActiveEmote act = REMOTE_ACTIVE.get(uuid);
        if (act == null) return EmotePose.NONE;
        EmotePose p = sample(act, nowMs);
        if (p.weight() <= 0.0001f) {
            REMOTE_ACTIVE.remove(uuid);
        }
        return p;
    }

    public static EmotePose sample(ActiveEmote act, long nowMs) {
        if (act == null) return EmotePose.NONE;
        EmoteCatalog.EmoteDef def = EmoteCatalog.findById(act.emoteId());
        float elapsed = Math.max(0f, (nowMs - act.startTimeMs()) / 1000f);
        if (!def.loop() && elapsed >= def.durationSec()) {
            return EmotePose.NONE;
        }
        float w = 1f;
        if (elapsed < BLEND_IN_SEC) {
            w = smooth(elapsed / BLEND_IN_SEC);
        } else if (!def.loop() && elapsed > def.durationSec() - BLEND_OUT_SEC) {
            w = smooth((def.durationSec() - elapsed) / BLEND_OUT_SEC);
        }
        float t = def.loop() ? (elapsed % def.durationSec()) : elapsed;
        float p = Math.max(0f, Math.min(1f, t / Math.max(0.05f, def.durationSec())));
        return evaluate(def.id(), t, p, w);
    }

    private static EmotePose evaluate(String id, float t, float p, float w) {
        return switch (id) {
            case "emote_cosmic_wave" -> new EmotePose(
                    w,
                    -0.08f, 0.14f, (float) Math.sin(t * 6.0f) * 0.10f,
                    0f, -0.10f, 0.05f,
                    -2.55f, 0f, 0.55f + (float) Math.sin(t * 10.5f) * 0.42f,
                    0.12f, 0f, -0.12f,
                    0f, 0f, 0f, 0f,
                    (float) Math.sin(t * 5.2f) * -0.5f
            );
            case "emote_star_dance" -> {
                float beat = t * 7.8f;
                yield new EmotePose(
                        w,
                        (float) Math.sin(beat * 0.5f) * 0.12f, (float) Math.sin(beat * 0.5f) * 0.25f, (float) Math.sin(beat) * 0.14f,
                        0.08f, (float) Math.sin(beat * 0.5f) * 0.28f, (float) Math.sin(beat) * 0.12f,
                        -1.55f + (float) Math.sin(beat) * 0.65f, 0.2f, 0.45f + (float) Math.cos(beat) * 0.28f,
                        -1.55f - (float) Math.sin(beat) * 0.65f, -0.2f, -0.45f - (float) Math.cos(beat) * 0.28f,
                        (float) Math.sin(beat) * 0.42f, 0.06f,
                        -(float) Math.sin(beat) * 0.42f, -0.06f,
                        Math.abs((float) Math.sin(beat)) * -1.4f
                );
            }
            case "emote_void_backflip" -> {
                float flip = -(float) (p * Math.PI * 2.0);
                float lift = (float) Math.sin(p * Math.PI) * -9.0f;
                yield new EmotePose(
                        w,
                        0.2f, 0f, 0f,
                        flip, 0f, 0f,
                        -2.6f, 0f, 0.35f,
                        -2.6f, 0f, -0.35f,
                        0.9f * (float) Math.sin(p * Math.PI), 0f,
                        0.9f * (float) Math.sin(p * Math.PI), 0f,
                        lift
                );
            }
            case "emote_magma_flex" -> {
                float pump = (float) Math.sin(t * 6.5f) * 0.14f;
                yield new EmotePose(
                        w,
                        -0.12f, 0f, 0f,
                        -0.08f, 0f, 0f,
                        -1.65f + pump, -0.28f, 1.45f,
                        -1.65f + pump, 0.28f, -1.45f,
                        -0.08f, 0.10f,
                        -0.08f, -0.10f,
                        0f
                );
            }
            case "emote_soul_salute" -> new EmotePose(
                    w,
                    -0.08f, 0f, 0f,
                    0f, 0f, 0f,
                    -2.15f, -0.65f, 0.32f,
                    0.08f, 0f, -0.08f,
                    0f, 0.04f, 0f, -0.04f,
                    0f
            );
            case "emote_sakura_bow" -> {
                float depth = (float) Math.sin(p * Math.PI);
                yield new EmotePose(
                        w,
                        0.45f * depth, 0f, 0f,
                        0.68f * depth, 0f, 0f,
                        0.28f * depth, 0.25f * depth, -0.18f * depth,
                        0.28f * depth, -0.25f * depth, 0.18f * depth,
                        -0.05f * depth, 0f,
                        -0.05f * depth, 0f,
                        1.4f * depth
                );
            }
            case "emote_victory_spark" -> {
                float jump = Math.abs((float) Math.sin(t * 6.8f));
                yield new EmotePose(
                        w,
                        -0.24f, (float) Math.sin(t * 3.4f) * 0.2f, 0f,
                        -0.05f, 0f, (float) Math.sin(t * 3.4f) * 0.06f,
                        -2.85f, 0f, 0.48f + jump * 0.16f,
                        -2.85f, 0f, -0.48f - jump * 0.16f,
                        0.20f * jump, 0.08f,
                        -0.20f * jump, -0.08f,
                        -2.6f * jump
                );
            }
            case "emote_abyss_clap" -> {
                float clap = Math.abs((float) Math.sin(t * 9.5f));
                yield new EmotePose(
                        w,
                        0.08f, 0f, 0f,
                        0.06f, 0f, 0f,
                        -1.22f, -0.52f + clap * 0.34f, -0.08f,
                        -1.22f, 0.52f - clap * 0.34f, 0.08f,
                        0f, 0f, 0f, 0f,
                        -0.25f * clap
                );
            }
            case "emote_chill_sit" -> new EmotePose(
                    w,
                    0.06f, (float) Math.sin(t * 1.4f) * 0.18f, 0f,
                    0.06f, 0f, 0f,
                    -0.48f, 0f, 0.12f,
                    -0.48f, 0f, -0.12f,
                    -1.42f, 0.18f,
                    -1.42f, -0.18f,
                    10.2f
            );
            case "emote_royal_point" -> new EmotePose(
                    w,
                    -0.05f, -0.18f, 0f,
                    0.04f, -0.22f, 0f,
                    -1.56f, -0.12f, 0.08f,
                    0.22f, 0f, -0.22f,
                    -0.12f, 0.05f,
                    0.12f, -0.05f,
                    0f
            );
            case "emote_shrug_it_off" -> {
                float pulse = (float) Math.sin(t * 4.5f) * 0.12f;
                yield new EmotePose(
                        w,
                        0.06f, 0f, 0.24f,
                        0f, 0f, 0f,
                        -0.78f, 0.35f, 0.88f + pulse,
                        -0.78f, -0.35f, -0.88f - pulse,
                        0f, 0.05f, 0f, -0.05f,
                        -0.6f * (0.5f + pulse)
                );
            }
            case "emote_sleep_float" -> {
                float drift = (float) Math.sin(t * 2.2f);
                yield new EmotePose(
                        w,
                        0.28f, 0f, 0.22f,
                        -1.35f, 0f, 0.08f,
                        -1.15f, 0f, 0.45f,
                        -1.15f, 0f, -0.45f,
                        0.15f + drift * 0.08f, 0.05f,
                        -0.15f - drift * 0.08f, -0.05f,
                        2.0f + drift * 1.6f
                );
            }
            default -> EmotePose.NONE;
        };
    }

    private static float smooth(float x) {
        float c = Math.max(0f, Math.min(1f, x));
        return c * c * (3f - 2f * c);
    }

    public static float lerp(float base, float target, float weight) {
        return base + (target - base) * weight;
    }
}
