package com.abysslauncher.essentials.ui;

import com.abysslauncher.essentials.AbyssEssentialsClient;
import com.abysslauncher.essentials.cosmetics.AbyssCosmeticsFeatureRenderer;
import com.abysslauncher.essentials.cosmetics.CosmeticsManager;
import com.abysslauncher.essentials.cosmetics.EmoteCatalog;
import com.abysslauncher.essentials.cosmetics.EmoteState;
import com.abysslauncher.essentials.cosmetics.EmoteWheelStore;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

/**
 * Easy-to-use Circular Quick Emote Wheel in the exact matte-charcoal Abyss theme.
 * - 8 radial slots arranged around a sleek dark hub with glowing polar hover indicator
 * - Live 3D animated mini player performing each assigned emote inside its node
 * - Switch between Wheel #1 / #2 / #3 cleanly with < / > or scroll wheel
 * - Click any slot OR press keys [1]-[8] to play instantly & close
 * - [Edit Wheels] opens the full Wardrobe Emotes Studio 3x3 Wheel Editor (matching reference screenshot)
 */
public final class EmoteWheelScreen extends Screen {
    private static final int[] SLOT_NUM_KEYS = {
            GLFW.GLFW_KEY_1, GLFW.GLFW_KEY_2, GLFW.GLFW_KEY_3, GLFW.GLFW_KEY_4,
            GLFW.GLFW_KEY_5, GLFW.GLFW_KEY_6, GLFW.GLFW_KEY_7, GLFW.GLFW_KEY_8
    };

    private final Screen parent;
    private int hoveredSlot = -1;

    public EmoteWheelScreen(Screen parent) {
        super(Text.literal("Abyss Emote Wheel"));
        this.parent = parent;
        AbyssCosmeticsFeatureRenderer.EMOTE_WHEELS.load();
    }

    @Override
    protected void init() {
        int wheelR = wheelRadius();
        int cx = width / 2;
        int cy = height / 2 + 2;

        // Top wheel switcher: [ < ]  Wheel #1  [ > ]
        int topY = Math.max(8, cy - wheelR - 46);
        addDrawableChild(AbyssButton.standard(cx - 56, topY, 18, 16, "<", false, b -> {
            AbyssCosmeticsFeatureRenderer.EMOTE_WHEELS.prevWheel();
            AbyssCosmeticsFeatureRenderer.EMOTE_WHEELS.save();
        }));
        addDrawableChild(AbyssButton.standard(cx + 38, topY, 18, 16, ">", false, b -> {
            AbyssCosmeticsFeatureRenderer.EMOTE_WHEELS.nextWheel();
            AbyssCosmeticsFeatureRenderer.EMOTE_WHEELS.save();
        }));

        // Bottom controls: [Stop] [Edit Wheels] [Close]
        int botY = Math.min(height - 26, cy + wheelR + 30);
        addDrawableChild(AbyssButton.standard(cx - 88, botY, 48, 18, "Stop", false, b -> {
            EmoteState.stopLocal();
            close();
        }));
        addDrawableChild(AbyssButton.standard(cx - 34, botY, 72, 18, "Edit Wheels", true, b -> {
            if (client != null) {
                AbyssEssentialsClient.openEmotesStudio(client, parent);
            }
        }));
        addDrawableChild(AbyssButton.standard(cx + 44, botY, 44, 18, "Close", false, b -> close()));
    }

