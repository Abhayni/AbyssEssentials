package com.abysslauncher.essentials.ui.theme;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ThemeJsonLoaderTest {
    @Test
    void builtInThemesAllHaveReadablePrimaryContrast() {
        var themes = ThemeRegistry.all();
        assertTrue(themes.size() >= 6);
        for (AbyssTheme t : themes) {
            assertTrue(t.builtIn());
            assertTrue(t.palette().hasReadablePrimaryContrast(),
                    "Theme contrast below 4.5:1: " + t.id());
        }
    }

    @Test
    void parsesValidCustomThemeAndSanitizesName() {
        String json = """
                {
                  "id": "midnight_forge",
                  "name": "§cMidnight Forge",
                  "description": "Custom test theme",
                  "colors": {
                    "surface": "#F0101218",
                    "card": "#1A1D24",
                    "accent": "#FF6A00",
                    "textPrimary": "#FFFFFF"
                  }
                }
                """;
        var res = ThemeJsonLoader.parse(json);
        assertTrue(res.ok(), res.error());
        assertEquals("midnight_forge", res.theme().id());
        assertEquals("Midnight Forge", res.theme().name());
        assertEquals(0xFFFF6A00, res.theme().palette().accent());
        assertEquals(0xF0101218, res.theme().palette().surface());
        assertTrue(res.warnings().isEmpty());
    }

    @Test
    void rejectsUnknownKeysInvalidHexPathsAndOversize() {
        assertFalse(ThemeJsonLoader.parse("""
                {"id":"bad_key","name":"Bad","script":"alert(1)","colors":{}}
                """).ok());
        assertFalse(ThemeJsonLoader.parse("""
                {"id":"bad_col","name":"Bad","colors":{"accent":"file:///etc/passwd"}}
                """).ok());
        assertFalse(ThemeJsonLoader.parse("""
                {"id":"bad_unknown_col","name":"Bad","colors":{"bgImage":"/tmp/x.png"}}
                """).ok());
        assertFalse(ThemeJsonLoader.parse("""
                {"id":"Invalid-ID","name":"Bad","colors":{}}
                """).ok());
        String huge = "{\"id\":\"huge_one\",\"name\":\"Huge\",\"description\":\""
                + "a".repeat(ThemeJsonLoader.MAX_BYTES + 10) + "\",\"colors\":{}}";
        assertFalse(ThemeJsonLoader.parse(huge).ok());
    }

    @Test
    void warnsOnLowContrastTheme() {
        var res = ThemeJsonLoader.parse("""
                {
                  "id": "low_contrast",
                  "name": "Low Contrast",
                  "colors": {
                    "surface": "#222222",
                    "card": "#252525",
                    "textPrimary": "#333333"
                  }
                }
                """);
        assertTrue(res.ok());
        assertFalse(res.warnings().isEmpty());
    }
}
