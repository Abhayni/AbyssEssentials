# Abyss Essentials — Phases 1 to 7 Complete Changes Report

**Date:** 2026-12-27  
**Repository:** `https://github.com/Abhayni/AbyssEssentials`  
**Branch:** `main`  
**Commit Range:** `6edff8b..de9ffc7`  
**Diff Summary:** **`102` files changed** (`74` Added, `28` Modified) — **`+9,753` insertions, `-916` deletions**  
**Target Platform:** Minecraft Fabric `1.21.4` | Java `21` | Windows PC + Android Java Launchers  

---

## 1. Executive Summary & Build/Test Progression

| Phase | Focus | Mod Tests (`./gradlew build --warning-mode=all`) | Other Suites / Notes |
| --- | --- | --- | --- |
| **Phase 1** | Complete Architecture Audit & 7 Design Reports | Baseline: `52` passed, `0` failed, `1` skipped | Refreshed all 7 `PHASE_1_*.md` reports |
| **Phase 2** | Security/Bug Hardening, Theme Engine & Performance Profiles | `63` passed, `0` failed, `1` skipped (`0` warnings) | Fixed `SEC-01`, `DB-01`, `SEC-06`, `GPU-01`, `GPU-02`, `PERF-01`, `IMG-01`, `DEAD-01`, `DEP-01`, `BLD-01`, `LIC-01` |
| **Phase 3** | Pure-JVM Geo Engine, `TextureVault` & In-Mod 3D Cosmetics | `74` passed, `0` failed, `1` skipped (`0` warnings) | 26 free cosmetics, 6 bundled `.geo.json` models |
| **Phase 4** | Reusable Animation Engine, Animated Pets & Emotes | `85` passed, `0` failed, `1` skipped (`0` warnings) | 10 free pets, 7 emotes, 2 bundled pet `.geo.json` models |
| **Phase 5** | Customization Studio & Theme/Touchscreen UI Migration | `92` passed, `0` failed, `1` skipped (`0` warnings) | Offline 3D Studio + 5 existing screens migrated |
| **Phase 6** | Multiplayer Visual Sync (`abyss_sync_v1`) & Live Relay Tests | **`103` passed, `0` failed, `0` skipped** (`0` warnings) | `relay-server`: **`6/6` passed**; `backend-world-share`: **`4/4` passed** (`0` skipped) |
| **Phase 7** | QA Checklist, JAR License Bundling, Secret Scan & Release Audit | **`103` passed, `0` failed, `0` skipped** (`0` warnings) | Bundled GPLv3 inside JAR (`441K`), clean secret/branding scan |

### Final Remapped Mod Artifact (Local Build)
- **File:** `mods/abyss-essentials/build/remapped/abyss-essentials-1.21.4-0.1.0.jar` *(gitignored)*
- **Size:** `441K`
- **SHA-256:** `678828f7dc044caf2efe98009bca02612f3fefbeb2a721961e48290642dc6b6f`
- **Bundled License:** `LICENSE_abyss-essentials-1.21.4` (`35,149 B`, GNU GPLv3)
- **External Mod Dependencies:** Zero (Fabric Loader + Fabric API only; zero GeckoLib/Molang/JS eval)

---

## 2. Phase-by-Phase Detailed Changes

### Phase 1 — Architecture Audit & Reports
- Refreshed all 7 architecture and audit documents against the actual codebase (`6edff8b`):
  - `PHASE_1_ARCHITECTURE_REPORT.md`
  - `PHASE_1_EXISTING_FEATURE_AUDIT.md`
  - `PHASE_1_RENDERING_RESEARCH.md`
  - `PHASE_1_MULTIPLAYER_DESIGN.md`
  - `PHASE_1_ANDROID_COMPATIBILITY.md`
  - `PHASE_1_SECURITY_AUDIT.md`
  - `PHASE_1_DEVELOPMENT_ROADMAP.md`

