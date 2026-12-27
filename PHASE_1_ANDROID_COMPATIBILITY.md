# Abyss Essentials — Phase 1 Android Compatibility Audit

**Audit Date:** 2026-12-27  
**Target Launchers:** Compatible Fabric Java launchers on Android — primarily `Abhayni/AbyssLauncher` (ZalithLauncher 2 engine), PojavLauncher, and ZalithLauncher forks.  
**Honest Test Status:** **0 real Android device tests executed in this VM.** All findings below are architectural/static audits and must be verified on real physical devices in Phase 8 before claiming certified Android support.

---

## 1. Platform Reality & Rendering Backend Caveats

| Android GL Translation Backend | Typical Hardware | Known Constraints for 3D Cosmetics & Pets |
| --- | --- | --- |
| **GL4ES / Holy GL4ES** | Older Adreno/Mali GPUs | Translates OpenGL 2.1/3.2 to OpenGL ES 2/3. Custom GLSL shaders, geometry shaders, SSBOs, and multi-target FBOs frequently fail or stutter. |
| **ANGLE (Vulkan / GLES)** | Modern Snapdragon / MediaTek | Better spec compliance, still stricter on texture format conversions, mipmap stalls, and shader compilation spikes. |
| **Zink / Turnip (Vulkan)** | Snapdragon Adreno 6xx/7xx | Fastest desktop-GL parity, higher baseline RAM usage (~200–400 MB driver overhead). |
| **VirGL / Software** | Emulators / unsupported GPUs | Very low fill-rate; overdraw from transparent layered wings/auras drops FPS drastically. |

### 1.1 Safe Rendering Rules for Android
1. **Stick strictly to Minecraft's built-in `VertexConsumerProvider` & standard `RenderLayer`s** (`getEntityCutoutNoCull`, `getEntityTranslucent`, `getEyes`). Zero raw LWJGL/GL calls!
2. **Avoid heavy alpha-blended overdraw** (e.g. stacking 5 translucent aura quads around every player kills mobile tile-based GPUs!). Prefer cutout textures + light particle budgets.
3. **Zero per-frame heap allocations** in `render(...)` (`BonePose` pools, cached `Quaternionf`/`Matrix4f` scratch objects) to reduce Dalvik/ART/HotSpot GC pauses inside tight `1.5–3 GB` Java heaps.

---

## 2. RAM, GPU, Asset & Complexity Audit

- **Typical Allocated JVM Heap on Android:** `1.5 GB – 3.0 GB` (on 4 GB–6 GB phones running OS + MC + mods).
- **Existing Mod Footprint:** `abyss-essentials-1.21.4-0.1.0.jar` is only **`240 KB`** (`244,822 B`) — extremely Android-friendly. Adding GeckoLib + PlayerAnimator unconditionally would inflate JAR size, classloading memory, and mixin startup time.
- **Unbounded Texture Risk (Future):** Decoding unvalidated `2048×2048` RGBA textures costs `16 MB` raw RAM **per texture** (`4 bytes/pixel`) during `NativeImage.read` + another copy in VRAM. Even 10 large cosmetics would spike `>300 MB` and trigger Android LMK (Low Memory Killer)!
- **Safe Asset Budgets (Enforced by `TextureVault` & `BlockbenchGeoParser`):**
  - Cosmetic texture: `64×64` or `128×128` recommended (`256×256` max on Low-End, `512×512` hard cap).
  - Pet texture: `64×64` or `128×128`.
  - Geometry complexity: `≤120` cubes per cosmetic, `≤200` cubes per pet, `≤24` bones max on Balanced/Low-End.
  - Emote particle bursts: scale dynamically from `20` particles (High) down to `10` (Balanced) and `4` (Low-End).

---

## 3. Lifecycle, Network & Background Restrictions
From our audit of `Abhayni/AbyssLauncher` (`AndroidManifest.xml`) and `connection/PlatformSupport.java`:
- **`Abhayni/AbyssLauncher`** already declares `INTERNET`, `ACCESS_NETWORK_STATE`, `WAKE_LOCK`, and `foregroundServiceType="specialUse"` services, plus a `Terracotta/` module.
- **Wi-Fi ↔ Mobile Data Switching:** Android frequently destroys active TCP/WebSocket sockets during handoff. `VisualSyncClient` (future) and `RelayConnectionProvider` (existing) must handle silent socket resets via exponential backoff without spamming UI error popups.
- **Battery / Doze / Thermal Throttling:** Long-running 3D animation loops + continuous particle spawning heat phones quickly. Throttle distant player animations (`20 Hz` mid-range, `5 Hz` far) and pause preview animation ticks when the app window loses focus (`!client.isWindowFocused()`).
- **No AWT / Desktop APIs:** `ScreenshotStore` is already pure-JVM (zero `java.awt`), which is safe on Android. Any future `CustomizationStudio` color picker or asset importer **must** remain pure-MC GUI (never `javax.swing` / `JFileChooser` / `java.awt.Desktop`).
- **Safe Storage Path:** Keep all manifests/caches under `FabricLoader.getInstance().getGameDir().resolve("abyss_wardrobe")` / `abyss_essentials` — never hardcode Windows backslashes or `/sdcard/...`.

