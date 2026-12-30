package com.abysslauncher.essentials.cosmetics;

import com.abysslauncher.essentials.cosmetics.CosmeticModelData.AnimationClip;
import com.abysslauncher.essentials.cosmetics.CosmeticModelData.BoneAnim;
import com.abysslauncher.essentials.cosmetics.CosmeticModelData.BoneDef;
import com.abysslauncher.essentials.cosmetics.CosmeticModelData.CubeDef;
import com.abysslauncher.essentials.cosmetics.CosmeticModelData.FaceUv;
import com.abysslauncher.essentials.cosmetics.CosmeticModelData.LoadedCosmetic;
import com.abysslauncher.essentials.cosmetics.CosmeticModelData.Vec3;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityFeatureRendererRegistrationCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.command.OrderedRenderCommandQueue;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.render.entity.feature.FeatureRenderer;
import net.minecraft.client.render.entity.feature.FeatureRendererContext;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.RotationAxis;

/**
 * Real in-game 3D cosmetic rendering engine for Minecraft Fabric 1.21.4.
 * Renders all 105 Blockbench-compatible .geo.json models with actual 64x64 RGBA PNG textures,
 * multi-bone keyframe animations (.animation.json), material modes, safe scale clamping,
 * remote multiplayer player UUID sync, and Android low-detail performance mode.
 * ZERO external libraries, ZERO AWT/Swing — runs cleanly on PC & Android Java launchers.
 */
