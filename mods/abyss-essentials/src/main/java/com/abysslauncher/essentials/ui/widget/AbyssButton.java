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

    /** Creates a ButtonWidget rendered with the crisp Obsidian + Magma style (optional primary orange glow). */
    public static ButtonWidget styled(Text message, ButtonWidget.PressAction onPress,
                                      int x, int y, int width, int height, boolean primary) {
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
                        primary
                );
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
