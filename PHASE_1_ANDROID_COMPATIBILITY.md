# Abyss Essentials — Phase 1 Android Compatibility Audit

**Audit Date:** 2026-12-27  
**Target Environments:** Android Java launchers (e.g., PojavLauncher / Zalith / compatible Java 21 ARM64 runtimes) + Windows PC  
**Testing Disclaimer:** **No real Android device testing has been performed in this audit.** All findings below are based on static source inspection and mobile OpenGL/JVM engineering constraints. Do not claim real-device compatibility until tested on physical low-end, mid-range, and flagship Android hardware.

---

## 1. Current Android Readiness Audit (Source-Verified)

| Area | Current Code | Status & Risk |
| --- | --- | --- |
| **Platform Detection** | `connection/PlatformSupport.java` checks `ANDROID_ROOT`, `ANDROID_DATA`, `java.vm.name` (`dalvik`/`art`), `java.vendor`, `java.specification.vendor`. | **Good.** Exposes `supportsBackgroundHosting()` = `false` on Android and honest foreground battery/OS caveat text. |
| **AWT / Swing Avoidance** | Pure-JVM stores (`AccountStore`, `ScreenshotStore`, `AddressValidator`, `WorldInviteInbox`) use zero `java.awt` / `javax.swing` classes. | **Good.** Safe on headless/Android Java runtimes. |
| **Virtual Threads** | `ui/PlayerHeadRenderer.java:124` calls `Thread.ofVirtual().name("abyss-head-loader").start(...)`. | **Medium Risk (Untested):** Desktop OpenJDK 21 supports virtual threads natively, but custom Android OpenJDK/ART ports or constrained native thread stacks require real-device verification. Provide a bounded daemon `ExecutorService` fallback if needed. |
| **OpenGL / Shader Compatibility** | Current mod uses only `DrawContext.fill`, `drawTextWithShadow`, `drawTexture(RenderLayer::getGuiTextured, ...)`, and vanilla `ParticleTypes`. | **Good Baseline.** Zero custom GLSL shaders today. Future 3D cosmetics **must** stick to standard `RenderLayer.getEntityCutoutNoCull` / `getEntityTranslucent` / `getEyes` — avoid custom geometry shaders, compute shaders, or OpenGL 4.x features that break under GL4ES / ANGLE / Zink / MobileGlues. |
| **Texture Memory & GPU Leaks** | `PlayerHeadRenderer.java:292-302` never evicts loaded GPU textures (`GPU-02`); `ScreenshotManagerScreen.java:118` leaks textures when closed via screen replacement (`GPU-01`). | **High Impact on Android!** Shared VRAM/RAM on 3–4 GB Android phones will OOM far faster than on desktop PCs. Fix both bugs before adding 3D cosmetic textures. |
| **Per-Frame Disk I/O** | `AccountSwitcherScreen.java:101` calls `PortalSession.read()` inside `render()`. | **Medium Impact on Android:** Flash storage I/O stalls on mobile cause noticeable UI frame drops (jank). Cache `PortalSession` in memory. |
| **PNG Decoding** | `ScreenshotTextureCache.java:173` & `PlayerHeadRenderer.java:173` decode full PNGs via `NativeImage.read` without pre-checking IHDR dimensions. | **Medium Impact:** Decoding a large `4K` screenshot temporarily allocates ~32 MB off-heap (`stb_image`) on Android. Pre-check IHDR + downsample early. |
| **Touchscreen UI & Keybinds** | `AbyssEssentialsClient` registers 11 keyboard binds (`O, I, J, U, H, Y, G, B, K, [, ]`). UI pills are `16px–18px` tall (`WorldHostingScreen`, `CosmeticsScreen`, `ScreenshotManagerScreen`), tightly packed using fixed `width/2 ± 190` pixel math. | **Poor Touch Ergonomics:** Small 16px GUI pills are hard to tap on phone screens, `hover`-only affordances don't work on touch, and 11 keybinds require custom launcher overlay buttons. Need responsive scaling + minimum touch target mode + compact on-screen Abyss quick button. |
| **Background Hosting & Network Handoff** | `ConnectionHealthMonitor` polls network interface signatures every `15s` and triggers recovery on Wi-Fi ↔ 4G/5G switches. | **Partial:** Android Doze / aggressive OEM killers suspend background sockets when app leaves foreground. Hosting works best foreground-only (already disclosed in UI). |
| **Native File Picker / Open Folder** | `ScreenshotManagerScreen` uses `Util.getOperatingSystem().open(...)`. | **Medium Risk (Untested):** On Android Java launchers, `open(path)` may be a no-op or fail depending on launcher Intent bridge. Handle gracefully with a non-crash status message. |

---

## 2. Mobile Hardware Constraints to Design For

