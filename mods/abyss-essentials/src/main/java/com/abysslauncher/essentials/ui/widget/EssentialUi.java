package com.abysslauncher.essentials.ui.widget;

import com.abysslauncher.essentials.AbyssEssentialsClient;
import com.abysslauncher.essentials.ui.PlainText;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;

/**
 * Refined Essential-style Dark Slate + Electric Blue UI kit matching the user's preferred layout:
 * - Matte charcoal panels (#121417) with elevated slate sidebars/headers (#1A1D22)
 * - Crisp 1px beveled buttons (Neutral Dark, Electric Blue primary, Green FREE/Confirm)
 * - Pixel-art crisp vector icons drawn via DrawContext.fill (zero missing font glyphs!)
 * - Floating vertical 5-icon dock on the right side of modal windows
 */
public final class EssentialUi {
    // Core Essential-style Dark Slate + Electric Blue palette
    public static final int BACKDROP       = 0xB8080A0D;
    public static final int BG_MAIN        = 0xF5111317;
    public static final int BG_SIDEBAR     = 0xF7191C21;
    public static final int BG_CARD        = 0xFF171A1F;
    public static final int BG_CARD_HOVER  = 0xFF21262E;
    public static final int BG_CARD_ACTIVE = 0xFF182A3C;
    public static final int BORDER         = 0xFF2B3038;
    public static final int BORDER_DARK    = 0xFF0A0C0E;
    public static final int BORDER_LIGHT   = 0xFF3E4550;

    public static final int BLUE           = 0xFF1D7FE0;
    public static final int BLUE_HOVER     = 0xFF2D95F8;
    public static final int BLUE_TOP       = 0xFF69B4FF;
    public static final int BLUE_BOT       = 0xFF104A87;
    public static final int CYAN           = 0xFF38BDF8;

    public static final int GREEN          = 0xFF1E9B52;
    public static final int GREEN_HOVER    = 0xFF28B563;
    public static final int GREEN_TOP      = 0xFF66E297;
    public static final int GREEN_BOT      = 0xFF115E31;

    public static final int BTN_DARK       = 0xFF2A2E35;
    public static final int BTN_DARK_HOVER = 0xFF363C46;
    public static final int BTN_DARK_TOP   = 0xFF474E5A;
    public static final int BTN_DARK_BOT   = 0xFF181B1F;

    public static final int DANGER         = 0xFFD93F52;
    public static final int YELLOW         = 0xFFFACC15;
    public static final int ORANGE         = 0xFFFB923C;
    public static final int PURPLE         = 0xFFA855F7;

    public static final int TEXT_WHITE     = 0xFFF5F7FA;
    public static final int TEXT_SOFT      = 0xFFC5CCD6;
    public static final int TEXT_MUTED     = 0xFF838B97;

    public enum Icon {
        HOST, SOCIAL, PICTURES, EMOTES, SETTINGS, WARDROBE, SIGNAL, FOLDER, CLOSE
    }

    public enum BevelStyle { DARK, BLUE, GREEN, ACTIVE, DANGER }

    private EssentialUi() {}

    public static boolean hit(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    public static void drawBevelRect(DrawContext ctx, int x, int y, int w, int h,
                                     int fill, int topHighlight, int bottomShadow, int outerBorder) {
        if (w <= 0 || h <= 0) return;
        ctx.fill(x, y, x + w, y + h, outerBorder);
        if (w > 2 && h > 2) {
            ctx.fill(x + 1, y + 1, x + w - 1, y + h - 1, fill);
            ctx.fill(x + 1, y + 1, x + w - 1, y + 2, topHighlight);
            ctx.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, bottomShadow);
        }
    }

