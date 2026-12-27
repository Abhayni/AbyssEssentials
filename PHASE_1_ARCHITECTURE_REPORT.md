# Abyss Essentials — Phase 1 Architecture Report

**Audit Date:** 2026-12-27  
**Project:** Abyss Essentials (Minecraft Fabric `1.21.4`, Java `21`)  
**Platforms:** Windows PC + Android Java launchers (e.g., PojavLauncher / compatible Java 21 runtimes — *real Android device testing not yet performed*)  
**Commit Audited:** `6edff8b` (working tree clean before report refresh)  
**Scope:** Phase 1 complete architecture audit & design only. No Phase 2 implementation started.

---

## 1. Repository Topology Overview

| Path | Role | Key Stack |
| --- | --- | --- |
| `mods/abyss-essentials/` | Main Fabric client companion mod (`abyss_essentials` v`0.1.0`, 38 main Java classes + 6 JUnit test classes, 8,985 total src lines) | Java `21`, Fabric Loader `0.20.1`, Fabric API `0.119.4+1.21.4`, Yarn `1.21.4+build.8`, Loom `1.16.3`, Gradle `9.5.0` |
| `electron/` + `src/` | Abyss Launcher PC (`v2.6.0`), React/Vite UI, Three.js/`skinview3d` 3D preview (`abyssCosmeticsEngine.js`), Electron IPC (`main.cjs`, `preload.cjs`, `wardrobe-library.cjs`) | Electron `33.2.0`, React `18.3.1`, Three.js / `skinview3d` `3.4.1`, Supabase JS `2.121.0` |
| `src-tauri/` | Alternate Rust/Tauri shell (`abyss_core.rs`, `main.rs`, `tauri.conf.json`) | Rust / Tauri |
| `relay-server/` | Standalone Go TLS TCP mux relay server (`framing.go`, `relay.go`, `token.go`, `main.go`, `relay_test.go`, Docker/Caddy/Fly deploy configs) | Go `1.24.3` |
| `backend-world-share/` | Reference Node.js HTTP handler for World Share & Parties (`handler.mjs`, `stores.mjs`, `token.mjs`, `server.mjs`, `world_share.test.mjs`) | Node.js `v22.23.5` |
| `supabase/migrations/` | Additive PostgreSQL migrations (`20261227_phase33_world_hosting.sql`, `20261227_phase34_parties_and_fks.sql`) | PostgreSQL / Supabase RLS |
| `public/assets/mods/` | Bundled JARs (`abyss-essentials-1.21.4-0.1.0.jar`, `abyss-wardrobe-{1.21.1,1.21.4,1.21.11}-1.2.1.jar`) | Prebuilt JAR artifacts |

### Existing Gradle Build Snapshot (`mods/abyss-essentials`)
- **Command run:** `./gradlew build --no-daemon --warning-mode=all`
- **Result:** `BUILD SUCCESSFUL in 1m 20s` (OpenJDK `21.0.13.0.3`, Gradle `9.5.0`, Loom `1.16.3`)
- **Output:** `mods/abyss-essentials/build/remapped/abyss-essentials-1.21.4-0.1.0.jar` (`240 KB`, matches `public/assets/mods/abyss-essentials-1.21.4-0.1.0.jar` in size)
- **Tests:** `53` total — **`52 PASSED`, `0 FAILED`, `1 SKIPPED`** (`ConnectionManagerTest.javaHostAndMultipleGuestsForwardThroughGoRelayBinary`, skipped because `/tmp/abyss-relay` binary is absent)
- **Warnings observed:**
  1. `build.gradle:31` — Groovy space-assignment deprecation (`exceptionFormat 'full'` → `exceptionFormat = 'full'`, Gradle 10).
  2. `build.gradle:39` — `Task.project` access at execution time (configuration cache / Gradle 10).
  3. `NotificationService.java:16,40` — deprecated `HudRenderCallback` API (Fabric API `0.119.4+1.21.4` provides `HudLayerRegistrationCallback`).

---

## 2. Current Mod Architecture (`com.abysslauncher.essentials`)