    private int wheelRadius() {
        return Math.max(40, Math.min(92, Math.min(width, height) / 2 - (height < 210 ? 44 : 52)));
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
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        // Rendered once in render() without blur stacking
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        ctx.fill(0, 0, width, height, 0xA80A0A0D);

        int cx = width / 2;
        int cy = height / 2 + 2;
        int wheelR = wheelRadius();
        int nodeSize = Math.max(26, Math.min(46, wheelR / 2 + 6));
        int hubR = Math.max(20, wheelR / 2 - 8);
        EmoteWheelStore store = AbyssCosmeticsFeatureRenderer.EMOTE_WHEELS;
        int wheelIdx = store.activeWheel();

        // Update hovered polar slot
        hoveredSlot = EmoteWheelStore.slotFromCursor(mouseX - cx, mouseY - cy, hubR - 4);

        // Top wheel title bar
        int topY = Math.max(8, cy - wheelR - 46);
        AbyssUiTheme.drawBeveledBox(ctx, cx - 36, topY, 72, 16, AbyssUiTheme.PANEL_BG, 0xFF3A3A40, 0xFF101012, AbyssUiTheme.BORDER_OUTER);
        ctx.drawCenteredTextWithShadow(textRenderer, "Wheel #" + (wheelIdx + 1), cx, topY + 4, AbyssUiTheme.TEXT);

        // Subtle matte circular track behind the 8 radial nodes (pixel-clean ring dots)
        drawCircleRing(ctx, cx, cy, wheelR, 72, 2, 0xAA2D313A);
        drawCircleRing(ctx, cx, cy, wheelR - 1, 72, 1, 0x4438BDF8);

        // Active radial connector glow from center hub to hovered slot
        if (hoveredSlot >= 0) {
            double ang = Math.toRadians(hoveredSlot * 45.0 - 90.0);
            int tx = cx + (int) Math.round(Math.cos(ang) * (wheelR - nodeSize * 0.45));
            int ty = cy + (int) Math.round(Math.sin(ang) * (wheelR - nodeSize * 0.45));
            drawLine(ctx, cx, cy, tx, ty, AbyssUiTheme.ACCENT_BLUE);
        }

        // Draw all 8 circular emote nodes clockwise starting at Top (0)
        for (int s = 0; s < EmoteWheelStore.SLOTS_PER_WHEEL; s++) {
            double ang = Math.toRadians(s * 45.0 - 90.0);
            int nx = cx + (int) Math.round(Math.cos(ang) * wheelR);
            int ny = cy + (int) Math.round(Math.sin(ang) * wheelR);
            int half = nodeSize / 2;
            String eid = store.getSlot(wheelIdx, s);
            boolean hov = (s == hoveredSlot);
            EmoteCatalog.EmoteDef def = eid != null ? EmoteCatalog.findById(eid) : null;

            int bg = hov ? 0xFF1F2B38 : (def != null ? 0xEB1A1A1E : 0xB8141417);
            int rim = hov ? AbyssUiTheme.ACCENT_BLUE : (def != null ? def.accentColor() : 0xFF333338);
            AbyssUiTheme.drawBeveledBox(ctx, nx - half, ny - half, nodeSize, nodeSize, bg, rim, 0xFF0D0D10, AbyssUiTheme.BORDER_OUTER);

            if (def != null) {
                int innerTop = ny - half + 2;
                int innerBot = ny + half - 11;
                int innerH = Math.max(12, innerBot - innerTop);
                int charScale = Math.max(9, Math.min(13, (innerH - 2) / 2));
                AbyssUiTheme.drawEmotePreviewCharacter(ctx, client, def.id(), nx, innerTop + innerH / 2, charScale, hov ? 22f : 8f);
                ctx.fill(nx - half + 1, ny + half - 10, nx + half - 1, ny + half - 1, 0xCC0D0D10);
                ctx.drawCenteredTextWithShadow(textRenderer,
                        AbyssUiTheme.trimToWidth(textRenderer, def.name(), nodeSize - 4),
                        nx, ny + half - 9, hov ? AbyssUiTheme.ACCENT_CYAN : AbyssUiTheme.TEXT);
            } else {
                ctx.drawCenteredTextWithShadow(textRenderer, "+", nx, ny - 4, hov ? AbyssUiTheme.TEXT : AbyssUiTheme.TEXT_DIM);
            }
            // Tiny slot number badge (1-8)
            ctx.drawTextWithShadow(textRenderer, String.valueOf(s + 1), nx - half + 3, ny - half + 2, hov ? AbyssUiTheme.ACCENT_CYAN : AbyssUiTheme.TEXT_DIM);
        }

        // Center hub displaying active / hovered emote label
        int hHalf = hubR;
        AbyssUiTheme.drawBeveledBox(ctx, cx - hHalf, cy - hHalf / 2 - 4, hHalf * 2, hHalf + 8,
                0xF2151518, hoveredSlot >= 0 ? AbyssUiTheme.ACCENT_BLUE : 0xFF3E3E44, 0xFF0B0B0E, AbyssUiTheme.BORDER_OUTER);
        String centerTitle = "Emotes";
        String centerSub = "1-8 / Click";
        if (hoveredSlot >= 0) {
            String eid = store.getSlot(wheelIdx, hoveredSlot);
            if (eid != null) {
                var d = EmoteCatalog.findById(eid);
                centerTitle = d.name();
                centerSub = d.loop() ? "Click to loop" : "Click to play";
            } else {
                centerTitle = "Empty";
                centerSub = "Edit to set";
            }
        }
        ctx.drawCenteredTextWithShadow(textRenderer,
                AbyssUiTheme.trimToWidth(textRenderer, centerTitle, hHalf * 2 - 8),
                cx, cy - 8, hoveredSlot >= 0 ? AbyssUiTheme.TEXT : AbyssUiTheme.ACCENT_CYAN);
        ctx.drawCenteredTextWithShadow(textRenderer,
                AbyssUiTheme.trimToWidth(textRenderer, centerSub, hHalf * 2 - 8),
                cx, cy + 4, AbyssUiTheme.TEXT_MUTED);

        super.render(ctx, mouseX, mouseY, delta);
    }

