# Abyss Essentials — Phase 1 Complete Architecture Report

**Audit Date:** 2026-12-27  
**Repository:** `/home/antigravity/Abhayni/AbyssEssentials` (`Abhayni/AbyssEssentials`, private, `main` @ `1697fdd` + local uncommitted Phase 1–6 & multiplayer work)  
**Target Stack:** Minecraft Fabric `1.21.4` · Yarn `1.21.4+build.8` · Fabric Loader `0.20.1` · Fabric API `0.119.4+1.21.4` · Java `21` · Gradle Loom Remap `1.16.3`  
**Portal Base:** `https://abyss-launcher.cloud.run`  
**Mode:** Strictly **READ-ONLY** audit — zero source, Gradle, SQL, Go, JS, or Git files were modified.

---

## 1. Current Repository Inventory

### 1.1 Subprojects & Key Assets
| Area | Path | Size / Count | Notes |
| --- | --- | --- | --- |
| Fabric Client Mod | `mods/abyss-essentials/` | **38 main `.java`** (8,145 lines), **6 test `.java`** | Packaged as `abyss-essentials-1.21.4-0.1.0.jar` (`240 KB` remapped; `244,822 B` in `public/assets/mods/`). |
| Electron Launcher Shell | `electron/main.cjs`, `src/` | Modified (uncommitted) | Downloads `abyss-wardrobe-*-1.8.0.jar` from GitHub Releases while `public/assets/mods/` bundles stale `1.2.1` jars. |
| Go TCP Relay | `relay-server/` | Zero-dep Go 1.24 + `deploy/` | TLS TCP mux relay with HMAC single-use tokens, per-guest write deadlines, `/kick/<guestUid>`. **Not deployed.** |
| World-Share/Party Backend | `backend-world-share/` | Zero-dep Node.js handler | Reference backend for `/api/world-share/*` & `/api/party/*`. **Not deployed to live portal (`HTTP 404`).** |
| Supabase Migrations | `supabase/migrations/` | 2 SQL files (metadata-only) | `20261227_phase33_world_hosting.sql`, `20261227_phase34_parties_and_fks.sql`. **Not applied to prod DB.** |
| Existing Reports & Docs | Root `*.md`, `docs/*.md` | 11 docs/reports | `GLOBAL_MULTIPLAYER_AUDIT.md`, `PRODUCTION_DEPLOYMENT_AUDIT.md`, `ABYSS_ESSENTIALS_MASTER_REPORT.md`, etc. |

### 1.2 Fabric Metadata & Mixin Footprint
- **`fabric.mod.json`:** `id="abyss_essentials"`, `environment="client"`, `license="GPL-3.0-or-later"` (**root `LICENSE` file missing**), entrypoint `AbyssEssentialsClient`, depends on `fabricloader >=0.20.1`, `minecraft ~1.21.4`, `java >=21`, `fabric-api *`.
- **`abyss-essentials.mixins.json`:** `compatibilityLevel="JAVA_21"`, `defaultRequire=1`, only **2 tiny client mixins**:
  - `ScreenInvoker` (`@Invoker("addDrawableChild")`) — 14 lines
  - `MinecraftClientAccessor` (`@Mutable @Accessor("session")`) — 18 lines
- **Keybinds (`en_us.json` + `AbyssEssentialsClient.java`):** 11 remappable GLFW bindings (`O`, `I`, `J`, `U`, `H`, `Y`, `G`, `B`, `K`, `[`, `]`).

### 1.3 Related Repositories (Read-Only Findings)
| Repository | Relevance | Critical Architectural Finding |
| --- | --- | --- |
| `Abhayni/AbyssBackend` | Node.js `>=20`, `/api/v1/*`, `/ws`, Supabase schema (`profiles`, `friendships`, `user_blocks`, `presence_state`, `notifications`) | Route prefix mismatch vs `https://abyss-launcher.cloud.run` (`/api/launcher/*`, `/api/cosmetics/*`). |
| `Abhayni/AbyssLauncher` | Android ZalithLauncher 2 engine (`INTERNET`, `ACCESS_NETWORK_STATE`, `WAKE_LOCK`, `specialUse` foreground service, `Terracotta/` module) | Primary Android target launcher; shares no compiled code with this repo yet. |
| `Abhayni/AbyssWardrobeMod` | Already contains `AbyssCosmeticGeometry.java`, `AbyssCosmeticParticles.java`, `AbyssCosmeticsSync.java`, `AbyssEmoteWheelScreen.java`, `AbstractClientPlayerEntityMixin.java`, 12 cape PNGs, `backpack.png`, `jetpack.png` | **HIGH DUPLICATION RISK:** Also includes overlapping `AbyssFriendsScreen`, `AbyssPartyScreen`, `AbyssScreenshotsScreen`, `AbyssNotificationsScreen`. Must define clear ownership boundaries before Phase 3! |