---

## 4. Touchscreen UI Audit (Current Gaps)
Current `AbyssFriendsScreen`, `WorldHostingScreen`, `CosmeticsScreen`, `ScreenshotManagerScreen`, and `AccountSwitcherScreen` were designed primarily for desktop mouse/keyboard:
- Many pill buttons are only **`16 px` tall** (hard to tap accurately on a 6-inch phone using virtual touch controls!).
- Hover-only borders (`hovered ? 0xFF22D3EE : ...`) provide weak feedback on touchscreens.
- Heavy text density & horizontal button rows (`right - 208`, `right - 136`, etc. in `ScreenshotManagerScreen.java:277-278`) risk clipping at small GUI scales (`guiScale 2/3` on 1280×720–1600×720 phone aspect ratios).
- **Phase 2 (`Theme Engine` + `ResponsiveLayout`) Fix:** Add `TouchHelper` scaling button height to `22–26` scaled px (min `~36–44 dp` effective touch target), larger vertical row spacing, and automatic single-column stacking below `420` scaled width.

---

## 5. Performance Profiles (`QualityProfile`)

| Setting | **High Quality** (PC / Flagship) | **Balanced** (Default Laptop / Mid Android) | **Low-End** (Budget Android 3–4 GB RAM) |
| --- | --- | --- | --- |
| Auto-Select Heuristic | Desktop JVM (`!android`) & heap `≥4 GB` | Android `≥3 GB` heap or Desktop `<4 GB` | Android `<2.5 GB` heap or manual override |
| Max Visible Modded Players | `48` | `20` | `8` |
| Max Visible Pets | `24` | `10` | `3` (self + nearest 2) |
| Cosmetic Cull Distance | `64 blocks` | `36 blocks` | `18 blocks` |
| Animation Tick Rate (Near / Mid / Far) | `60 / 30 / 15 Hz` | `60 / 20 / 5 Hz` | `30 / 10 / 0 Hz (static)` |
| Max Cubes per Cosmetic / Pet | `256 / 384` | `120 / 200` | `64 / 96` |
| Max Texture Resolution | `512×512` | `256×256` | `128×128` |
| Texture LRU Cache / Est. VRAM Cap | `192` textures (~`48 MB`) | `96` textures (~`16 MB`) | `48` textures (~`4 MB`) |
| Model Cache Cap | `128` models | `64` models | `32` models |
| Emote / Aura Particles | `100%` (e.g. `20` burst) | `50%` (`10` burst) | `20%` (`4` burst) or Off |
| Dynamic Cape Physics | Full spring chain | Simplified 2-segment sway | Vanilla-style flat sway |
| Emissive / Translucent Aura Layers | Enabled | Reduced (single layer) | Cutout-only (zero extra overdraw) |
| Customization Studio 3D Preview | Full 60 FPS animated | 30 FPS animated | Static pose / manual rotate |

---

## 6. Real-Device Verification Matrix (Pending Phase 8)
| Test Case | Device Class | Status |
| --- | --- | --- |
| Startup + RAM delta with 3D cosmetics loaded | Budget Android (4 GB, Mali GPU, GL4ES/ANGLE) | **NOT TESTED** |
| Startup + FPS delta in 8-player lobby | Mid-range Android (6–8 GB, Adreno, Turnip/Zink) | **NOT TESTED** |
| Touch-target usability in Studio & Friends screens | Phone 20:9 landscape (`guiScale` 2 & 3) | **NOT TESTED** |
| Wi-Fi → 4G/5G handoff recovery during emote/sync | Real Android device | **NOT TESTED** |
| Background/Resume OpenGL context recovery | Real Android device | **NOT TESTED** |
| PC Host ↔ Android Guest cosmetic/pet sync | Windows PC + Android | **NOT TESTED** |
