package com.abysslauncher.essentials.ui.studio;

import com.abysslauncher.essentials.ui.PlainText;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Pure-JVM local preset loadout store for Customization Studio (100% free).
 * Security rules:
 * - Max 12 saved loadouts
 * - Max 64 KB file size on read
 * - Catalog IDs only (zero URLs or arbitrary paths)
 * - Sanitized display names (1..32 chars)
 */
public final class StudioLoadoutStore {
    public static final int MAX_LOADOUTS = 12;
    public static final int MAX_NAME_LEN = 32;
    public static final long MAX_FILE_BYTES = 64 * 1024L;
    private static final Pattern SAFE_ID = Pattern.compile("^[a-z0-9_]{2,48}$");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type LIST_TYPE = new TypeToken<List<Loadout>>() {}.getType();

    private StudioLoadoutStore() {}

    public static List<Loadout> load(Path file) {
        if (file == null || !Files.isRegularFile(file)) return new ArrayList<>();
        try {
            if (Files.size(file) > MAX_FILE_BYTES) return new ArrayList<>();
            String raw = Files.readString(file, StandardCharsets.UTF_8);
            List<Loadout> parsed = GSON.fromJson(raw, LIST_TYPE);
            if (parsed == null) return new ArrayList<>();
            List<Loadout> clean = new ArrayList<>();
            for (Loadout item : parsed) {
                if (item == null) continue;
                String name = sanitizeName(item.name());
                if (name.isEmpty()) continue;
                Map<String, String> eq = sanitizeEquipped(item.equipped());
                String themeId = safeIdOr(item.themeId(), "obsidian_magma");
                clean.add(new Loadout(name, eq, themeId, Math.max(0L, item.savedAtMs())));
                if (clean.size() >= MAX_LOADOUTS) break;
            }
            return clean;
        } catch (IOException | RuntimeException ignored) {
            return new ArrayList<>();
        }
    }

    public static boolean save(Path file, List<Loadout> loadouts) {
        if (file == null) return false;
        try {
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            List<Loadout> safe = new ArrayList<>();
            if (loadouts != null) {
                for (Loadout item : loadouts) {
                    if (item == null) continue;
                    String name = sanitizeName(item.name());
                    if (name.isEmpty()) continue;
                    safe.add(new Loadout(name, sanitizeEquipped(item.equipped()),
                            safeIdOr(item.themeId(), "obsidian_magma"), Math.max(0L, item.savedAtMs())));
                    if (safe.size() >= MAX_LOADOUTS) break;
                }
            }
            Files.writeString(file, GSON.toJson(safe, LIST_TYPE), StandardCharsets.UTF_8);
            return true;
        } catch (IOException ignored) {
            return false;
        }
    }

    public static ActionResult upsert(List<Loadout> loadouts, String rawName,
                                      Map<String, String> equipped, String themeId, long nowMs) {
        String name = sanitizeName(rawName);
        if (name.isEmpty()) {
            return new ActionResult(false, null, "Enter a loadout name (1–32 chars).");
        }
        Loadout created = new Loadout(name, sanitizeEquipped(equipped), safeIdOr(themeId, "obsidian_magma"), nowMs);
        for (int i = 0; i < loadouts.size(); i++) {
            if (loadouts.get(i).name().equalsIgnoreCase(name)) {
                loadouts.set(i, created);
                return new ActionResult(true, created, "");
            }
        }
        if (loadouts.size() >= MAX_LOADOUTS) {
            return new ActionResult(false, null, "Maximum " + MAX_LOADOUTS + " loadouts reached.");
        }
        loadouts.add(0, created);
        return new ActionResult(true, created, "");
    }

    public static boolean removeByName(List<Loadout> loadouts, String name) {
        if (loadouts == null || name == null) return false;
        String clean = sanitizeName(name);
        return loadouts.removeIf(l -> l.name().equalsIgnoreCase(clean));
    }

    public static String sanitizeName(String raw) {
        String clean = PlainText.sanitize(raw).trim();
        return clean.length() > MAX_NAME_LEN ? clean.substring(0, MAX_NAME_LEN).trim() : clean;
    }

    private static Map<String, String> sanitizeEquipped(Map<String, String> raw) {
        Map<String, String> out = new LinkedHashMap<>();
        if (raw == null) return out;
        for (Map.Entry<String, String> entry : raw.entrySet()) {
            String slot = safeIdOr(entry.getKey(), "");
            String itemId = safeIdOr(entry.getValue(), "");
            if (!slot.isEmpty() && !itemId.isEmpty() && out.size() < 12) {
                out.put(slot, itemId);
            }
        }
        return out;
    }

    private static String safeIdOr(String raw, String fallback) {
        if (raw == null) return fallback;
        String clean = raw.trim().toLowerCase();
        return SAFE_ID.matcher(clean).matches() ? clean : fallback;
    }

    public record Loadout(String name, Map<String, String> equipped, String themeId, long savedAtMs) {}

    public record ActionResult(boolean ok, Loadout loadout, String error) {}
}