```text
AbyssEssentialsClient (ClientModInitializer — 11 keybinds, Pause/Multiplayer hooks, tick loop)
 ├── auth/        PortalSession (reads abyss_essentials/session.json)
 ├── config/      EssentialsConfig (config/abyss-essentials.json)
 ├── api/         PortalApi (HTTPS client, host pinning, Retry-After, 401 flag), LauncherApi
 ├── friends/     FriendsApi
 ├── chat/        ChatApi
 ├── party/       PartyApi, PartyState
 ├── cosmetics/   CosmeticsApi, CosmeticsManager (local manifest + client particle emotes)
 ├── accounts/    AccountStore (offline metadata only)
 ├── net/         AddressValidator, ServerJoinHelper
 ├── connection/  AbyssConnectionManager, ConnectionProvider, DirectConnectionProvider,
 │                RelayConnectionProvider (9-byte mux protocol), ConnectionHealthMonitor,
 │                ConnectionSessionManager, PlatformSupport
 ├── world/       WorldHostingApi, WorldHostingHelper, WorldHostingState, WorldInviteInbox
 ├── notify/      NotificationPrefs, NotificationService (25s bootstrap poll + HUD toasts)
 ├── screenshots/ ScreenshotStore (pure-JVM), ScreenshotTextureCache (async NativeImage LRU)
 ├── mixin/       ScreenInvoker, MinecraftClientAccessor
 └── ui/          AbyssFriendsScreen (857L), WorldHostingScreen (1304L),
                  ScreenshotManagerScreen (568L), CosmeticsScreen (402L),
                  AccountSwitcherScreen (326L), PlayerHeadRenderer (327L), PlainText (9L — unused)
```

### Key Architectural Strengths
1. **Clean Pure-JVM Separation:** `AccountStore`, `AddressValidator`, `ScreenshotStore`, `WorldInviteInbox`, `ConnectionSessionManager`, `ConnectionHealthMonitor`, and `PortalApi.validateAndResolve` have zero Minecraft client dependency, enabling fast JUnit 5 testing (`52/53` passing without launching MC).
2. **Minimal Mixin Footprint:** Only two narrow accessor/invoker mixins (`ScreenInvoker`, `MinecraftClientAccessor`) — low conflict risk with Sodium, Iris, ModMenu, and other Fabric mods.
3. **Pluggable Hosting Transport:** `ConnectionProvider` cleanly decouples `DirectConnectionProvider` and `RelayConnectionProvider`, speaking the exact 9-byte binary mux frame format implemented in `relay-server/framing.go`.
4. **Honest Zero-Credential Account Switcher:** `AccountStore` stores only offline usernames + deterministic `OfflinePlayer:` UUIDs.

### Key Architectural Bottlenecks
1. **Monolithic, Hand-Laid-Out Screens:** `WorldHostingScreen` (1,304 lines) and `AbyssFriendsScreen` (857 lines) mix networking, state management, hit-testing, and hardcoded `context.fill(...)` / pixel offsets. No shared theme tokens, reusable widgets, or touch-friendly hit targets.
2. **Zero In-Mod 3D Rendering:** `abyss-essentials` contains **no** `FeatureRenderer`, **no** custom player model attachments, **no** pet entity/renderer, and **no** Blockbench `.geo.json` loader. It delegates cape/3D visuals to an external mod (`abyss_wardrobe` / `abysswardrobe`) via `abyss_wardrobe/cosmetics_manifest.json`.
3. **Split Launcher vs. Mod Cosmetics Engine:** The Electron launcher (`src/lib/abyssCosmeticsEngine.js`) already defines canonical `ATTACHMENT_POINTS` (`HEAD`, `BODY`, `BACK`, `LEFT_SHOULDER`, `RIGHT_SHOULDER`, `LEFT_FOOT`, `RIGHT_FOOT`, `PET_FOLLOWER`, `AURA_CENTER`) and a 72-item catalog (`src/lib/localAbyssCatalog.js`), but only for Three.js/WebGL previews — nothing shares a schema with the Fabric mod.
4. **External Bundle Version Drift:** `public/assets/mods/` bundles `abyss-wardrobe-1.21.4-1.2.1.jar` (22 KB, cape-only mixins), while `electron/main.cjs:948,1083` fetches `v1.8.0` from GitHub Releases.
5. **Polling-Only Social Updates:** `NotificationService` polls `/api/launcher/bootstrap` every `25s` and `AccountSwitcherScreen.render()` performs disk I/O (`PortalSession.read()`) on every rendered frame.
6. **Single-Use Dead Helper:** `PlainText.java` exists but has zero call sites across the mod.

---

## 3. Recommended Target Modular Architecture

The proposed architecture keeps **zero unnecessary duplicate classes**, preserves all working Phase 1–6 features, and isolates new systems into cohesive, testable packages under `com.abysslauncher.essentials`:

```text
com.abysslauncher.essentials
 ├── AbyssEssentialsClient.java        (existing entrypoint — wire new modules here)
 ├── config/
 │    ├── EssentialsConfig.java        (existing — add themeId, perfProfile, visibility prefs)
 │    └── PerformanceProfile.java      (NEW — HIGH / BALANCED / LOW_END budgets & gates)
 ├── ui/                               (existing package evolved)
 │    ├── theme/                       (NEW — AbyssTheme, ThemePalette, ThemeRegistry, ThemeJsonLoader)
 │    ├── widget/                      (NEW — AbyssPill, AbyssCard, AbyssScrollList, AbyssModal)
 │    ├── studio/                      (NEW — CustomizationStudioScreen, PreviewViewport3D)
 │    └── [existing screens migrated incrementally onto theme/ + widget/]
 ├── model/                            (NEW — pure-JVM 3D geometry & asset cache)
 │    ├── GeoModel.java                (Blockbench Bedrock .geo.json AST — bones, pivots, cubes, UVs)
 │    ├── GeoModelParser.java          (strictly validated parser, zero script eval)
 │    ├── ModelCache.java              (LRU parsed model cache + LOD hints)
 │    ├── TextureVault.java            (replaces scattered loading; SHA-256 + IHDR guard + GPU LRU)
 │    └── GpuResourceRegistry.java     (central NativeImage/texture disposal on disconnect/shutdown)
 ├── animation/                        (NEW — reusable pure-JVM animation engine)
 │    ├── AnimationClip.java           (keyframes, linear/catmullrom/step, allowlisted easing)
 │    ├── AnimationParser.java         (Bedrock .animation.json subset, zero Molang JS eval)
 │    ├── AnimationChannel.java        (bone position/rotation/scale tracks)
 │    ├── AnimationStateMachine.java   (IDLE, WALK, RUN, FLY, SIT, SLEEP, DANCE, EMOTE + crossfades)
 │    ├── BonePose.java                (mutable pooled transform — zero per-frame GC churn)
 │    └── AnimationController.java     (evaluates clips + blends layers per entity/player)
 ├── render/                           (NEW — Minecraft 1.21.4 rendering integration)
 │    ├── CosmeticFeatureRenderer.java (LivingEntityFeatureRendererRegistrationCallback attachment)
 │    ├── AttachmentAnchor.java        (aligned with launcher ATTACHMENT_POINTS enum)
 │    ├── GeoMeshRenderer.java         (VertexConsumer emitter from GeoModel + BonePose tree)
 │    ├── CosmeticRenderState.java     (1.21.4 EntityRenderState snapshot sidecar)
 │    └── RenderBudgetTracker.java     (per-frame bone/draw/particle/distance cull budget)
 ├── cosmetics/                        (existing package evolved)
 │    ├── CosmeticsApi.java            (existing — reuse)
 │    ├── CosmeticsManager.java        (existing — extend with 3D model refs & manifest v2)
 │    ├── CosmeticDefinition.java      (NEW — schema matching localAbyssCatalog.js)
 │    └── CosmeticRegistry.java        (NEW — catalog index + free-tier invariant)
 ├── pets/                             (NEW — client-side visual pets, zero server-mod requirement)
 │    ├── PetDefinition.java           (species, modelId, anchorMode: SHOULDER | FOLLOWER)
 │    ├── PetInstance.java             (local physics follow/hover smoothing + state machine)
 │    ├── PetManager.java              (tracks self + nearby synced players' pets, capped)
 │    └── PetRenderer.java             (renders via GeoMeshRenderer + AnimationController)
 ├── emotes/                           (NEW — extracted from CosmeticsManager.playEmote)
 │    ├── EmoteDefinition.java         (id, clipId, particleFx, loop, allowMovement)
 │    ├── EmoteManager.java            (playback, cooldown, cancellation on hurt/move)
 │    └── EmotePlayerBridge.java       (optional playerAnimator 2.0.x hook or vanilla fallback)
 ├── sync/                             (NEW — multiplayer visual sync, Phase 5+)
 │    ├── VisualSyncProtocol.java      (abyss_sync_v1 codec, versioning, strict validation)
 │    ├── VisualSyncClient.java        (WebSocket/Relay control channel + reconnect backoff)
 │    ├── RemotePlayerStateStore.java  (TTL cache of remote cosmetics/pet/emote/anim states)
 │    └── VisibilityPolicy.java        (ALL / FRIENDS_ONLY / SELF_ONLY + blocklist enforcement)
 ├── social/                           (facade mapping existing friends/, party/, chat/, notify/)
 │    └── [KEEP existing friends/, party/, chat/, notify/ packages intact — no duplicates]
 ├── connection/                       (existing — keep intact; add TLS hostname fix in Phase 2)
 ├── world/                            (existing — keep intact; fix invite set caps in Phase 2)
 ├── screenshots/                      (existing — keep intact; add removed() dispose + IHDR guard)
 └── accounts/                         (existing — keep intact; cache PortalSession in memory)
```

---

## 4. Mapping Existing Classes to Target Architecture

