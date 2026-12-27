# Abyss Essentials — Phase 1 Development Roadmap

**Audit Date:** 2026-12-27  
**Current Gate:** **Phase 1 Complete — Awaiting User Review & Approval**  
**Rule:** Do **NOT** start Phase 2 until Phase 1 is explicitly approved. No production deployments, DB migrations, or Git pushes without approval. Every player-facing feature stays **100% FREE** forever with original Abyss branding.

---

## 1. Visual Roadmap

```mermaid
flowchart LR
    P1["Phase 1: Audit & Architecture<br/>(COMPLETE — Awaiting Approval)"]
    P2["Phase 2: Theme Engine &<br/>Touch-Safe UI Primitives"]
    P3["Phase 3: 3D Model Renderer &<br/>3D Cosmetics (Blockbench)"]
    P4["Phase 4: Animated Pets &<br/>Pet Animation Engine"]
    P5["Phase 5: Player Emotes &<br/>Unified Animation Engine"]
    P6["Phase 6: Customization Studio<br/>(Live 3D Preview)"]
    P7["Phase 7: Multiplayer Visual Sync<br/>(abyss_sync_v1)"]
    P8["Phase 8: Optimization, Security QA &<br/>Real-Device PC/Android Tests"]

    P1 --> P2 --> P3 --> P4 --> P5 --> P6 --> P7 --> P8
```

*(Parallel operational track, separate approval gate: Deploy `relay-server/` + `backend-world-share/` + apply `supabase/migrations/` to move live World Hosting from `LOCAL ONLY` to `GLOBAL WITH RELAY`.)*

---

## 2. Phase-by-Phase Plan & Approval Gates

### Phase 2 — Theme Engine, UI Primitives & Hygiene Fixes
- **Deliverables:**
  - Create `theme/` package (`AbyssTheme`, `ThemeRegistry`, `UiPrimitives`, `ResponsiveLayout`, `TouchHelper`).
  - Built-in free themes: Obsidian Magma (default), Void Cyan, Midnight Slate, Crisp Light, High Contrast, plus validated JSON custom theme import (`≤32 KB`).
  - Migrate **282 hardcoded `0xAARRGGBB` literals** across `AbyssFriendsScreen`, `WorldHostingScreen`, `CosmeticsScreen`, `ScreenshotManagerScreen`, `AccountSwitcherScreen`, and `NotificationService`.
  - Clean up Phase 1 hygiene warnings: `HudRenderCallback` → `HudLayerRegistrationCallback`, `build.gradle:31` `exceptionFormat = 'full'`, add root GPL-3.0 `LICENSE` (if approved), resolve `AbyssWardrobeMod` JAR version comment/pinning strategy.
- **Exit Criteria:** All existing screens render cleanly with switchable themes, `22–26 px` touch-safe targets on narrow widths, zero Gradle deprecation warnings, JUnit tests for theme parsing & layout math PASS.
- **Estimated Risk:** Low.

### Phase 3 — Lightweight 3D Model Renderer & 3D Cosmetics
- **Deliverables:**
  - Create `render/` package (`BlockbenchGeoParser`, `ModelCache`, `TextureVault`, `PlayerCosmeticFeatureRenderer`).
  - Register via Fabric 1.21.4 `LivingEntityFeatureRendererRegistrationCallback` using verified `PlayerEntityRenderState` fields (zero heavy player renderer redirects).
  - Resolve `AbyssWardrobeMod` coexistence (`WardrobeBridge` / slot deduplication guard).
  - Ship starter set of **original Abyss-branded** free Blockbench `.geo.json` cosmetics (cape, wings, crown/hat, backpack, halo, tail) with PNG IHDR + byte-size + SHA-256 guards.
  - Add `256 KB` cap when reading local `cosmetics_manifest.json`.
- **Exit Criteria:** Cosmetics render on local player (Slim & Wide models), proper disposal on world leave/reload, parser fuzz tests (malformed JSON, oversized cubes, NaN coords, bad PNG) PASS.
- **Estimated Risk:** Medium (1.21.4 `RenderState` + Sodium/Iris compatibility verification).

### Phase 4 — Animated Pets & Pet Animation Engine
- **Deliverables:**
  - Create `animation/` core (`AnimationClip`, `BoneTrack`, `Keyframe`, `BonePose`, `AnimationStateMachine`: `IDLE`, `WALKING`, `RUNNING`, `FLYING`, `SITTING`, `SLEEPING`, `DANCING`).
  - Create `pets/` package (`PetDefinition`, `PetRegistry`, `PetStateStore`, `PetFollowController`, `PetFeatureRenderer`).
  - Ship 3–4 original free Abyss companion pets (e.g., floating ember sprite, mini void dragon, sakura fox, cyber cube) rendered client-side with smooth spring follow/shoulder perch (zero server entity desync!).