### Phase 2 — Security/Bug Hardening, Theme Engine & Performance Profiles
- **Security & Bug Fixes:**
  - `SEC-01`: Enabled `SSLParameters.setEndpointIdentificationAlgorithm("HTTPS")` in `RelayConnectionProvider.java` (+ test in `ConnectionManagerTest.java`).
  - `DB-01`: Fixed recursive RLS policy on `public.party_members` via `SECURITY DEFINER` helper `public.is_party_member(p_party_id, p_uid)` in `supabase/migrations/20261227_phase34_parties_and_fks.sql` *(file edited only — not migrated to DB)*.
  - `SEC-06`: Replaced `.clear()` with bounded FIFO `LinkedHashMap` sets (`MAX_REVOKED_IDS = 1024`, `MAX_SEEN_IDS = 2048`) in `WorldInviteInbox.java` (+ test).
  - `GPU-01`: Added `removed()` calling `textureCache.dispose(client)` in `ScreenshotManagerScreen.java`.
  - `GPU-02`: Fixed LRU eviction & GPU texture cleanup + SHA-256 short `Identifier` paths in `PlayerHeadRenderer.java`.
  - `PERF-01`: Added `2s` TTL in-memory cache + `invalidateCache()` in `PortalSession.java`.
  - `IMG-01`: Added `ScreenshotStore.readPngDimensionsFromBytes(...)` and pre-decode IHDR guards in `ScreenshotTextureCache.java` (`<= 8192`) and `PlayerHeadRenderer.java` (`<= 1024`).
  - `DEAD-01`: Added `PlainText.sanitize(String)` (strips `§` codes & control chars, trims) and wired it into `NotificationService`, `AbyssFriendsScreen`, `WorldHostingScreen`, `CosmeticsScreen`, `AccountSwitcherScreen`, `ScreenshotManagerScreen`, and `PlayerHeadRenderer`.
  - `DEP-01`: Migrated `NotificationService.java` from deprecated `HudRenderCallback` to `HudLayerRegistrationCallback` + `IdentifiedLayer`.
  - `BLD-01`: Fixed Gradle 10 deprecations in `mods/abyss-essentials/build.gradle`.
  - `LIC-01`: Added GNU GPLv3 `LICENSE` to repo root and `mods/abyss-essentials/LICENSE`.
- **New Core Modules:**
  - `config/PerformanceProfile.java` (`HIGH`, `BALANCED`, `LOW_END`; Android default `BALANCED`) + backward-compatible fields in `EssentialsConfig.java` (`themeId`, `performanceProfile`, `touchFriendlyUi`, `visualVisibility`, `showOtherPets`, `showOtherParticles`).
  - `ui/theme/`: `ThemePalette.java`, `AbyssTheme.java`, `ThemeRegistry.java` (6 free built-in WCAG `>= 4.5:1` themes), `ThemeJsonLoader.java` (`<= 32 KB`, hex regex, unknown-key rejection, contrast warnings).
  - `ui/widget/`: `AbyssUiHelper.java`, `AbyssButton.java` (touch-friendly `minTapHeight()`).
- **Tests Added:** `PerformanceProfileTest.java`, `ThemeJsonLoaderTest.java`, `PlainTextTest.java` (+ new assertions in `ConnectionManagerTest`, `WorldInviteInboxTest`, `ScreenshotStoreTest`).

### Phase 3 — Pure-JVM Geo Engine, `TextureVault` & In-Mod 3D Cosmetics
- **Model & Texture Engine (`model/`):**
  - `GeoModel.java`, `GeoModelParser.java` (Bedrock `1.12+`/`1.16+`/`1.21+`, box & per-face UV, `<= 256 KB`, depth `<= 12`, acyclic hierarchy `<= 8`, zero Molang/JS).
  - `ModelCache.java` (LRU), `GpuResourceRegistry.java` (scoped cleanup).
  - `TextureVault.java` (HTTPS allowlist, `Redirect.NEVER`, `512 KB`, SHA-256 pinning, IHDR guard, GPU LRU, offline 64×64 procedural textures).
- **Cosmetics (`cosmetics/`) & Rendering (`render/`):**
  - `CosmeticDefinition.java`, `CosmeticRegistry.java` (26 free built-in items aligned with `localAbyssCatalog.js` + slot fallbacks).
  - Updated `CosmeticsManager.java` (`256 KB` manifest cap, syncs `CosmeticRenderState`, scales emote particles by `PerformanceProfile`).
  - `AttachmentAnchor.java`, `RenderBudgetTracker.java`, `CosmeticRenderState.java` (MC `1.21.4` `EntityRenderState`-safe), `GeoMeshRenderer.java`, `CosmeticFeatureRenderer.java`.