    @Override public boolean mouseClicked(net.minecraft.client.gui.Click click, boolean doubled) { return mouseClicked(click.x(), click.y(), click.button()); }
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(new net.minecraft.client.gui.Click(mouseX, mouseY, new net.minecraft.client.input.MouseInput(button, 0)), false)) return true;
        int cx = width / 2, cy = height / 2 + 2;
        int hubR = Math.max(26, wheelRadius() / 2 - 8);
        int slot = EmoteWheelStore.slotFromCursor(mouseX - cx, mouseY - cy, hubR - 4);
        if (slot >= 0) {
            triggerSlot(slot);
            return true;
        }
        return false;
    }

    @Override public boolean keyPressed(net.minecraft.client.input.KeyInput keyInput) { return keyPressed(keyInput.key(), keyInput.scancode(), keyInput.modifiers()); }
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        for (int i = 0; i < SLOT_NUM_KEYS.length; i++) {
            if (keyCode == SLOT_NUM_KEYS[i]) {
                triggerSlot(i);
                return true;
            }
        }
        return super.keyPressed(new net.minecraft.client.input.KeyInput(keyCode, scanCode, modifiers));
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double hAmount, double vAmount) {
        if (vAmount > 0) AbyssCosmeticsFeatureRenderer.EMOTE_WHEELS.prevWheel();
        else if (vAmount < 0) AbyssCosmeticsFeatureRenderer.EMOTE_WHEELS.nextWheel();
        AbyssCosmeticsFeatureRenderer.EMOTE_WHEELS.save();
        return true;
    }

    private void triggerSlot(int slot) {
        EmoteWheelStore store = AbyssCosmeticsFeatureRenderer.EMOTE_WHEELS;
        String eid = store.getSlot(store.activeWheel(), slot);
        if (eid != null) {
            CosmeticsManager.playEmote(client, eid);
            close();
        } else if (client != null) {
            AbyssEssentialsClient.openEmotesStudio(client, parent);
        }
    }

    private static void drawCircleRing(DrawContext ctx, int cx, int cy, int r, int steps, int thickness, int color) {
        for (int i = 0; i < steps; i++) {
            double ang = (Math.PI * 2.0 * i) / steps;
            int px = cx + (int) Math.round(Math.cos(ang) * r);
            int py = cy + (int) Math.round(Math.sin(ang) * r);
            ctx.fill(px - thickness / 2, py - thickness / 2, px + (thickness + 1) / 2, py + (thickness + 1) / 2, color);
        }
    }

    private static void drawLine(DrawContext ctx, int x0, int y0, int x1, int y1, int color) {
        int steps = Math.max(1, Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0)) / 2);
        for (int i = 0; i <= steps; i++) {
            int px = x0 + (x1 - x0) * i / steps;
            int py = y0 + (y1 - y0) * i / steps;
            ctx.fill(px, py, px + 2, py + 2, color);
        }
    }
}
