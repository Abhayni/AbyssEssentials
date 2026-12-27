package com.abysslauncher.essentials.ui.widget;

import com.abysslauncher.essentials.ui.PlainText;
import com.abysslauncher.essentials.ui.theme.ThemePalette;
import com.abysslauncher.essentials.ui.theme.ThemeRegistry;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.narration.NarrationMessageBuilder;
import net.minecraft.client.gui.widget.PressableWidget;

/**
 * Reusable theme-aware clickable pill button with hover/focus feedback and touch-friendly height.
 */
public final class AbyssButton extends PressableWidget {
    private final Runnable onPress;
    private boolean activeStyle;

    public AbyssButton(int x, int y, int width, int height, String label, boolean activeStyle, Runnable onPress) {
        super(x, y, width, Math.max(height, AbyssUiHelper.minTapHeight()), PlainText.fromUntrusted(label));
        this.activeStyle = activeStyle;
        this.onPress = onPress;
    }

    public void setActiveStyle(boolean activeStyle) {
        this.activeStyle = activeStyle;
    }

    @Override
    public void onPress() {
        if (this.onPress != null) {
            this.onPress.run();
        }
    }

    @Override
    protected void renderWidget(DrawContext context, int mouseX, int mouseY, float delta) {
        ThemePalette p = ThemeRegistry.activePalette();
        boolean highlighted = activeStyle || isHovered() || isFocused();
        int bg = !active ? p.surfaceAlt() : (highlighted ? p.cardActive() : p.card());
        int border = !active ? p.border() : (highlighted ? p.accent() : p.border());
        int fg = !active ? p.textMuted() : (highlighted ? p.textPrimary() : p.textSecondary());
        AbyssUiHelper.drawPill(context, MinecraftClient.getInstance().textRenderer,
                getX(), getY(), getWidth(), getHeight(), bg, border, getMessage().getString(), fg);
    }

    @Override
    protected void appendClickableNarrations(NarrationMessageBuilder builder) {
        appendDefaultNarrations(builder);
    }
}