### 1.4 Git Working Tree State
- Tracked modified: **15 files** (unchanged during this Phase 1 audit).
- Untracked existing phase deliverables: `accounts/`, `connection/`, `cosmetics/`, `mixin/MinecraftClientAccessor.java`, `net/`, `party/`, `screenshots/`, `world/`, 5 UI screens, `assets/`, `src/test/`, `relay-server/`, `backend-world-share/`, `supabase/`, docs/reports.
- Phase 1 audit adds **only** the 7 `PHASE_1_*.md` files at repo root.

---

## 2. Target Modular Architecture

The goal is to evolve `com.abysslauncher.essentials` into a clean, modular, low-overhead client architecture for both PC and Android without rewriting or duplicating existing Phase 1–6 systems.

```mermaid
flowchart TD
    subgraph UI["UI & Theme Layer"]
        TE["theme/ (AbyssTheme, ThemeRegistry, UiPrimitives, ResponsiveLayout)"]
        SCR["ui/ (Existing Screens + CustomizationStudioScreen + EmoteWheelScreen)"]
    end

    subgraph CORE["Existing Core (Preserved)"]
        AUTH["auth/ & api/ (PortalSession, PortalApi, LauncherApi)"]
        SOC["friends/, party/, chat/, notify/"]
        NETW["world/, connection/, net/ (Go Relay + Direct LAN)"]
        UTIL["screenshots/, accounts/, config/"]
    end

    subgraph RENDER["New 3D & Animation Engine"]
        REN["render/ (ModelCache, TextureVault, RenderBudget, FeatureLayers)"]
        COS["cosmetics/ (CosmeticRegistry, CosmeticRenderer, WardrobeBridge)"]
        PET["pets/ (PetRegistry, PetStateStore, PetRenderer, PetFollowController)"]
        ANIM["animation/ (AnimationClip, AnimationStateMachine, BonePose, EmoteController)"]
    end

    subgraph SYNC["New Multiplayer Visual Sync"]
        PROTO["sync/ (VisualSyncClient, SyncPacketCodec, SyncRateLimiter, VisibilityPolicy)"]
    end

    subgraph OPT["Platform Optimization"]
        PROF["perf/ (QualityProfile: High/Balanced/Low-End, GpuBudget, TouchHelper)"]
    end

    TE --> SCR
    OPT --> REN
    OPT --> TE
    ANIM --> COS
    ANIM --> PET
    REN --> COS
    REN --> PET
    PROTO --> COS
    PROTO --> PET
    PROTO --> ANIM
    AUTH --> PROTO
    SOC --> PROTO
    NETW --> PROTO
    UTIL --> SCR
```

### 2.1 Core Architectural Principles
1. **Zero Duplicate Systems:** Extend existing `cosmetics/`, `ui/`, `connection/`, and `config/` packages in place; never create a second `FriendsScreen`, `PartyApi`, or `ScreenshotStore`.
2. **Clear `AbyssWardrobeMod` Boundary:**
   - **Option A (Recommended):** Consolidate *social/party/hosting/screenshots/accounts/theme* strictly in `abyss_essentials`, and *either* embed/consume the `abyss_wardrobe` 3D geometry & cape assets as a single authoritative renderer (`WardrobeBridge`) when loaded, **or** deprecate the duplicate social screens inside `AbyssWardrobeMod` in a separate coordinated repo change.
   - **Runtime Guard:** Keep `CosmeticsManager.isWardrobeModLoaded()` and ensure `abyss_essentials` skips rendering duplicate player cosmetics when `abyss_wardrobe` is actively rendering the same slot (prevents double-wings/double-capes and double-armor mixin crashes).
3. **Pure-JVM Logic Separation:** Keep parsers, animation state machines, packet codecs, rate limiters, and profile math free of OpenGL/Minecraft client singletons so JUnit 5 tests continue running headless in `<1s` (matching the existing `AddressValidatorTest`, `AccountStoreTest`, and `ScreenshotStoreTest` pattern).
4. **Data-Driven Free-Forever Assets:** All cosmetics, pets, themes, and emotes load from validated JSON definitions + bounded PNG textures with zero paywalls, coins, or locked tiers.
5. **100% Decoupled Visual Sync:** Gameplay traffic stays strictly on Minecraft / Go TCP relay. Visual cosmetic/pet/emote sync uses a compact versioned side-channel protocol (details in `PHASE_1_MULTIPLAYER_DESIGN.md`) — **never** Supabase database polling or REST packets per tick.

