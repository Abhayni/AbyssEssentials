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
    private static final int SLOT_SIZE = 44;
    // Clockwise offsets starting at 12 o'clock (matching screenshot 18.27.53.png: 1 top, 2 top-right, ..., 8 top-left)
    private static final int[][] OFFSETS = {
            {  0, -74}, // 1 - top
            { 60, -52}, // 2 - top-right
            { 82,   0}, // 3 - right
            { 60,  52}, // 4 - bottom-right
            {  0,  74}, // 5 - bottom
            {-60,  52}, // 6 - bottom-left
            {-82,   0}, // 7 - left
            {-60, -52}  // 8 - top-left
    };

    private final Screen parent;
    private final List<EmoteDefinition> allEmotes = EmoteRegistry.all();
    private int wheelIndex = 0; // 0 = Wheel #1
    private int hoveredSlot = -1;

    public EmoteWheelScreen(Screen parent) {
        super(Text.literal("Emote Wheel"));
        this.parent = parent;
    }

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
        super.renderBackground(context, mouseX, mouseY, delta);
        context.fill(0, 0, width, height, 0xC805070A);

        int cx = width / 2;
        int cy = height / 2 + 2;

        // Top wheel selector:  <  [ Wheel #1 ]  >
        int topY = Math.max(8, cy - 122);
        EssentialUi.drawBevelButton(context, textRenderer, cx - 64, topY, 18, 18, "<",
                EssentialUi.BevelStyle.DARK, EssentialUi.hit(mouseX, mouseY, cx - 64, topY, 18, 18), true);
        EssentialUi.drawBevelButton(context, textRenderer, cx - 42, topY, 84, 18, "Wheel #" + (wheelIndex + 1),
                EssentialUi.BevelStyle.DARK, false, true);
        EssentialUi.drawBevelButton(context, textRenderer, cx + 46, topY, 18, 18, ">",
                EssentialUi.BevelStyle.DARK, EssentialUi.hit(mouseX, mouseY, cx + 46, topY, 18, 18), true);

        hoveredSlot = -1;
        for (int i = 0; i < 8; i++) {
            int sx = cx + OFFSETS[i][0] - SLOT_SIZE / 2;
            int sy = cy + OFFSETS[i][1] - SLOT_SIZE / 2;
            EmoteDefinition em = emoteAt(i);
            boolean hov = EssentialUi.hit(mouseX, mouseY, sx, sy, SLOT_SIZE, SLOT_SIZE);
            if (hov) hoveredSlot = i;

            int border = em != null ? em.accentColor() : EssentialUi.BORDER;
            int bg = hov ? 0xFF1F2B38 : 0xEB15181D;
            context.fill(sx, sy, sx + SLOT_SIZE, sy + SLOT_SIZE, bg);
            AbyssUiHelper.drawBorder(context, sx, sy, SLOT_SIZE, SLOT_SIZE, hov ? EssentialUi.CYAN : border);
            // Crisp slot number in top-left corner
            context.drawTextWithShadow(textRenderer, String.valueOf(i + 1), sx + 3, sy + 2,
                    hov ? EssentialUi.CYAN : EssentialUi.TEXT_MUTED);

            if (em != null) {
                // Minimal voxel emote preview icon colored with emote accent
                int px = sx + SLOT_SIZE / 2;
                int py = sy + SLOT_SIZE / 2 - 4;
                context.fill(px - 3, py - 7, px + 3, py - 1, 0xFFD9A37C); // head
                context.fill(px - 4, py - 1, px + 4, py + 7, em.accentColor()); // torso
                context.fill(px - 7, py - (i % 2 == 0 ? 5 : 1), px - 4, py + 4, 0xFFC8916A); // L arm
                context.fill(px + 4, py - (i % 2 == 1 ? 5 : 1), px + 7, py + 4, 0xFFC8916A); // R arm
                // Bottom-pinned label (never overlaps icon!)
                String lbl = em.name().length() > 8 ? em.name().substring(0, 7) + "…" : em.name();
                context.fill(sx + 1, sy + SLOT_SIZE - 11, sx + SLOT_SIZE - 1, sy + SLOT_SIZE - 1, 0xCC0D0F12);
                context.drawCenteredTextWithShadow(textRenderer, lbl, sx + SLOT_SIZE / 2, sy + SLOT_SIZE - 10, EssentialUi.TEXT_WHITE);
            } else {
                context.drawCenteredTextWithShadow(textRenderer, "+", sx + SLOT_SIZE / 2, sy + SLOT_SIZE / 2 - 4, EssentialUi.TEXT_MUTED);
            }
        }

        // Center info card (matching screenshot 18.27.53.png)
        int boxW = 78;
        int boxH = 38;
        int bx = cx - boxW / 2;
        int by = cy - boxH / 2;
        context.fill(bx, by, bx + boxW, by + boxH, 0xEE14171C);
        AbyssUiHelper.drawBorder(context, bx, by, boxW, boxH,
                hoveredSlot >= 0 ? EssentialUi.CYAN : EssentialUi.BORDER_LIGHT);
        if (hoveredSlot >= 0) {
            EmoteDefinition em = emoteAt(hoveredSlot);
            if (em != null) {
                String name = em.name().length() > 13 ? em.name().substring(0, 12) + "…" : em.name();
                context.drawCenteredTextWithShadow(textRenderer, name, cx, by + 9, EssentialUi.TEXT_WHITE);
                context.drawCenteredTextWithShadow(textRenderer, "Click to play", cx, by + 21, EssentialUi.CYAN);
            } else {
                context.drawCenteredTextWithShadow(textRenderer, "Empty", cx, by + 9, EssentialUi.TEXT_WHITE);
                context.drawCenteredTextWithShadow(textRenderer, "Slot #" + (hoveredSlot + 1), cx, by + 21, EssentialUi.TEXT_MUTED);
            }
        } else {
            context.drawCenteredTextWithShadow(textRenderer, "Emotes", cx, by + 9, EssentialUi.TEXT_WHITE);
            context.drawCenteredTextWithShadow(textRenderer, "Pick 1–8", cx, by + 21, EssentialUi.TEXT_MUTED);
        }

        // Bottom controls: [ Stop ]  [ Edit Wheels (blue) ]  [ Close ]
        int botY = Math.min(height - 28, cy + 104);
        EssentialUi.drawBevelButton(context, textRenderer, cx - 104, botY, 56, 20, "Stop",
                EssentialUi.BevelStyle.DARK, EssentialUi.hit(mouseX, mouseY, cx - 104, botY, 56, 20), true);
        EssentialUi.drawBevelButton(context, textRenderer, cx - 44, botY, 88, 20, "Edit Wheels",
                EssentialUi.BevelStyle.BLUE, EssentialUi.hit(mouseX, mouseY, cx - 44, botY, 88, 20), true);
        EssentialUi.drawBevelButton(context, textRenderer, cx + 48, botY, 56, 20, "Close",
                EssentialUi.BevelStyle.DARK, EssentialUi.hit(mouseX, mouseY, cx + 48, botY, 56, 20), true);

        super.render(context, mouseX, mouseY, delta);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);
        int cx = width / 2;
        int cy = height / 2 + 2;
        int topY = Math.max(8, cy - 122);
        int botY = Math.min(height - 28, cy + 104);

        if (EssentialUi.hit(mouseX, mouseY, cx - 64, topY, 18, 18)) {
            wheelIndex = (wheelIndex + 1) % 2;
            return true;
        }
        if (EssentialUi.hit(mouseX, mouseY, cx + 46, topY, 18, 18)) {
            wheelIndex = (wheelIndex + 1) % 2;
            return true;
        }
        if (EssentialUi.hit(mouseX, mouseY, cx - 104, botY, 56, 20)) {
            if (client != null && client.player != null) {
                EmoteManager.shared().stop(client.player.getId(), "user_stop");
            }
            close();
            return true;
        }
        if (EssentialUi.hit(mouseX, mouseY, cx - 44, botY, 88, 20)) {
            if (client != null) client.setScreen(new com.abysslauncher.essentials.ui.studio.CustomizationStudioScreen(this));
            return true;
        }
        if (EssentialUi.hit(mouseX, mouseY, cx + 48, botY, 56, 20)) {
            close();
            return true;
        }
        for (int i = 0; i < 8; i++) {
            int sx = cx + OFFSETS[i][0] - SLOT_SIZE / 2;
            int sy = cy + OFFSETS[i][1] - SLOT_SIZE / 2;
            if (EssentialUi.hit(mouseX, mouseY, sx, sy, SLOT_SIZE, SLOT_SIZE)) {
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
