# Abyss Essentials — Phase 1 Existing Feature Audit

**Audit Date:** 2026-12-27  
**Verification Method:** Full line-by-line inspection of all 38 main Java classes (8,985 total src lines), 6 JUnit test classes, `electron/main.cjs`, `electron/wardrobe-library.cjs`, `src/lib/abyssCosmeticsEngine.js`, `src/lib/localAbyssCatalog.js`, `backend-world-share/`, `relay-server/`, `supabase/migrations/`, bundled JARs, and `./gradlew build --no-daemon --warning-mode=all`.  
**Rule Followed:** No feature is marked "Fully Implemented" merely because its UI exists.

---

## 1. Status Legend

- **Fully Implemented (Local/Unit-Tested):** End-to-end code exists and relevant unit tests pass; no missing backend/renderer dependency.
- **Partially Implemented:** Core client code exists, but relies on external mod/backend deployment, lacks real-time sync, or has known gaps.
- **UI-Only / Manifest-Only:** UI renders and saves metadata, but the underlying in-game visual or runtime feature is not implemented inside `abyss-essentials`.
- **Not Implemented:** No code exists in `mods/abyss-essentials`.
- **Broken / Buggy / Untested:** Verified defect in existing code or skipped/unexecuted integration/device test.

---

## 2. Feature-by-Feature Audit Matrix