public final class AbyssCosmeticsFeatureRenderer
        extends FeatureRenderer<PlayerEntityRenderState, PlayerEntityModel> {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path WARDROBE_DIR = FabricLoader.getInstance().getGameDir().resolve("abyss_wardrobe");
    private static final Path LOCAL_STATE_FILE = WARDROBE_DIR.resolve("cosmetics_manifest.json");
    private static final Path LOADOUTS_FILE = WARDROBE_DIR.resolve("cosmetic_loadouts.json");
    private static final Path EMOTE_WHEELS_FILE = WARDROBE_DIR.resolve("emote_wheels.json");
    private static final Identifier WHITE_TEX = Identifier.of("abyss_essentials", "textures/misc/white_px");
    private static final int FULL_LIGHT = 0x00F000F0;

    private static volatile boolean whiteTexRegistered;
    private static final CosmeticModelCache MODEL_CACHE = new CosmeticModelCache(CosmeticModelCache.DEFAULT_MAX_MODELS);
    private static final Map<String, Identifier> TEXTURE_IDS = new ConcurrentHashMap<>();
    private static final Set<String> MISSING_TEX = Collections.synchronizedSet(new HashSet<>());

    /** Live equipped slot -> cosmeticId map (mirrored to cosmetics_manifest.json). */
    public static final Map<String, String> ACTIVE_EQUIPPED = new ConcurrentHashMap<>();
    /** Live equipped Deluxe Pack slot -> packItemId map (Dark Wither, Cosmo, Dragonstone, Galaxy). */
    public static final Map<String, String> ACTIVE_PACK_EQUIPPED = new ConcurrentHashMap<>();
    /** Live equipped full-body Pack Armor Set ID (e.g. dw_armor_set, cp_armor_set, ds_armor_set). */
    public static volatile String ACTIVE_ARMOR_SET = null;
    public static volatile String PREVIEW_PACK_SLOT = null;
    public static volatile String PREVIEW_PACK_ID = null;
    /** Live cosmeticId -> color tintId map. */
    public static final Map<String, String> ACTIVE_TINTS = new ConcurrentHashMap<>();
    /** Live cosmeticId -> full customization settings. */
    public static final Map<String, CosmeticCustomization> ACTIVE_CUSTOMIZATIONS = new ConcurrentHashMap<>();
    /** Live favorites set (local persistence). */
    public static final Set<String> ACTIVE_FAVORITES = Collections.synchronizedSet(new HashSet<>());
    public static volatile String ACTIVE_OUTFIT_NAME = "Feeling Cute";

    /** Saved multi-slot user loadouts. */
    public static final CosmeticLoadoutStore LOADOUT_STORE = new CosmeticLoadoutStore(LOADOUTS_FILE);
    /** Saved radial emote wheels (3 wheels x 8 slots). */
    public static final EmoteWheelStore EMOTE_WHEELS = new EmoteWheelStore(EMOTE_WHEELS_FILE);
    /** Multiplayer UUID-based equipment & customization sync state. */
    public static final CosmeticSyncProtocol SYNC = new CosmeticSyncProtocol();

    /** Low-detail mode toggle for weaker PCs & Android Java launchers. */
    public static volatile boolean LOW_DETAIL_MODE = false;
    /** Studio preview-before-equip override (local player only while screen is open). */
    public static volatile String PREVIEW_OVERRIDE_SLOT = null;
    public static volatile String PREVIEW_OVERRIDE_ID = null;
    public static volatile String PREVIEW_ANIM_PRESET = null;
    /** Studio toggle to preview walking gait, orbiting pets, and fast wing flaps on the player model. */
    public static volatile boolean PREVIEW_WALK_MODE = false;

    public AbyssCosmeticsFeatureRenderer(
            FeatureRendererContext<PlayerEntityRenderState, PlayerEntityModel> context) {
        super(context);
    }

    public static void register() {
        loadLocalState();
        LOADOUT_STORE.load();
        EMOTE_WHEELS.load();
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
            if (root.has("customizations") && root.get("customizations").isJsonObject()) {
                ACTIVE_CUSTOMIZATIONS.clear();
                for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("customizations").entrySet()) {
                    if (e.getValue().isJsonObject()) {
                        CosmeticCustomization cc = CosmeticCustomization.fromJson(e.getValue().getAsJsonObject());
                        ACTIVE_CUSTOMIZATIONS.put(e.getKey(), cc);
                        if (cc.tintId() != null) ACTIVE_TINTS.put(e.getKey(), cc.tintId());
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
            if (root.has("lowDetail") && root.get("lowDetail").isJsonPrimitive()) {
                LOW_DETAIL_MODE = root.get("lowDetail").getAsBoolean();
            }
            if (root.has("packEquipped") && root.get("packEquipped").isJsonObject()) {
                ACTIVE_PACK_EQUIPPED.clear();
                for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("packEquipped").entrySet()) {
                    if (e.getValue().isJsonPrimitive()) {
                        String val = e.getValue().getAsString().trim();
                        if (!val.isBlank()) ACTIVE_PACK_EQUIPPED.put(e.getKey(), val);
                    }
                }
            }
            if (root.has("armorSet") && root.get("armorSet").isJsonPrimitive()) {
                String a = root.get("armorSet").getAsString().trim();
                ACTIVE_ARMOR_SET = a.isBlank() ? null : a;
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
            JsonObject peq = new JsonObject();
            for (var e : new HashMap<>(ACTIVE_PACK_EQUIPPED).entrySet()) peq.addProperty(e.getKey(), e.getValue());
            JsonObject tints = new JsonObject();
            for (var e : new HashMap<>(ACTIVE_TINTS).entrySet()) tints.addProperty(e.getKey(), e.getValue());
            JsonObject cust = new JsonObject();
            for (var e : new HashMap<>(ACTIVE_CUSTOMIZATIONS).entrySet()) cust.add(e.getKey(), e.getValue().toJson());
            JsonArray favs = new JsonArray();
            synchronized (ACTIVE_FAVORITES) {
                for (String f : ACTIVE_FAVORITES) favs.add(f);
            }
            root.add("equipped", eq);
            root.add("packEquipped", peq);
            root.addProperty("armorSet", ACTIVE_ARMOR_SET == null ? "" : ACTIVE_ARMOR_SET);
            root.add("tints", tints);
            root.add("customizations", cust);
            root.add("favorites", favs);
            root.addProperty("outfitName", ACTIVE_OUTFIT_NAME);
            root.addProperty("lowDetail", LOW_DETAIL_MODE);
            Files.writeString(LOCAL_STATE_FILE, GSON.toJson(root));
        } catch (IOException ignored) {}
    }

    public static CosmeticCustomization customizationFor(String cosmeticId) {
        if (cosmeticId == null) return CosmeticCustomization.DEFAULT;
        CosmeticCustomization cc = ACTIVE_CUSTOMIZATIONS.get(cosmeticId);
        if (cc != null) return cc;
        String tint = ACTIVE_TINTS.get(cosmeticId);
        return tint != null ? CosmeticCustomization.DEFAULT.withTint(tint) : CosmeticCustomization.DEFAULT;
    }

    public static void setCustomization(String cosmeticId, CosmeticCustomization cc) {
        if (cosmeticId == null || cc == null) return;
        ACTIVE_CUSTOMIZATIONS.put(cosmeticId, cc);
        if (cc.tintId() != null) {
            ACTIVE_TINTS.put(cosmeticId, cc.tintId());
        } else {
            ACTIVE_TINTS.remove(cosmeticId);
        }
        saveLocalState();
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

    public static void applyLoadout(CosmeticLoadoutStore.SavedLoadout loadout) {
        if (loadout == null) return;
        ACTIVE_EQUIPPED.clear();
        ACTIVE_EQUIPPED.putAll(loadout.equipped());
        for (var e : loadout.customizations().entrySet()) {
            ACTIVE_CUSTOMIZATIONS.put(e.getKey(), e.getValue());
            if (e.getValue().tintId() != null) ACTIVE_TINTS.put(e.getKey(), e.getValue().tintId());
        }
        ACTIVE_OUTFIT_NAME = loadout.name();
        saveLocalState();
    }

    public static void togglePackEquip(PackCosmeticData.PackItemDef def) {
        if (def == null) return;
        String current = ACTIVE_PACK_EQUIPPED.get(def.slot());
        if (def.id().equals(current)) {
            ACTIVE_PACK_EQUIPPED.remove(def.slot());
        } else {
            ACTIVE_PACK_EQUIPPED.put(def.slot(), def.id());
        }
        saveLocalState();
    }

    public static void toggleArmorSet(String armorSetId) {
        if (armorSetId == null || armorSetId.equals(ACTIVE_ARMOR_SET)) {
            ACTIVE_ARMOR_SET = null;
        } else {
            ACTIVE_ARMOR_SET = armorSetId;
        }
        saveLocalState();
    }

    public static void clearPreviewOverride() {
        PREVIEW_OVERRIDE_SLOT = null;
        PREVIEW_OVERRIDE_ID = null;
        PREVIEW_ANIM_PRESET = null;
        PREVIEW_PACK_SLOT = null;
        PREVIEW_PACK_ID = null;
    }

    /** Encodes local player's current equipped cosmetics for multiplayer sync broadcast. */
    public static String encodeLocalSyncPayload(MinecraftClient mc) {
        if (mc == null || mc.player == null) return null;
        return CosmeticSyncProtocol.encode(
                mc.player.getUuid(), ACTIVE_EQUIPPED, ACTIVE_CUSTOMIZATIONS, System.currentTimeMillis()
        );
    }

    private static final double MAX_REMOTE_RENDER_DIST_SQ = 64.0 * 64.0;

    /** Releases cached GPU textures & parsed models cleanly on resource reload or shutdown. */
    public static void releaseCaches() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc != null && !TEXTURE_IDS.isEmpty()) {
            for (Identifier id : TEXTURE_IDS.values()) {
                try {
                    mc.getTextureManager().destroyTexture(id);
                } catch (RuntimeException ignored) {}
            }
        }
        MODEL_CACHE.clear();
        TEXTURE_IDS.clear();
        MISSING_TEX.clear();
        AbyssWingsAnimatedRenderer.releaseCaches();
        PackCosmeticRenderer.releaseCaches();
    }

    private static void ensureWhiteTexture() {
        if (whiteTexRegistered) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null) return;
        whiteTexRegistered = true;
        try {
            NativeImage img = new NativeImage(1, 1, false);
            img.setColorArgb(0, 0, 0xFFFFFFFF);
            mc.getTextureManager().registerTexture(WHITE_TEX, new NativeImageBackedTexture(() -> "abyss_tex", img));
        } catch (RuntimeException ignored) {
            whiteTexRegistered = false;
        }
    }

    private static Identifier resolveTexture(String cosmeticId) {
        Identifier cached = TEXTURE_IDS.get(cosmeticId);
        if (cached != null) return cached;
        if (MISSING_TEX.contains(cosmeticId)) {
            ensureWhiteTexture();
            return WHITE_TEX;
        }
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null) return WHITE_TEX;
        String resourcePath = "/assets/abyss/textures/cosmetics/" + cosmeticId + ".png";
        try (InputStream in = AbyssCosmeticsFeatureRenderer.class.getResourceAsStream(resourcePath)) {
            if (in == null) {
                MISSING_TEX.add(cosmeticId);
                ensureWhiteTexture();
                return WHITE_TEX;
            }
            NativeImage img = NativeImage.read(in);
            Identifier id = Identifier.of("abyss", "cosmetics/" + cosmeticId);
            mc.getTextureManager().registerTexture(id, new NativeImageBackedTexture(() -> "abyss_tex", img));
            TEXTURE_IDS.put(cosmeticId, id);
            return id;
        } catch (IOException | RuntimeException ex) {
            MISSING_TEX.add(cosmeticId);
            ensureWhiteTexture();
            return WHITE_TEX;
        }
    }

    @Override
    public void render(MatrixStack matrices, OrderedRenderCommandQueue queue, int light,
                       PlayerEntityRenderState state, float limbAngle, float limbDistance) {
        if (queue == null || state.invisible) return;
        VertexConsumerProvider vertexConsumers = createQueueProvider(queue);
        if (state.invisible) return;

        MinecraftClient mc = MinecraftClient.getInstance();
        boolean isLocalPlayer = mc != null && mc.player != null && state.id == mc.player.getId();
        Map<String, String> equipped;
        Map<String, CosmeticCustomization> custMap;

        if (isLocalPlayer) {
            equipped = new HashMap<>(ACTIVE_EQUIPPED);
            String ovSlot = PREVIEW_OVERRIDE_SLOT;
            String ovId = PREVIEW_OVERRIDE_ID;
            if (ovSlot != null && ovId != null) {
                equipped.put(ovSlot, ovId);
            }
            custMap = ACTIVE_CUSTOMIZATIONS;
        } else {
            CosmeticSyncProtocol.SyncSnapshot remote = null;
            if (mc != null && mc.world != null) {
                Entity ent = mc.world.getEntityById(state.id);
                if (ent != null) {
                    // Distance-based culling for crowded multiplayer servers (keeps full quality <= 64 blocks)
                    if (mc.player != null && ent.squaredDistanceTo(mc.player) > MAX_REMOTE_RENDER_DIST_SQ) {
                        return;
                    }
                    UUID uuid = ent.getUuid();
                    remote = SYNC.getRemoteState(uuid);
                }
            }
            if (remote == null || remote.equipped().isEmpty()) return;
            equipped = remote.equipped();
            custMap = remote.customizations();
        }

        long nowMs = System.currentTimeMillis();
        float t = (nowMs % 100_000L) / 1000.0f;
        float moveSpeed = Math.max(0f, Math.min(1.5f, state.limbSwingAmplitude));
        if (isLocalPlayer && PREVIEW_WALK_MODE) moveSpeed = Math.max(moveSpeed, 0.85f);
        PlayerEntityModel model = getContextModel();

        if (isLocalPlayer && ACTIVE_ARMOR_SET != null) {
            PackCosmeticRenderer.renderArmorSetOnPlayer(matrices, vertexConsumers, light, model, ACTIVE_ARMOR_SET);
        }
        // Render every equipped Abyss slot attached to its correct PlayerEntityModel bone
        if (!equipped.isEmpty()) {
            renderEquippedMap(matrices, vertexConsumers, light, model, equipped, custMap, isLocalPlayer, t, moveSpeed);
        }
        if (isLocalPlayer) {
            renderLocalPacks(matrices, vertexConsumers, light, model, nowMs);
        }
    }

    private static void renderLocalPacks(MatrixStack matrices, VertexConsumerProvider vertexConsumers, int light,
                                         PlayerEntityModel model, long nowMs) {
        Map<String, String> packMap = new HashMap<>(ACTIVE_PACK_EQUIPPED);
        String pvSlot = PREVIEW_PACK_SLOT;
        String pvId = PREVIEW_PACK_ID;
        if (pvSlot != null && pvId != null) {
            packMap.put(pvSlot, pvId);
        }
        for (String pid : packMap.values()) {
            if (pid != null && !pid.isBlank()) {
                PackCosmeticRenderer.renderOnPlayer(matrices, vertexConsumers, light, model, pid, nowMs);
            }
        }
    }

    /**
     * Renders all locally equipped 3D .geo.json cosmetics AND animated Deluxe Pack cosmetics/armor
     * directly onto a standalone PlayerEntityModel (Title Screen, Settings, World Hosting, Studio).
     */
    public static void renderStandalonePreview(MatrixStack matrices, VertexConsumerProvider vertexConsumers,
                                               PlayerEntityModel model, int light) {
        if (model == null) return;
        Map<String, String> equipped = new HashMap<>(ACTIVE_EQUIPPED);
        String ovSlot = PREVIEW_OVERRIDE_SLOT;
        String ovId = PREVIEW_OVERRIDE_ID;
        if (ovSlot != null && ovId != null) {
            equipped.put(ovSlot, ovId);
        }
        long nowMs = System.currentTimeMillis();
        float t = (nowMs % 100_000L) / 1000.0f;
        float moveSpeed = PREVIEW_WALK_MODE ? 0.85f : 0f;
        if (ACTIVE_ARMOR_SET != null) {
            PackCosmeticRenderer.renderArmorSetOnPlayer(matrices, vertexConsumers, light, model, ACTIVE_ARMOR_SET);
        }
        if (!equipped.isEmpty()) {
            renderEquippedMap(matrices, vertexConsumers, light, model, equipped, ACTIVE_CUSTOMIZATIONS, true, t, moveSpeed);
        }
        renderLocalPacks(matrices, vertexConsumers, light, model, nowMs);
    }

    /** Renders a sleek matte dark-grey Minecraft player mannequin silhouette for Wardrobe Studio cards. */
    public static void renderMannequinSilhouette(MatrixStack ms, VertexConsumerProvider vcProvider, int light) {
        ensureWhiteTexture();
        if (!whiteTexRegistered) return;
        VertexConsumer vc = vcProvider.getBuffer(net.minecraft.client.render.RenderLayers.entityCutoutNoCull(WHITE_TEX));
        MatrixStack.Entry entry = ms.peek();
        drawMannequinBox(vc, entry, light, -4f, -8f, -4f, 4f, 0f, 4f);    // head
        drawMannequinBox(vc, entry, light, -4f, 0f, -2f, 4f, 12f, 2f);    // torso
        drawMannequinBox(vc, entry, light, -8f, 0f, -2f, -4f, 12f, 2f);   // left arm
        drawMannequinBox(vc, entry, light, 4f, 0f, -2f, 8f, 12f, 2f);     // right arm
    }

    private static void drawMannequinBox(VertexConsumer vc, MatrixStack.Entry entry, int light,
                                         float x1p, float y1p, float z1p, float x2p, float y2p, float z2p) {
        float x1 = x1p / 16f, y1 = y1p / 16f, z1 = z1p / 16f;
        float x2 = x2p / 16f, y2 = y2p / 16f, z2 = z2p / 16f;
        // Soft matte charcoal (#46464F base) with subtle directional face shading
        FaceUv u = new FaceUv(0, 0, 1, 1);
        quadUv(vc, entry, light, u, 1, 1, x1, y1, z2, x2, y1, z2, x2, y1, z1, x1, y1, z1, 78, 78, 88, 255, 0, -1, 0);
        quadUv(vc, entry, light, u, 1, 1, x1, y2, z1, x2, y2, z1, x2, y2, z2, x1, y2, z2, 42, 42, 48, 255, 0, 1, 0);
        quadUv(vc, entry, light, u, 1, 1, x1, y2, z1, x2, y2, z1, x2, y1, z1, x1, y1, z1, 68, 68, 76, 255, 0, 0, -1);
        quadUv(vc, entry, light, u, 1, 1, x2, y2, z2, x1, y2, z2, x1, y1, z2, x2, y1, z2, 58, 58, 66, 255, 0, 0, 1);
        quadUv(vc, entry, light, u, 1, 1, x1, y2, z2, x1, y2, z1, x1, y1, z1, x1, y1, z2, 52, 52, 60, 255, -1, 0, 0);
        quadUv(vc, entry, light, u, 1, 1, x2, y2, z1, x2, y2, z2, x2, y1, z2, x2, y1, z1, 62, 62, 70, 255, 1, 0, 0);
    }

    /** Renders a single cosmetic's real textured 3D .geo.json model for Wardrobe Studio cards. */
    public static boolean renderSingleCosmeticPreview(MatrixStack matrices, VertexConsumerProvider vertexConsumers,
                                                      String cosmeticId, CosmeticCustomization cc, int light, float t) {
        CosmeticsCatalog.CosmeticDef def = CosmeticsCatalog.findById(cosmeticId);
        if (def == null) return false;
        LoadedCosmetic loaded = MODEL_CACHE.getOrLoad(cosmeticId);
        if (loaded == null || loaded.geometry().bones().isEmpty()) return false;
        renderCosmetic(matrices, vertexConsumers, light, null, def, loaded,
                cc != null ? cc : customizationFor(cosmeticId),
                cc != null ? cc.animationPreset() : "idle", t, 0f, true);
        return true;
    }

    /** Returns the cached loaded 3D model for auto-framing card previews. */
    public static LoadedCosmetic getLoadedModel(String cosmeticId) {
        return MODEL_CACHE.getOrLoad(cosmeticId);
    }

    private static void renderEquippedMap(MatrixStack matrices, VertexConsumerProvider vertexConsumers, int light,
                                          PlayerEntityModel model, Map<String, String> equipped,
                                          Map<String, CosmeticCustomization> custMap, boolean isLocalPlayer,
                                          float t, float moveSpeed) {
        for (var entry : equipped.entrySet()) {
            String slot = entry.getKey();
            String cid = entry.getValue();
            if (cid == null || cid.isBlank()) continue;
            CosmeticsCatalog.CosmeticDef def = CosmeticsCatalog.findById(cid);
            if (def == null) continue;
            LoadedCosmetic loaded = MODEL_CACHE.getOrLoad(cid);
            if (loaded == null) continue;

            if (LOW_DETAIL_MODE && "particles".equals(slot) && !isLocalPlayer) continue;

            CosmeticCustomization cc = custMap.getOrDefault(cid, customizationFor(cid));
            String animPreset;
            if (isLocalPlayer && PREVIEW_ANIM_PRESET != null && "special".equals(PREVIEW_ANIM_PRESET)) {
                animPreset = "special";
            } else if (moveSpeed > 0.06f && loaded.clipForPreset("walk") != null) {
                animPreset = "walk";
            } else {
                animPreset = (isLocalPlayer && PREVIEW_ANIM_PRESET != null)
                        ? PREVIEW_ANIM_PRESET : cc.animationPreset();
            }
            renderCosmetic(matrices, vertexConsumers, light, model, def, loaded, cc, animPreset, t, moveSpeed, false);
        }
    }

    private static void renderCosmetic(MatrixStack ms, VertexConsumerProvider vcProvider, int light,
                                       PlayerEntityModel playerModel, CosmeticsCatalog.CosmeticDef def,
                                       LoadedCosmetic loaded, CosmeticCustomization cc,
                                       String animPreset, float t, float moveSpeed, boolean cardPreview) {
        Identifier tex = resolveTexture(loaded.id());
        boolean useTranslucent = def.translucent() || loaded.material().isTranslucent();
        RenderLayer layer = useTranslucent
                ? net.minecraft.client.render.RenderLayers.entityTranslucent(tex)
                : net.minecraft.client.render.RenderLayers.entityCutoutNoCull(tex);
        VertexConsumer vc = vcProvider.getBuffer(layer);

        int tw = Math.max(1, loaded.geometry().textureWidth());
        int th = Math.max(1, loaded.geometry().textureHeight());
        boolean hasCustomTint = cc.tintId() != null && CosmeticsCatalog.findTint(cc.tintId()) != null;
        int tintArgb = hasCustomTint ? CosmeticsCatalog.primaryColorFor(def, cc.tintId()) : 0xFFFFFFFF;
        String matMode = cc.materialVariant();
        boolean forceEmissive = "emissive".equals(matMode);
        float shadeScale = "metallic".equals(matMode) ? 1.15f : ("matte".equals(matMode) ? 0.86f : 1.02f);

        AnimationClip clip = LOW_DETAIL_MODE ? null : loaded.clipForPreset(animPreset);
        boolean isPetOrComp = "shoulder_right".equals(def.attachment()) || "shoulder_left".equals(def.attachment());
        boolean isLeftSide = "shoulder_left".equals(def.attachment());
        float animTime = t;

        ms.push();
        // Attach to exact player skeleton part (skipped for isolated card previews where playerModel == null)
        if (playerModel != null) {
            switch (def.attachment()) {
                case "head" -> playerModel.head.applyTransform(ms);
                case "body", "body_orbit" -> playerModel.body.applyTransform(ms);
                case "shoulder_right", "shoulder_left" -> {
                    // Follow player body pitch/yaw/crouch so pets & companions never detach when sneaking or turning
                    playerModel.body.applyTransform(ms);
                    PetMotionController.PetOffset motion = PetMotionController.sample(t, moveSpeed, isLeftSide, cardPreview);
                    animTime = t * motion.animSpeedMultiplier();
                    float baseX = (isLeftSide ? -11.0f : 10.5f) / 16f;
                    float baseY = (isLeftSide ? -6.5f : -5.5f) / 16f;
                    float baseZ = -0.5f / 16f;
                    // Smooth living orbit + hop + banking right around the player!
                    ms.translate(motion.txBlocks(), motion.tyBlocks(), motion.tzBlocks());
                    ms.translate(baseX, baseY, baseZ);
                    if (Math.abs(motion.yawDeg()) > 0.05f) ms.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(motion.yawDeg()));
                    if (Math.abs(motion.pitchDeg()) > 0.05f) ms.multiply(RotationAxis.POSITIVE_X.rotationDegrees(motion.pitchDeg()));
                    if (Math.abs(motion.rollDeg()) > 0.05f) ms.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(motion.rollDeg()));
                    ms.translate(-baseX, -baseY, -baseZ);
                }
                default -> playerModel.body.applyTransform(ms);
            }
        } else if (isPetOrComp) {
            PetMotionController.PetOffset motion = PetMotionController.sample(t, moveSpeed, isLeftSide, true);
            animTime = t * motion.animSpeedMultiplier();
        }
        // Apply safe cosmetic scale around model anchor
        float sc = cc.scale();
        if (Math.abs(sc - 1.0f) > 0.005f) {
            ms.scale(sc, sc, sc);
        }

        // Reuse precomputed immutable bone index (zero per-frame HashMap allocations!)
        Map<String, BoneDef> boneByName = loaded.geometry().boneIndex();

        for (BoneDef bone : loaded.geometry().bones()) {
            ms.push();
            applyBoneHierarchy(ms, bone, boneByName, clip, animTime, 0);

            for (CubeDef c : bone.cubes()) {
                boolean isEmissiveCube = forceEmissive || c.emissive();
                int cubeLight = isEmissiveCube ? FULL_LIGHT : light;
                ms.push();
                if (Math.abs(c.rotationDeg().x()) > 0.01f
                        || Math.abs(c.rotationDeg().y()) > 0.01f
                        || Math.abs(c.rotationDeg().z()) > 0.01f) {
                    float cpx = c.pivot().x() / 16f;
                    float cpy = c.pivot().y() / 16f;
                    float cpz = c.pivot().z() / 16f;
                    ms.translate(cpx, cpy, cpz);
                    applyEulerDeg(ms, c.rotationDeg().x(), c.rotationDeg().y(), c.rotationDeg().z());
                    ms.translate(-cpx, -cpy, -cpz);
                }
                drawTexturedCube(ms, vc, cubeLight, c, tw, th, tintArgb,
                        isEmissiveCube ? Math.max(1.08f, shadeScale) : shadeScale,
                        useTranslucent ? 225 : 255, 0f);
                ms.pop();
            }
            ms.pop();
        }

        // Animated multi-frame flipbook magic-circle rune halo + energy wing shimmer for all 12 Abyss wings!
        if (!LOW_DETAIL_MODE && AbyssWingsAnimatedRenderer.hasStyle(def.id())) {
            AbyssWingsAnimatedRenderer.renderWingHalo(ms, vcProvider, def.id(), System.currentTimeMillis(), cardPreview);
        }

        // Subtle emissive bloom halo pass on High Quality mode for eyes, runes, crystals & blades
        if (!LOW_DETAIL_MODE && !useTranslucent) {
            boolean anyEmissive = forceEmissive;
            if (!anyEmissive) {
                for (BoneDef b : loaded.geometry().bones()) {
                    for (CubeDef c : b.cubes()) {
                        if (c.emissive()) { anyEmissive = true; break; }
                    }
                    if (anyEmissive) break;
                }
            }
            if (anyEmissive) {
                VertexConsumer glowVc = vcProvider.getBuffer(net.minecraft.client.render.RenderLayers.entityTranslucent(tex));
                float pulse = 0.16f + 0.08f * (float) Math.sin(t * 3.6f);
                int glowAlpha = Math.max(24, Math.min(82, Math.round(pulse * 255f)));
                for (BoneDef bone : loaded.geometry().bones()) {
                    ms.push();
                    applyBoneHierarchy(ms, bone, boneByName, clip, animTime, 0);
                    for (CubeDef c : bone.cubes()) {
                        if (!forceEmissive && !c.emissive()) continue;
                        ms.push();
                        if (Math.abs(c.rotationDeg().x()) > 0.01f
                                || Math.abs(c.rotationDeg().y()) > 0.01f
                                || Math.abs(c.rotationDeg().z()) > 0.01f) {
                            float cpx = c.pivot().x() / 16f;
                            float cpy = c.pivot().y() / 16f;
                            float cpz = c.pivot().z() / 16f;
                            ms.translate(cpx, cpy, cpz);
                            applyEulerDeg(ms, c.rotationDeg().x(), c.rotationDeg().y(), c.rotationDeg().z());
                            ms.translate(-cpx, -cpy, -cpz);
                        }
                        drawTexturedCube(ms, glowVc, FULL_LIGHT, c, tw, th, tintArgb, 1.18f, glowAlpha, 0.22f);
                        ms.pop();
                    }
                    ms.pop();
                }
            }
        }

        ms.pop();
    }

    private static void applyBoneHierarchy(MatrixStack ms, BoneDef bone, Map<String, BoneDef> byName,
                                           AnimationClip clip, float animTime, int depth) {
        if (depth > 8) return;
        if (bone.parent() != null && byName.containsKey(bone.parent())) {
            applyBoneHierarchy(ms, byName.get(bone.parent()), byName, clip, animTime, depth + 1);
        }
        Vec3 animPos = Vec3.ZERO;
        Vec3 animRot = Vec3.ZERO;
        if (clip != null) {
            BoneAnim ba = clip.bones().get(bone.name());
            if (ba != null) {
                animPos = ba.samplePosition(animTime, clip.lengthSec(), clip.loop());
                animRot = ba.sampleRotation(animTime, clip.lengthSec(), clip.loop());
            }
        }
        float px = bone.pivot().x() / 16f;
        float py = bone.pivot().y() / 16f;
        float pz = bone.pivot().z() / 16f;
        ms.translate(px + animPos.x() / 16f, py - animPos.y() / 16f, pz + animPos.z() / 16f);
        applyEulerDeg(ms, bone.rotationDeg().x() + animRot.x(),
                bone.rotationDeg().y() + animRot.y(),
                bone.rotationDeg().z() + animRot.z());
        ms.translate(-px, -py, -pz);
    }

    private static void applyEulerDeg(MatrixStack ms, float rx, float ry, float rz) {
        if (Math.abs(rz) > 0.01f) ms.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(rz));
        if (Math.abs(ry) > 0.01f) ms.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(ry));
        if (Math.abs(rx) > 0.01f) ms.multiply(RotationAxis.POSITIVE_X.rotationDegrees(rx));
    }

    private static void drawTexturedCube(MatrixStack ms, VertexConsumer vc, int light,
                                         CubeDef c, int tw, int th, int tintArgb,
                                         float shadeScale, int alpha, float extraInflate) {
        float inf = c.inflate() + extraInflate;
        float x1 = (c.origin().x() - inf) / 16f;
        float y1 = (c.origin().y() - inf) / 16f;
        float z1 = (c.origin().z() - inf) / 16f;
        float x2 = (c.origin().x() + c.size().x() + inf) / 16f;
        float y2 = (c.origin().y() + c.size().y() + inf) / 16f;
        float z2 = (c.origin().z() + c.size().z() + inf) / 16f;

        int r = (tintArgb >> 16) & 0xFF;
        int g = (tintArgb >> 8) & 0xFF;
        int b = tintArgb & 0xFF;
        MatrixStack.Entry entry = ms.peek();

        // Crisp 3-point inspired directional face shading for stronger 3D depth
        // Up (-Y in player model space)
        quadUv(vc, entry, light, c.up(), tw, th, x1, y1, z2, x2, y1, z2, x2, y1, z1, x1, y1, z1,
                shade(r, 1.06f * shadeScale), shade(g, 1.06f * shadeScale), shade(b, 1.06f * shadeScale), alpha, 0, -1, 0);
        // Down (+Y)
        quadUv(vc, entry, light, c.down(), tw, th, x1, y2, z1, x2, y2, z1, x2, y2, z2, x1, y2, z2,
                shade(r, 0.56f * shadeScale), shade(g, 0.56f * shadeScale), shade(b, 0.56f * shadeScale), alpha, 0, 1, 0);
        // North / Front (-Z)
        quadUv(vc, entry, light, c.north(), tw, th, x1, y2, z1, x2, y2, z1, x2, y1, z1, x1, y1, z1,
                shade(r, 0.96f * shadeScale), shade(g, 0.96f * shadeScale), shade(b, 0.96f * shadeScale), alpha, 0, 0, -1);
        // South / Back (+Z)
        quadUv(vc, entry, light, c.south(), tw, th, x2, y2, z2, x1, y2, z2, x1, y1, z2, x2, y1, z2,
                shade(r, 0.80f * shadeScale), shade(g, 0.80f * shadeScale), shade(b, 0.80f * shadeScale), alpha, 0, 0, 1);
        // West / Left (-X)
        quadUv(vc, entry, light, c.west(), tw, th, x1, y2, z2, x1, y2, z1, x1, y1, z1, x1, y1, z2,
                shade(r, 0.72f * shadeScale), shade(g, 0.72f * shadeScale), shade(b, 0.72f * shadeScale), alpha, -1, 0, 0);
        // East / Right (+X)
        quadUv(vc, entry, light, c.east(), tw, th, x2, y2, z1, x2, y2, z2, x2, y1, z2, x2, y1, z1,
                shade(r, 0.88f * shadeScale), shade(g, 0.88f * shadeScale), shade(b, 0.88f * shadeScale), alpha, 1, 0, 0);
    }

    private static void quadUv(VertexConsumer vc, MatrixStack.Entry entry, int light, FaceUv uv, int tw, int th,
                               float x1, float y1, float z1, float x2, float y2, float z2,
                               float x3, float y3, float z3, float x4, float y4, float z4,
                               int r, int g, int b, int a, float nx, float ny, float nz) {
        float u1 = uv.u() / tw;
        float v1 = uv.v() / th;
        float u2 = (uv.u() + uv.uw()) / tw;
        float v2 = (uv.v() + uv.vh()) / th;
        vc.vertex(entry, x1, y1, z1).color(r, g, b, a).texture(u1, v2).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, nx, ny, nz);
        vc.vertex(entry, x2, y2, z2).color(r, g, b, a).texture(u2, v2).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, nx, ny, nz);
        vc.vertex(entry, x3, y3, z3).color(r, g, b, a).texture(u2, v1).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, nx, ny, nz);
        vc.vertex(entry, x4, y4, z4).color(r, g, b, a).texture(u1, v1).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, nx, ny, nz);
    }

    private static int shade(int c, float factor) {
        return Math.max(0, Math.min(255, Math.round(c * factor)));
    }

    private static VertexConsumerProvider createQueueProvider(OrderedRenderCommandQueue queue) {
        return layer -> new DeferredQueueVertexConsumer(queue, layer);
    }

    private static final class DeferredQueueVertexConsumer implements VertexConsumer {
        private final OrderedRenderCommandQueue queue;
        private final RenderLayer layer;
        private final java.util.List<java.util.function.Consumer<VertexConsumer>> ops = new java.util.ArrayList<>();
        DeferredQueueVertexConsumer(OrderedRenderCommandQueue queue, RenderLayer layer) {
            this.queue = queue;
            this.layer = layer;
            queue.submitCustom(new MatrixStack(), layer, (entry, vc) -> {
                for (var op : ops) op.accept(vc);
            });
        }
        @Override public VertexConsumer vertex(float x, float y, float z) { ops.add(v -> v.vertex(x, y, z)); return this; }
        @Override public VertexConsumer color(int r, int g, int b, int a) { ops.add(v -> v.color(r, g, b, a)); return this; }
        @Override public VertexConsumer color(int argb) { ops.add(v -> v.color(argb)); return this; }
        @Override public VertexConsumer texture(float u, float v) { ops.add(vc -> vc.texture(u, v)); return this; }
        @Override public VertexConsumer overlay(int u, int v) { ops.add(vc -> vc.overlay(u, v)); return this; }
        @Override public VertexConsumer light(int u, int v) { ops.add(vc -> vc.light(u, v)); return this; }
        @Override public VertexConsumer normal(float x, float y, float z) { ops.add(vc -> vc.normal(x, y, z)); return this; }
        @Override public VertexConsumer lineWidth(float width) { ops.add(vc -> vc.lineWidth(width)); return this; }
    }
}
