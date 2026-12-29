package com.abysslauncher.essentials.ui.theme;

import com.abysslauncher.essentials.config.EssentialsConfig;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Registry of 100% free built-in Abyss Essentials themes and validated custom user themes.
 */
public final class ThemeRegistry {
    public static final String DEFAULT_THEME_ID = "essential_slate";

    private static final Map<String, AbyssTheme> THEMES = new LinkedHashMap<>();

    static {
        registerBuiltIn(new AbyssTheme(
                DEFAULT_THEME_ID,
                "Essential Slate",
                "Refined matte charcoal with crisp electric blue accents.",
                new ThemePalette(
                        0xB8080A0D, 0xF5111317, 0xFF191C21, 0xFF171A1F, 0xFF182A3C,
                        0xFF1D7FE0, 0xFF38BDF8, 0xFF2B3038,
                        0xFFF5F7FA, 0xFFC5CCD6, 0xFF838B97,
                        0xFF1E9B52, 0xFFFACC15, 0xFFD93F52, 0xFF38BDF8
                ),
                true
        ));
        registerBuiltIn(new AbyssTheme(
                "obsidian_magma",
                "Obsidian Magma",
                "Signature dark obsidian with molten ember accents.",
                new ThemePalette(
                        0xE90B090A, 0xF3151112, 0xFF1D1718, 0xFF211A1B, 0xFF33211E,
                        0xFFFF5B24, 0xFF22D3EE, 0xFF574A4C,
                        0xFFFFF4EF, 0xFFB9AAA4, 0xFF92817B,
                        0xFF34D399, 0xFFF59E0B, 0xFFF87171, 0xFF38BDF8
                ),
                true
        ));
        registerBuiltIn(new AbyssTheme(
                "void_amethyst",
                "Void Amethyst",
                "Deep midnight slate with glowing violet highlights.",
                new ThemePalette(
                        0xE909070F, 0xF3130E1D, 0xFF1A1426, 0xFF211930, 0xFF32214A,
                        0xFFA855F7, 0xFFEC4899, 0xFF4C3D63,
                        0xFFF5F3FF, 0xFFC4B5FD, 0xFF9585B3,
                        0xFF34D399, 0xFFFBBF24, 0xFFFB7185, 0xFF38BDF8
                ),
                true
        ));
        registerBuiltIn(new AbyssTheme(
                "cyber_cyan",
                "Cyber Cyan",
                "High-contrast carbon black with electric cyan trim.",
                new ThemePalette(
                        0xE9060A0E, 0xF30C131A, 0xFF121C26, 0xFF16222E, 0xFF163242,
                        0xFF22D3EE, 0xFF38BDF8, 0xFF334E63,
                        0xFFECFEFF, 0xFFA5D8E6, 0xFF7FA3B3,
                        0xFF4ADE80, 0xFFFACC15, 0xFFF87171, 0xFF60A5FA
                ),
                true
        ));
        registerBuiltIn(new AbyssTheme(
                "glacier_frost",
                "Glacier Frost",
                "Cool arctic charcoal with crisp ice-blue accents.",
                new ThemePalette(
                        0xE9070C12, 0xF30F1722, 0xFF162230, 0xFF1B2938, 0xFF21364A,
                        0xFF7DD3FC, 0xFFE0F2FE, 0xFF3E556B,
                        0xFFF0F9FF, 0xFFBAD2E6, 0xFF8AA3B8,
                        0xFF34D399, 0xFFFDE047, 0xFFFB7185, 0xFF38BDF8
                ),
                true
        ));
        registerBuiltIn(new AbyssTheme(
                "sakura_dusk",
                "Sakura Dusk",
                "Warm plum shadow with soft cherry-blossom highlights.",
                new ThemePalette(
                        0xE90D070B, 0xF3190F15, 0xFF23161E, 0xFF2A1B24, 0xFF3E2232,
                        0xFFF472B6, 0xFFFDA4AF, 0xFF634353,
                        0xFFFFF1F2, 0xFFE2BECA, 0xFFB08A98,
                        0xFF4ADE80, 0xFFFBBF24, 0xFFFB7185, 0xFF67E8F9
                ),
                true
        ));
        registerBuiltIn(new AbyssTheme(
                "emerald_abyss",
                "Emerald Abyss",
                "Dark forest obsidian with sharp emerald accents.",
                new ThemePalette(
                        0xE9060C09, 0xF30D1712, 0xFF14211A, 0xFF192920, 0xFF1D3B2C,
                        0xFF34D399, 0xFFBEF264, 0xFF385746,
                        0xFFECFDF5, 0xFFA7D6C0, 0xFF7FA694,
                        0xFF4ADE80, 0xFFFACC15, 0xFFF87171, 0xFF38BDF8
                ),
                true
        ));
    }

    private ThemeRegistry() {}

    private static synchronized void registerBuiltIn(AbyssTheme theme) {
        THEMES.put(theme.id(), theme);
    }

    public static synchronized boolean registerCustom(AbyssTheme theme) {
        if (theme == null || theme.id() == null || theme.id().isBlank()) return false;
        String id = theme.id().toLowerCase(Locale.ROOT);
        AbyssTheme existing = THEMES.get(id);
        if (existing != null && existing.builtIn()) return false;
        THEMES.put(id, theme);
        return true;
    }

    public static synchronized AbyssTheme byId(String rawId) {
        if (rawId != null && !rawId.isBlank()) {
            AbyssTheme found = THEMES.get(rawId.trim().toLowerCase(Locale.ROOT));
            if (found != null) return found;
        }
        return THEMES.get(DEFAULT_THEME_ID);
    }

    public static AbyssTheme active() {
        return byId(EssentialsConfig.get().themeId);
    }

    public static ThemePalette activePalette() {
        return active().palette();
    }

    public static synchronized List<AbyssTheme> all() {
        return new ArrayList<>(THEMES.values());
    }

    public static synchronized void removeCustomThemes() {
        THEMES.entrySet().removeIf(e -> !e.getValue().builtIn());
    }
}
