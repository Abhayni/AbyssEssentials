package com.abysslauncher.essentials.ui;

import com.abysslauncher.essentials.emotes.EmoteDefinition;
import com.abysslauncher.essentials.emotes.EmoteManager;
import com.abysslauncher.essentials.emotes.EmoteRegistry;
import com.abysslauncher.essentials.ui.widget.AbyssUiHelper;
import com.abysslauncher.essentials.ui.widget.EssentialUi;
import java.util.List;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

/**
 * Refined Essential-style 8-slot radial Emote Wheel matching screenshot 18.27.53.png:
 * - Top selector:  <  [ Wheel #1 ]  >
 * - 8 numbered rarity-bordered slots arranged symmetrically around a center info box
 * - Bottom bar: [ Stop ]  [ Edit Wheels (blue) ]  [ Close ]
 * Triggers real built-in emotes via EmoteManager (100% free).
 */
public final class EmoteWheelScreen extends Screen {
    // Unit-circle clockwise directions (1 top, 2 top-right, ..., 8 top-left)
    private static final double[][] DIRS = {
            { 0.00, -1.00}, // 1 - top
            { 0.72, -0.72}, // 2 - top-right
            { 1.00,  0.00}, // 3 - right
            { 0.72,  0.72}, // 4 - bottom-right
            { 0.00,  1.00}, // 5 - bottom
            {-0.72,  0.72}, // 6 - bottom-left
            {-1.00,  0.00}, // 7 - left
            {-0.72, -0.72}  // 8 - top-left
    };

    private final Screen parent;
    private final List<EmoteDefinition> allEmotes = EmoteRegistry.all();
    private int wheelIndex = 0; // 0 = Wheel #1
    private int hoveredSlot = -1;

    private int slotSize, cx, cy, radX, radY, topY, botY;

    public EmoteWheelScreen(Screen parent) {
        super(Text.literal("Emote Wheel"));
        this.parent = parent;
    }

    private void computeLayout() {
        boolean compact = height < 275 || width < 320;
        slotSize = compact ? 38 : 44;
        topY = compact ? 6 : Math.max(8, height / 2 - 122);
        botY = compact ? height - 24 : Math.min(height - 28, height / 2 + 102);
        int availH = Math.max(120, botY - (topY + 20));
        int availW = Math.max(180, width - 24);
        cx = width / 2;
        cy = (topY + 20 + botY) / 2;
        radY = Math.max(46, Math.min(compact ? 58 : 74, (availH - slotSize - 8) / 2));
        radX = Math.max(58, Math.min(compact ? 74 : 88, (availW - slotSize - 8) / 2));
    }

    private int slotX(int i) { return cx + (int) Math.round(DIRS[i][0] * radX) - slotSize / 2; }
    private int slotY(int i) { return cy + (int) Math.round(DIRS[i][1] * radY) - slotSize / 2; }

