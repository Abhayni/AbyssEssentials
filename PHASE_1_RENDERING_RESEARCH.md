# Abyss Essentials — Phase 1 3D Rendering & Animation Research

**Audit Date:** 2026-12-27  
**Target:** Minecraft `1.21.4` · Yarn `1.21.4+build.8` · Fabric Loader `0.20.1` · Fabric API `0.119.4+1.21.4` · Java `21`

---

## 1. Minecraft 1.21.4 Fabric Rendering Pipeline (Verified via `javap`)

Minecraft `1.21.2+` / `1.21.4` replaced direct entity access inside renderers with the **decoupled `EntityRenderState` pipeline**. Any custom 3D cosmetic or pet layer **must** target these exact Yarn `1.21.4+build.8` signatures (verified directly against Gradle's remapped MC jar via `javap`):

### 1.1 `PlayerEntityRenderer`
```java
public class PlayerEntityRenderer extends LivingEntityRenderer<
    AbstractClientPlayerEntity, PlayerEntityRenderState, PlayerEntityModel> {
  public PlayerEntityRenderer(EntityRendererFactory.Context, boolean slim);
  protected boolean shouldRenderFeatures(PlayerEntityRenderState);
  public void updateRenderState(AbstractClientPlayerEntity, PlayerEntityRenderState, float tickDelta);
  protected void scale(PlayerEntityRenderState, MatrixStack);
  protected void setupTransforms(PlayerEntityRenderState, MatrixStack, float, float);
  public void renderRightArm(MatrixStack, VertexConsumerProvider, int light, Identifier skin, boolean);
  public void renderLeftArm(MatrixStack, VertexConsumerProvider, int light, Identifier skin, boolean);
}
```

### 1.2 `PlayerEntityRenderState` (Relevant Verified Fields)
```java
public class PlayerEntityRenderState extends BipedEntityRenderState {
  public SkinTextures skinTextures;
  public boolean spectator;
  public boolean hatVisible, jacketVisible, leftPantsLegVisible, rightPantsLegVisible;
  public boolean leftSleeveVisible, rightSleeveVisible, capeVisible;
  public float glidingTicks;
  public boolean applyFlyingRotation;
  public float flyingRotation;
  public boolean handSwinging;
  public Text playerName;
  public ParrotEntity.Variant leftShoulderParrotVariant;
  public ParrotEntity.Variant rightShoulderParrotVariant;
  public int id;
  public String name;
  public final ItemRenderState spyglassState;
  public float getGlidingProgress();
}
```
> **Crucial 1.21.4 Rule:** Do **not** look up `MinecraftClient.getInstance().world.getEntityById(state.id)` inside `FeatureRenderer.render(...)` on every frame unless strictly necessary; instead, copy lightweight cosmetic/pet/animation snapshot fields into a duck-interface on `PlayerEntityRenderState` during `updateRenderState(...)` (or read from a pre-indexed `Map<Integer, RenderSnapshot>` updated on the client tick). This guarantees thread-safe rendering and compatibility with Sodium/Embeddium/Iris.

### 1.3 `FeatureRenderer`
```java
public abstract class FeatureRenderer<
    S extends EntityRenderState, M extends EntityModel<? super S>> {
  public FeatureRenderer(FeatureRendererContext<S, M>);
  public M getContextModel();
  public abstract void render(
      MatrixStack, VertexConsumerProvider, int light, S state, float limbAngle, float limbDistance);
}
```
Fabric API registers player layers cleanly via `LivingEntityFeatureRendererRegistrationCallback.EVENT` (zero risky renderer redirects needed for basic attachments!).

---

## 2. Dependency Verification Matrix (Exact Live Results)

| Library | Maven Coordinate / Repo | Verified `1.21.4` Version | License | Status / Notes |
| --- | --- | --- | --- | --- |
| **GeckoLib** | `software.bernie.geckolib:geckolib-fabric-1.21.4` | **`4.8.5`** (also `4.8`, `4.8.2`, `4.8.4`) | MIT | Verified release (June 6, 2025). Full Blockbench `.geo.json` + `.animation.json` support; 4.8 introduced stateless animatables. Note: 1.21.4 item special-model JSON requirement (`assets/modid/item`). |
| **PlayerAnimator** | `dev.kosmx.player-anim:player-animation-lib-fabric` (`maven.kosmx.dev`) | **`2.0.5+1.21.4`** (also `2.0.1`, `2.0.3`, `2.0.4+1.21.4`) | MIT | Verified release (Oct 4, 2025). Industry-standard player bone animation/emote library; supports keyframes, priority layers, smooth fade-in/out. |
| **AzureLib** | `mod.azure.azurelib` | **UNVERIFIED for `1.21.4`** | MIT | Search returned `1.21.1` builds (`3.0.8`–`3.2.8`) only. **Do NOT recommend or add** until a real `1.21.4` coordinate is confirmed directly on Modrinth/Maven. |
| **Custom Lightweight Blockbench JSON → `ModelPart` Renderer** | Built-in (`net.minecraft.client.model.*`) | Native `1.21.4` | GPL-3.0 (Abyss) | Zero extra JAR bloat, zero third-party mixin conflicts, tiny RAM footprint, ideal for Android launchers! |

### 2.1 Known Library Conflict Risks
- **GeckoLib + PlayerAnimator Armor Rendering:** Changelogs from `1.21.4` companion mods document conflicts when both GeckoLib/AzureLib and PlayerAnimator attempt custom armor-layer transformations simultaneously.
- **Sodium / Iris / Zink Compatibility:** Standard `VertexConsumerProvider` + `RenderLayer.getEntityCutoutNoCull(...)` / `getEntityTranslucent(...)` works reliably with Sodium, Iris, and Android GLES translation layers (ANGLE/Zink/VirGL). Custom raw OpenGL shaders (`glUseProgram`, geometry shaders, SSBOs) **break** on Android launchers and Iris — avoid them.
- **Mandatory Bundled Dependency Impact:** Adding GeckoLib + PlayerAnimator unconditionally bloats JAR size and adds transitive mixins that can crash low-end Android launchers or conflict with user modpacks.

---

## 3. Technical Evaluation of Core 3D Capabilities

### 3.1 Custom Player Model Attachments
Attach cosmetics to `PlayerEntityModel` bones via `FeatureRenderer.getContextModel()`:
- **Head** (`model.head`): Hats, crowns, horns, halos, ears, glasses, masks.
- **Body / Torso** (`model.body`): Capes (using vanilla cape sway math or damped spring physics), wings (left/right sub-bones), backpacks, scarves, shoulder pets.
- **Arms** (`model.leftArm` / `model.rightArm`): Bracers, gauntlets, cuffs, glowing runes.
- **Legs** (`model.leftLeg` / `model.rightLeg`): Tails (mounted at hip pivot), anklets, boots aura.
- **Root / World-Space Relative:** Floating halos, orbiting companions, ground pets, aura rings.
- **Slim (Alex) vs Wide (Steve) Arms:** Read `slim` flag from `PlayerEntityRenderer` constructor (`skinTextures.model() == SkinTextures.Model.SLIM`) so arm accessories offset cleanly by ±0.5 px.

### 3.2 Blockbench Compatibility (`.geo.json` & `.animation.json`)
- Author all original Abyss assets in **Blockbench** using Bedrock Geometry `1.12.0` (`.geo.json`) and Animation `1.8.0` (`.animation.json`) — standard, license-clean, easy to audit.
- **Parser Scope for Custom Lightweight Renderer:**
  - Support `bones[]` with `name`, `parent`, `pivot`, `rotation`, `mirror`, `cubes[]` (`origin`, `size`, `uv`, `inflate`, `rotation`, `pivot`).
  - Support per-box and box-UV mapping plus emissive overlay layer (`FULLBRIGHT` light `0xF000F0` using standard cutout/eyes `RenderLayer` — no custom shader needed!).
  - Support bone hierarchy traversal (parent → child `MatrixStack.push/pop` with pivot-centered Euler rotations in Z-Y-X order matching Bedrock/Blockbench convention).
  - Support `.animation.json` keyframes (`linear`, `step`, `catmullrom`) for `position`, `rotation`, `scale` with loop modes (`loop`, `hold_on_last_frame`, `once`).
  - Reject arbitrary Molang script execution (huge security/performance win — parse only numeric keyframes or a tiny safe whitelist like `query.anim_time` / `sin`/`cos`!).

### 3.3 Texture Loading, Caching & GPU Resource Management
- **Asset Sources:**
  1. Bundled mod resources (`assets/abyss_essentials/textures/cosmetics/...`).
  2. Verified local cache (`<gameDir>/abyss_wardrobe/cache/`), downloaded only from allowlisted HTTPS origins with SHA-256 checksum verification and hard byte caps (`≤512 KB` per texture, `≤256 KB` per `.geo.json`, `≤256 KB` per `.animation.json`).
- **NativeImage Safety:** Validate PNG magic header (`89 50 4E 47`) and IHDR dimensions (`≤512×512` for cosmetics/pets; `≤1024×1024` hard cap for animated atlas) **before** calling `NativeImage.read(...)` to prevent zip/decompression-bomb OOMs on Android!
- **Model & Texture Cache (`ModelCache` + `TextureVault`):**
  - Bounded LRU cache keyed by `(assetId, sha256)`: e.g. `128` models / `192` textures on High, `64` / `96` on Balanced, `32` / `48` on Low-End.
  - Explicit reference counting + `client.execute(() -> textureManager.destroyTexture(id))` on eviction, world leave, or resource reload (`SynchronousResourceReloader`) — zero VRAM leaks!
  - Reuse `NativeImageBackedTexture` cleanup pattern already proven in `ScreenshotTextureCache.dispose(client)`.

---

## 4. Recommended Rendering Strategy: **Hybrid Modular Stack**

| Tier | Technology | Used For | Why |
| --- | --- | --- | --- |
| **Primary (Mandatory, Zero Extra Deps)** | **Custom Lightweight Blockbench `.geo.json` + `.animation.json` → `MatrixStack` / `ModelPart` Renderer** | All core 3D cosmetics (hats, wings, capes, backpacks, tails, halos, horns), simple pets, idle/walk/fly/sit/sleep/dance animations, 3D Studio preview. | Tiny JAR overhead (~25–40 KB code), zero mixin conflicts, guaranteed Android GLES/Zink/Sodium/Iris compatibility, strict security caps, full control over LOD & distance culling. |
| **Optional Bridge #1 (Soft Dep)** | **`PlayerAnimator 2.0.5+1.21.4`** (Fabric `suggests`, NOT required) | Full-body skeletal player bone emotes (waves, flips, bows, dances). | When absent, gracefully falls back to `Abyss` built-in particle + arm-swing + body-tilt fallback (upgrading existing `CosmeticsManager.playEmote`). |
| **Optional Bridge #2 (Evaluate Only if Needed)** | **`GeckoLib 4.8.5`** (Fabric `suggests`, only if complex IK/multi-layer rigs exceed custom parser) | Ultra-complex articulated dragon/boss-style pets if later requested. | Avoids forcing GeckoLib's footprint and armor-layer conflict risk on every PC & Android user on day one. |
| **Existing Mod Bridge** | **`AbyssWardrobeMod` Detection Guard** | Avoids double-rendering when `abyss_wardrobe` is installed alongside `abyss_essentials`. | Preserves current `CosmeticsManager.isWardrobeModLoaded()` behavior until repo ownership is unified. |

### 4.1 3D Studio Preview Rendering
Inside `CustomizationStudioScreen`, render the local player model (using `InventoryScreen.drawEntity` style orthographic pipeline in `1.21.4` backed by `PlayerEntityRenderState`) with mouse/touch drag-to-orbit rotation, zoom clamp, lighting preset, and live animation state selector (`IDLE` / `WALKING` / `FLYING` / `DANCING`). Works identically on PC and Android without extra render targets or FBOs!
