# Abyss Essentials — Phase 1 Development Roadmap

**Audit Date:** 2026-12-27  
**Status:** Proposed Roadmap — **Phase 1 awaits user approval. Do NOT start Phase 2 yet.**  
**Constraint:** Preserve all existing working features, keep all player-facing features 100% free, original Abyss branding only, no production deploys/migrations without approval.

---

## 1. Phase Sequence & Exit Gates

```mermaid
flowchart TD
    P1["Phase 1: Audit & Architecture (DONE — Awaiting Approval)"]
    P2["Phase 2: Security/Bug Fixes, Theme Engine & Performance Profiles"]
    P3["Phase 3: Pure-JVM Geo Engine, TextureVault & 3D Cosmetics"]
    P4["Phase 4: Reusable Animation Engine, Pets & Emotes"]
    P5["Phase 5: Customization Studio & Touch UI Upgrade"]
    P6["Phase 6: Multiplayer Visual Sync (abyss_sync_v1) + Relay/Backend Alignment"]
    P7["Phase 7: PC + Real Android Device QA, Soak Tests & Release Prep"]
    P1 --> P2 --> P3 --> P4 --> P5 --> P6 --> P7
```

---

## 2. Detailed Phase Breakdown

### Phase 2 — Hardening, Theme Engine & Performance Profiles *(No 3D/Networking Yet)*
- **Security & Bug Fixes (from Phase 1 audit):**
  - `SEC-01`: Enable `SSLParameters.setEndpointIdentificationAlgorithm("HTTPS")` in `RelayConnectionProvider.openTransport` + unit test.
  - `DB-01`: Fix recursive RLS policy in `20261227_phase34_parties_and_fks.sql` via `SECURITY DEFINER` helper `is_party_member(...)` (file update only — no prod migration).
  - `SEC-06`: Replace `REVOKED_MESSAGE_IDS.clear()` and unbounded `SEEN_MESSAGE_IDS` with bounded FIFO/LRU sets in `WorldInviteInbox.java`.
  - `GPU-01`: Dispose `ScreenshotTextureCache` in `ScreenshotManagerScreen.removed()`.
  - `PERF-01`: Cache `PortalSession` in memory (short TTL) so `AccountSwitcherScreen.render()` stops reading disk every frame.
  - `IMG-01`: Add pre-decode PNG IHDR dimension guard to `ScreenshotTextureCache` and `PlayerHeadRenderer`.
  - `DEAD-01`: Wire `PlainText.fromUntrusted` & control-code stripping across all UI screens and `NotificationService`.
  - `DEP-01`: Migrate `NotificationService` from deprecated `HudRenderCallback` to `HudLayerRegistrationCallback`.
  - `BLD-01`: Fix Gradle 10 deprecations in `mods/abyss-essentials/build.gradle` (`exceptionFormat = 'full'`, avoid `Task.project` at execution time).
  - `LIC-01`: Add GPLv3 `LICENSE` file.
  - `VER-01`: Align bundled `abyss-wardrobe` JAR versioning and add SHA-256 checksum pinning in `electron/main.cjs`.
- **New Core Modules:**
  - `config/PerformanceProfile.java` (`HIGH`, `BALANCED`, `LOW_END` budgets & auto-defaults).
  - `ui/theme/` (`AbyssTheme`, `ThemePalette`, `ThemeRegistry`, validated `ThemeJsonLoader` — Obsidian/Magma default + free preset themes).
  - `ui/widget/` (shared `AbyssPill`, `AbyssCard`, `AbyssScrollList`, touch-scaled hit targets).
- **Exit Gate:** `./gradlew build --no-daemon` green with zero deprecation warnings, new unit tests for `ThemeJsonLoader`, `PerformanceProfile`, `WorldInviteInbox` bounded sets, and TLS hostname param verification.

### Phase 3 — 3D Model Engine, `TextureVault` & In-Mod 3D Cosmetics
- **New Modules:**
  - `model/GeoModel.java`, `GeoModelParser.java` (Bedrock `1.12.0` `.geo.json`, strict size/depth/bone/cube/coord validation, baked cubes).
  - `model/ModelCache.java`, `GpuResourceRegistry.java`, `TextureVault.java` (absorbs `PlayerHeadRenderer`, fixes `GPU-02` broken LRU eviction & `hashCode()` ID collisions, adds SHA-256 pinning).
  - `cosmetics/CosmeticDefinition.java`, `CosmeticRegistry.java` (schema parity with `src/lib/localAbyssCatalog.js` — 72 free items).
  - `render/AttachmentAnchor.java`, `CosmeticRenderState.java`, `GeoMeshRenderer.java`, `CosmeticFeatureRenderer.java` (registered via `LivingEntityFeatureRendererRegistrationCallback` using MC `1.21.4` `EntityRenderState`).
  - `render/RenderBudgetTracker.java` (enforces active `PerformanceProfile` caps).