| Feature | Status | Verified Implementation Evidence | Honest Gaps / Known Issues |
| --- | --- | --- | --- |
| **Mod Entrypoint & Keybinds** | **Fully Implemented** | `AbyssEssentialsClient.java` registers `11` keybinds (`O, I, J, U, H, Y, G, B, K, [, ]`), pause menu buttons (`Abyss Friends`, `World Host`), multiplayer menu buttons (`Accounts`, `Friend Worlds`), and `CLIENT_STOPPING` config save. | All 11 keybinds assume physical keyboard — no touch/radial quick action button for Android launchers. |
| **Config Persistence** | **Fully Implemented** | `EssentialsConfig.java` reads/writes `config/abyss-essentials.json` (DND, mutes, refresh interval, `maxWorldPlayers`, `savedTunnelAddress`, `worldPermission`, `quickEmoteId`, `favoriteScreenshots`). | Keybinds live in MC `options.txt`. No theme or performance profile keys yet. |
| **Portal Session & HTTPS Client** | **Fully Implemented** | `PortalSession.java` reads `abyss_essentials/session.json` (HTTPS-only, no userInfo, max `8,192` chars). `PortalApi.java` enforces same-host `/api/` pinning, `Redirect.NEVER`, `10s` timeout, `GET` retry with `Retry-After`, and `HTTP 401` expiry tracking. | **Bug (`PERF-01`):** `AccountSwitcherScreen.java:101` calls `PortalSession.read()` (disk I/O) on every rendered frame. No client-side `expiresAt` pre-check. |
| **Friends List, Search, Requests** | **Partially Implemented** | `FriendsApi.java` + `AbyssFriendsScreen.java` call `/api/friends/{search,request,respond,remove}` and `/api/launcher/bootstrap`. Async UI with confirm dialogs and `Join` button when friend has joinable server IP. | Polls every `25s` (no WebSocket/push). Requires live Abyss Portal backend (`https://abyss-launcher.cloud.run`). Untrusted strings are **not** passed through `PlainText.fromUntrusted(...)` (unused dead class). |
| **Direct Messages (Chat)** | **Partially Implemented** | `ChatApi.java` + `AbyssFriendsScreen.java` fetch `/api/launcher/messages`, send `/api/messages/send`, mark read `/api/messages/read`. | Single-line truncated display (`trim(..., width/6)`), no message wrapping/scrolling in chat pane, `25s` polling only, no live delivery receipts. |
| **Parties System** | **Partially Implemented (Backend Pending Deployment)** | `PartyApi.java` + `PartyState.java` + `AbyssFriendsScreen.java` handle create, invite, accept/decline, leave, disband, kick, promote. Graceful `404/405/501` fallback banner (`Party backend pending on portal`). Reference handler exists in `backend-world-share/handler.mjs` and SQL in `20261227_phase34_parties_and_fks.sql`. | **Bug (`DB-01`):** `20261227_phase34_parties_and_fks.sql:93-102` has a recursive RLS policy on `public.party_members` that will raise PostgreSQL `42P17`. Backend server `server.mjs` fails closed (`resolveUser: () => null`). Not deployed to production. |
| **World Hosting (Local LAN + Free Tunnel DM)** | **Partially Implemented** | `WorldHostingHelper.java` opens singleplayer to LAN (explicit 2-click confirm), enforces `maxPlayers` (`2..16`), pause/resume joins, guest list + kick, join/leave notices. `WorldInviteInbox.java` parses/validates DM invites (`[Abyss World Invite/Friends/Public]`), 3 scopes, expiry, dedup, revocation. `AddressValidatorTest` (`28/28`) & `WorldInviteInboxTest` (`9/9`) pass. | **Bug (`SEC-06`):** `WorldInviteInbox.java:345` calls `REVOKED_MESSAGE_IDS.clear()` when size hits `128`, permitting replay of previously revoked IDs; `SEEN_MESSAGE_IDS` grows unboundedly. `openToLan` binds `0.0.0.0` (mitigated on JOIN by `relayOnlyMode` loopback check). DM invites expose raw tunnel/LAN addresses in chat history. |
| **World Hosting (Abyss Relay TLS)** | **Partially Implemented / Untested End-to-End** | `RelayConnectionProvider.java` implements the 9-byte mux protocol matching `relay-server/framing.go`, host recovery (`attemptHostRelayRecovery`), and single-use guest loopback proxy. `relay-server/` Go code is present with Docker/Caddy/Fly configs. | **Bug (`SEC-01` HIGH):** `RelayConnectionProvider.openTransport` (lines 354–358) omits `SSLParameters.setEndpointIdentificationAlgorithm("HTTPS")`, disabling TLS hostname verification. **Untested:** `ConnectionManagerTest.javaHostAndMultipleGuestsForwardThroughGoRelayBinary` is **SKIPPED** (no `/tmp/abyss-relay` binary). Relay server not deployed in production. |
| **Notifications & HUD Toasts** | **Partially Implemented** | `NotificationService.java` polls `/api/launcher/bootstrap` every `25s`, diffs friends/requests/DMs/party invites/world invites, renders top-right toasts and bottom-right 1-click `[Y]` invite popups with countdown bar. Respects `NotificationPrefs` & DND. | Uses deprecated `HudRenderCallback` (`NotificationService.java:16,40`). Does not sanitize control/formatting codes in untrusted DM bodies. |
| **Screenshot Manager** | **Fully Implemented (Local)** | `ScreenshotStore.java` (pure-JVM, `4/4` tests pass), `ScreenshotTextureCache.java` (async downscaled `NativeImage` cache, 48-thumb cap), `ScreenshotManagerScreen.java` (3×2 grid, search, sort, favorites, preview, rename, 2-click delete, open file/folder, copy path). | **Bug (`GPU-01`):** `textureCache.dispose(client)` is called in `close()` only, not `removed()` — switching screens via hotkey leaks GPU textures. `decodeAndScale` does not check PNG IHDR dimensions before calling `NativeImage.read`. |
| **In-Game Account Switcher** | **Fully Implemented (Offline/Local Only)** | `AccountStore.java` (`3/3` tests pass) stores offline metadata only (max 24, regex validated, deterministic UUID). `AccountSwitcherScreen.java` swaps `MinecraftClient.session` via `MinecraftClientAccessor` only while disconnected and keeps the boot-time Microsoft/launcher session in memory for 1-click restore. | Cannot perform Microsoft OAuth in-game (by design — handled by Abyss Launcher). Disk read every frame in `render()` (`PERF-01`). |
| **Player Head Avatars** | **Partially Implemented / Buggy LRU** | `PlayerHeadRenderer.java` fetches HTTPS avatars from `textures.minecraft.net`, `crafatar.com`, `mc-heads.net`, `minotar.net` (or Mojang profile API) with `512 KB` cap and `Redirect.NEVER`. | **Bug (`GPU-02`):** `evictOldest()` (lines 292–302) **only** removes entries where `textureId == null` (failed loads) — loaded GPU textures are **never evicted or destroyed**! Also uses `cacheKey.hashCode()` for `Identifier`, risking collisions, and calls `Thread.ofVirtual()` without Android Java launcher verification. |
| **Cosmetics UI & Sync** | **UI-Only / Manifest-Only** | `CosmeticsScreen.java` (402L) fetches catalog/owned/favorites/equipped from bootstrap, toggles equip/favorite via `CosmeticsApi` (`/api/cosmetics/equip`, `/api/cosmetics/favorite`), and writes `abyss_wardrobe/cosmetics_manifest.json` + `cosmetics.json`. | **Zero 3D cosmetic rendering inside `abyss-essentials`.** Relies on separate `abyss_wardrobe` mod. Bundled `public/assets/mods/abyss-wardrobe-1.21.4-1.2.1.jar` is 22 KB with cape mixins only (`AbstractClientPlayerEntityMixin`, `GameMenuScreenMixin`). Launcher downloads `v1.8.0` externally (`electron/main.cjs:948`). |
| **Emotes** | **Partially Implemented (Particle Burst Only)** | `CosmeticsManager.java:38-45,175-199` defines 6 presets (`emote_cosmic_wave`, `emote_void_backflip`, `emote_magma_flex`, `emote_soul_salute`, `emote_sakura_bow`, `emote_victory_spark`). Triggers `client.player.swingHand(MAIN_HAND)` + 20 local vanilla particles + action-bar text. | Client-side only — other players cannot see it. No skeletal/keyframe body animation. Even `Void Backflip` and `Sakura Bow` only spawn particles and show text! |
| **3D Cosmetics Engine (In-Mod)** | **Not Implemented** | Only exists in **Electron/Three.js** (`src/lib/abyssCosmeticsEngine.js`) for the desktop launcher preview UI. | No Java `GeoModel`, `FeatureRenderer`, Blockbench `.geo.json` loader, or `ModelCache` exists in `mods/abyss-essentials`. |
| **Animated Pets** | **Not Implemented** | Catalog metadata exists in `src/lib/localAbyssCatalog.js` (`pet_mini_phoenix`, `pet_shadow_wolf`, `pet_shoulder_dragon`, `pet_floating_wisp`, `pet_mini_spirit`, `pet_mini_bee`, `pet_cyber_robot`, `pet_baby_slime`, `pet_mini_bat`, `pet_magical_fox`). | Zero pet code, entity renderer, follow physics, or pet animation state machine in `mods/abyss-essentials`. |
| **Customization Studio & Theme Engine** | **Not Implemented** | Screens hardcode Obsidian/Magma ARGB ints (`0xF3151112`, `0xFFFF5B24`, `0xFF22D3EE`, etc.). | No `AbyssTheme`, theme switcher, live 3D studio preview, color customization, or custom JSON theme loader. |
| **Multiplayer Visual Sync (Cosmetics/Pets/Emotes)** | **Not Implemented** | Only local manifest write + portal equip REST call exist. | No real-time peer sync protocol, no visibility settings, no remote player state cache. |
| **Android Java Launcher Compatibility** | **Partially Designed / Untested** | `PlatformSupport.java` detects `ANDROID_ROOT`, `ANDROID_DATA`, `dalvik`/`art`, and shows a foreground hosting advisory. Pure-JVM stores avoid AWT/Swing. | **Zero real-device testing performed.** No touchscreen layout scaling, no performance profiles, no virtual-thread/OpenGL ES/Zink validation. |