    public static void drawBevelButton(DrawContext ctx, TextRenderer font, int x, int y, int w, int h,
                                       String label, BevelStyle style, boolean hovered, boolean enabled) {
        int fill, top, bot, fg = TEXT_WHITE, border = BORDER_DARK;
        if (!enabled) {
            fill = 0xFF1D2026; top = 0xFF282C34; bot = 0xFF14161A; fg = TEXT_MUTED;
        } else {
            switch (style) {
                case BLUE -> {
                    fill = hovered ? BLUE_HOVER : BLUE;
                    top = BLUE_TOP; bot = BLUE_BOT;
                }
                case GREEN -> {
                    fill = hovered ? GREEN_HOVER : GREEN;
                    top = GREEN_TOP; bot = GREEN_BOT;
                }
                case ACTIVE -> {
                    fill = hovered ? 0xFF20384F : BG_CARD_ACTIVE;
                    top = CYAN; bot = 0xFF0E1B28;
                    border = 0xFF1E5C8C;
                }
                case DANGER -> {
                    fill = hovered ? 0xFFE84F62 : DANGER;
                    top = 0xFFFF8C9B; bot = 0xFF7E1F2C;
                }
                default -> {
                    fill = hovered ? BTN_DARK_HOVER : BTN_DARK;
                    top = hovered ? 0xFF565F6D : BTN_DARK_TOP;
                    bot = BTN_DARK_BOT;
                }
            }
        }
        drawBevelRect(ctx, x, y, w, h, fill, top, bot, border);
        if (label != null && !label.isEmpty()) {
            String safe = PlainText.sanitize(label);
            int tx = x + (w - font.getWidth(safe)) / 2;
            int ty = y + (h - 8) / 2;
            ctx.drawTextWithShadow(font, safe, tx, ty, fg);
        }
    }

    /** Draws a sharp Essential-style split window frame (header + sidebar divider + outer bevel). */
    public static void drawSplitWindow(DrawContext ctx, int x, int y, int w, int h, int sidebarW) {
        // Outer drop shadow
        ctx.fill(x - 3, y - 2, x + w + 3, y + h + 4, 0x66000000);
        // Main body
        ctx.fill(x, y, x + w, y + h, BG_MAIN);
        // Left sidebar
        if (sidebarW > 0) {
            ctx.fill(x, y, x + sidebarW, y + h, BG_SIDEBAR);
            ctx.fill(x + sidebarW, y, x + sidebarW + 1, y + h, BORDER);
        }
        // Top header bar
        ctx.fill(x, y, x + w, y + 26, BG_SIDEBAR);
        ctx.fill(x, y + 26, x + w, y + 27, BORDER);
        // Outer crisp bevel border
        AbyssUiHelper.drawBorder(ctx, x, y, w, h, BORDER_LIGHT);
        AbyssUiHelper.drawBorder(ctx, x - 1, y - 1, w + 2, h + 2, BORDER_DARK);
    }

    /** Draws a sleek card with 1px bevel border and optional active left indicator bar. */
    public static void drawCard(DrawContext ctx, int x, int y, int w, int h, boolean hovered, boolean active, int accentBar) {
        int bg = active ? BG_CARD_ACTIVE : (hovered ? BG_CARD_HOVER : BG_CARD);
        int border = active ? (accentBar != 0 ? accentBar : CYAN) : (hovered ? BORDER_LIGHT : BORDER);
        ctx.fill(x, y, x + w, y + h, bg);
        AbyssUiHelper.drawBorder(ctx, x, y, w, h, border);
        if (accentBar != 0 && (active || hovered)) {
            ctx.fill(x + 1, y + 1, x + 3, y + h - 1, accentBar);
        }
    }

    /** Draws a crisp centered divider heading: ──── Title ──── */
    public static void drawDividerHeading(DrawContext ctx, TextRenderer font, int x, int w, int y, String title) {
        String safe = PlainText.sanitize(title);
        int tw = font.getWidth(safe);
        int mid = x + w / 2;
        int lineY = y + 4;
        int gap = 8;
        int leftEnd = mid - tw / 2 - gap;
        int rightStart = mid + tw / 2 + gap;
        if (leftEnd > x) ctx.fill(x, lineY, leftEnd, lineY + 1, BORDER);
        if (rightStart < x + w) ctx.fill(rightStart, lineY, x + w, lineY + 1, BORDER);
        ctx.drawCenteredTextWithShadow(font, safe, mid, y, TEXT_MUTED);
    }