| Existing Class | Action | Target Role |
| --- | --- | --- |
| `AbyssEssentialsClient` | **Keep & Extend** | Bootstraps theme, `PerformanceProfile`, `ModelCache`, `PetManager`, `EmoteManager`, `VisualSyncClient`, HUD layer registration. |
| `EssentialsConfig` | **Keep & Extend** | Adds `themeId`, `performanceProfile`, `visualVisibility`, `maxVisiblePets`, `touchUiScale`, `emoteWheelEnabled`. |
| `PortalSession` | **Keep & Wrap** | Add cached in-memory TTL snapshot so `AccountSwitcherScreen` stops doing disk I/O every frame. |
| `PortalApi`, `LauncherApi` | **Keep** | Existing HTTPS client with strict host pinning & 401 expiry flag. |
| `FriendsApi`, `ChatApi`, `PartyApi`, `PartyState` | **Keep** | Social data layer — no duplicate classes created. |
| `CosmeticsApi` | **Keep** | Backend equip/favorite persistence. |
| `CosmeticsManager` | **Evolve** | Keep manifest v1 write compatibility (`abyss_wardrobe/cosmetics_manifest.json`); extract emote playback into `emotes/EmoteManager`; feed 3D defs into `CosmeticRegistry`. |
| `NotificationService`, `NotificationPrefs` | **Keep & Migrate** | Replace deprecated `HudRenderCallback` with `HudLayerRegistrationCallback`; route untrusted text through `PlainText.fromUntrusted`. |
| `ScreenshotStore`, `ScreenshotTextureCache` | **Keep & Harden** | Add IHDR dimension check inside `decodeAndScale`; call `dispose` in `Screen.removed()`. |
| `PlayerHeadRenderer` | **Refactor into `TextureVault`** | Preserve allowlist, `Redirect.NEVER`, size cap; **fix broken GPU LRU eviction & hash collision IDs**. |
| `PlainText` | **Keep & Adopt** | Actually call `PlainText.fromUntrusted(...)` in all UI screens, toasts, pet names, and theme labels. |
| `AbyssFriendsScreen`, `WorldHostingScreen`, `CosmeticsScreen`, `ScreenshotManagerScreen`, `AccountSwitcherScreen` | **Keep & Restyle** | Incrementally migrate hardcoded colors/pills to `ui/theme/` + `ui/widget/` with 44px-equivalent touch-scaled tap targets. |
| `AbyssConnectionManager`, `RelayConnectionProvider`, `DirectConnectionProvider`, `ConnectionHealthMonitor`, `ConnectionSessionManager`, `PlatformSupport` | **Keep & Harden** | Fix missing TLS endpoint identification (`HTTPS`) in `RelayConnectionProvider.openTransport`. |
| `WorldHostingApi`, `WorldHostingHelper`, `WorldHostingState`, `WorldInviteInbox` | **Keep & Harden** | Replace `REVOKED_MESSAGE_IDS.clear()` and unbounded `SEEN_MESSAGE_IDS` with bounded FIFO/LRU sets. |
| `AccountStore`, `MinecraftClientAccessor`, `ScreenInvoker` | **Keep** | Unchanged minimal footprint. |

---

## 5. High-Level System Dataflow

```mermaid
flowchart LR
    Launcher["Abyss Launcher (PC / Android)"] -->|"session.json + cosmetics_manifest.json"| Mod["Abyss Essentials Mod (1.21.4)"]
    Portal["Abyss Portal / Backend API (HTTPS)"] <-->|"REST: Friends, Parties, World Share, Cosmetics"| Mod
    Relay["Abyss Go TLS Relay"] <-->|"9B Mux Frames: World Hosting"| Mod
    SyncSvc["Visual Sync Channel (abyss_sync_v1)"] <-->|"WSS/TLS: Cosmetics, Pets, Emotes, States"| Mod
    Mod -->|"Pure-JVM Parse + Validate"| ModelCache["GeoModelParser + ModelCache"]
    Mod -->|"SHA-256 + IHDR + GPU LRU"| TextureVault["TextureVault + GpuResourceRegistry"]
    ModelCache --> AnimEngine["AnimationController (State Machine)"]
    AnimEngine --> Renderer["CosmeticFeatureRenderer + PetRenderer"]
    TextureVault --> Renderer
    Perf["PerformanceProfile (HIGH/BALANCED/LOW_END)"] -->|"LOD, Max Pets, Particle & Bone Caps"| Renderer
```

---

## 6. Key Design Principles & Strict Rules Compliance
- **100% Original Abyss Branding:** All schemas, model names, UI tokens, and packet identifiers use `abyss_essentials` / `Abyss`. Zero proprietary Essential Mod code or assets.
- **100% Free Player-Facing Features:** Zero paywalls, zero ad SDKs, zero client-side purchase gates in the mod.
- **No Server-Mod Requirement for Visuals:** 3D cosmetics, pets, and emotes render entirely client-side on vanilla/Fabric/Paper servers using the external `abyss_sync_v1` channel when players opt in.
- **Zero Duplicate Classes:** Existing social, world hosting, screenshot, account, and relay packages are retained and extended in place.