| Constraint | Typical Low-End Android Device | Typical Mid-Range Android Device | Design Rule |
| --- | --- | --- | --- |
| **Total RAM / MC Heap** | 3–4 GB total / `1.0–1.5 GB` JVM heap | 6–8 GB total / `2.0–3.0 GB` JVM heap | Cap `ModelCache` + `TextureVault` total VRAM/RAM footprint strictly; zero unbounded caches. |
| **GPU Backend** | Adreno 610 / Mali-G52 via GL4ES (OpenGL ES 2/3 → GL 2.1/3.x subset) | Adreno 642L–7xx / Mali-G68+ via Zink/ANGLE/MobileGlues | Use vanilla `VertexConsumer` + standard `RenderLayer`s only. No custom GLSL shaders on Low-End/Balanced. |
| **Draw Calls & Overdraw** | Sensitive to translucent wing/aura layering & high particle counts | Moderate tolerance | Batch cubes per bone; skip translucent aura layers on Low-End; distance-cull aggressively. |
| **CPU & Thermal Throttling** | Weak single-core perf; throttles after 5–10 min | Sustained moderate single-core | Pre-bake static cubes, pool `BonePose[]` (no per-frame GC allocation), throttle distant animation evaluation. |
| **Battery & Cellular Data** | High drain from polling/large textures | Sensitive to constant sync | `abyss_sync_v1` targets `< 0.5 KB/s` idle; cap texture downloads at `<= 512 KB` and cache on disk with SHA-256. |

---

## 3. Performance Profiles Specification

Add `config/PerformanceProfile.java` (auto-defaults to `LOW_END` or `BALANCED` on `Platform.ANDROID_JAVA` and `HIGH` on Desktop, always user-overridable):

| Budget / Feature | **High Quality** (PC Desktop) | **Balanced** (Mid-Range PC / Android) | **Low-End** (Budget Android / Integrated GPU) |
| --- | --- | --- | --- |
| **Max Bones per Model** | `48` | `24` | `12` |
| **Max Cubes per Model** | `256` | `128` | `64` |
| **Max Cosmetic Texture Size** | `512×512` (hard cap `1024×1024` atlas) | `256×256` | `128×128` (nearest-neighbor downscale) |
| **Cached Models (`ModelCache`)** | `64` | `32` | `16` |
| **Cached Dynamic Textures (`TextureVault` GPU LRU)** | `128` (~16–32 MB cap) | `64` (~8–16 MB cap) | `32` (~4 MB cap) |
| **Screenshot Thumb Cache** | `48` (`240×135`) | `24` (`160×90`) | `12` (`120×68`) |
| **Max Simultaneous Visible Pets** | `16` | `6` | `1` (self only; disable other players' pets) |
| **Cosmetic Render Distance** | `48` blocks | `28` blocks | `14` blocks |
| **Animation Update Rate** | Full FPS (`<= 16b`), 15 Hz (`16–48b`) | Full FPS (`<= 10b`), 15 Hz (`10–28b`) | `20 Hz` (`<= 8b`), static pose (`8–14b`) |
| **Emote / Aura Particles** | `100%` (up to `32`/burst) | `50%` (up to `12`/burst) | `0–25%` (up to `4`/burst, optional OFF) |
| **Emissive Glow Pass (`RenderLayer.getEyes`)** | Enabled | Enabled (self + friends) | **Disabled** (single opaque/cutout pass) |
| **Translucent Aura Layers** | Enabled | Reduced alpha layers | **Disabled** |
| **Screenshot Preview Max Res** | `1280×720` | `854×480` | `640×360` |
| **3D Studio Live Preview** | Full 60 FPS spin + pet + particles | 30 FPS capped | Static/tap-to-rotate, no particles |

---

## 4. Touchscreen UI Guidelines for Future UI Engine
- **Auto-Detect Touch Layout Mode:** Offer explicit `Touch Friendly UI` toggle (auto-suggested on `ANDROID_JAVA`).
- **Minimum Hit Target:** Scale interactive pills/buttons to `>= 24–28` Minecraft GUI scaled units (equivalent to ~44–48 dp on typical mobile GUI scales) in touch mode.
- **No Hover-Only Info:** Always surface status/confirmations visibly on tap, never solely in tooltips.
- **Single Compact Launcher Button:** Provide an optional draggable HUD quick-menu button so Android users don't need 11 mapped keybinds.
- **Responsive Panel Width:** Replace hardcoded `width/2 ± 190` pixel widths with `Math.min(maxW, width - padding)` and clean vertical scrolling when height `< 280` scaled units.

---

## 5. Required Real-Device Verification Matrix (Pending Future Phase)
Before claiming Android compatibility, execute smoke + 15-minute thermal/RAM soak tests on:
1. **Low-End Tier:** 3–4 GB RAM, Adreno 610 / Mali-G52, GL4ES renderer.
2. **Mid-Range Tier:** 6–8 GB RAM, Snapdragon 7xx / Dimensity, Zink or ANGLE renderer.
3. **High-End Tier:** 8–12+ GB RAM, Snapdragon 8xx, MobileGlues / Vulkan-Zink renderer.
4. **Checklist:** Launch + mod init (no `Thread.ofVirtual` crash), 3D wing/hat/pet render without black textures/Z-fighting, emote playback, Wi-Fi ↔ 4G reconnect, screenshot manager open/close memory check, touch controls usability.
