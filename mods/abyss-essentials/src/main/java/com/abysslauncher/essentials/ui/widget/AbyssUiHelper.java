package com.abysslauncher.essentials.ui.widget;

import com.abysslauncher.essentials.config.EssentialsConfig;
import com.abysslauncher.essentials.ui.PlainText;
import com.abysslauncher.essentials.ui.theme.ThemePalette;
import com.abysslauncher.essentials.ui.theme.ThemeRegistry;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;

/**
 * Shared theme-aware drawing and responsive layout helpers for Abyss Essentials screens.
 * Supports touch-friendly minimum hit targets for Android Java launchers.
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

    public static void drawPanel(DrawContext context, int x, int y, int w, int h, int accentColor) {
        ThemePalette p = ThemeRegistry.activePalette();
        context.fill(x, y, x + w, y + h, p.surface());
        context.fill(x, y, x + w, y + 3, accentColor);
    }

    public static void drawCard(DrawContext context, int x, int y, int w, int h, boolean active, int stripeColor) {
        ThemePalette p = ThemeRegistry.activePalette();
        context.fill(x, y, x + w, y + h, active ? p.cardActive() : p.card());
        context.fill(x, y, x + 3, y + h, stripeColor);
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
}