- **Bundled Assets (`assets/abyss_essentials/models/cosmetics/`):**
  - `wings.geo.json`, `halo.geo.json`, `horns.geo.json`, `crown.geo.json`, `mask.geo.json`, `back_pack.geo.json`.
- **Tests Added:** `GeoModelParserTest.java`, `ModelCacheTest.java`, `TextureVaultTest.java`, `CosmeticRegistryTest.java`.

### Phase 4 — Reusable Animation Engine, Animated Pets & Emotes
- **Animation Engine (`animation/`):**
  - `AnimationState.java`, `Easing.java`, `BonePose.java`, `AnimationChannel.java`, `AnimationClip.java`, `AnimationParser.java` (`<= 128 KB`, depth `<= 12`, pure numeric, zero Molang/JS), `AnimationStateMachine.java`, `AnimationController.java`, `BuiltinAnimations.java`.
  - Upgraded `CosmeticFeatureRenderer.java` to animate wings/halo through `AnimationController`.
- **Pets (`pets/`):**
  - `PetDefinition.java`, `PetRegistry.java` (10 free pets), `PetInstance.java` (smooth follow, scale `[0.5..1.5]`, `15 Hz` distance throttling), `PetManager.java` (prioritizes local pet, profile cap), `PetRenderer.java` (`ShoulderFeature` + `WorldRenderEvents.AFTER_ENTITIES`).
  - Bundled Assets: `pet_winged.geo.json`, `pet_spirit.geo.json`.
- **Emotes (`emotes/`):**
  - `EmoteDefinition.java`, `EmoteRegistry.java` (6 original + looping `emote_abyss_dance`), `EmotePlayerBridge.java` (`VanillaFallbackBridge`), `EmoteManager.java` (`1.5s` cooldown, cancel on hurt/move, deterministic elapsed phase).
- **Tests Added:** `AnimationEngineTest.java`, `AnimationParserTest.java`, `PetSystemTest.java`, `EmoteManagerTest.java`.

### Phase 5 — Customization Studio & Theme/Touchscreen UI Migration
- **New Studio (`ui/studio/`):**
  - `StudioLoadoutStore.java` (max 12 loadouts, `64 KB` read cap, catalog-ID-only filtering, sanitized names).
  - `PreviewViewportState.java` (orbit yaw/pitch/zoom clamping, anim state cycling, `PerformanceProfile.studioFpsCap` throttling).
  - `PreviewViewport3D.java` (scissor-clipped live 3D model preview via `GeoMeshRenderer`).
  - `CustomizationStudioScreen.java` (offline-ready, responsive side-by-side/stacked, touch-friendly, 5 tabs: `3D Gear`, `Pets`, `Themes`, `Perf`, `Loadouts`).
- **Existing Screen Migration:**
  - `AbyssEssentialsClient.java`: pause-menu `Friends` / `World` / `Studio` buttons; signed-out fallback to Studio.
  - `CosmeticsScreen.java`: migrated to `ThemePalette` + `AbyssUiHelper`, updated status strip, added top-right `Studio` quick-jump pill.
  - `AbyssFriendsScreen.java`, `WorldHostingScreen.java`, `ScreenshotManagerScreen.java`, `AccountSwitcherScreen.java`: migrated panel/card/row/pill colors to `ThemePalette` + `AbyssUiHelper`.
- **Tests Added:** `StudioLoadoutStoreTest.java`, `PreviewViewportStateTest.java`.

