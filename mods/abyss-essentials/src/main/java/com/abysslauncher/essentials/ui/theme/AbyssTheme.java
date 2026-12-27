package com.abysslauncher.essentials.ui.theme;

/** Immutable metadata + color palette definition for an Abyss Essentials UI theme. */
public record AbyssTheme(
        String id,
        String name,
        String description,
        ThemePalette palette,
        boolean builtIn
) {}