    /** Draws a sharp pixel-art icon inside a box centered at (cx, cy). */
    public static void drawIcon(DrawContext ctx, Icon icon, int cx, int cy, int col) {
        int x = cx - 4;
        int y = cy - 4;
        switch (icon) {
            case HOST -> { // Plus / cross globe
                ctx.fill(x + 1, y, x + 7, y + 2, col);
                ctx.fill(x + 3, y + 2, x + 5, y + 6, col);
                ctx.fill(x + 1, y + 6, x + 7, y + 8, col);
                ctx.fill(x, y + 1, x + 2, y + 7, col);
                ctx.fill(x + 6, y + 1, x + 8, y + 7, col);
                ctx.fill(x + 2, y + 3, x + 6, y + 5, col);
            }
            case SOCIAL -> { // Two player icons
                ctx.fill(x + 1, y + 1, x + 3, y + 3, col);
                ctx.fill(x + 5, y + 1, x + 7, y + 3, col);
                ctx.fill(x, y + 4, x + 8, y + 7, col);
            }
            case PICTURES -> { // Picture frame
                AbyssUiHelper.drawBorder(ctx, x, y + 1, 8, 6, col);
                ctx.fill(x + 2, y + 3, x + 3, y + 4, col);
                ctx.fill(x + 4, y + 4, x + 6, y + 6, col);
                ctx.fill(x + 2, y + 5, x + 4, y + 6, col);
            }
            case EMOTES -> { // Smiley face
                AbyssUiHelper.drawBorder(ctx, x, y, 8, 8, col);
                ctx.fill(x + 2, y + 2, x + 3, y + 4, col);
                ctx.fill(x + 5, y + 2, x + 6, y + 4, col);
                ctx.fill(x + 2, y + 5, x + 6, y + 6, col);
            }
            case SETTINGS -> { // Sliders
                ctx.fill(x, y + 2, x + 8, y + 3, col);
                ctx.fill(x + 5, y + 1, x + 7, y + 4, col);
                ctx.fill(x, y + 5, x + 8, y + 6, col);
                ctx.fill(x + 1, y + 4, x + 3, y + 7, col);
            }
            case WARDROBE -> { // Shirt silhouette
                ctx.fill(x + 2, y + 1, x + 6, y + 3, col);
                ctx.fill(x, y + 1, x + 2, y + 4, col);
                ctx.fill(x + 6, y + 1, x + 8, y + 4, col);
                ctx.fill(x + 2, y + 3, x + 6, y + 7, col);
            }
            case SIGNAL -> { // Signal bars
                ctx.fill(x, y + 5, x + 2, y + 7, col);
                ctx.fill(x + 3, y + 3, x + 5, y + 7, col);
                ctx.fill(x + 6, y + 1, x + 8, y + 7, col);
            }
            case FOLDER -> { // Folder outline
                ctx.fill(x, y + 1, x + 4, y + 2, col);
                AbyssUiHelper.drawBorder(ctx, x, y + 2, 8, 5, col);
            }
            case CLOSE -> { // Crisp X
                for (int i = 0; i < 6; i++) {
                    ctx.fill(x + 1 + i, y + 1 + i, x + 2 + i, y + 2 + i, col);
                    ctx.fill(x + 6 - i, y + 1 + i, x + 7 - i, y + 2 + i, col);
                }
            }
        }
    }

    /**
     * Draws the signature floating right vertical 5-icon dock (Worlds, Social, Wardrobe, Pictures, Settings)
     * matching screenshot 18.27.34.png.
     */
    public static void drawRightDock(DrawContext ctx, int dockX, int dockY, int mx, int my, String activeId) {
        String[] ids = {"worlds", "social", "wardrobe", "pictures", "settings"};
        Icon[] icons = {Icon.SIGNAL, Icon.SOCIAL, Icon.WARDROBE, Icon.PICTURES, Icon.SETTINGS};
        int size = 20;
        int gap = 4;
        for (int i = 0; i < ids.length; i++) {
            int by = dockY + i * (size + gap);
            boolean active = ids[i].equals(activeId);
            boolean hov = hit(mx, my, dockX, by, size, size);
            drawBevelRect(ctx, dockX, by, size, size,
                    active ? BG_CARD_ACTIVE : (hov ? BTN_DARK_HOVER : BG_SIDEBAR),
                    active ? CYAN : (hov ? BORDER_LIGHT : BTN_DARK_TOP),
                    active ? BLUE_BOT : BTN_DARK_BOT,
                    active ? BLUE : BORDER_DARK);
            drawIcon(ctx, icons[i], dockX + size / 2, by + size / 2,
                    active ? CYAN : (hov ? TEXT_WHITE : TEXT_SOFT));
        }
    }

