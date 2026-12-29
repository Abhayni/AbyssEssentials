package com.abysslauncher.essentials.ui.widget;

import com.abysslauncher.essentials.config.EssentialsConfig;
import com.abysslauncher.essentials.ui.PlainText;
import com.abysslauncher.essentials.ui.theme.ThemePalette;
import com.abysslauncher.essentials.ui.theme.ThemeRegistry;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;

/**
 * Shared Essential-style dark slate drawing primitives (matte charcoal, crisp 1px bevel borders,
 * electric blue primary accents, touch-friendly minimum heights). Respects active ThemePalette.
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

    /** Crisp Essential-style matte charcoal window panel with elevated header bar & bevel border. */
    public static void drawPanel(DrawContext context, int x, int y, int w, int h, int accentColor) {
        ThemePalette p = ThemeRegistry.activePalette();
        // Subtle outer drop shadow
        context.fill(x - 3, y - 2, x + w + 3, y + h + 4, 0x66000000);
        // Main dark slate surface
        context.fill(x, y, x + w, y + h, p.surface());
        // Elevated header bar + divider
        int headerH = Math.min(28, Math.max(20, h));
        context.fill(x, y, x + w, y + headerH, p.surfaceAlt());
        context.fill(x, y + headerH, x + w, y + headerH + 1, p.border());
        // Crisp 1px top accent line (honors selected theme; electric blue on Essential Slate)
        context.fill(x, y, x + w, y + 2, accentColor);
        // Clean outer 1px bevel frame
        drawBorder(context, x, y, w, h, EssentialUi.BORDER_LIGHT);
        drawBorder(context, x - 1, y - 1, w + 2, h + 2, EssentialUi.BORDER_DARK);
    }

    /** Sleek bordered card with optional left indicator bar when active. */
    public static void drawCard(DrawContext context, int x, int y, int w, int h, boolean active, int stripeColor) {
        ThemePalette p = ThemeRegistry.activePalette();
        context.fill(x, y, x + w, y + h, active ? p.cardActive() : p.card());
        drawBorder(context, x, y, w, h, active ? stripeColor : p.border());
        if (stripeColor != 0) {
            context.fill(x + 1, y + 1, x + 3, y + h - 1, stripeColor);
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
        EssentialUi.drawBevelButton(context, textRenderer, x, y, w, h, label,
                active ? EssentialUi.BevelStyle.ACTIVE : EssentialUi.BevelStyle.DARK, false, true);
    }

    /** Draws a crisp Essential-style 1px beveled button (Neutral Dark or Electric Blue primary). */
    public static void drawStyledButton(DrawContext context, TextRenderer textRenderer,
                                        int x, int y, int w, int h,
                                        String label, boolean enabled, boolean highlighted, boolean primary) {
        EssentialUi.BevelStyle style = primary ? EssentialUi.BevelStyle.BLUE : EssentialUi.BevelStyle.DARK;
        EssentialUi.drawBevelButton(context, textRenderer, x, y, w, h, label, style, highlighted, enabled);
    }
}
