package com.abysslauncher.essentials.ui.theme;

import com.abysslauncher.essentials.ui.PlainText;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Pure-JVM, strictly validated loader for custom Abyss theme JSON files.
 * Security gates (Phase 1 Security Audit):
 * - Max 32 KB UTF-8 payload
 * - Rejects unknown keys (zero filesystem path references or script fields)
 * - Strict #RRGGBB / #AARRGGBB hex color regex
 * - Emits non-fatal contrast warnings if textPrimary vs surface/card < 4.5:1
 */
public final class ThemeJsonLoader {
    public static final int MAX_BYTES = 32 * 1024;
    private static final Pattern VALID_ID = Pattern.compile("^[a-z0-9_]{3,40}$");
    private static final Pattern HEX_COLOR = Pattern.compile("^#([0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})$");
    private static final Set<String> ALLOWED_TOP_KEYS = Set.of("id", "name", "description", "colors");
    private static final Set<String> ALLOWED_COLOR_KEYS = Set.of(
            "bgOverlay", "surface", "surfaceAlt", "card", "cardActive",
            "accent", "accentAlt", "border",
            "textPrimary", "textSecondary", "textMuted",
            "success", "warning", "danger", "info"
    );

    private ThemeJsonLoader() {}

    public static LoadResult parse(String jsonText) {
        if (jsonText == null || jsonText.isBlank()) {
            return LoadResult.error("Theme JSON is empty.");
        }
        if (jsonText.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            return LoadResult.error("Theme JSON exceeds 32 KB limit.");
        }
        JsonObject root;
        try {
            JsonElement el = JsonParser.parseString(jsonText);
            if (!el.isJsonObject()) return LoadResult.error("Theme JSON root must be an object.");
            root = el.getAsJsonObject();
        } catch (RuntimeException ex) {
            return LoadResult.error("Malformed theme JSON.");
        }

        for (String key : root.keySet()) {
            if (!ALLOWED_TOP_KEYS.contains(key)) {
                return LoadResult.error("Unknown theme field: " + key);
            }
        }

        String id = stringField(root, "id").toLowerCase(Locale.ROOT);
        if (!VALID_ID.matcher(id).matches()) {
            return LoadResult.error("Theme id must match [a-z0-9_]{3,40}.");
        }
        String name = PlainText.sanitize(stringField(root, "name")).trim();
        if (name.isEmpty() || name.length() > 40) {
            return LoadResult.error("Theme name must be 1–40 characters.");
        }
        String desc = PlainText.sanitize(stringField(root, "description")).trim();
        if (desc.length() > 120) desc = desc.substring(0, 120);

        if (!root.has("colors") || !root.get("colors").isJsonObject()) {
            return LoadResult.error("Theme must include a colors object.");
        }
        JsonObject colors = root.getAsJsonObject("colors");
        for (String key : colors.keySet()) {
            if (!ALLOWED_COLOR_KEYS.contains(key)) {
                return LoadResult.error("Unknown color key: " + key);
            }
        }

        ThemePalette base = ThemeRegistry.byId(ThemeRegistry.DEFAULT_THEME_ID).palette();
        try {
            ThemePalette palette = new ThemePalette(
                    colorOr(colors, "bgOverlay", base.bgOverlay()),
                    colorOr(colors, "surface", base.surface()),
                    colorOr(colors, "surfaceAlt", base.surfaceAlt()),
                    colorOr(colors, "card", base.card()),
                    colorOr(colors, "cardActive", base.cardActive()),
                    colorOr(colors, "accent", base.accent()),
                    colorOr(colors, "accentAlt", base.accentAlt()),
                    colorOr(colors, "border", base.border()),
                    colorOr(colors, "textPrimary", base.textPrimary()),
                    colorOr(colors, "textSecondary", base.textSecondary()),
                    colorOr(colors, "textMuted", base.textMuted()),
                    colorOr(colors, "success", base.success()),
                    colorOr(colors, "warning", base.warning()),
                    colorOr(colors, "danger", base.danger()),
                    colorOr(colors, "info", base.info())
            );
            List<String> warnings = new ArrayList<>();
            if (!palette.hasReadablePrimaryContrast()) {
                warnings.add("Low contrast between textPrimary and surface/card (< 4.5:1).");
            }
            return new LoadResult(true, new AbyssTheme(id, name, desc, palette, false), "", warnings);
        } catch (IllegalArgumentException ex) {
            return LoadResult.error(ex.getMessage());
        }
    }

    public static int parseHexArgb(String raw) {
        if (raw == null || !HEX_COLOR.matcher(raw.trim()).matches()) {
            throw new IllegalArgumentException("Color must be #RRGGBB or #AARRGGBB.");
        }
        String hex = raw.trim().substring(1);
        long parsed = Long.parseUnsignedLong(hex, 16);
        if (hex.length() == 6) {
            return (int) (0xFF000000L | parsed);
        }
        return (int) parsed;
    }

    private static int colorOr(JsonObject colors, String key, int fallback) {
        if (!colors.has(key) || colors.get(key).isJsonNull()) return fallback;
        JsonElement el = colors.get(key);
        if (!el.isJsonPrimitive() || !el.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException("Color '" + key + "' must be a hex string.");
        }
        return parseHexArgb(el.getAsString());
    }

    private static String stringField(JsonObject obj, String key) {
        if (!obj.has(key) || obj.get(key).isJsonNull() || !obj.get(key).isJsonPrimitive()) return "";
        return obj.get(key).getAsString();
    }

    public record LoadResult(boolean ok, AbyssTheme theme, String error, List<String> warnings) {
        static LoadResult error(String message) {
            return new LoadResult(false, null, message, List.of());
        }
    }
}
