package com.abysslauncher.essentials.cosmetics;

import com.abysslauncher.essentials.config.EssentialsConfig;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;

/**
 * Manages Abyss Cosmetics state, local abyss_wardrobe manifest sync (compatible with
 * Abyss Launcher PC & AbyssWardrobeMod), and client-side Emote visual bursts.
 */
public final class CosmeticsManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path WARDROBE_DIR = FabricLoader.getInstance().getGameDir().resolve("abyss_wardrobe");
    private static final Path MANIFEST_FILE = WARDROBE_DIR.resolve("cosmetics_manifest.json");
    private static final Path LEGACY_FILE = WARDROBE_DIR.resolve("cosmetics.json");

    public static final List<EmotePreset> BUILTIN_EMOTES = List.of(
            new EmotePreset("emote_cosmic_wave", "Cosmic Wave", ParticleTypes.END_ROD, true, 0xFF38BDF8),
            new EmotePreset("emote_void_backflip", "Void Backflip", ParticleTypes.REVERSE_PORTAL, false, 0xFFA855F7),
            new EmotePreset("emote_magma_flex", "Magma Flex", ParticleTypes.FLAME, true, 0xFFFF6B35),
            new EmotePreset("emote_soul_salute", "Soul Salute", ParticleTypes.SOUL_FIRE_FLAME, true, 0xFF22D3EE),
            new EmotePreset("emote_sakura_bow", "Sakura Bow", ParticleTypes.CHERRY_LEAVES, false, 0xFFF472B6),
            new EmotePreset("emote_victory_spark", "Victory Spark", ParticleTypes.HAPPY_VILLAGER, true, 0xFF34D399)
    );

    public final List<JsonObject> catalog = new ArrayList<>();
    public final Set<String> owned = new HashSet<>();
    public final Set<String> favorites = new HashSet<>();
    public final Map<String, String> equipped = new HashMap<>();
    public String abyssId = "";
    public String username = "";

    public static boolean isWardrobeModLoaded() {
        var loader = FabricLoader.getInstance();
        return loader.isModLoaded("abyss_wardrobe") || loader.isModLoaded("abysswardrobe");
    }

    private static final long MAX_MANIFEST_BYTES = 256 * 1024L;

    public void loadLocalManifest() {
        Path source = Files.isRegularFile(MANIFEST_FILE) ? MANIFEST_FILE : LEGACY_FILE;
        if (!Files.isRegularFile(source)) return;
        try {
            if (Files.size(source) > MAX_MANIFEST_BYTES) return;
            JsonObject json = JsonParser.parseString(Files.readString(source)).getAsJsonObject();
            if (abyssId.isBlank()) abyssId = string(json, "abyssId");
            if (username.isBlank()) username = string(json, "username");
            JsonObject eq = object(json.get("equipped"));
            if (eq != null) {
                for (Map.Entry<String, JsonElement> entry : eq.entrySet()) {
                    if (entry.getValue() != null && !entry.getValue().isJsonNull() && entry.getValue().isJsonPrimitive()) {
                        equipped.put(entry.getKey(), entry.getValue().getAsString());
                    }
                }
            }
            com.abysslauncher.essentials.render.CosmeticRenderState.updateLocalPlayerEquipped(equipped);
            com.abysslauncher.essentials.pets.PetManager.shared().updateLocalEquipped(equipped);
        } catch (IOException | RuntimeException ignored) {
            // Leave existing in-memory state intact on malformed local manifest.
        }
    }

    public void saveLocalManifest(String portalUrl) {
        try {
            Files.createDirectories(WARDROBE_DIR);
            JsonObject eq = new JsonObject();
            for (Map.Entry<String, String> entry : equipped.entrySet()) {
                if (entry.getValue() != null && !entry.getValue().isBlank()) {
                    eq.addProperty(entry.getKey(), entry.getValue());
                }
            }
            JsonObject payload = new JsonObject();
            payload.addProperty("abyssId", abyssId);
            payload.addProperty("abyss_id", abyssId);
            payload.addProperty("username", username);
            payload.addProperty("portalUrl", portalUrl);
            payload.addProperty("backend_url", portalUrl);
            payload.add("equipped", eq);
            payload.addProperty("updatedAt", Instant.now().toString());
            String json = GSON.toJson(payload);
            Files.writeString(MANIFEST_FILE, json);
            Files.writeString(LEGACY_FILE, json);
            com.abysslauncher.essentials.render.CosmeticRenderState.updateLocalPlayerEquipped(equipped);
            com.abysslauncher.essentials.pets.PetManager.shared().updateLocalEquipped(equipped);
            String petId = equipped.getOrDefault("shoulder_pet", equipped.getOrDefault("floating_pet", ""));
            com.abysslauncher.essentials.sync.VisualSyncProtocol.PetState petState = petId.isBlank()
                    ? null : new com.abysslauncher.essentials.sync.VisualSyncProtocol.PetState(petId, "", "IDLE", 1.0f);
            com.abysslauncher.essentials.sync.VisualSyncClient.shared().publishLocalState(equipped, petState, null);
        } catch (IOException ignored) {
            // Local manifest sync failure must not crash gameplay.
        }
    }

    public void updateFromBootstrap(JsonObject bootstrap) {
        if (bootstrap == null) return;
        JsonObject profile = object(bootstrap.get("profile"));
        if (profile != null) {
            abyssId = string(profile, "abyssId");
            username = string(profile, "username");
            owned.clear();
            for (JsonElement el : array(profile.get("ownedCosmetics"))) {
                if (el.isJsonPrimitive()) owned.add(el.getAsString());
            }
            favorites.clear();
            for (JsonElement el : array(profile.get("favorites"))) {
                if (el.isJsonPrimitive()) favorites.add(el.getAsString());
            }
            JsonObject eq = object(profile.get("equipped"));
            if (eq != null) {
                equipped.clear();
                for (Map.Entry<String, JsonElement> entry : eq.entrySet()) {
                    if (entry.getValue() != null && !entry.getValue().isJsonNull() && entry.getValue().isJsonPrimitive()) {
                        String val = entry.getValue().getAsString().trim();
                        if (!val.isBlank()) equipped.put(entry.getKey(), val);
                    }
                }
            }
        }

        catalog.clear();
        JsonArray remoteCatalog = array(bootstrap.get("catalog"));
        for (JsonElement el : remoteCatalog) {
            if (el.isJsonObject()) catalog.add(el.getAsJsonObject());
        }
        if (catalog.isEmpty()) {
            seedFallbackCatalog();
        }
    }

    public void seedFallbackCatalog() {
        catalog.clear();
        for (EmotePreset emote : BUILTIN_EMOTES) {
            JsonObject item = new JsonObject();
            item.addProperty("id", emote.id());
            item.addProperty("name", emote.name());
            item.addProperty("slot", "emote");
            item.addProperty("category", "emote");
            item.addProperty("rarity", "common");
            item.addProperty("priceCoins", 0);
            catalog.add(item);
            owned.add(emote.id());
        }
    }

    public boolean isOwnedOrFree(JsonObject item) {
        String id = string(item, "id");
        if (owned.contains(id)) return true;
        int price = intVal(item, "priceCoins", -1);
        return price == 0;
    }

    public boolean isEquipped(JsonObject item) {
        String id = string(item, "id");
        String slot = string(item, "slot");
        return !id.isBlank() && id.equals(equipped.get(slot));
    }

    public static EmotePreset findEmote(String id) {
        for (EmotePreset preset : BUILTIN_EMOTES) {
            if (preset.id().equals(id)) return preset;
        }
        return BUILTIN_EMOTES.get(0);
    }

    public static void playEmote(MinecraftClient client, String emoteId) {
        if (client == null || client.player == null || client.world == null) return;
        EmotePreset preset = findEmote(emoteId);
        var started = com.abysslauncher.essentials.emotes.EmoteManager.shared()
                .start(client.player.getId(), preset.id(), System.currentTimeMillis(), false);
        if (!started.started()) {
            client.player.sendMessage(Text.literal(started.error()), true);
            return;
        }
        EssentialsConfig.get().quickEmoteId = preset.id();
        EssentialsConfig.save();
        com.abysslauncher.essentials.sync.VisualSyncClient.shared()
                .sendEmoteStart(preset.id(), started.definition().loop());

        if (preset.swingHand()) {
            client.player.swingHand(Hand.MAIN_HAND);
        }
        double px = client.player.getX();
        double py = client.player.getY() + 1.0;
        double pz = client.player.getZ();
        int particleCount = com.abysslauncher.essentials.config.PerformanceProfile.active().scaleParticleCount(20);
        for (int i = 0; i < particleCount; i++) {
            double angle = (Math.PI * 2.0 * i) / Math.max(1, particleCount);
            double radius = 0.75 + (i % 3) * 0.2;
            double vx = Math.cos(angle) * 0.04;
            double vz = Math.sin(angle) * 0.04;
            client.world.addParticle(preset.particle(),
                    px + Math.cos(angle) * radius,
                    py + ((i % 5) - 2) * 0.16,
                    pz + Math.sin(angle) * radius,
                    vx, 0.06, vz);
        }
        client.player.sendMessage(Text.literal("Abyss Emote: " + preset.name()), true);
    }

    public static boolean matchesCategory(JsonObject item, String filter, Set<String> favorites) {
        if ("all".equals(filter)) return true;
        String id = string(item, "id");
        if ("favs".equals(filter)) return favorites.contains(id);
        String slot = string(item, "slot").toLowerCase(Locale.ROOT);
        return switch (filter) {
            case "cape" -> "cape".equals(slot);
            case "wings" -> "wings".equals(slot);
            case "head" -> "head".equals(slot) || "face".equals(slot);
            case "back" -> "back".equals(slot);
            case "pets" -> slot.contains("pet");
            case "fx" -> "aura".equals(slot) || "trail".equals(slot) || "particles".equals(slot) || "name_tag".equals(slot);
            default -> true;
        };
    }

    public static int rarityColor(String rarity) {
        return switch (rarity == null ? "" : rarity.toLowerCase(Locale.ROOT)) {
            case "mythic" -> 0xFFF43F5E;
            case "legendary" -> 0xFFF59E0B;
            case "epic" -> 0xFFA855F7;
            case "rare" -> 0xFF38BDF8;
            default -> 0xFF94A3B8;
        };
    }

    public static int parseHexColor(JsonObject item, int index, int fallback) {
        JsonArray colors = array(item.get("colors"));
        if (colors.size() <= index || !colors.get(index).isJsonPrimitive()) return fallback;
        String raw = colors.get(index).getAsString().trim();
        if (raw.startsWith("#")) raw = raw.substring(1);
        if (raw.length() != 6) return fallback;
        try {
            return 0xFF000000 | Integer.parseInt(raw, 16);
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private static String string(JsonObject obj, String key) {
        try { return obj != null && obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsString().trim() : ""; }
        catch (RuntimeException ignored) { return ""; }
    }

    private static int intVal(JsonObject obj, String key, int fallback) {
        try { return obj != null && obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsInt() : fallback; }
        catch (RuntimeException ignored) { return fallback; }
    }

    private static JsonObject object(JsonElement el) {
        return el != null && el.isJsonObject() ? el.getAsJsonObject() : null;
    }

    private static JsonArray array(JsonElement el) {
        return el != null && el.isJsonArray() ? el.getAsJsonArray() : new JsonArray();
    }

    public record EmotePreset(String id, String name, ParticleEffect particle, boolean swingHand, int accentColor) {}
}
