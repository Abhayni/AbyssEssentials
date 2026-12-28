# Abyss Essentials — 3D Cosmetic Rendering & Studio Report

**Date:** `2026-12-28` (UTC)  
**Target:** Minecraft Java `1.21.4`, Fabric Loader `>=0.20.1`, Java `21`, PC + Android Java launchers

## 1. Architecture Summary

| Class | Responsibility |
| :--- | :--- |
| [`CosmeticModelData.java`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/cosmetics/CosmeticModelData.java) | Pure Java 21 immutable AST for `.geo.json` bones/cubes/UVs, `.animation.json` keyframes & smooth linear interpolation, `.material.json` |
| [`CosmeticModelLoader.java`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/cosmetics/CosmeticModelLoader.java) | Safe classpath parser with strict ID regex (`[a-z0-9_]+`), coordinate/size clamping, NaN rejection, and graceful missing-asset fallback |
| [`CosmeticModelCache.java`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/cosmetics/CosmeticModelCache.java) | Bounded LRU cache (`128` default / `48` low-detail) with missing-ID memoization and hit/miss telemetry |
| [`CosmeticCustomization.java`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/cosmetics/CosmeticCustomization.java) | Clamped per-cosmetic visual options: tint, material (`standard/metallic/emissive/matte`), animation (`idle/special`), particles (`0-100%`), scale (`0.75-1.25x`) |
| [`CosmeticLoadoutStore.java`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/cosmetics/CosmeticLoadoutStore.java) | Persistent saved multi-slot loadouts (`abyss_wardrobe/cosmetic_loadouts.json`), catalog ID validation |
| [`AbyssCosmeticsFeatureRenderer.java`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/cosmetics/AbyssCosmeticsFeatureRenderer.java) | Live Fabric `1.21.4` `FeatureRenderer<PlayerEntityRenderState, PlayerEntityModel>` rendering real `.geo.json` models, real PNG textures, bone keyframe animations, emissive quads, translucent vs cutout layers, local preview overrides, AND remote multiplayer UUID cosmetics |
| [`CosmeticThumbnailRenderer.java`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/ui/CosmeticThumbnailRenderer.java) | Projects every card's REAL loaded `.geo.json` geometry in 3D isometric space with depth sorting and optional card spin |
| [`CosmeticsScreen.java`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/ui/CosmeticsScreen.java) | Full matte-charcoal Live 3D Cosmetic Studio: 10 categories + All + Favorites, search, rarity filter, drag-to-rotate player, zoom in/out, reset, Front/Back, idle/special anim preview, preview-before-equip, customization controls, low-detail toggle, saved loadouts |

## 2. Attachment & Depth Handling

- `head` (`hat`, `head`, `face`, `helmet`): synchronized via `playerModel.head.rotate(ms)`.
- `body` / `body_orbit` (`wings`, `back`, `cape`, `particles`): synchronized via `playerModel.body.rotate(ms)`.
- `shoulder_right` / `shoulder_left` (`pets`, `companion`): gentle vertical phase-offset floating bob beside shoulders.
- **Materials & Transparency:** Translucent cosmetics (`wings_fairy`, `wings_crystal_seraph`, `wings_ice_glass`, `pet_void_slime`, `face_visor`, `face_monocle_chain`, `face_crystal_visor`, `fx_frost_orbit`, `fx_arcane_sigil`, `fx_aurora_ribbon`, `fx_toxic_swirl`, `fx_crystal_prism`, `comp_crystal_wisp`, `comp_spirit_jelly`) use `RenderLayer.getEntityTranslucent(tex)`; opaque items use `RenderLayer.getEntityCutoutNoCull(tex)`.
- **Emissive Lighting:** Faces mapped to the emissive UV quadrant (`u >= 32, v >= 32`) or `emissive` material variant render at fullbright (`0x00F000F0`).
- **GPU Cleanup:** `AbyssCosmeticsFeatureRenderer.releaseCaches()` is wired into `ClientLifecycleEvents.CLIENT_STOPPING` in [`AbyssEssentialsClient.java`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/AbyssEssentialsClient.java).

## 3. Live In-Game Verification Status

- Headless compilation, JAR remapping, asset parsing (105/105), and animation interpolation tests: **PASS** (see build output in final summary).
- Interactive Minecraft 1.21.4 GPU window rendering (third-person front/back, inventory preview, z-fighting visual inspection): **BLOCKED** (headless Linux VM without GPU or MC launcher authentication). Must be visually verified on physical PC & Android launchers before release sign-off.
