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
import java.util.Arrays;

/**
 * Pure Java persistent store for customizable radial Emote Wheels (3 wheels × 8 slots = 24 slots).
 * Used identically by:
 *   - Wardrobe Emotes Studio right-side 3x3 Wheel Editor (matching uploaded reference image)
 *   - Standalone Circular Quick Emote Wheel (EmoteWheelScreen)
 * Zero Minecraft/LWJGL/AWT imports — fully unit-testable headlessly.
 */
public final class EmoteWheelStore {
    public static final int WHEEL_COUNT = 3;
    public static final int SLOTS_PER_WHEEL = 8; // Top, TR, Right, BR, Bottom, BL, Left, TL (clockwise)

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private final Path file;
    private final String[][] wheels = new String[WHEEL_COUNT][SLOTS_PER_WHEEL];
    private int activeWheelIndex = 0;

    public EmoteWheelStore(Path file) {
        this.file = file;
        seedDefaults();
    }

    public void seedDefaults() {
        for (int w = 0; w < WHEEL_COUNT; w++) {
            Arrays.fill(wheels[w], null);
        }
        // Wheel #1: instantly usable 4 cardinal + 4 quick slots pre-seeded with favorite Abyss emotes!
        wheels[0][0] = "emote_cosmic_wave";     // Top (12 o'clock)
        wheels[0][2] = "emote_victory_spark";   // Right (3 o'clock)
        wheels[0][4] = "emote_star_dance";      // Bottom (6 o'clock)
        wheels[0][6] = "emote_void_backflip";   // Left (9 o'clock)
        // Wheel #2: pose & social pack
        wheels[1][0] = "emote_soul_salute";
        wheels[1][2] = "emote_abyss_clap";
        wheels[1][4] = "emote_sakura_bow";
        wheels[1][6] = "emote_shrug_it_off";
        // Wheel #3: chill & showcase pack
        wheels[2][0] = "emote_magma_flex";
        wheels[2][2] = "emote_royal_point";
        wheels[2][4] = "emote_chill_sit";
        wheels[2][6] = "emote_sleep_float";
    }

    public int activeWheel() {
        return activeWheelIndex;
    }

    public void setActiveWheel(int idx) {
        activeWheelIndex = ((idx % WHEEL_COUNT) + WHEEL_COUNT) % WHEEL_COUNT;
    }

    public void nextWheel() { setActiveWheel(activeWheelIndex + 1); }
    public void prevWheel() { setActiveWheel(activeWheelIndex - 1); }

    public String getSlot(int wheelIdx, int slotIdx) {
        if (wheelIdx < 0 || wheelIdx >= WHEEL_COUNT || slotIdx < 0 || slotIdx >= SLOTS_PER_WHEEL) return null;
        return wheels[wheelIdx][slotIdx];
    }

    public void setSlot(int wheelIdx, int slotIdx, String emoteId) {
        if (wheelIdx < 0 || wheelIdx >= WHEEL_COUNT || slotIdx < 0 || slotIdx >= SLOTS_PER_WHEEL) return;
        if (emoteId == null || emoteId.isBlank()) {
            wheels[wheelIdx][slotIdx] = null;
            return;
        }
        if (EmoteCatalog.exists(emoteId)) {
            wheels[wheelIdx][slotIdx] = emoteId;
        }
    }

    public void clearSlot(int wheelIdx, int slotIdx) {
        setSlot(wheelIdx, slotIdx, null);
    }

    /** Returns wheel slot index [0..7] matching polar screen angle (0=Top clockwise). */
    public static int slotFromCursor(double dx, double dy, double minRadius) {
        double dist = Math.hypot(dx, dy);
        if (dist < minRadius) return -1;
        // atan2(dx, -dy): 0 at Top (0,-1), +pi/2 at Right (1,0), pi at Bottom, -pi/2 at Left
        double deg = Math.toDegrees(Math.atan2(dx, -dy));
        if (deg < 0) deg += 360.0;
        return (int) Math.floor((deg + 22.5) / 45.0) % SLOTS_PER_WHEEL;
    }

    public void load() {
        if (file == null || !Files.isRegularFile(file)) return;
        try {
            JsonObject root = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            if (root.has("activeWheel") && root.get("activeWheel").isJsonPrimitive()) {
                setActiveWheel(root.get("activeWheel").getAsInt());
            }
            if (root.has("wheels") && root.get("wheels").isJsonArray()) {
                JsonArray arr = root.getAsJsonArray("wheels");
                for (int w = 0; w < Math.min(WHEEL_COUNT, arr.size()); w++) {
                    if (!arr.get(w).isJsonArray()) continue;
                    JsonArray row = arr.get(w).getAsJsonArray();
                    for (int s = 0; s < Math.min(SLOTS_PER_WHEEL, row.size()); s++) {
                        JsonElement el = row.get(s);
                        if (el != null && el.isJsonPrimitive()) {
                            String id = el.getAsString().trim();
                            wheels[w][s] = EmoteCatalog.exists(id) ? id : null;
                        } else {
                            wheels[w][s] = null;
                        }
                    }
                }
            }
        } catch (IOException | RuntimeException ignored) {}
    }

    public void save() {
        if (file == null) return;
        try {
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            JsonObject root = new JsonObject();
            root.addProperty("activeWheel", activeWheelIndex);
            JsonArray arr = new JsonArray();
            for (int w = 0; w < WHEEL_COUNT; w++) {
                JsonArray row = new JsonArray();
                for (int s = 0; s < SLOTS_PER_WHEEL; s++) {
                    if (wheels[w][s] != null) row.add(wheels[w][s]);
                    else row.add(com.google.gson.JsonNull.INSTANCE);
                }
                arr.add(row);
            }
            root.add("wheels", arr);
            Files.writeString(file, GSON.toJson(root));
        } catch (IOException ignored) {}
    }
}
