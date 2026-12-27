package com.abysslauncher.essentials.ui.theme;

/**
 * Pure-JVM semantic ARGB color palette for Abyss Essentials screens.
 * Keeps every screen consistent across PC and Android without hardcoded hex literals.
 */
public record ThemePalette(
        int bgOverlay,
        int surface,
        int surfaceAlt,
        int card,
        int cardActive,
        int accent,
        int accentAlt,
        int border,
        int textPrimary,
        int textSecondary,
        int textMuted,
        int success,
        int warning,
        int danger,
        int info
) {
    /** Computes WCAG 2.1 relative luminance for an ARGB integer (alpha ignored). */
    public static double relativeLuminance(int argb) {
        double r = linearize(((argb >>> 16) & 0xFF) / 255.0);
        double g = linearize(((argb >>> 8) & 0xFF) / 255.0);
        double b = linearize((argb & 0xFF) / 255.0);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    /** Computes WCAG 2.1 contrast ratio between two ARGB colors (1.0 .. 21.0). */
    public static double contrastRatio(int colorA, int colorB) {
        double l1 = relativeLuminance(colorA);
        double l2 = relativeLuminance(colorB);
        double lighter = Math.max(l1, l2);
        double darker = Math.min(l1, l2);
        return (lighter + 0.05) / (darker + 0.05);
    }

    public boolean hasReadablePrimaryContrast() {
        return contrastRatio(textPrimary, card) >= 4.5 && contrastRatio(textPrimary, surface) >= 4.5;
    }

    private static double linearize(double channel) {
        return channel <= 0.03928 ? channel / 12.92 : Math.pow((channel + 0.055) / 1.055, 2.4);
    }
}