### Phase 6 — Multiplayer Visual Sync (`abyss_sync_v1`) & Live Relay Integration
- **New `sync/` package:**
  - `VisibilityPolicy.java` (`ALL`, `FRIENDS_ONLY`, `SELF_ONLY` + bidirectional blocklist).
  - `VisualSyncProtocol.java` (`1,024 B` frame cap, version `1`, `±30s` clock skew, daily-salted 16-hex SHA-256 `worldScopeHash`, catalog-ID-only payloads, max `12` slots, max `32` peers/request, nickname `<= 24`, pet scale `[0.5..1.5]`, anim speed `[0.5..2.0]`).
  - `SyncRateLimiter.java` (bounded token-bucket rate limiter matching spec).
  - `RemotePlayerStateStore.java` (monotonic `seq` replay protection, `120s` TTL, `64`-peer cap prioritizing friends, blocklist enforcement, `applyToRenderState(...)` push to `CosmeticRenderState`/`PetManager`/`EmoteManager`).
  - `VisualSyncClient.java` (Java 21 `WebSocket`, strict `wss://` TLS, loopback `ws://` test-only mode, `welcome` server clock offset, jittered backoff `2s–30s`, network-switch reconnect via `ConnectionHealthMonitor`, auto-stop on `AUTH_EXPIRED`/`VERSION_MISMATCH`, silent offline fallback).
- **Wiring:**
  - `EssentialsConfig.java`: added `syncEndpoint = ""` (blank = offline local-only mode).
  - `CosmeticsManager.java`: publishes local state on save and sends `emote_start` on emote play.
  - `CustomizationStudioScreen.java`: sends `visibility` update when cycling `visualVisibility`.
  - `AbyssEssentialsClient.java`: cleans up sync on `DISCONNECT`/`CLIENT_STOPPING` and applies remote states at `~4 Hz` on client tick.
- **Tests Added & Unlocked:** `VisualSyncProtocolTest.java`, `RemotePlayerStateStoreTest.java`, `VisualSyncClientTest.java`; built `/tmp/abyss-relay` (outside repo) to execute and pass both previously skipped live Go relay tests (`ConnectionManagerTest` and `backend-world-share/world_share.test.mjs`).

### Phase 7 — QA Checklist, License Bundling & Release Readiness Audit
- Updated `mods/abyss-essentials/build.gradle` to bundle `LICENSE` inside the distributed JAR as `LICENSE_abyss-essentials-1.21.4`.
- Verified secret scan (0 hardcoded secrets), branding scan (0 proprietary Essential Mod imports), and `PortalSession.read()` caching.
- Created `PHASE_7_QA_CHECKLIST.md` and `PHASE_7_RELEASE_READINESS.md`.

---

## 3. Complete File-by-File Diff Table (All `102` Files)

