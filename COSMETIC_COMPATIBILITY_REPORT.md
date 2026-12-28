# Abyss Essentials — Cosmetics PC & Android Compatibility Report

**Date:** `2026-12-28` (UTC)  
**Target:** Minecraft Java `1.21.4`, Fabric Loader `>=0.20.1`, Java `21`  
**JAR Inspected:** `mods/abyss-essentials/build/remapped/abyss-essentials-1.21.4-0.1.0.jar`

## 1. Compatibility Matrix

| Check | Result | Status |
| :--- | :--- | :--- |
| Zero `java.awt.*` / `javax.swing.*` imports in compiled classes | `awt_hits = 0` across all `148` classes | **PASS** |
| Bundled 3D assets inside remapped JAR | `105` `.geo.json`, `105` `.png`, `105` `.animation.json`, `105` `.material.json` | **PASS** |
| ZIP integrity & duplicate entries | `606` entries, `0` duplicates, `testzip = None` | **PASS** |
| Total JAR size (incl. all 105 3D cosmetics) | `1,205,374` bytes (`1.15 MiB`) | **PASS** |
| Total 3D texture memory (`105` × `64×64` RGBA PNG) | `540.3 KiB` compressed (`~1.68 MiB` max uncompressed VRAM if all 105 loaded simultaneously) | **PASS** |
| Bounded model cache (`CosmeticModelCache`) | LRU cap `128` default / `48` low-detail; prevents unbounded heap growth | **PASS** |
| Android Low-Detail Mode (`LOD: Low`) | Built into `CosmeticsScreen` & `AbyssCosmeticsFeatureRenderer`; skips remote aura geometry, disables keyframe animation sampling, reduces particle tick rate (`4 → 12` ticks) | **PASS** |
| Safe scale & particle bounds | Scale clamped `0.75..1.25x`; particles `0..100%` | **PASS** |
| Same cosmetic ID across PC & Android | Single shared `assets/abyss/catalog/cosmetics_catalog.json` (`v1.0.0`) | **PASS** |
| Real Windows PC in-game FPS / visual test | Headless VM — no GPU / MC window | **BLOCKED** |
| Real Android Java launcher (Pojav/Zalith) render test | Headless VM — no physical Android device | **BLOCKED** |

## 2. Performance Safeguards for Low-End Devices

1. **Lazy Loading:** Models and `NativeImageBackedTexture` GPU uploads happen only when a player actually wears or previews a cosmetic — never all 105 on startup.
2. **Texture Atlas Discipline:** Each cosmetic uses one compact `64×64` RGBA texture split into 4 semantic quadrants (`primary`, `accent`, `secondary`, `emissive`) with 2px bleed margins.
3. **Cache Cleanup:** `AbyssCosmeticsFeatureRenderer.releaseCaches()` executes automatically on `ClientLifecycleEvents.CLIENT_STOPPING`.
4. **No Desktop-Only OpenGL Extensions:** Uses standard Minecraft `1.21.4` `RenderLayer.getEntityCutoutNoCull` and `RenderLayer.getEntityTranslucent` + `VertexConsumer` quads only.

## 3. Verification Note

We **do not claim real Android device rendering compatibility** until tested physically on a compatible Android Java launcher (e.g., Zalith/Pojav) running Fabric `1.21.4` + Java `21`.
