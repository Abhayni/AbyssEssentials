package com.abysslauncher.essentials.ui.widget;

import com.abysslauncher.essentials.config.EssentialsConfig;
import com.abysslauncher.essentials.ui.PlainText;
import com.abysslauncher.essentials.ui.theme.ThemePalette;
import com.abysslauncher.essentials.ui.theme.ThemeRegistry;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;

/**
 * Shared Obsidian + Magma theme-aware drawing primitives for Abyss Essentials screens.
 * Matches the previous AbyssUi window/card/button aesthetic while keeping touch-friendly heights.
 */
public final class AbyssUiHelper {
    public static final int DEFAULT_PILL_HEIGHT = 16;
    public static final int TOUCH_MIN_HEIGHT = 24;

    private AbyssUiHelper() {}

    public static int minTapHeight() {
        return EssentialsConfig.get().touchFriendlyUi ? TOUCH_MIN_HEIGHT : DEFAULT_PILL_HEIGHT;
    }

    public static int responsivePanelWidth(int screenWidth, int maxPreferred, int margin) {
        return Math.max(180, Math.min(maxPreferred, screenWidth - margin * 2));
    }

    public static void drawBorder(DrawContext context, int x, int y, int w, int h, int color) {
        context.fill(x, y, x + w, y + 1, color);
        context.fill(x, y + h - 1, x + w, y + h, color);
        context.fill(x, y, x + 1, y + h, color);
        context.fill(x + w - 1, y, x + w, y + h, color);
    }

    /** Crisp Obsidian + Magma panel with drop shadow, header strip, gradient accent bar & corner highlights. */
    public static void drawPanel(DrawContext context, int x, int y, int w, int h, int accentColor) {
        ThemePalette p = ThemeRegistry.activePalette();
        // Outer soft drop shadow
        context.fill(x - 4, y - 3, x + w + 4, y + h + 5, 0x66000000);
        context.fill(x - 2, y - 1, x + w + 2, y + h + 3, 0x88000000);
        // Main obsidian surface
        context.fill(x, y, x + w, y + h, p.surface());
        // Header band + divider
        int headerH = Math.min(30, Math.max(20, h));
        context.fill(x, y, x + w, y + headerH, p.surfaceAlt());
        context.fill(x, y + headerH, x + w, y + headerH + 1, p.border());
        // Top fiery gradient line
        int leftEnd = 0xFFF43F5E;
        int rightEnd = 0xFFFBBF24;
        context.fillGradient(x, y, x + w / 2, y + 2, leftEnd, accentColor);
        context.fillGradient(x + w / 2, y, x + w, y + 2, accentColor, rightEnd);
        // Outer border + corner highlights
        drawBorder(context, x, y, w, h, p.border());
        context.fill(x, y, x + Math.min(14, w), y + 1, rightEnd);
        context.fill(x + w - Math.min(14, w), y, x + w, y + 1, rightEnd);
        context.fill(x, y + h - 1, x + Math.min(14, w), y + h, accentColor);
        context.fill(x + w - Math.min(14, w), y + h - 1, x + w, y + h, accentColor);
    }

    /** Elevated card box with border and left accent stripe. */
    public static void drawCard(DrawContext context, int x, int y, int w, int h, boolean active, int stripeColor) {
        ThemePalette p = ThemeRegistry.activePalette();
        context.fill(x, y, x + w, y + h, active ? p.cardActive() : p.card());
        drawBorder(context, x, y, w, h, active ? stripeColor : p.border());
        if (stripeColor != 0) {
            context.fill(x, y + 1, x + 3, y + h - 1, stripeColor);
        }
    }

    public static void drawPill(DrawContext context, TextRenderer textRenderer,
                                int x, int y, int w, int h,
                                int bg, int border, String label, int textColor) {
        context.fill(x, y, x + w, y + h, bg);
        drawBorder(context, x, y, w, h, border);
        String safe = PlainText.sanitize(label);
        int textX = x + (w - textRenderer.getWidth(safe)) / 2;
        int textY = y + (h - 8) / 2;
        context.drawTextWithShadow(textRenderer, safe, textX, textY, textColor);
    }

    public static void drawThemedPill(DrawContext context, TextRenderer textRenderer,
                                      int x, int y, int w, int h,
                                      boolean active, String label) {
        ThemePalette p = ThemeRegistry.activePalette();
        drawPill(context, textRenderer, x, y, w, h,
                active ? p.cardActive() : p.surfaceAlt(),
                active ? p.accent() : p.border(),
                label,
                active ? p.textPrimary() : p.textSecondary());
    }

    /** Draws a styled Obsidian + Magma button (replaces vanilla grey ButtonWidget texture). */
    public static void drawStyledButton(DrawContext context, TextRenderer textRenderer,
                                        int x, int y, int w, int h,
                                        String label, boolean enabled, boolean highlighted, boolean primary) {
        ThemePalette p = ThemeRegistry.activePalette();
        int bg;
        int border;
        int fg;
        if (!enabled) {
            bg = 0xAA161012;
            border = 0xFF2B2023;
            fg = p.textMuted();
        } else if (primary) {
            bg = highlighted ? 0xFFFF7B3A : 0xFFE85A1F;
            border = highlighted ? 0xFFFBBF24 : 0xFFFF9A5A;
            fg = 0xFFFFFFFF;
        } else if (highlighted) {
            bg = p.cardActive();
            border = p.accent();
            fg = p.textPrimary();
        } else {
            bg = 0xEE1A1113;
            border = p.border();
            fg = p.textSecondary();
        }
        context.fill(x, y, x + w, y + h, bg);
        drawBorder(context, x, y, w, h, border);
        if (enabled && (primary || highlighted)) {
            context.fill(x + 1, y + 1, x + 3, y + h - 1, primary ? 0xFFFBBF24 : p.accent());
        }
        String safe = PlainText.sanitize(label);
        int textX = x + (w - textRenderer.getWidth(safe)) / 2;
        int textY = y + (h - 8) / 2;
        context.drawTextWithShadow(textRenderer, safe, textX, textY, fg);
    }
}