---

## 3. Summary of Verified Bugs & Build Warnings

| ID | Severity | Location | Issue |
| --- | --- | --- | --- |
| `SEC-01` | **High** | `connection/RelayConnectionProvider.java:354-358` | `SSLSocket` created via `SSLSocketFactory.getDefault()` + `connect()` + `startHandshake()` does **not** set `SSLParameters.setEndpointIdentificationAlgorithm("HTTPS")` — TLS hostname verification is disabled on the Java relay client. |
| `DB-01` | **High** | `supabase/migrations/20261227_phase34_parties_and_fks.sql:93-102` | `party_members_select_same_party` RLS policy queries `public.party_members` recursively (`42P17` error in PostgreSQL). |
| `GPU-01` | **Medium** | `ui/ScreenshotManagerScreen.java:118` | `textureCache.dispose(client)` only runs in `close()`, not `removed()`, leaking GPU textures if screen is replaced directly. |
| `GPU-02` | **Medium** | `ui/PlayerHeadRenderer.java:292-302` | `evictOldest()` only evicts failed entries (`textureId == null`), never loaded GPU textures — unbounded GPU memory growth; `hashCode()` ID collisions possible. |
| `SEC-06` | **Medium** | `world/WorldInviteInbox.java:84,345` | `REVOKED_MESSAGE_IDS.clear()` at 128 items permits replay of revoked IDs; `SEEN_MESSAGE_IDS` grows unboundedly. |
| `PERF-01` | **Medium** | `ui/AccountSwitcherScreen.java:101` | Calls `PortalSession.read()` (disk I/O) on every rendered frame inside `render()`. |
| `IMG-01` | **Low** | `screenshots/ScreenshotTextureCache.java:173`, `ui/PlayerHeadRenderer.java:173` | `NativeImage.read(...)` called without pre-checking PNG IHDR width/height limits (decompression bomb risk). |
| `DEAD-01` | **Low** | `ui/PlainText.java` | `PlainText.fromUntrusted` exists but has **0 usages** anywhere in `mods/abyss-essentials/src/`. |
| `DEP-01` | **Low** | `notify/NotificationService.java:16,40` | Uses deprecated `HudRenderCallback` instead of `HudLayerRegistrationCallback`. |
| `BLD-01` | **Low** | `mods/abyss-essentials/build.gradle:31,39` | Two Gradle 10 deprecation warnings (`exceptionFormat 'full'` and execution-time `Task.project`). |
| `LIC-01` | **Medium** | Repository root & `mods/abyss-essentials/` | No `LICENSE` file found despite `fabric.mod.json` declaring `GPL-3.0-or-later`. |
| `VER-01` | **Medium** | `public/assets/mods/` vs `electron/main.cjs:948,1083` | Bundled `abyss-wardrobe-1.21.4-1.2.1.jar` differs from launcher auto-download `v1.8.0` (no SHA-256 checksum pinning seen in `main.cjs`). |

