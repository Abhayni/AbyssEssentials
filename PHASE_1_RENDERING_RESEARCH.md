# Abyss Essentials — Phase 1 Rendering & Animation Engine Research

**Audit Date:** 2026-12-27  
**Target Platform:** Minecraft `1.21.4`, Fabric Loader `0.20.1`, Fabric API `0.119.4+1.21.4`, Yarn `1.21.4+build.8`, Java `21`  
**Platforms:** Windows PC (OpenGL 3.2+ core / desktop GPUs) + Android Java launchers (OpenGL ES 3.x translation via GL4ES / Zink / ANGLE / MobileGlues)

---

## 1. Fabric Rendering APIs for Minecraft 1.21.4 (Verified Against Cached JARs)

Inspected directly in Gradle's cached `fabric-rendering-v1-10.2.1+0d31b09f04.jar`:

| API | Status in `0.119.4+1.21.4` | Recommended Use |
| --- | --- | --- |
| `LivingEntityFeatureRendererRegistrationCallback` | **Available & Stable** | Attach `CosmeticFeatureRenderer` and `ShoulderPetFeatureRenderer` to `EntityType.PLAYER` without invasive mixins. Signature verified: `registerRenderers(EntityType<? extends LivingEntity>, LivingEntityRenderer<?,?,?>, RegistrationHelper, EntityRendererFactory.Context)`. |
| `HudLayerRegistrationCallback` | **Available & Stable** | Replacement for deprecated `HudRenderCallback` (`NotificationService.java`). Provides explicit layer IDs and ordering. |
| `HudRenderCallback` | **Deprecated** (triggers compile note in `NotificationService.java`) | Migrate out in Phase 2 to stay forward-compatible with MC 1.21.5+. |
| MC `1.21.4` `EntityRenderState` Pipeline | **Mandatory Architecture** | Minecraft `1.21.2+` decoupled entity data extraction (`updateRenderState`) from rendering (`render`). All custom `FeatureRenderer`s **must** read from a `PlayerEntityRenderState` (or attached `RenderState` sidecar), never mutate or query `AbstractClientPlayerEntity` directly during the render pass. |
| `WorldRenderEvents.AFTER_ENTITIES` | **Available** | Render ground/follower pets (`PET_FOLLOWER`), aura rings, and world-space cosmetic particles cleanly in batched passes. |

### Custom Player Model Attachments
- **Anchor Alignment:** Reuse the exact canonical anchors already defined in `src/lib/abyssCosmeticsEngine.js`:
  - `HEAD`, `BODY`, `BACK`, `LEFT_SHOULDER`, `RIGHT_SHOULDER`, `LEFT_FOOT`, `RIGHT_FOOT`, `PET_FOLLOWER`, `AURA_CENTER`.
- **Bone Transform Application:** Apply `PlayerEntityModel` part transforms (`model.head.rotate(matrices)`, `model.body.rotate(matrices)`, `model.leftLeg.rotate(matrices)`, etc.) inside `FeatureRenderer.render(...)` so cosmetics track sneaking, swimming, elytra gliding, and head pitch/yaw automatically.
- **Zero-Mixin Default Path:** `LivingEntityFeatureRendererRegistrationCallback` attaches all static & animated cosmetics without replacing `PlayerEntityRenderer`. Mixin hooks are only needed later if overriding player limb poses during emotes (see Section 3).

---

## 2. External Library Compatibility Matrix (Verified on 2026-12-27)