    /** Handles clicks on the floating right 5-icon dock. Returns true if consumed. */
    public static boolean clickRightDock(MinecraftClient client, Screen current,
                                         int dockX, int dockY, double mx, double my, String activeId) {
        String[] ids = {"worlds", "social", "wardrobe", "pictures", "settings"};
        int size = 20;
        int gap = 4;
        for (int i = 0; i < ids.length; i++) {
            int by = dockY + i * (size + gap);
            if (hit(mx, my, dockX, by, size, size)) {
                if (ids[i].equals(activeId) || client == null) return true;
                switch (ids[i]) {
                    case "worlds" -> AbyssEssentialsClient.openWorldHost(client);
                    case "social" -> AbyssEssentialsClient.openFriendsFromAnywhere(client);
                    case "wardrobe" -> AbyssEssentialsClient.openStudio(client);
                    case "pictures" -> AbyssEssentialsClient.openScreenshots(client);
                    case "settings" -> AbyssEssentialsClient.openStudio(client);
                }
                return true;
            }
        }
        return false;
    }

    /** Draws a crisp minimalist character silhouette/avatar for TitleScreen when no world is loaded. */
    public static void drawTitleAvatarBadge(DrawContext ctx, TextRenderer font, int x, int y, String username) {
        // Soft shadow pad under character
        ctx.fill(x - 2, y + 72, x + 46, y + 76, 0x66000000);
        // Classic Minecraft proportions in crisp flat-shaded voxel style (works 100% offline with zero NPEs)
        // Legs
        ctx.fill(x + 14, y + 48, x + 22, y + 72, 0xFF3E4A6B);
        ctx.fill(x + 22, y + 48, x + 30, y + 72, 0xFF333D5A);
        ctx.fill(x + 14, y + 66, x + 22, y + 72, 0xFF4F4640);
        ctx.fill(x + 22, y + 66, x + 30, y + 72, 0xFF413934);
        // Torso
        ctx.fill(x + 14, y + 26, x + 30, y + 48, 0xFF1F7EA8);
        ctx.fill(x + 14, y + 26, x + 30, y + 28, 0xFF38BDF8);
        // Arms
        ctx.fill(x + 6, y + 26, x + 14, y + 48, 0xFFD9A37C);
        ctx.fill(x + 6, y + 26, x + 14, y + 34, 0xFF1F7EA8);
        ctx.fill(x + 30, y + 26, x + 38, y + 48, 0xFFC8916A);
        ctx.fill(x + 30, y + 26, x + 38, y + 34, 0xFF1A6C90);
        // Head
        ctx.fill(x + 14, y + 8, x + 30, y + 26, 0xFFD9A37C);
        ctx.fill(x + 14, y + 6, x + 30, y + 12, 0xFF4B2F22);
        // Eyes
        ctx.fill(x + 17, y + 16, x + 20, y + 19, 0xFFFFFFFF);
        ctx.fill(x + 24, y + 16, x + 27, y + 19, 0xFFFFFFFF);
        ctx.fill(x + 18, y + 16, x + 20, y + 19, 0xFF1D7FE0);
        ctx.fill(x + 24, y + 16, x + 26, y + 19, 0xFF1D7FE0);
        // Nameplate pill above head
        if (username != null && !username.isBlank()) {
            String safe = PlainText.sanitize(username);
            if (safe.length() > 14) safe = safe.substring(0, 13) + "…";
            int nw = font.getWidth(safe) + 8;
            int nx = x + 22 - nw / 2;
            ctx.fill(nx, y - 10, nx + nw, y + 2, 0xAA0A0C0E);
            ctx.drawCenteredTextWithShadow(font, safe, x + 22, y - 8, TEXT_WHITE);
        }
    }
}