| Status | `+Lines` | `-Lines` | File Path |
| --- | ---: | ---: | --- |
| Added | 674 | 0 | `LICENSE` |
| Modified | 52 | 62 | `PHASE_1_ANDROID_COMPATIBILITY.md` |
| Modified | 161 | 138 | `PHASE_1_ARCHITECTURE_REPORT.md` |
| Modified | 70 | 83 | `PHASE_1_DEVELOPMENT_ROADMAP.md` |
| Modified | 62 | 71 | `PHASE_1_EXISTING_FEATURE_AUDIT.md` |
| Modified | 106 | 124 | `PHASE_1_MULTIPLAYER_DESIGN.md` |
| Modified | 85 | 102 | `PHASE_1_RENDERING_RESEARCH.md` |
| Modified | 36 | 37 | `PHASE_1_SECURITY_AUDIT.md` |
| Added | 67 | 0 | `PHASE_7_QA_CHECKLIST.md` |
| Added | 67 | 0 | `PHASE_7_RELEASE_READINESS.md` |
| Added | 674 | 0 | `mods/abyss-essentials/LICENSE` |
| Modified | 12 | 4 | `mods/abyss-essentials/build.gradle` |
| Modified | 69 | 8 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/AbyssEssentialsClient.java` |
| Added | 49 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/animation/AnimationChannel.java` |
| Added | 35 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/animation/AnimationClip.java` |
| Added | 114 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/animation/AnimationController.java` |
| Added | 255 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/animation/AnimationParser.java` |
| Added | 26 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/animation/AnimationState.java` |
| Added | 88 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/animation/AnimationStateMachine.java` |
| Added | 69 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/animation/BonePose.java` |
| Added | 221 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/animation/BuiltinAnimations.java` |
| Added | 64 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/animation/Easing.java` |
| Modified | 20 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/auth/PortalSession.java` |
| Modified | 7 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/config/EssentialsConfig.java` |
| Added | 166 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/config/PerformanceProfile.java` |
| Modified | 11 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/connection/RelayConnectionProvider.java` |
| Added | 29 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/cosmetics/CosmeticDefinition.java` |
| Added | 90 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/cosmetics/CosmeticRegistry.java` |
| Modified | 22 | 2 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/cosmetics/CosmeticsManager.java` |
| Added | 17 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/emotes/EmoteDefinition.java` |
| Added | 86 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/emotes/EmoteManager.java` |
| Added | 32 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/emotes/EmotePlayerBridge.java` |
| Added | 48 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/emotes/EmoteRegistry.java` |
| Added | 56 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/model/GeoModel.java` |
| Added | 409 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/model/GeoModelParser.java` |
| Added | 84 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/model/GpuResourceRegistry.java` |
| Added | 88 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/model/ModelCache.java` |
| Added | 249 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/model/TextureVault.java` |
| Modified | 13 | 5 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/notify/NotificationService.java` |
| Added | 26 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/pets/PetDefinition.java` |
| Added | 105 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/pets/PetInstance.java` |
| Added | 102 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/pets/PetManager.java` |
| Added | 61 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/pets/PetRegistry.java` |
| Added | 166 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/pets/PetRenderer.java` |
| Added | 61 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/render/AttachmentAnchor.java` |
| Added | 132 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/render/CosmeticFeatureRenderer.java` |
| Added | 64 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/render/CosmeticRenderState.java` |
| Added | 109 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/render/GeoMeshRenderer.java` |
| Added | 54 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/render/RenderBudgetTracker.java` |
| Modified | 14 | 6 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/screenshots/ScreenshotStore.java` |
| Modified | 6 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/screenshots/ScreenshotTextureCache.java` |
| Added | 248 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/sync/RemotePlayerStateStore.java` |
| Added | 78 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/sync/SyncRateLimiter.java` |
| Added | 72 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/sync/VisibilityPolicy.java` |
| Added | 394 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/sync/VisualSyncClient.java` |
| Added | 475 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/sync/VisualSyncProtocol.java` |
| Modified | 56 | 52 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/ui/AbyssFriendsScreen.java` |
| Modified | 33 | 35 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/ui/AccountSwitcherScreen.java` |
| Modified | 53 | 46 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/ui/CosmeticsScreen.java` |
| Modified | 23 | 1 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/ui/PlainText.java` |
| Modified | 51 | 17 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/ui/PlayerHeadRenderer.java` |
| Modified | 57 | 52 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/ui/ScreenshotManagerScreen.java` |
| Modified | 57 | 57 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/ui/WorldHostingScreen.java` |
| Added | 554 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/ui/studio/CustomizationStudioScreen.java` |
| Added | 145 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/ui/studio/PreviewViewport3D.java` |
| Added | 85 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/ui/studio/PreviewViewportState.java` |
| Added | 134 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/ui/studio/StudioLoadoutStore.java` |
| Added | 10 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/ui/theme/AbyssTheme.java` |
| Added | 139 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/ui/theme/ThemeJsonLoader.java` |
| Added | 48 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/ui/theme/ThemePalette.java` |
| Added | 131 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/ui/theme/ThemeRegistry.java` |
| Added | 50 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/ui/widget/AbyssButton.java` |
| Added | 68 | 0 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/ui/widget/AbyssUiHelper.java` |
| Modified | 16 | 4 | `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/world/WorldInviteInbox.java` |
| Added | 24 | 0 | `mods/abyss-essentials/src/main/resources/assets/abyss_essentials/models/cosmetics/back_pack.geo.json` |
| Added | 28 | 0 | `mods/abyss-essentials/src/main/resources/assets/abyss_essentials/models/cosmetics/crown.geo.json` |
| Added | 26 | 0 | `mods/abyss-essentials/src/main/resources/assets/abyss_essentials/models/cosmetics/halo.geo.json` |
| Added | 34 | 0 | `mods/abyss-essentials/src/main/resources/assets/abyss_essentials/models/cosmetics/horns.geo.json` |
| Added | 23 | 0 | `mods/abyss-essentials/src/main/resources/assets/abyss_essentials/models/cosmetics/mask.geo.json` |
| Added | 47 | 0 | `mods/abyss-essentials/src/main/resources/assets/abyss_essentials/models/cosmetics/pet_spirit.geo.json` |
| Added | 39 | 0 | `mods/abyss-essentials/src/main/resources/assets/abyss_essentials/models/cosmetics/pet_winged.geo.json` |
| Added | 58 | 0 | `mods/abyss-essentials/src/main/resources/assets/abyss_essentials/models/cosmetics/wings.geo.json` |
| Added | 75 | 0 | `mods/abyss-essentials/src/test/java/com/abysslauncher/essentials/animation/AnimationEngineTest.java` |
| Added | 67 | 0 | `mods/abyss-essentials/src/test/java/com/abysslauncher/essentials/animation/AnimationParserTest.java` |
| Added | 41 | 0 | `mods/abyss-essentials/src/test/java/com/abysslauncher/essentials/config/PerformanceProfileTest.java` |
| Modified | 9 | 0 | `mods/abyss-essentials/src/test/java/com/abysslauncher/essentials/connection/ConnectionManagerTest.java` |
| Added | 54 | 0 | `mods/abyss-essentials/src/test/java/com/abysslauncher/essentials/cosmetics/CosmeticRegistryTest.java` |
| Added | 45 | 0 | `mods/abyss-essentials/src/test/java/com/abysslauncher/essentials/emotes/EmoteManagerTest.java` |
| Added | 130 | 0 | `mods/abyss-essentials/src/test/java/com/abysslauncher/essentials/model/GeoModelParserTest.java` |
| Added | 28 | 0 | `mods/abyss-essentials/src/test/java/com/abysslauncher/essentials/model/ModelCacheTest.java` |
| Added | 33 | 0 | `mods/abyss-essentials/src/test/java/com/abysslauncher/essentials/model/TextureVaultTest.java` |
| Added | 64 | 0 | `mods/abyss-essentials/src/test/java/com/abysslauncher/essentials/pets/PetSystemTest.java` |
| Modified | 17 | 0 | `mods/abyss-essentials/src/test/java/com/abysslauncher/essentials/screenshots/ScreenshotStoreTest.java` |
| Added | 107 | 0 | `mods/abyss-essentials/src/test/java/com/abysslauncher/essentials/sync/RemotePlayerStateStoreTest.java` |
| Added | 46 | 0 | `mods/abyss-essentials/src/test/java/com/abysslauncher/essentials/sync/VisualSyncClientTest.java` |
| Added | 103 | 0 | `mods/abyss-essentials/src/test/java/com/abysslauncher/essentials/sync/VisualSyncProtocolTest.java` |
| Added | 16 | 0 | `mods/abyss-essentials/src/test/java/com/abysslauncher/essentials/ui/PlainTextTest.java` |
| Added | 78 | 0 | `mods/abyss-essentials/src/test/java/com/abysslauncher/essentials/ui/studio/PreviewViewportStateTest.java` |
| Added | 79 | 0 | `mods/abyss-essentials/src/test/java/com/abysslauncher/essentials/ui/studio/StudioLoadoutStoreTest.java` |
| Added | 80 | 0 | `mods/abyss-essentials/src/test/java/com/abysslauncher/essentials/ui/theme/ThemeJsonLoaderTest.java` |
| Modified | 21 | 0 | `mods/abyss-essentials/src/test/java/com/abysslauncher/essentials/world/WorldInviteInboxTest.java` |
| Modified | 21 | 10 | `supabase/migrations/20261227_phase34_parties_and_fks.sql` |

---

## 4. Open / Pending Items (Not Claimed Done)

- **Real-device QA pending:** Windows PC (`1280×720` / `1920×1080`) and Android Java launcher testing (GL4ES/ANGLE/Zink/MobileGlues + 15-min soak) — see `PHASE_7_QA_CHECKLIST.md`.
- **`VER-01` deferred:** `electron/main.cjs` external `abyss-wardrobe` download hash pinning left unchanged until official release SHA-256 hashes exist.
- **Production deployments not run:** Go `relay-server`, `backend-world-share`, Supabase SQL migration (`20261227_phase34_parties_and_fks.sql`), and optional `wss://` `abyss_sync_v1` WebSocket side-channel service.