| Library | Exact Verified MC `1.21.4` Fabric Artifact | Maven / Source | License | Fit & Caveats |
| --- | --- | --- | --- | --- |
| **GeckoLib 4** | `software.bernie.geckolib:geckolib-fabric-1.21.4:4.8.5` (also `4.8.4`, `4.8`) | Modrinth Maven: `maven.modrinth:8BmcQJ2H:HFSs3Co0` *(Note: GeckoLib GitHub issue #764 flagged intermittent 404s on `dl.cloudsmith.io/public/geckolib3/geckolib/maven/` — verify mirror or prefer Modrinth Maven if used)* | **MIT** | Mature Blockbench `.geo.json` + `.animation.json` engine. **Downsides:** adds ~1 MB runtime dep, includes full Molang parser (larger attack surface for untrusted models), entity-centric API (`GeoAnimatable`) awkward for dynamic remote-player cosmetics & `1.21.4` client-only visual pets without custom entity registration. |
| **AzureLib** | No verified `1.21.4` standalone Fabric JAR confirmed on Modrinth search (results showed `1.20.1`, `1.21.1`, `26.1.2`, `26.4`). *Do not adopt for 1.21.4 without verifying exact artifact.* | Modrinth | MIT | Fork of GeckoLib 4 with glowmask/bone baking optimizations, but `3.1+` had breaking class removals (`GeoEntity`). Unsuitable as a hard dependency without confirmed `1.21.4` Maven release. |
| **playerAnimator** | `dev.kosmx.player-anim:player-animation-lib-fabric:2.0.5+1.21.4` (also `2.0.4+1.21.4`, `2.0.3+1.21.4`, `2.0.1+1.21.4`) | GitHub Packages (`KosmX/minecraftPlayerAnimator`) / Modrinth Maven (`gedNE4y2`) | Verify exact version LICENSE before bundling (historically LGPL-3.0 / MIT depending on module) | Best-in-class optional dependency **specifically for player body emotes** (keyframe limbs, easing, layer fading, optional `bendy-lib` elbows/knees). Does **not** render 3D cosmetic meshes or pets. |
| **Custom Abyss Pure-JVM Geo Engine** *(Recommended Core)* | Internal (`com.abysslauncher.essentials.model` + `.animation` + `.render`) | In-repo | **GPL-3.0-or-later** (same as mod) | Zero external mod dependencies, 100% deterministic security validation, tiny JAR delta (~40–60 KB), **Android-safe OpenGL fixed-pipeline friendly** (`VertexConsumer` + `RenderLayer.getEntityCutoutNoCull` / `getEntityTranslucent` — no custom shaders required on Low-End/Balanced profiles), works natively with `1.21.4` `EntityRenderState`. |

### Recommendation
1. **3D Cosmetics, Animated Accessories & Pets:** Build a **lightweight, pure-JVM Abyss Bedrock Geo Engine** (`GeoModelParser` + `GeoMeshRenderer` + `AnimationController`) consuming a safe, validated subset of **Blockbench Bedrock `.geo.json` (format `1.12.0+`) and `.animation.json`**.
   - Avoids hard dependency on GeckoLib/AzureLib, eliminates Molang expression execution risks, guarantees Android GL4ES/Zink compatibility, and allows strict vertex/bone/texture budgets per performance profile.
2. **Player Emote Limb Animation:** Design `EmotePlayerBridge` as a clean interface:
   - **Default (Zero-Dep):** Vanilla `ModelPart` pose overlay / hand swing + Abyss particle keyframes (works everywhere).
   - **Optional Integration (Phase 4+):** If `playerAnimator` (`2.0.5+1.21.4`) is present, delegate full-body keyframe emotes to it (after confirming license compliance for bundling vs. optional external dep).
3. **Launcher ↔ Mod Asset Parity:** Author models once in **Blockbench** → export `.geo.json` + `.animation.json` + `.png` (for Minecraft mod) and `.glb` (for launcher Three.js `abyssCosmeticsEngine.js`), sharing a single `CosmeticDefinition` JSON manifest.

---

## 3. Blockbench Model & Bone Hierarchy Design

- **Supported Format:** Blockbench Bedrock Entity format `format_version: "1.12.0"` (`.geo.json`).
- **Supported Primitives:** Named bones with `parent`, `pivot`, `rotation`, `cubes` (`origin`, `size`, `inflate`, `mirror`, `uv` box-UV and per-face UV).
- **Hierarchy & Baking:**
  - Validate acyclic parent tree (reject cycles or depth `> 8`).
  - Pre-bake static cube vertex positions & face normals at load time into float arrays (`BakedCube`) — **zero per-frame trig/UV allocations**, matching the optimization strategy proven in modern Minecraft renderers.
  - Transform tree traversed using a pooled `MatrixStack` / `BonePose[]` array (zero GC pressure per frame).
- **Hard Safety & Budget Caps:**
  - File size: `<= 256 KB` per `.geo.json`, `<= 128 KB` per `.animation.json`.
  - Bones: `<= 48` (High), `<= 24` (Balanced), `<= 12` (Low-End).
  - Cubes: `<= 256` (High), `<= 128` (Balanced), `<= 64` (Low-End).
  - Textures: `PNG` only, `<= 512 KB`, verified magic bytes + IHDR check (`<= 512×512` default; `<= 256×256` recommended for Low-End).
  - Reject `NaN`, `Infinity`, or `|coord| > 256` model units.

---

## 4. Reusable Animation Engine Design (Specification Only — Not Implemented Yet)

Designed to power **player emotes**, **animated cosmetics** (flapping wings, rotating halos, breathing crowns, swaying capes), and **pets** (idle bob, walk hop, sprint dash, fly flap, sit, sleep, dance) with a single engine:

### Core Abstractions
1. `AnimationClip`: immutable clip (`id`, `lengthSec`, `loopMode`: `HOLD_ON_LAST | LOOP | ONCE`, `Map<String, BoneTrack>`).
2. `BoneTrack`: sorted numeric keyframes (`timeSec`, `vec3` for `position`, `rotation`, `scale`, `interpolation`: `LINEAR | CATMULLROM | STEP`, optional easing ID from fixed enum).
   - **Security:** **Zero arbitrary Molang / JS eval.** Only pure numeric keyframes + fixed allowlist of math/easing curves (`easeInOutSine`, `easeOutQuad`, `easeInOutCubic`, `bounceOut`).
3. `AnimationState` enum (shared across pets, cosmetics, and players):
   - `IDLE`, `WALK`, `RUN`, `FLY`, `SWIM`, `SIT`, `SLEEP`, `DANCE`, `EMOTE`, `GLIDE`.
4. `AnimationStateMachine`:
   - Evaluates priority-ordered transitions (e.g., `EMOTE` > `SLEEP` > `SIT` > `FLY`/`GLIDE` > `SWIM` > `RUN` > `WALK` > `IDLE`).
   - Supports configurable crossfade blend duration (`0.15s–0.35s` linear/smoothstep slerp on Euler→Quaternion bone rotations).
   - Layering: **Base layer** (locomotion: idle/walk/run/fly) + **Overlay layer** (emote wave, pet blink/ear twitch, damage reaction) + **Procedural layer** (wing flap speed proportional to vertical velocity, subtle idle breathing sine wave).
5. `AnimationController`:
   - Runs at render time using interpolated `deltaTime` (clamped `<= 0.05s` to avoid teleport pops after lag spikes).
   - Outputs into pre-allocated `BonePose` buffers (`pos[3]`, `rot[3]`, `scale[3]`, `dirty`).
   - Distance-based throttling: full rate (`<= 16 blocks`), half-rate / 15 Hz (`16–32 blocks`), frozen pose (`32–48 blocks`), culled (`> 48 blocks` or `LOW_END` cap).
6. **Multiplayer Sync Hooks:**
   - Only compact discrete state transitions (`stateId`, `clipId`, `startedAtEpochMs`, `flags`, `speedScale`) are ever sent over the wire — **never** per-frame bone matrices.
   - Remote clients derive playback phase deterministically as `(nowMs - startedAtEpochMs) / 1000.0` (clamped to clip duration / modulo loop length), keeping synchronized dances/emotes aligned across players with `< 40 bytes` per state change.

---

## 5. Texture Loading, Caching & GPU Resource Management

- **ModelCache:** Bounded LRU (`64` parsed `GeoModel`s on High, `32` Balanced, `16` Low-End). Shared read-only across all players wearing the same cosmetic.
- **TextureVault (replacing ad-hoc `PlayerHeadRenderer` cache):**
  - HTTPS-only, strict host allowlist, `Redirect.NEVER`, `512 KB` byte cap, SHA-256 checksum pinning for remote catalog assets.
  - **Fix `IMG-01`:** Parse PNG IHDR width/height *before* calling `NativeImage.read(...)`.
  - **Fix `GPU-02`:** True access-ordered LRU (`LinkedHashMap(..., true)`) that actually calls `client.getTextureManager().destroyTexture(id)` on eviction for **loaded** textures (not just failed placeholders!).
  - **Deterministic Safe Keys:** Use SHA-256 hex prefix (not `String.hashCode()`) for `Identifier` paths to eliminate hash collisions.
- **GpuResourceRegistry:** Tracks every dynamic `Identifier` registered by Abyss Essentials (cosmetics, pets, heads, screenshots). Automatically destroys:
  - Screen textures in `Screen.removed()` (fixes `GPU-01`).
  - Unused cosmetic/pet textures after TTL eviction.
  - All transient textures on `ClientPlayConnectionEvents.DISCONNECT`, account switch, and `ClientLifecycleEvents.CLIENT_STOPPING`.
- **RenderLayer Selection (Shader & Android Compatibility):**
  - Prefer vanilla `RenderLayer.getEntityCutoutNoCull(texture)` (solid/alpha-tested) and `RenderLayer.getEntityTranslucent(texture)` (transparent wings/auras).
  - Emissive accents use `RenderLayer.getEyes(glowTexture)` or fullbright lightmap (`LightmapTextureManager.MAX_LIGHT_COORDINATE`) — works on vanilla, Sodium, Iris shaders, AND Android GL4ES/Zink without custom GLSL programs.
