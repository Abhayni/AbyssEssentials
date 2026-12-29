package com.abysslauncher.essentials.ui.widget;

import com.abysslauncher.essentials.ui.PlainText;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.narration.NarrationMessageBuilder;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.PressableWidget;
import net.minecraft.text.Text;

/**
 * Reusable Obsidian + Magma styled clickable button (zero vanilla grey button textures!).
 * Also provides styled(...) returning a ButtonWidget subclass so existing screens adopt the
 * sleek previous Abyss UI with minimal changes.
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

    /** Creates a ButtonWidget rendered with the crisp Obsidian + Magma style. */
    public static ButtonWidget styled(Text message, ButtonWidget.PressAction onPress,
                                      int x, int y, int width, int height) {
        return styled(message, onPress, x, y, width, height, false);
    }

    /** Creates a ButtonWidget rendered with the crisp Essential Slate style (optional blue primary glow). */
    public static ButtonWidget styled(Text message, ButtonWidget.PressAction onPress,
                                      int x, int y, int width, int height, boolean primary) {
        return styledDynamic(message, onPress, x, y, width, height, () -> primary);
    }

    /** Creates a ButtonWidget whose primary/active highlight updates live every frame without rebuilding the screen. */
    public static ButtonWidget styledDynamic(Text message, ButtonWidget.PressAction onPress,
                                             int x, int y, int width, int height,
                                             java.util.function.BooleanSupplier isActive) {
        return new ButtonWidget(x, y, width, height, message, onPress, java.util.function.Supplier::get) {
            @Override
            protected void renderWidget(DrawContext context, int mouseX, int mouseY, float delta) {
                boolean hl = isHovered() || isFocused();
                AbyssUiHelper.drawStyledButton(
                        context,
                        MinecraftClient.getInstance().textRenderer,
                        getX(), getY(), getWidth(), getHeight(),
                        getMessage().getString(),
                        this.active,
                        hl,
                        isActive != null && isActive.getAsBoolean()
                );
            }
        };
    }

    /**
     * Creates a sleek Essential-style button with left-aligned label and right-aligned crisp pixel icon.
     * Eliminates trailing-space alignment bugs and prevents text/icon overlap on any GUI scale.
     */
    public static ButtonWidget styledIcon(Text message, ButtonWidget.PressAction onPress,
                                          int x, int y, int width, int height,
                                          boolean primary, EssentialUi.Icon icon, int iconColor) {
        return new ButtonWidget(x, y, width, height, message, onPress, java.util.function.Supplier::get) {
            @Override
            protected void renderWidget(DrawContext context, int mouseX, int mouseY, float delta) {
                boolean hl = isHovered() || isFocused();
                EssentialUi.BevelStyle style = primary ? EssentialUi.BevelStyle.BLUE : EssentialUi.BevelStyle.DARK;
                EssentialUi.drawBevelButton(context, MinecraftClient.getInstance().textRenderer,
                        getX(), getY(), getWidth(), getHeight(), "", style, hl, this.active);
                var tr = MinecraftClient.getInstance().textRenderer;
                String safe = PlainText.sanitize(getMessage().getString());
                int maxLabelW = Math.max(12, getWidth() - 26);
                while (safe.length() > 1 && tr.getWidth(safe) > maxLabelW) {
                    safe = safe.substring(0, safe.length() - 2) + "…";
                }
                int textY = getY() + (getHeight() - 8) / 2;
                int fg = this.active ? (primary ? 0xFFFFFFFF : EssentialUi.TEXT_WHITE) : EssentialUi.TEXT_MUTED;
                context.drawTextWithShadow(tr, safe, getX() + 7, textY, fg);
                if (icon != null) {
                    EssentialUi.drawIcon(context, icon, getX() + getWidth() - 10, getY() + getHeight() / 2,
                            this.active ? iconColor : EssentialUi.TEXT_MUTED);
                }
            }
        };
    }

    @Override
    public void onPress() {
        if (this.onPress != null) {
            this.onPress.run();
        }
    }

    @Override
    protected void renderWidget(DrawContext context, int mouseX, int mouseY, float delta) {
        boolean highlighted = activeStyle || isHovered() || isFocused();
        AbyssUiHelper.drawStyledButton(
                context,
                MinecraftClient.getInstance().textRenderer,
                getX(), getY(), getWidth(), getHeight(),
                getMessage().getString(),
                this.active,
                highlighted,
                activeStyle
        );
    }

    @Override
    protected void appendClickableNarrations(NarrationMessageBuilder builder) {
        appendDefaultNarrations(builder);
    }
}