---

## 3. Existing Class-to-Target-Architecture Mapping (All 38 Classes)

Every existing class is preserved and mapped cleanly to its architectural layer:

| Existing Package / Class | Lines | Target Layer | Action in Future Phases |
| --- | ---: | --- | --- |
| `AbyssEssentialsClient` | 275 | Bootstrap / Entrypoint | Register `FeatureRenderer`, client tick hooks, `ThemeEngine`, `QualityProfile`, and `VisualSyncClient` lifecycle. |
| `api/LauncherApi` | 20 | Core API | Preserve as-is. |
| `api/PortalApi` | 169 | Core API | Preserve; reuse for `/api/cosmetics/*` and future `/api/visual-sync/token` metadata calls. |
| `auth/PortalSession` | 30 | Core Auth | Preserve; add optional expiration claim awareness when launcher writes `expiresAt`. |
| `config/EssentialsConfig` | 53 | Core Config | Extend with `themeId`, `qualityProfile` (`AUTO`/`HIGH`/`BALANCED`/`LOW`), `cosmeticVisibility`, `activePetId`, `studioFavorites`. |
| `friends/FriendsApi` | 27 | Social Integration | Preserve; expose friend UUID set to `VisibilityPolicy`. |
| `chat/ChatApi` | 17 | Social Integration | Preserve. |
| `party/PartyApi`, `PartyState` | 76, 110 | Social Integration | Preserve; expose party member UUID set to `VisibilityPolicy` (party-only visibility mode). |
| `notify/NotificationPrefs`, `NotificationService` | 22, 274 | UI & Notify | Migrate `HudRenderCallback` → `HudLayerRegistrationCallback` (Fabric 1.21.4 non-deprecated) & consume `AbyssTheme` tokens. |
| `net/AddressValidator` | 207 | Networking Security | Preserve; reuse URI/host validation patterns for remote asset fetchers. |
| `net/ServerJoinHelper` | 153 | Networking | Preserve; trigger `VisualSyncClient.onServerJoin/Leave`. |
| `connection/*` (7 classes) | 875 | Connection Engine | Preserve; reuse `PlatformSupport` to detect Android launchers & seed `QualityProfile.AUTO`. |
| `world/*` (4 classes) | 1,081 | World Hosting | Preserve; notify `VisualSyncClient` when integrated server hosts friends. |
| `screenshots/ScreenshotStore` | 252 | Utilities | Preserve; reuse PNG signature/dimension validation helper for texture imports. |
| `screenshots/ScreenshotTextureCache` | 210 | Render / Cache | Refactor shared bounded LRU `NativeImageBackedTexture` eviction pattern into `render/TextureVault` (keep wrapper in place). |
| `accounts/AccountStore` | 180 | Utilities | Preserve; emit profile-change event so `CosmeticsManager` and `PetStateStore` reload active profile cleanly. |
| `mixin/ScreenInvoker` | 14 | Mixin | Preserve. |
| `mixin/MinecraftClientAccessor` | 18 | Mixin | Preserve. |
| `cosmetics/CosmeticsApi` | 37 | Cosmetics | Preserve `/api/cosmetics/equip` & `/api/cosmetics/favorite`; add optional manifest/preset sync endpoint later. |
| `cosmetics/CosmeticsManager` | 259 | Cosmetics | Evolve from metadata+particle-only into authoritative state store (`CosmeticRegistry` + local manifest + slot delegation to `WardrobeBridge` / `CosmeticRenderer`). |
| `ui/PlainText` | 8 | UI Primitives | Preserve and reuse for **all** untrusted pet nicknames, cosmetic names, and theme labels. |
| `ui/PlayerHeadRenderer` | 326 | UI & Cache | Preserve HTTPS host allowlist & `512 KB` cap; apply `AbyssTheme` fallback colors. |
| `ui/AbyssFriendsScreen` | 856 | Social UI | Replace hardcoded `0xAARRGGBB` literals with `AbyssTheme` tokens + `ResponsiveLayout` touch sizing. |
| `ui/WorldHostingScreen` | 1,303 | World UI | Same theme token + touch-sizing migration; consider extracting sub-panels (`HostSettingsPanel`, `InviteListPanel`) without altering behavior. |
| `ui/CosmeticsScreen` | 401 | Cosmetics UI | Evolve into **Customization Studio** host (3D live player preview widget, Cosmetics / Pets / Emotes / Themes tabs) with `AbyssTheme`. |
| `ui/ScreenshotManagerScreen` | 567 | Utilities UI | Replace hardcoded colors with `AbyssTheme` tokens + touch hit targets. |
| `ui/AccountSwitcherScreen` | 325 | Utilities UI | Replace hardcoded colors with `AbyssTheme` tokens + touch hit targets. |