- **Exit Criteria:** Smooth state transitions & blending, `90s` idle → `SLEEPING`, zero per-frame heap allocation hot spots, pure-JVM kinematics + state-machine JUnit tests PASS.
- **Estimated Risk:** Medium.

### Phase 5 — Player Emotes & Optional `PlayerAnimator` Bridge
- **Deliverables:**
  - Upgrade `CosmeticsManager.playEmote` to use the unified `AnimationStateMachine` + `EmoteController` + radial `EmoteWheelScreen` (`B` quick wheel).
  - Add **optional** soft dependency bridge for `PlayerAnimator 2.0.5+1.21.4` (`suggests` only, never hard-required) with clean fallback to Abyss built-in particle + arm/tilt emotes when absent.
  - Automatic emote cancellation on movement/damage/water.
- **Exit Criteria:** Works cleanly **both** with and without `PlayerAnimator` installed; zero armor-layer conflict crashes; emote wheel usable with mouse & touch.
- **Estimated Risk:** Medium (soft-dep classloading isolation + armor conflict guard).

### Phase 6 — Customization Studio UI
- **Deliverables:**
  - Evolve `CosmeticsScreen` (`G`) into full **Customization Studio** with tabs: **Cosmetics**, **Pets**, **Emotes**, **Themes**, **Presets**, **Performance**.
  - Interactive live 3D player preview (mouse/touch drag orbit, zoom clamp, lighting toggle, animation state preview buttons).
  - Local loadout presets (`Save / Load / Rename / Delete`, pure-JVM tested).
- **Exit Criteria:** All tabs responsive on desktop & phone aspect ratios; zero AWT/Swing usage; real-time preview matches in-world rendering.
- **Estimated Risk:** Low–Medium.

### Phase 7 — Secure Multiplayer Visual Synchronization (`abyss_sync_v1`)
- **Deliverables:**
  - Create `sync/` package (`SyncPacketCodec`, `SyncRateLimiter`, `VisibilityPolicy`, `VisualSyncClient`).
  - Implement server-side visual-sync WebSocket room handler (separate from Supabase REST!) + optional Fabric custom payload for offline LAN/Abyss-hosted worlds.
  - Enforce all §2.4 security rules from `PHASE_1_MULTIPLAYER_DESIGN.md` (token-bound UUID, catalog-only IDs, `1,024 B` cap, replay `seq`, token-bucket limits, `EVERYONE`/`FRIENDS`/`PARTY`/`SELF_ONLY`, `user_blocks`).
- **Exit Criteria:** Codec fuzzing + rate-limit + auth-spoof tests PASS; two real modded clients see each other's cosmetics, pets, and emotes; vanilla clients unaffected.
- **Estimated Risk:** Medium–High (requires backend WS deployment + cross-client testing).

### Phase 8 — PC & Android Optimization, Real-Device QA & Release Prep
- **Deliverables:**
  - Implement `perf/` (`QualityProfile`: `HIGH` / `BALANCED` / `LOW_END` / `AUTO`, distance culling, animation Hz throttling, particle scaling, VRAM cap).
  - Full real-device benchmark matrix: Windows PC, budget Android (4 GB Mali), mid-range Android (6–8 GB Adreno), Wi-Fi ↔ 4G/5G handoff, Sodium/Iris compatibility, PC ↔ Android cross-sync.
  - Secret scan, license check, JAR size check (`target < 1.2 MB` without optional libs!).
- **Exit Criteria:** Every compatibility claim backed by real logs/screenshots/FPS numbers; remaining limitations honestly documented.
- **Estimated Risk:** Medium (hardware access dependent).

---

## 3. Approval Gates & Non-Negotiables
- **Gate 1 (NOW):** Review all 7 `PHASE_1_*.md` reports and confirm:
  1. Approval of **Hybrid Rendering Strategy** (custom lightweight Blockbench renderer + optional `PlayerAnimator 2.0.5+1.21.4` soft dep; defer `GeckoLib 4.8.5` unless complex rigs are requested later; skip unverified `AzureLib`).
  2. Decision on **`AbyssWardrobeMod` ownership** (keep `abyss_essentials` as primary social/studio mod with coexistence guard vs merging `AbyssWardrobeMod` assets into one mod).
  3. Whether to proceed to **Phase 2 (Theme Engine & Hygiene Fixes)** next.
- **Separate Gate (Production Ops):** Deploy `relay-server/`, `backend-world-share/`, and Supabase migrations only after explicit infrastructure/cost sign-off.
- **Non-Negotiables:** 100% free for all players · original Abyss assets only · zero Essential Mod code/assets · zero Supabase gameplay packet relay · zero unverified claims.
