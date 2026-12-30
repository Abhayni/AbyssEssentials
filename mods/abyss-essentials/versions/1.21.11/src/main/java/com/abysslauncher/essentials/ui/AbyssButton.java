package com.abysslauncher.essentials.ui;

import java.util.function.IntSupplier;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

/**
 * Custom flat matte-charcoal ButtonWidget matching the exact look of the reference UI:
 * left-aligned label + right-aligned pixel icon, optional primary blue fill, optional
 * icon-only square mode, and optional red notification count badge attached to the left.
 */
public class AbyssButton extends ButtonWidget {
    private final AbyssUiTheme.Icon icon;
    private final boolean primary;
    private final boolean iconOnly;
    private final boolean leftAlignLabel;
    private final IntSupplier badgeSupplier;
    private final boolean showFreeTag;
    private int iconColor = 0xFFEEEEEE;

    public AbyssButton(int x, int y, int w, int h, String label, AbyssUiTheme.Icon icon,
                       boolean primary, boolean iconOnly, boolean leftAlignLabel,
                       IntSupplier badgeSupplier, boolean showFreeTag, PressAction onPress) {
        super(x, y, w, h, net.minecraft.text.Text.literal(label == null ? "" : label), onPress, textSupplier -> textSupplier.get());
        this.icon = icon == null ? AbyssUiTheme.Icon.NONE : icon;
        this.primary = primary;
        this.iconOnly = iconOnly;
        this.leftAlignLabel = leftAlignLabel;
        this.badgeSupplier = badgeSupplier;
        this.showFreeTag = showFreeTag;
    }

    public static AbyssButton rail(int x, int y, int w, int h, String label, AbyssUiTheme.Icon icon,
                                   IntSupplier badgeSupplier, PressAction onPress) {
        return new AbyssButton(x, y, w, h, label, icon, false, false, true, badgeSupplier, false, onPress);
    }

    public static AbyssButton brand(int x, int y, int w, int h, String label, PressAction onPress) {
        return new AbyssButton(x, y, w, h, label, AbyssUiTheme.Icon.DIAMOND, false, false, true, null, false, onPress);
    }

    public static AbyssButton icon(int x, int y, int size, AbyssUiTheme.Icon icon, PressAction onPress) {
        return new AbyssButton(x, y, size, size, "", icon, false, true, false, null, false, onPress);
    }

    public static AbyssButton standard(int x, int y, int w, int h, String label, boolean primary, PressAction onPress) {
        return new AbyssButton(x, y, w, h, label, AbyssUiTheme.Icon.NONE, primary, false, false, null, false, onPress);
    }

    public static AbyssButton wardrobe(int x, int y, int w, int h, PressAction onPress) {
        return new AbyssButton(x, y, w, h, "Wardrobe", AbyssUiTheme.Icon.WARDROBE, false, false, true, null, true, onPress);
    }

    public AbyssButton iconColor(int color) {
        this.iconColor = color;
        return this;
    }

    @Override
    protected void drawIcon(DrawContext context, int mouseX, int mouseY, float delta) {
        var tr = MinecraftClient.getInstance().textRenderer;
        boolean hovered = this.isHovered();
        int x = getX();
        int y = getY();
        int w = getWidth();
        int h = getHeight();

        if (iconOnly) {
            AbyssUiTheme.drawIconSquare(context, x, y, Math.min(w, h), icon, hovered, false);
            return;
        }

        int fill = !active ? AbyssUiTheme.BTN_DISABLED
                : primary ? (hovered ? AbyssUiTheme.PRIMARY_HOVER : AbyssUiTheme.PRIMARY_BG)
                : (hovered ? AbyssUiTheme.BTN_HOVER : AbyssUiTheme.BTN_BG);
        int light = !active ? 0xFF2B2B2B
                : primary ? AbyssUiTheme.PRIMARY_LIGHT
                : (hovered ? 0xFF5D5D5D : AbyssUiTheme.BORDER_LIGHT);
        int dark = primary ? AbyssUiTheme.PRIMARY_DARK : AbyssUiTheme.BORDER_DARK;
        AbyssUiTheme.drawBeveledBox(context, x, y, w, h, fill, light, dark, AbyssUiTheme.BORDER_OUTER);

        String label = getMessage().getString();
        int textCol = !active ? AbyssUiTheme.TEXT_DIM : AbyssUiTheme.TEXT;
        if (leftAlignLabel && !label.isEmpty()) {
            int maxTextW = icon == AbyssUiTheme.Icon.NONE ? (w - 12) : (w - 26);
            String shown = AbyssUiTheme.trimToWidth(tr, label, Math.max(8, maxTextW));
            context.drawTextWithShadow(tr, shown, x + 7, y + (h - 8) / 2, textCol);
        } else if (!label.isEmpty()) {
            String shown = AbyssUiTheme.trimToWidth(tr, label, Math.max(8, w - 8));
            context.drawTextWithShadow(tr, shown, x + (w - tr.getWidth(shown)) / 2, y + (h - 8) / 2, textCol);
        }

        if (icon != AbyssUiTheme.Icon.NONE) {
            int icCol = !active ? AbyssUiTheme.TEXT_DIM : (hovered ? 0xFFFFFFFF : iconColor);
            AbyssUiTheme.drawIcon(context, icon, x + w - 15, y + (h - 10) / 2, icCol);
        }

        if (badgeSupplier != null) {
            int count = badgeSupplier.getAsInt();
            if (count > 0) {
                AbyssUiTheme.drawBadge(context, tr, x - h - 3, y, h, count);
            }
        }

        if (showFreeTag) {
            AbyssUiTheme.drawFreeTag(context, tr, x + w + 4, y, h);
        }
    }
}
