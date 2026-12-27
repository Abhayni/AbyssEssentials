package com.abysslauncher.essentials.animation;

import java.util.Locale;

/**
 * Fixed allowlist of pure-math easing curves (replaces arbitrary Molang/JS expressions).
 */
public enum Easing {
    LINEAR,
    STEP,
    EASE_IN_OUT_SINE,
    EASE_OUT_QUAD,
    EASE_IN_OUT_CUBIC,
    BOUNCE_OUT;

    public float apply(float rawT) {
        float t = clamp01(rawT);
        return switch (this) {
            case LINEAR -> t;
            case STEP -> t < 1.0f ? 0.0f : 1.0f;
            case EASE_IN_OUT_SINE -> (float) (-(Math.cos(Math.PI * t) - 1.0) * 0.5);
            case EASE_OUT_QUAD -> 1.0f - (1.0f - t) * (1.0f - t);
            case EASE_IN_OUT_CUBIC -> t < 0.5f
                    ? 4.0f * t * t * t
                    : 1.0f - (float) Math.pow(-2.0f * t + 2.0f, 3) * 0.5f;
            case BOUNCE_OUT -> bounceOut(t);
        };
    }

    public static Easing fromName(String raw) {
        if (raw == null || raw.isBlank()) return LINEAR;
        String clean = raw.trim().toLowerCase(Locale.ROOT);
        return switch (clean) {
            case "step" -> STEP;
            case "catmullrom", "ease_in_out_sine", "sine" -> EASE_IN_OUT_SINE;
            case "ease_out_quad", "quad" -> EASE_OUT_QUAD;
            case "ease_in_out_cubic", "cubic" -> EASE_IN_OUT_CUBIC;
            case "bounce", "bounce_out" -> BOUNCE_OUT;
            default -> LINEAR;
        };
    }

    public static float clamp01(float v) {
        if (!Float.isFinite(v) || v <= 0.0f) return 0.0f;
        return Math.min(1.0f, v);
    }

    private static float bounceOut(float t) {
        final float n1 = 7.5625f;
        final float d1 = 2.75f;
        if (t < 1.0f / d1) {
            return n1 * t * t;
        } else if (t < 2.0f / d1) {
            t -= 1.5f / d1;
            return n1 * t * t + 0.75f;
        } else if (t < 2.5f / d1) {
            t -= 2.25f / d1;
            return n1 * t * t + 0.9375f;
        } else {
            t -= 2.625f / d1;
            return n1 * t * t + 0.984375f;
        }
    }
}