- **Exit Gate:** Wings, capes, halos, horns, masks, and back accessories render in-game client-side on MC `1.21.4` with zero leaks on disconnect/account switch and unit tests covering parser attack vectors.

### Phase 4 — Reusable Animation Engine, Pets & Emotes
- **New Modules:**
  - `animation/` (`AnimationClip`, `AnimationParser`, `AnimationChannel`, `AnimationStateMachine`, `BonePose` pooling, `AnimationController` — zero Molang/JS eval).
  - `pets/` (`PetDefinition`, `PetInstance`, `PetManager`, `PetRenderer` — shoulder & follower pets supporting `IDLE, WALK, RUN, FLY, SIT, SLEEP, DANCE` with distance throttling).
  - `emotes/` (`EmoteDefinition`, `EmoteManager`, `EmotePlayerBridge` — extracted from `CosmeticsManager.playEmote`; default vanilla fallback + optional `playerAnimator 2.0.5+1.21.4` bridge).
- **Exit Gate:** Flapping wings, rotating halos, animated pets, and smooth crossfaded emotes verified locally; pure-JVM tests for state machine transitions, keyframe interpolation, and parser limits.

### Phase 5 — Customization Studio & Touchscreen UI Migration
- Migrate `CosmeticsScreen`, `AbyssFriendsScreen`, `WorldHostingScreen`, `ScreenshotManagerScreen`, `AccountSwitcherScreen` incrementally onto `ui/theme/` + `ui/widget/`.
- Add `ui/studio/CustomizationStudioScreen.java` with interactive 3D `PreviewViewport3D` (rotate/zoom, animation state tester, preset loadouts, theme selector, performance profile selector).
- Add Android-friendly `Touch Friendly UI` mode (`>= 24–28` scaled hit targets, optional draggable quick-menu HUD button, responsive narrow-screen layouts).
- **Exit Gate:** Clean UI on both 16:9 desktop (`1280×720`) and compact mobile aspect ratios; zero `PortalSession.read()` disk I/O in any `render()` loop.

### Phase 6 — Multiplayer Visual Sync (`abyss_sync_v1`) & Hosting Verification
- Implement `sync/` (`VisualSyncProtocol`, `VisualSyncClient`, `RemotePlayerStateStore`, `VisibilityPolicy`) strictly per `PHASE_1_MULTIPLAYER_DESIGN.md`.
- Enforce rate limits, `1,024 B` frame cap, monotonic `seq`, `±30s` skew check, daily-salted `worldScopeHash`, catalog-ID-only payloads, bidirectional blocklist, and `ALL` / `FRIENDS_ONLY` / `SELF_ONLY` privacy controls.
- Build and execute the currently skipped Go relay integration test (`ConnectionManagerTest.javaHostAndMultipleGuestsForwardThroughGoRelayBinary`) alongside `relay-server` (`go test ./...`) and `backend-world-share` (`node --test`).
- **Exit Gate:** Two+ clients sync cosmetics, pets, emotes, and visibility in real time on both vanilla servers and Abyss-hosted worlds with zero custom server plugins; full unit + integration suites green.

### Phase 7 — PC & Real Android Device QA, Optimization & Release Prep
- Execute real-device Android tests across **Low-End**, **Mid-Range**, and **High-End** hardware with GL4ES / ANGLE / Zink / MobileGlues.
- Profile FPS, GC allocation rate, VRAM/RAM over 15-minute soak tests, and Wi-Fi ↔ 4G/5G reconnect behavior.
- Finalize documentation, verify GPL-3.0 compliance + zero secrets, and prepare release artifacts **only upon explicit user approval**.

---

## 3. Approval Checklist for Phase 2 Start
- [ ] Approve target architecture (keep pure-JVM internal Geo/Animation engine vs. external GeckoLib `4.8.5` dependency).
- [ ] Approve fixing `SEC-01`, `DB-01`, `SEC-06`, `GPU-01`, `GPU-02`, `PERF-01`, `IMG-01`, `DEAD-01`, `DEP-01`, `BLD-01`, `LIC-01`, `VER-01` first in Phase 2.
- [ ] Confirm optional `playerAnimator 2.0.5+1.21.4` stance (optional bridge vs. custom-only fallback).
- [ ] Confirm `abyss_sync_v1` backend hosting plan (side-channel WebSocket service alongside existing Portal/Relay).