> **Hardcoded Color Audit:** Currently **282** raw `0xAARRGGBB` color literals exist across `ui/` and `notify/`. Centralizing them into `AbyssTheme` eliminates duplication and unlocks instant Light/Dark/Obsidian/Magma/Void/High-Contrast themes.

---

## 4. Proposed New Modules (Not Yet Implemented)

| Package | Responsibility | Pure-JVM Testable? |
| --- | --- | --- |
| `com.abysslauncher.essentials.theme` | `AbyssTheme` tokens, `ThemeRegistry` (built-in Obsidian/Magma, Void Cyan, Midnight, Light, High-Contrast + validated JSON custom themes), `UiPrimitives` (rounded cards/pills/bars), `ResponsiveLayout` (PC + Android touch padding). | Yes (JSON parsing, contrast ratio checks, layout math). |
| `com.abysslauncher.essentials.render` | `BlockbenchGeoParser` (`.geo.json` v1.12.0), `ModelCache` (bounded LRU, ref-counted GPU disposal), `TextureVault` (bounded PNG decoder + VRAM cap), `PlayerCosmeticFeatureRenderer` (`FeatureRenderer<PlayerEntityRenderState, PlayerEntityModel>`). | Parser & LRU cache: Yes. GL upload: Client-only. |
| `com.abysslauncher.essentials.animation` | `AnimationClip`, `KeyframeTrack` (linear/catmullrom/step), `BonePose`, `AnimationStateMachine` (`IDLE`, `WALKING`, `RUNNING`, `FLYING`, `SITTING`, `SLEEPING`, `DANCING`), `EmoteController` (optional `PlayerAnimator` bridge). | Yes (timeline sampling, transitions, clamping). |
| `com.abysslauncher.essentials.pets` | `PetDefinition`, `PetRegistry`, `PetStateStore`, `PetFollowController` (local smooth spring follow/perch — no server entity desync!), `PetFeatureRenderer` / world-space renderer. | Yes (kinematics, state selection). |
| `com.abysslauncher.essentials.sync` | `SyncPacketCodec` (binary/compact JSON v1 with hard caps), `SyncRateLimiter` (token bucket per UUID), `VisibilityPolicy` (`EVERYONE`/`FRIENDS`/`PARTY`/`SELF_ONLY`), `VisualSyncClient` (WebSocket/relay side-channel with reconnect & exponential backoff). | Yes (codec fuzzing, rate limits, auth rules). |
| `com.abysslauncher.essentials.perf` | `QualityProfile` (`HIGH`, `BALANCED`, `LOW_END`, `AUTO`), `RenderBudget` (distance cull, max visible pets/cosmetics, particle cap, animation Hz throttle), `TouchHelper` (min 28–36 scaled px targets). | Yes (budget math, heuristic selection). |

---

## 5. Key Build & Structural Risks to Resolve Early
1. **Duplicate Mod Surface (`AbyssEssentials` vs `AbyssWardrobeMod`):** Shipping both with overlapping Friends/Party/Screenshots/Cosmetics screens confuses players and risks duplicate rendering or keybind clashes.
2. **Launcher Jar Drift:** `electron/main.cjs` downloads `abyss-wardrobe-*-1.8.0.jar`, whereas `public/assets/mods/` contains `1.2.1` jars and references stale comments (`v1.2.1` on lines 815/840).
3. **Oversized UI Class:** `WorldHostingScreen.java` is `1,303` lines — extract reusable UI widgets (`UiPrimitives`) during Theme Engine migration before adding Customization Studio.
4. **Missing Root `LICENSE` File:** `fabric.mod.json` declares `GPL-3.0-or-later`; add standard GPLv3 text file (pending approval) before public distribution.
5. **Backend Route Prefix Drift:** `https://abyss-launcher.cloud.run` routes return `404` on `/api/world-share/*` and `/api/party/*`, while `Abhayni/AbyssBackend` serves `/api/v1/*`.