    @Override
    public void close() {
        if (parent != null && client != null) {
            client.setScreen(parent);
            return;
        }
        super.close();
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {}

    private EmoteDefinition emoteAt(int slot) {
        int idx = wheelIndex * 8 + slot;
        return (idx >= 0 && idx < allEmotes.size()) ? allEmotes.get(idx) : null;
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        computeLayout();
        super.renderBackground(context, mouseX, mouseY, delta);
        context.fill(0, 0, width, height, 0xC805070A);

        // Top wheel selector:  <  [ Wheel #1 ]  >
        EssentialUi.drawBevelButton(context, textRenderer, cx - 64, topY, 18, 18, "<",
                EssentialUi.BevelStyle.DARK, EssentialUi.hit(mouseX, mouseY, cx - 64, topY, 18, 18), true);
        EssentialUi.drawBevelButton(context, textRenderer, cx - 42, topY, 84, 18, "Wheel #" + (wheelIndex + 1),
                EssentialUi.BevelStyle.DARK, false, true);
        EssentialUi.drawBevelButton(context, textRenderer, cx + 46, topY, 18, 18, ">",
                EssentialUi.BevelStyle.DARK, EssentialUi.hit(mouseX, mouseY, cx + 46, topY, 18, 18), true);

        hoveredSlot = -1;
        for (int i = 0; i < 8; i++) {
            int sx = slotX(i);
            int sy = slotY(i);
            EmoteDefinition em = emoteAt(i);
            boolean hov = EssentialUi.hit(mouseX, mouseY, sx, sy, slotSize, slotSize);
            if (hov) hoveredSlot = i;

            int border = em != null ? em.accentColor() : EssentialUi.BORDER;
            int bg = hov ? 0xFF1F2B38 : 0xEB15181D;
            context.fill(sx, sy, sx + slotSize, sy + slotSize, bg);
            AbyssUiHelper.drawBorder(context, sx, sy, slotSize, slotSize, hov ? EssentialUi.CYAN : border);
            context.drawTextWithShadow(textRenderer, String.valueOf(i + 1), sx + 3, sy + 2,
                    hov ? EssentialUi.CYAN : EssentialUi.TEXT_MUTED);

            if (em != null) {
                int px = sx + slotSize / 2;
                int py = sy + slotSize / 2 - 4;
                context.fill(px - 3, py - 6, px + 3, py - 1, 0xFFD9A37C);
                context.fill(px - 4, py - 1, px + 4, py + 6, em.accentColor());
                context.fill(px - 6, py - (i % 2 == 0 ? 4 : 1), px - 4, py + 4, 0xFFC8916A);
                context.fill(px + 4, py - (i % 2 == 1 ? 4 : 1), px + 6, py + 4, 0xFFC8916A);
                int maxChars = Math.max(5, (slotSize - 4) / 5);
                String lbl = em.name().length() > maxChars ? em.name().substring(0, maxChars - 1) + "…" : em.name();
                context.fill(sx + 1, sy + slotSize - 11, sx + slotSize - 1, sy + slotSize - 1, 0xCC0D0F12);
                context.drawCenteredTextWithShadow(textRenderer, lbl, sx + slotSize / 2, sy + slotSize - 10, EssentialUi.TEXT_WHITE);
            } else {
                context.drawCenteredTextWithShadow(textRenderer, "+", sx + slotSize / 2, sy + slotSize / 2 - 4, EssentialUi.TEXT_MUTED);
            }
        }

        // Center info card (sized cleanly inside radial ring!)
        int boxW = Math.min(82, Math.max(60, radX * 2 - slotSize - 10));
        int boxH = 34;
        int bx = cx - boxW / 2;
        int by = cy - boxH / 2;
        context.fill(bx, by, bx + boxW, by + boxH, 0xEE14171C);
        AbyssUiHelper.drawBorder(context, bx, by, boxW, boxH,
                hoveredSlot >= 0 ? EssentialUi.CYAN : EssentialUi.BORDER_LIGHT);
        if (hoveredSlot >= 0) {
            EmoteDefinition em = emoteAt(hoveredSlot);
            if (em != null) {
                int mc = Math.max(6, (boxW - 8) / 5);
                String name = em.name().length() > mc ? em.name().substring(0, mc - 1) + "…" : em.name();
                context.drawCenteredTextWithShadow(textRenderer, name, cx, by + 7, EssentialUi.TEXT_WHITE);
                context.drawCenteredTextWithShadow(textRenderer, "Click / " + (hoveredSlot + 1), cx, by + 19, EssentialUi.CYAN);
            } else {
                context.drawCenteredTextWithShadow(textRenderer, "Empty", cx, by + 7, EssentialUi.TEXT_WHITE);
                context.drawCenteredTextWithShadow(textRenderer, "Slot #" + (hoveredSlot + 1), cx, by + 19, EssentialUi.TEXT_MUTED);
            }
        } else {
            context.drawCenteredTextWithShadow(textRenderer, "Emotes", cx, by + 7, EssentialUi.TEXT_WHITE);
            context.drawCenteredTextWithShadow(textRenderer, "Keys 1–8", cx, by + 19, EssentialUi.TEXT_MUTED);
        }

        // Bottom controls: [ Stop ]  [ Edit Wheels (blue) ]  [ Close ]
        EssentialUi.drawBevelButton(context, textRenderer, cx - 104, botY, 56, 18, "Stop",
                EssentialUi.BevelStyle.DARK, EssentialUi.hit(mouseX, mouseY, cx - 104, botY, 56, 18), true);
        EssentialUi.drawBevelButton(context, textRenderer, cx - 44, botY, 88, 18, "Edit Wheels",
                EssentialUi.BevelStyle.BLUE, EssentialUi.hit(mouseX, mouseY, cx - 44, botY, 88, 18), true);
        EssentialUi.drawBevelButton(context, textRenderer, cx + 48, botY, 56, 18, "Close",
                EssentialUi.BevelStyle.DARK, EssentialUi.hit(mouseX, mouseY, cx + 48, botY, 56, 18), true);

        super.render(context, mouseX, mouseY, delta);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);
        computeLayout();

        if (EssentialUi.hit(mouseX, mouseY, cx - 64, topY, 18, 18) || EssentialUi.hit(mouseX, mouseY, cx + 46, topY, 18, 18)) {
            wheelIndex = (wheelIndex + 1) % 2;
            return true;
        }
        if (EssentialUi.hit(mouseX, mouseY, cx - 104, botY, 56, 18)) {
            if (client != null && client.player != null) {
                EmoteManager.shared().stop(client.player.getId(), "user_stop");
            }
            close();
            return true;
        }
        if (EssentialUi.hit(mouseX, mouseY, cx - 44, botY, 88, 18)) {
            if (client != null) client.setScreen(new com.abysslauncher.essentials.ui.studio.CustomizationStudioScreen(this));
            return true;
        }
        if (EssentialUi.hit(mouseX, mouseY, cx + 48, botY, 56, 18)) {
            close();
            return true;
        }
        for (int i = 0; i < 8; i++) {
            int sx = slotX(i);
            int sy = slotY(i);
            if (EssentialUi.hit(mouseX, mouseY, sx, sy, slotSize, slotSize)) {
                EmoteDefinition em = emoteAt(i);
                if (em != null && client != null && client.player != null) {
                    EmoteManager.shared().start(client.player.getId(), em.id(), System.currentTimeMillis(), false);
                }
                close();
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode >= 49 && keyCode <= 56) { // Keys '1'..'8'
            EmoteDefinition em = emoteAt(keyCode - 49);
            if (em != null && client != null && client.player != null) {
                EmoteManager.shared().start(client.player.getId(), em.id(), System.currentTimeMillis(), false);
            }
            close();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
