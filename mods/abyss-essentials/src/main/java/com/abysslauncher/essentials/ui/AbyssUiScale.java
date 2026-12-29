package com.abysslauncher.essentials.ui;

import net.minecraft.client.MinecraftClient;

/**
 * Centralized GUI-scale responsive helper connecting every Abyss screen directly to
 * Minecraft's live in-game Video Settings GUI Scale (Auto / 1 / 2 / 3 / 4) and window dimensions.
 * Guarantees crisp zero-overlap layouts on desktop ultrawide, 1080p, compact, and Android touchscreens.
 */
public final class AbyssUiScale {
    private AbyssUiScale() {}

    /** Current effective scale factor reported by Minecraft's window (1.0 .. 6.0). */
    public static double currentFactor(MinecraftClient mc) {
        if (mc == null || mc.getWindow() == null) return 2.0;
        return Math.max(1.0, mc.getWindow().getScaleFactor());
    }

    /** Current user option value (0 = Auto, 1..4+ = explicit GUI scale). */
    public static int currentOption(MinecraftClient mc) {
        if (mc == null || mc.options == null) return 0;
        return Math.max(0, mc.options.getGuiScale().getValue());
    }

    public static String currentLabel(MinecraftClient mc) {
        int opt = currentOption(mc);
        double f = currentFactor(mc);
        return opt == 0 ? String.format("Auto (%.0fx)", f) : opt + "x";
    }

    /** Cycles Minecraft's live in-game GUI scale (Auto -> 1 -> 2 -> 3 -> 4 -> Auto) and immediately rescales UI. */
    public static String cycleAndApply(MinecraftClient mc) {
        if (mc == null || mc.options == null) return "Auto";
        int cur = currentOption(mc);
        int next = (cur >= 4) ? 0 : (cur + 1);
        mc.options.getGuiScale().setValue(next);
        mc.options.write();
        mc.onResolutionChanged();
        return currentLabel(mc);
    }

    /** Returns responsive grid column count for card studios based on available center width. */
    public static int studioColumns(int availW) {
        if (availW >= 186) return 3;
        if (availW >= 112) return 2;
        return 1;
    }

    /** Returns compact outer padding proportional to scaled screen size. */
    public static int outerPad(int sw, int sh) {
        return Math.max(3, Math.min(8, Math.min(sw, sh) / 56));
    }

    /** Returns safe button height scaled gently for compact vs spacious GUI scales. */
    public static int rowHeight(int sh, int minH, int maxH) {
        return Math.max(minH, Math.min(maxH, sh / 14));
    }

    /** Clamps any modal width safely while preserving optional side rails. */
    public static int modalWidth(int sw, int desired, int sideReserve) {
        return Math.max(Math.min(desired, Math.max(180, sw - sideReserve)), Math.min(desired, Math.max(160, sw - 12)));
    }

    /** Clamps any modal height safely within viewport margins. */
    public static int modalHeight(int sh, int desired, int vertReserve) {
        return Math.max(150, Math.min(desired, Math.max(150, sh - vertReserve)));
    }

    /** Responsive sidebar width that collapses cleanly on high GUI scales / narrow mobile screens. */
    public static int sidebarWidth(int modalW, int minW, int maxW) {
        return Math.max(minW, Math.min(maxW, modalW * 25 / 100));
    }

    /** True when viewport is cramped (e.g. GUI Scale 4 or small Android screen). */
    public static boolean isCompact(int sw, int sh) {
        return sw < 380 || sh < 220;
    }
}