---

## 4. Exact Build & Test Record

```text
Command:  ./gradlew build --no-daemon --warning-mode=all
Cwd:      mods/abyss-essentials
Java:     OpenJDK 21.0.13.0.3+1-1-24.04.1-Ubuntu
Gradle:   9.5.0 (Fabric Loom 1.16.3, Yarn 1.21.4+build.8, Fabric API 0.119.4+1.21.4)
Result:   BUILD SUCCESSFUL in 1m 20s
```

| Test Suite | Total | Passed | Failed | Skipped | Notes |
| --- | :---: | :---: | :---: | :---: | --- |
| `AccountStoreTest` | 3 | 3 | 0 | 0 | Offline UUID, username regex, persistence without secrets |
| `PortalApiAndStateTest` | 3 | 3 | 0 | 0 | HTTPS same-host pinning, Retry-After, WorldHostingState |
| `ConnectionManagerTest` | 6 | 5 | 0 | **1** | `javaHostAndMultipleGuestsForwardThroughGoRelayBinary` skipped (no `/tmp/abyss-relay`) |
| `AddressValidatorTest` | 28 | 28 | 0 | 0 | Injection, malformed host/port, IPv6, Playit/Tailscale/ZeroTier/LAN |
| `ScreenshotStoreTest` | 4 | 4 | 0 | 0 | List/sort/filter/IHDR, traversal & reserved names, rename/delete |
| `WorldInviteInboxTest` | 9 | 9 | 0 | 0 | 3 scopes, TTL/expiry, auth, revocation, dedup, cap |
| **Total** | **53** | **52** | **0** | **1** | No tests modified or hidden |
