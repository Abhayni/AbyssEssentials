package com.abysslauncher.essentials.cosmetics;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityFeatureRendererRegistrationCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.render.entity.feature.FeatureRenderer;
import net.minecraft.client.render.entity.feature.FeatureRendererContext;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.RotationAxis;

/**
 * Real in-game 3D voxel cosmetics FeatureRenderer for Minecraft Fabric 1.21.4.
 * Renders all equipped hats, crowns, halos, ears, horns, face visors/masks, flapping wings,
 * backpacks, twin katanas, jetpacks, billowing capes, and orbiting shoulder pets directly
 * on the PlayerEntityModel — ZERO external libraries, works on Windows AND Android Java launchers.
 */
public final class AbyssCosmeticsFeatureRenderer
        extends FeatureRenderer<PlayerEntityRenderState, PlayerEntityModel> {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path WARDROBE_DIR = FabricLoader.getInstance().getGameDir().resolve("abyss_wardrobe");
    private static final Path LOCAL_STATE_FILE = WARDROBE_DIR.resolve("cosmetics_manifest.json");
    private static final Identifier WHITE_TEX = Identifier.of("abyss_essentials", "textures/misc/white_px");
    private static volatile boolean whiteTexRegistered;

    /** Live equipped slot -> cosmeticId map (mirrored to cosmetics_manifest.json). */
    public static final Map<String, String> ACTIVE_EQUIPPED = new ConcurrentHashMap<>();
    /** Live cosmeticId -> color tintId map. */
    public static final Map<String, String> ACTIVE_TINTS = new ConcurrentHashMap<>();
    /** Live favorites set (local persistence). */
    public static final Set<String> ACTIVE_FAVORITES = Collections.synchronizedSet(new HashSet<>());
    public static volatile String ACTIVE_OUTFIT_NAME = "Feeling Cute";

    private static int auraTick;

    public AbyssCosmeticsFeatureRenderer(
            FeatureRendererContext<PlayerEntityRenderState, PlayerEntityModel> context) {
        super(context);
    }

    public static void register() {
        loadLocalState();
        // Seed starter showcase outfit on very first launch so the player immediately sees 3D cosmetics!
        if (ACTIVE_EQUIPPED.isEmpty() && !Files.isRegularFile(LOCAL_STATE_FILE)) {
            ACTIVE_EQUIPPED.putAll(CosmeticsCatalog.DEFAULT_OUTFITS.get(0).equipped());
            saveLocalState();
        }
        LivingEntityFeatureRendererRegistrationCallback.EVENT.register((entityType, entityRenderer, helper, ctx) -> {
            if (entityRenderer instanceof PlayerEntityRenderer playerRenderer) {
                helper.register(new AbyssCosmeticsFeatureRenderer(playerRenderer));
            }
        });
    }

    public static void loadLocalState() {
        if (!Files.isRegularFile(LOCAL_STATE_FILE)) return;
        try {
            JsonObject root = JsonParser.parseString(Files.readString(LOCAL_STATE_FILE)).getAsJsonObject();
            if (root.has("equipped") && root.get("equipped").isJsonObject()) {
                ACTIVE_EQUIPPED.clear();
                for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("equipped").entrySet()) {
                    if (e.getValue().isJsonPrimitive()) {
                        String val = e.getValue().getAsString().trim();
                        if (!val.isBlank()) ACTIVE_EQUIPPED.put(e.getKey(), val);
                    }
                }
            }
            if (root.has("tints") && root.get("tints").isJsonObject()) {
                ACTIVE_TINTS.clear();
                for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("tints").entrySet()) {
                    if (e.getValue().isJsonPrimitive()) {
                        ACTIVE_TINTS.put(e.getKey(), e.getValue().getAsString().trim());
                    }
                }
            }
            if (root.has("favorites") && root.get("favorites").isJsonArray()) {
                ACTIVE_FAVORITES.clear();
                for (JsonElement el : root.getAsJsonArray("favorites")) {
                    if (el.isJsonPrimitive()) ACTIVE_FAVORITES.add(el.getAsString());
                }
            }
            if (root.has("outfitName") && root.get("outfitName").isJsonPrimitive()) {
                ACTIVE_OUTFIT_NAME = root.get("outfitName").getAsString();
            }
        } catch (IOException | RuntimeException ignored) {}
    }

    public static void saveLocalState() {
        try {
            Files.createDirectories(WARDROBE_DIR);
            JsonObject root = new JsonObject();
            if (Files.isRegularFile(LOCAL_STATE_FILE)) {
                try {
                    root = JsonParser.parseString(Files.readString(LOCAL_STATE_FILE)).getAsJsonObject();
                } catch (RuntimeException ignored) {
                    root = new JsonObject();
                }
            }
            JsonObject eq = new JsonObject();
            for (var e : new HashMap<>(ACTIVE_EQUIPPED).entrySet()) eq.addProperty(e.getKey(), e.getValue());
            JsonObject tints = new JsonObject();
            for (var e : new HashMap<>(ACTIVE_TINTS).entrySet()) tints.addProperty(e.getKey(), e.getValue());
            var favs = new com.google.gson.JsonArray();
            synchronized (ACTIVE_FAVORITES) {
                for (String f : ACTIVE_FAVORITES) favs.add(f);
            }
            root.add("equipped", eq);
            root.add("tints", tints);
            root.add("favorites", favs);
            root.addProperty("outfitName", ACTIVE_OUTFIT_NAME);
            Files.writeString(LOCAL_STATE_FILE, GSON.toJson(root));
        } catch (IOException ignored) {}
    }

    public static void toggleEquip(CosmeticsCatalog.CosmeticDef def) {
        if (def == null) return;
        String current = ACTIVE_EQUIPPED.get(def.slot());
        if (def.id().equals(current)) {
            ACTIVE_EQUIPPED.remove(def.slot());
        } else {
            ACTIVE_EQUIPPED.put(def.slot(), def.id());
        }
        saveLocalState();
    }

    public static void applyOutfit(CosmeticsCatalog.OutfitPreset preset) {
        if (preset == null) return;
        ACTIVE_EQUIPPED.clear();
        ACTIVE_EQUIPPED.putAll(preset.equipped());
        ACTIVE_OUTFIT_NAME = preset.name();
        saveLocalState();
    }

    /** Spawns subtle live aura particles around the local player when a particles cosmetic is equipped. */
    public static void tickAura(MinecraftClient client) {
        if (client == null || client.player == null || client.world == null) return;
        String auraId = ACTIVE_EQUIPPED.get("particles");
        if (auraId == null || auraId.isBlank()) return;
        if ((auraTick++ % 4) != 0) return;

        double px = client.player.getX();
        double py = client.player.getY() + 0.9;
        double pz = client.player.getZ();
        double angle = (auraTick * 0.25);
        double r = 0.65;
        double ox = px + Math.cos(angle) * r;
        double oz = pz + Math.sin(angle) * r;
        double oy = py + Math.sin(angle * 0.7) * 0.45;

        switch (auraId) {
            case "fx_frost_orbit" -> client.world.addParticle(ParticleTypes.END_ROD, ox, oy, oz, 0, 0.01, 0);
            case "fx_sakura_drift" -> client.world.addParticle(ParticleTypes.CHERRY_LEAVES, ox, oy + 0.3, oz, 0.01, -0.02, 0.01);
            case "fx_ember_ring" -> client.world.addParticle(ParticleTypes.FLAME, ox, oy - 0.3, oz, 0, 0.03, 0);
            default -> {}
        }
    }

    private static void ensureWhiteTexture() {
        if (whiteTexRegistered) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null) return;
        whiteTexRegistered = true;
        try {
            NativeImage img = new NativeImage(1, 1, false);
            img.setColorArgb(0, 0, 0xFFFFFFFF);
            mc.getTextureManager().registerTexture(WHITE_TEX, new NativeImageBackedTexture(img));
        } catch (RuntimeException ignored) {
            whiteTexRegistered = false;
        }
    }

    @Override
    public void render(MatrixStack matrices, VertexConsumerProvider vertexConsumers, int light,
                       PlayerEntityRenderState state, float limbAngle, float limbDistance) {
        if (state.invisible || ACTIVE_EQUIPPED.isEmpty()) return;
        ensureWhiteTexture();
        if (!whiteTexRegistered) return;

        float t = (System.currentTimeMillis() % 100_000L) / 1000.0f;
        PlayerEntityModel model = getContextModel();
        VertexConsumer vc = vertexConsumers.getBuffer(RenderLayer.getEntityCutoutNoCull(WHITE_TEX));
        int fullLight = 0x00F000F0;

        // HEAD-ATTACHED COSMETICS (hat, head, face)
        renderAttachedToHead(matrices, vc, light, fullLight, model, t);

        // BODY-ATTACHED COSMETICS (wings, back, cape)
        renderAttachedToBody(matrices, vc, light, fullLight, model, t);

        // ORBITING PETS
        renderOrbitingPet(matrices, vc, light, fullLight, t);
    }

    private void renderAttachedToHead(MatrixStack ms, VertexConsumer vc, int light, int fullLight,
                                      PlayerEntityModel model, float t) {
        String hatId = ACTIVE_EQUIPPED.get("hat");
        String headId = ACTIVE_EQUIPPED.get("head");
        String faceId = ACTIVE_EQUIPPED.get("face");
        if (hatId == null && headId == null && faceId == null) return;

        ms.push();
        model.head.rotate(ms);
        // Model units: 1 unit = 1/16 block. Head spans x:[-4..4], y:[-8..0], z:[-4..4]
        if (hatId != null) {
            var def = CosmeticsCatalog.findById(hatId);
            if (def != null) {
                int p = CosmeticsCatalog.primaryColorFor(def, ACTIVE_TINTS.get(hatId));
                int a = CosmeticsCatalog.accentColorFor(def, ACTIVE_TINTS.get(hatId));
                switch (hatId) {
                    case "hat_abyss_cap" -> {
                        drawBox(ms, vc, light, -4.4f, -8.8f, -4.4f, 4.4f, -5.8f, 4.4f, p); // dome
                        drawBox(ms, vc, light, -4.2f, -6.4f, -7.8f, 4.2f, -5.6f, -4.2f, p); // brim
                        drawBox(ms, vc, fullLight, -1.2f, -8.2f, -4.6f, 1.2f, -6.8f, -4.3f, a); // front emblem
                    }
                    case "hat_propeller" -> {
                        drawBox(ms, vc, light, -4.3f, -8.6f, -4.3f, 4.3f, -6.0f, 4.3f, p);
                        drawBox(ms, vc, light, -0.5f, -10.5f, -0.5f, 0.5f, -8.5f, 0.5f, 0xFF9CA3AF);
                        ms.push();
                        ms.translate(0, -10.4f / 16f, 0);
                        ms.multiply(RotationAxis.POSITIVE_Y.rotation(t * 14f));
                        drawBox(ms, vc, fullLight, -5.5f, -0.4f, -0.9f, 5.5f, 0.2f, 0.9f, a);
                        ms.pop();
                    }
                    case "hat_royal_crown" -> {
                        drawBox(ms, vc, fullLight, -4.4f, -9.6f, -4.4f, 4.4f, -7.8f, 4.4f, p);
                        drawBox(ms, vc, fullLight, -4.4f, -11.4f, -4.4f, -2.4f, -9.6f, -2.4f, p);
                        drawBox(ms, vc, fullLight, 2.4f, -11.4f, -4.4f, 4.4f, -9.6f, -2.4f, p);
                        drawBox(ms, vc, fullLight, -1.1f, -11.8f, -4.5f, 1.1f, -9.6f, -2.6f, p);
                        drawBox(ms, vc, fullLight, -1.0f, -9.2f, -4.7f, 1.0f, -8.0f, -4.3f, a); // center gem
                    }
                    case "hat_grand_crown" -> {
                        drawBox(ms, vc, light, -3.9f, -11.2f, -3.9f, 3.9f, -8.0f, 3.9f, a); // velvet core
                        drawBox(ms, vc, fullLight, -4.5f, -9.5f, -4.5f, 4.5f, -7.8f, 4.5f, p); // gold base
                        drawBox(ms, vc, fullLight, -4.5f, -12.6f, -4.5f, -2.6f, -9.5f, -2.6f, p);
                        drawBox(ms, vc, fullLight, 2.6f, -12.6f, -4.5f, 4.5f, -9.5f, -2.6f, p);
                        drawBox(ms, vc, fullLight, -1.2f, -13.2f, -4.6f, 1.2f, -9.5f, -2.8f, p);
                        drawBox(ms, vc, fullLight, -1.2f, -13.8f, -1.2f, 1.2f, -11.2f, 1.2f, p); // spire
                    }
                    case "hat_plant_sprout" -> {
                        float sway = (float) Math.sin(t * 2.5f) * 0.08f;
                        ms.push();
                        ms.translate(0, -8f / 16f, 0);
                        ms.multiply(RotationAxis.POSITIVE_Z.rotation(sway));
                        drawBox(ms, vc, light, -0.5f, -3.8f, -0.5f, 0.5f, 0.2f, 0.5f, p);
                        drawBox(ms, vc, light, -4.4f, -4.6f, -1.6f, -0.2f, -3.2f, 1.6f, a);
                        drawBox(ms, vc, light, 0.2f, -4.6f, -1.6f, 4.4f, -3.2f, 1.6f, a);
                        ms.pop();
                    }
                    case "hat_frog_hood" -> {
                        drawBox(ms, vc, light, -4.5f, -8.8f, -4.5f, 4.5f, -5.8f, 4.5f, p);
                        drawBox(ms, vc, light, -4.2f, -11.2f, -3.5f, -1.6f, -8.6f, -1.0f, p);
                        drawBox(ms, vc, light, 1.6f, -11.2f, -3.5f, 4.2f, -8.6f, -1.0f, p);
                        drawBox(ms, vc, fullLight, -3.6f, -10.6f, -3.8f, -2.2f, -9.2f, -3.4f, 0xFF111111); // eye
                        drawBox(ms, vc, fullLight, 2.2f, -10.6f, -3.8f, 3.6f, -9.2f, -3.4f, 0xFF111111);
                        drawBox(ms, vc, light, -4.6f, -7.2f, -4.6f, -2.8f, -6.4f, -4.2f, a); // cheeks
                        drawBox(ms, vc, light, 2.8f, -7.2f, -4.6f, 4.6f, -6.4f, -4.2f, a);
                    }
                    case "hat_wizard" -> {
                        drawBox(ms, vc, light, -6.5f, -8.5f, -6.5f, 6.5f, -7.5f, 6.5f, p); // brim
                        drawBox(ms, vc, light, -4.2f, -11.5f, -4.2f, 4.2f, -8.4f, 4.2f, p);
                        drawBox(ms, vc, fullLight, -4.3f, -9.6f, -4.3f, 4.3f, -8.6f, 4.3f, a); // band
                        drawBox(ms, vc, light, -2.8f, -14.8f, -2.8f, 2.8f, -11.4f, 2.8f, p);
                        drawBox(ms, vc, light, -1.4f, -17.8f, -1.0f, 1.4f, -14.6f, 1.8f, p);
                    }
                    default -> {}
                }
            }
        }

        if (headId != null) {
            var def = CosmeticsCatalog.findById(headId);
            if (def != null) {
                int p = CosmeticsCatalog.primaryColorFor(def, ACTIVE_TINTS.get(headId));
                int a = CosmeticsCatalog.accentColorFor(def, ACTIVE_TINTS.get(headId));
                switch (headId) {
                    case "head_angel_halo" -> {
                        float bob = (float) Math.sin(t * 3f) * 0.5f;
                        drawBox(ms, vc, fullLight, -3.5f, -12.6f + bob, -3.5f, 3.5f, -11.8f + bob, -2.5f, p);
                        drawBox(ms, vc, fullLight, -3.5f, -12.6f + bob, 2.5f, 3.5f, -11.8f + bob, 3.5f, p);
                        drawBox(ms, vc, fullLight, -3.5f, -12.6f + bob, -2.5f, -2.5f, -11.8f + bob, 2.5f, p);
                        drawBox(ms, vc, fullLight, 2.5f, -12.6f + bob, -2.5f, 3.5f, -11.8f + bob, 2.5f, p);
                    }
                    case "head_void_halo" -> {
                        float bob = (float) Math.sin(t * 2.8f) * 0.6f;
                        ms.push();
                        ms.translate(0, (-12.2f + bob) / 16f, 0);
                        ms.multiply(RotationAxis.POSITIVE_Y.rotation(t * 2.2f));
                        drawBox(ms, vc, fullLight, -4.6f, -0.5f, -4.6f, -2.0f, 0.5f, -3.6f, p);
                        drawBox(ms, vc, fullLight, 2.0f, -0.5f, 3.6f, 4.6f, 0.5f, 4.6f, p);
                        drawBox(ms, vc, fullLight, -4.6f, -0.5f, 2.0f, -3.6f, 0.5f, 4.6f, a);
                        drawBox(ms, vc, fullLight, 3.6f, -0.5f, -4.6f, 4.6f, 0.5f, -2.0f, a);
                        ms.pop();
                    }
                    case "head_cat_ears" -> {
                        drawBox(ms, vc, light, -4.2f, -11.0f, -1.2f, -1.8f, -8.0f, 0.8f, p);
                        drawBox(ms, vc, light, 1.8f, -11.0f, -1.2f, 4.2f, -8.0f, 0.8f, p);
                        drawBox(ms, vc, fullLight, -3.6f, -10.2f, -1.4f, -2.4f, -8.5f, -1.0f, a);
                        drawBox(ms, vc, fullLight, 2.4f, -10.2f, -1.4f, 3.6f, -8.5f, -1.0f, a);
                    }
                    case "head_demon_horns" -> {
                        drawBox(ms, vc, light, -5.2f, -10.4f, -1.6f, -3.4f, -7.8f, 0.6f, p);
                        drawBox(ms, vc, fullLight, -6.2f, -12.2f, -2.0f, -4.4f, -9.6f, 0.0f, a);
                        drawBox(ms, vc, light, 3.4f, -10.4f, -1.6f, 5.2f, -7.8f, 0.6f, p);
                        drawBox(ms, vc, fullLight, 4.4f, -12.2f, -2.0f, 6.2f, -9.6f, 0.0f, a);
                    }
                    default -> {}
                }
            }
        }

        if (faceId != null) {
            var def = CosmeticsCatalog.findById(faceId);
            if (def != null) {
                int p = CosmeticsCatalog.primaryColorFor(def, ACTIVE_TINTS.get(faceId));
                int a = CosmeticsCatalog.accentColorFor(def, ACTIVE_TINTS.get(faceId));
                switch (faceId) {
                    case "face_visor" -> {
                        drawBox(ms, vc, fullLight, -4.2f, -5.2f, -4.8f, 4.2f, -3.2f, -4.0f, p);
                        drawBox(ms, vc, fullLight, -3.6f, -4.8f, -5.0f, -1.0f, -3.6f, -4.7f, a);
                        drawBox(ms, vc, light, -4.5f, -4.8f, -4.2f, -4.1f, -3.6f, 1.0f, p);
                        drawBox(ms, vc, light, 4.1f, -4.8f, -4.2f, 4.5f, -3.6f, 1.0f, p);
                    }
                    case "face_shades" -> {
                        drawBox(ms, vc, light, -4.1f, -4.8f, -4.7f, -0.6f, -3.2f, -4.1f, p);
                        drawBox(ms, vc, light, 0.6f, -4.8f, -4.7f, 4.1f, -3.2f, -4.1f, p);
                        drawBox(ms, vc, light, -0.6f, -4.5f, -4.6f, 0.6f, -3.9f, -4.2f, a);
                    }
                    case "face_kitsune_mask" -> {
                        drawBox(ms, vc, light, -4.3f, -7.2f, -4.8f, 4.3f, -1.0f, -4.1f, p);
                        drawBox(ms, vc, fullLight, -3.2f, -4.4f, -5.0f, -1.2f, -3.4f, -4.7f, a);
                        drawBox(ms, vc, fullLight, 1.2f, -4.4f, -5.0f, 3.2f, -3.4f, -4.7f, a);
                        drawBox(ms, vc, light, -3.8f, -8.8f, -4.7f, -2.0f, -7.0f, -4.2f, a);
                        drawBox(ms, vc, light, 2.0f, -8.8f, -4.7f, 3.8f, -7.0f, -4.2f, a);
                    }
                    default -> {}
                }
            }
        }
        ms.pop();
    }

    private void renderAttachedToBody(MatrixStack ms, VertexConsumer vc, int light, int fullLight,
                                      PlayerEntityModel model, float t) {
        String wingsId = ACTIVE_EQUIPPED.get("wings");
        String backId = ACTIVE_EQUIPPED.get("back");
        String capeId = ACTIVE_EQUIPPED.get("cape");
        if (wingsId == null && backId == null && capeId == null) return;

        ms.push();
        model.body.rotate(ms);
        // Body spans x:[-4..4], y:[0..12], z:[-2..2]. Back is z = +2.

        if (wingsId != null) {
            var def = CosmeticsCatalog.findById(wingsId);
            if (def != null) {
                int p = CosmeticsCatalog.primaryColorFor(def, ACTIVE_TINTS.get(wingsId));
                int a = CosmeticsCatalog.accentColorFor(def, ACTIVE_TINTS.get(wingsId));
                float flap = 0.25f + (float) Math.sin(t * 3.8f) * 0.22f;
                for (int side : new int[]{-1, 1}) {
                    ms.push();
                    ms.translate((side * 2.0f) / 16f, 2.5f / 16f, 2.4f / 16f);
                    ms.multiply(RotationAxis.POSITIVE_Y.rotation(side * flap));
                    switch (wingsId) {
                        case "wings_celestial" -> {
                            drawBox(ms, vc, light, side < 0 ? -15 : 0, -1, 0, side < 0 ? 0 : 15, 2.2f, 1.0f, p);
                            drawBox(ms, vc, light, side < 0 ? -18 : 2, 1.5f, 0.2f, side < 0 ? -2 : 18, 4.5f, 0.9f, a);
                            drawBox(ms, vc, light, side < 0 ? -13 : 1, 4.0f, 0.3f, side < 0 ? -1 : 13, 7.2f, 0.8f, p);
                            drawBox(ms, vc, fullLight, side < 0 ? -9 : 1, 6.8f, 0.3f, side < 0 ? -1 : 9, 9.5f, 0.7f, a);
                        }
                        case "wings_cyber" -> {
                            drawBox(ms, vc, light, side < 0 ? -14 : 0, 0, 0, side < 0 ? 0 : 14, 2.4f, 1.4f, p);
                            drawBox(ms, vc, fullLight, side < 0 ? -16 : 3, 2.0f, 0.2f, side < 0 ? -3 : 16, 3.6f, 1.2f, a);
                            drawBox(ms, vc, fullLight, side < 0 ? -12 : 4, 4.2f, 0.2f, side < 0 ? -4 : 12, 5.4f, 1.0f, a);
                        }
                        case "wings_dragon" -> {
                            drawBox(ms, vc, light, side < 0 ? -19 : 0, -2.5f, 0, side < 0 ? 0 : 19, 1.0f, 1.2f, p);
                            drawBox(ms, vc, light, side < 0 ? -17 : 1, 1.0f, 0.3f, side < 0 ? -1 : 17, 7.0f, 0.7f, p);
                            drawBox(ms, vc, fullLight, side < 0 ? -14 : 2, 6.5f, 0.3f, side < 0 ? -2 : 14, 10.5f, 0.6f, a);
                        }
                        case "wings_fairy" -> {
                            drawBox(ms, vc, fullLight, side < 0 ? -12 : 0, -2.0f, 0.2f, side < 0 ? 0 : 12, 4.0f, 0.5f, p);
                            drawBox(ms, vc, fullLight, side < 0 ? -9 : 1, 4.0f, 0.2f, side < 0 ? -1 : 9, 9.0f, 0.5f, a);
                        }
                        default -> {}
                    }
                    ms.pop();
                }
            }
        }

        if (backId != null) {
            var def = CosmeticsCatalog.findById(backId);
            if (def != null) {
                int p = CosmeticsCatalog.primaryColorFor(def, ACTIVE_TINTS.get(backId));
                int a = CosmeticsCatalog.accentColorFor(def, ACTIVE_TINTS.get(backId));
                switch (backId) {
                    case "back_backpack" -> {
                        drawBox(ms, vc, light, -3.5f, 1.5f, 2.0f, 3.5f, 9.5f, 5.4f, p);
                        drawBox(ms, vc, light, -2.6f, 5.2f, 5.2f, 2.6f, 8.8f, 6.2f, a);
                        drawBox(ms, vc, fullLight, -1.0f, 6.0f, 6.1f, 1.0f, 7.2f, 6.5f, 0xFFFDE047);
                    }
                    case "back_katana" -> {
                        for (int s : new int[]{-1, 1}) {
                            ms.push();
                            ms.translate(0, 5.5f / 16f, 2.8f / 16f);
                            ms.multiply(RotationAxis.POSITIVE_Z.rotation(s * 0.72f));
                            drawBox(ms, vc, light, -0.8f, -8.5f, -0.5f, 0.8f, 9.5f, 0.5f, p); // sheath
                            drawBox(ms, vc, fullLight, -1.4f, -9.2f, -0.6f, 1.4f, -8.2f, 0.6f, a); // guard
                            drawBox(ms, vc, light, -0.6f, -13.0f, -0.4f, 0.6f, -9.0f, 0.4f, 0xFF1F2937); // hilt
                            ms.pop();
                        }
                    }
                    case "back_jetpack" -> {
                        drawBox(ms, vc, light, -3.8f, 2.0f, 2.0f, -0.6f, 10.0f, 5.2f, p);
                        drawBox(ms, vc, light, 0.6f, 2.0f, 2.0f, 3.8f, 10.0f, 5.2f, p);
                        drawBox(ms, vc, fullLight, -3.2f, 9.8f, 2.6f, -1.2f, 11.4f, 4.6f, a);
                        drawBox(ms, vc, fullLight, 1.2f, 9.8f, 2.6f, 3.2f, 11.4f, 4.6f, a);
                    }
                    default -> {}
                }
            }
        }

        if (capeId != null) {
            var def = CosmeticsCatalog.findById(capeId);
            if (def != null) {
                int p = CosmeticsCatalog.primaryColorFor(def, ACTIVE_TINTS.get(capeId));
                int a = CosmeticsCatalog.accentColorFor(def, ACTIVE_TINTS.get(capeId));
                float billow = 0.14f + (float) Math.sin(t * 2.4f) * 0.08f;
                ms.push();
                ms.translate(0, 0.5f / 16f, 2.3f / 16f);
                ms.multiply(RotationAxis.POSITIVE_X.rotation(billow));
                drawBox(ms, vc, light, -4.8f, 0, 0, 4.8f, 16.0f, 0.8f, p);
                drawBox(ms, vc, fullLight, -4.8f, 13.5f, -0.1f, 4.8f, 16.0f, 0.9f, a);
                drawBox(ms, vc, fullLight, -1.6f, 4.5f, 0.6f, 1.6f, 9.5f, 1.0f, a);
                ms.pop();
            }
        }
        ms.pop();
    }

    private void renderOrbitingPet(MatrixStack ms, VertexConsumer vc, int light, int fullLight, float t) {
        String petId = ACTIVE_EQUIPPED.get("pets");
        if (petId == null) return;
        var def = CosmeticsCatalog.findById(petId);
        if (def == null) return;
        int p = CosmeticsCatalog.primaryColorFor(def, ACTIVE_TINTS.get(petId));
        int a = CosmeticsCatalog.accentColorFor(def, ACTIVE_TINTS.get(petId));

        ms.push();
        float x = 11.0f + (float) Math.cos(t * 1.8f) * 1.6f;
        float y = -6.0f + (float) Math.sin(t * 3.1f) * 1.8f;
        float z = -1.5f + (float) Math.sin(t * 1.8f) * 2.0f;
        ms.translate(x / 16f, y / 16f, z / 16f);
        ms.multiply(RotationAxis.POSITIVE_Y.rotation(t * 1.4f));

        switch (petId) {
            case "pet_star_drone" -> {
                drawBox(ms, vc, light, -2.5f, -2.5f, -2.5f, 2.5f, 2.5f, 2.5f, p);
                drawBox(ms, vc, fullLight, -1.2f, -1.0f, -2.8f, 1.2f, 1.0f, -2.3f, a); // glowing eye
                drawBox(ms, vc, fullLight, -4.5f, -0.5f, -0.5f, -2.5f, 0.5f, 0.5f, a); // fins
                drawBox(ms, vc, fullLight, 2.5f, -0.5f, -0.5f, 4.5f, 0.5f, 0.5f, a);
            }
            case "pet_mini_chick" -> {
                drawBox(ms, vc, light, -2.4f, -2.2f, -2.4f, 2.4f, 2.4f, 2.4f, p); // yellow cube
                drawBox(ms, vc, fullLight, -1.0f, 0.0f, -3.4f, 1.0f, 1.2f, -2.3f, a); // beak
                drawBox(ms, vc, fullLight, -1.6f, -1.2f, -2.6f, -0.8f, -0.4f, -2.3f, 0xFF111111);
                drawBox(ms, vc, fullLight, 0.8f, -1.2f, -2.6f, 1.6f, -0.4f, -2.3f, 0xFF111111);
                drawBox(ms, vc, light, -3.2f, -0.4f, -1.2f, -2.3f, 1.6f, 1.2f, p);
                drawBox(ms, vc, light, 2.3f, -0.4f, -1.2f, 3.2f, 1.6f, 1.2f, p);
            }
            case "pet_void_slime" -> {
                drawBox(ms, vc, light, -3.0f, -2.2f, -3.0f, 3.0f, 2.8f, 3.0f, p);
                drawBox(ms, vc, fullLight, -1.6f, -1.2f, -1.6f, 1.6f, 1.6f, 1.6f, a);
                drawBox(ms, vc, fullLight, -2.0f, -0.8f, -3.2f, -1.0f, 0.2f, -2.9f, 0xFFFFFFFF);
                drawBox(ms, vc, fullLight, 1.0f, -0.8f, -3.2f, 2.0f, 0.2f, -2.9f, 0xFFFFFFFF);
            }
            default -> {}
        }
        ms.pop();
    }

    /** Renders a shaded 3D cuboid in MC model pixel units (1/16 block). */
    private static void drawBox(MatrixStack ms, VertexConsumer vc, int light,
                                float x1, float y1, float z1, float x2, float y2, float z2, int argb) {
        float ax1 = x1 / 16f, ay1 = y1 / 16f, az1 = z1 / 16f;
        float ax2 = x2 / 16f, ay2 = y2 / 16f, az2 = z2 / 16f;
        MatrixStack.Entry entry = ms.peek();
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        int a = (argb >>> 24) & 0xFF;
        if (a == 0) a = 255;

        // Top (-Y in player model space)
        quad(vc, entry, light, ax1, ay1, az2, ax2, ay1, az2, ax2, ay1, az1, ax1, ay1, az1, shade(r, 1.0f), shade(g, 1.0f), shade(b, 1.0f), a, 0, -1, 0);
        // Bottom (+Y)
        quad(vc, entry, light, ax1, ay2, az1, ax2, ay2, az1, ax2, ay2, az2, ax1, ay2, az2, shade(r, 0.55f), shade(g, 0.55f), shade(b, 0.55f), a, 0, 1, 0);
        // Front (-Z)
        quad(vc, entry, light, ax1, ay2, az1, ax2, ay2, az1, ax2, ay1, az1, ax1, ay1, az1, shade(r, 0.88f), shade(g, 0.88f), shade(b, 0.88f), a, 0, 0, -1);
        // Back (+Z)
        quad(vc, entry, light, ax2, ay2, az2, ax1, ay2, az2, ax1, ay1, az2, ax2, ay1, az2, shade(r, 0.78f), shade(g, 0.78f), shade(b, 0.78f), a, 0, 0, 1);
        // Left (-X)
        quad(vc, entry, light, ax1, ay2, az2, ax1, ay2, az1, ax1, ay1, az1, ax1, ay1, az2, shade(r, 0.72f), shade(g, 0.72f), shade(b, 0.72f), a, -1, 0, 0);
        // Right (+X)
        quad(vc, entry, light, ax2, ay2, az1, ax2, ay2, az2, ax2, ay1, az2, ax2, ay1, az1, shade(r, 0.80f), shade(g, 0.80f), shade(b, 0.80f), a, 1, 0, 0);
    }

    private static void quad(VertexConsumer vc, MatrixStack.Entry entry, int light,
                             float x1, float y1, float z1, float x2, float y2, float z2,
                             float x3, float y3, float z3, float x4, float y4, float z4,
                             int r, int g, int b, int a, float nx, float ny, float nz) {
        vc.vertex(entry, x1, y1, z1).color(r, g, b, a).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, nx, ny, nz);
        vc.vertex(entry, x2, y2, z2).color(r, g, b, a).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, nx, ny, nz);
        vc.vertex(entry, x3, y3, z3).color(r, g, b, a).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, nx, ny, nz);
        vc.vertex(entry, x4, y4, z4).color(r, g, b, a).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, nx, ny, nz);
    }

    private static int shade(int c, float factor) {
        return Math.max(0, Math.min(255, Math.round(c * factor)));
    }
}
