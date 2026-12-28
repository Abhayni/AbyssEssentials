package com.abysslauncher.essentials.cosmetics;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure Java persistent store for user-saved multi-slot cosmetic loadouts.
 * Validates equipped cosmetic IDs against the catalog and keeps customizations intact.
 */
public final class CosmeticLoadoutStore {
    public static final int MAX_LOADOUTS = 16;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public record SavedLoadout(
            String id,
            String name,
            Map<String, String> equipped,
            Map<String, CosmeticCustomization> customizations
    ) {}

    private final Path file;
    private final List<SavedLoadout> loadouts = new ArrayList<>();

    public CosmeticLoadoutStore(Path file) {
        this.file = file;
    }

    public synchronized List<SavedLoadout> list() {
        return List.copyOf(loadouts);
    }

    public synchronized SavedLoadout saveLoadout(
            String name,
            Map<String, String> equipped,
            Map<String, CosmeticCustomization> customizations
    ) {
        String cleanName = sanitizeName(name);
        String id = "loadout_" + Integer.toHexString(cleanName.toLowerCase().hashCode()) + "_" + (loadouts.size() + 1);
        Map<String, String> validEq = new LinkedHashMap<>();
        for (var e : equipped.entrySet()) {
            if (e.getKey() != null && e.getValue() != null && CosmeticsCatalog.findById(e.getValue()) != null) {
                validEq.put(e.getKey(), e.getValue());
            }
        }
        Map<String, CosmeticCustomization> validCust = new LinkedHashMap<>();
        for (var e : customizations.entrySet()) {
            if (validEq.containsValue(e.getKey()) && e.getValue() != null) {
                validCust.put(e.getKey(), e.getValue());
            }
        }
        // Replace existing loadout with same name (case-insensitive)
        loadouts.removeIf(l -> l.name().equalsIgnoreCase(cleanName));
        while (loadouts.size() >= MAX_LOADOUTS) {
            loadouts.remove(0);
        }
        SavedLoadout saved = new SavedLoadout(id, cleanName, Map.copyOf(validEq), Map.copyOf(validCust));
        loadouts.add(saved);
        persist();
        return saved;
    }

    public synchronized boolean deleteByName(String name) {
        boolean removed = loadouts.removeIf(l -> l.name().equalsIgnoreCase(name));
        if (removed) persist();
        return removed;
    }

    public synchronized void load() {
        loadouts.clear();
        if (file == null || !Files.isRegularFile(file)) return;
        try {
            JsonObject root = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            JsonArray arr = root.getAsJsonArray("loadouts");
            if (arr == null) return;
            for (JsonElement el : arr) {
                if (!el.isJsonObject()) continue;
                JsonObject o = el.getAsJsonObject();
                String id = o.has("id") ? o.get("id").getAsString() : "loadout";
                String name = sanitizeName(o.has("name") ? o.get("name").getAsString() : "Loadout");
                Map<String, String> eq = new LinkedHashMap<>();
                if (o.has("equipped") && o.get("equipped").isJsonObject()) {
                    for (var e : o.getAsJsonObject("equipped").entrySet()) {
                        if (e.getValue().isJsonPrimitive()) {
                            String cid = e.getValue().getAsString().trim();
                            if (CosmeticsCatalog.findById(cid) != null) eq.put(e.getKey(), cid);
                        }
                    }
                }
                Map<String, CosmeticCustomization> cust = new LinkedHashMap<>();
                if (o.has("customizations") && o.get("customizations").isJsonObject()) {
                    for (var e : o.getAsJsonObject("customizations").entrySet()) {
                        if (e.getValue().isJsonObject()) {
                            cust.put(e.getKey(), CosmeticCustomization.fromJson(e.getValue().getAsJsonObject()));
                        }
                    }
                }
                loadouts.add(new SavedLoadout(id, name, Map.copyOf(eq), Map.copyOf(cust)));
            }
        } catch (IOException | RuntimeException ignored) {}
    }

    public synchronized void persist() {
        if (file == null) return;
        try {
            Files.createDirectories(file.getParent());
            JsonArray arr = new JsonArray();
            for (SavedLoadout l : loadouts) {
                JsonObject o = new JsonObject();
                o.addProperty("id", l.id());
                o.addProperty("name", l.name());
                JsonObject eq = new JsonObject();
                for (var e : l.equipped().entrySet()) eq.addProperty(e.getKey(), e.getValue());
                o.add("equipped", eq);
                JsonObject cust = new JsonObject();
                for (var e : l.customizations().entrySet()) cust.add(e.getKey(), e.getValue().toJson());
                o.add("customizations", cust);
                arr.add(o);
            }
            JsonObject root = new JsonObject();
            root.addProperty("schemaVersion", 1);
            root.add("loadouts", arr);
            Files.writeString(file, GSON.toJson(root));
        } catch (IOException ignored) {}
    }

    private static String sanitizeName(String raw) {
        if (raw == null) return "Loadout";
        String s = raw.replaceAll("[\\r\\n\\t]", " ").trim();
        if (s.isEmpty()) return "Loadout";
        return s.length() > 32 ? s.substring(0, 32) : s;
    }
}
