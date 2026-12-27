# Abyss Essentials — Phase 1 Existing Feature Audit

**Audit Date:** 2026-12-27  
**Build Command:** `./gradlew build --no-daemon --warning-mode all` (in `mods/abyss-essentials/`)  
**Exact Build Result:** **`BUILD SUCCESSFUL in 17s`** (`7 actionable tasks: 7 up-to-date`)  
**Rule Applied:** UI existence ≠ working feature. Every row separates **code status**, **runtime/test status**, and **live backend status**.

---

## 1. Feature Classification Matrix

### 1.1 Fully Implemented & Headless-Tested (Local Client)
| Feature | Key Classes | Evidence | Caveat |
| --- | --- | --- | --- |
| Remappable Keybinds (11 keys) | `AbyssEssentialsClient`, `en_us.json` | Registered via Fabric `KeyBindingHelper` (`O/I/J/U/H/Y/G/B/K/[/]`). | No visual in-game verification in this headless VM. |
| Address Validation & Injection Defense | `net/AddressValidator` | **28/28** `AddressValidatorTest` PASS (`0.263s`). | None. |
| World Invite Inbox (Expiry, Revoke, Dedup, Auth) | `world/WorldInviteInbox` | **9/9** `WorldInviteInboxTest` PASS (`0.05s`). | Requires live backend for cross-device push. |
| Screenshot File Operations (Store, Rename, Fav, Delete, IHDR) | `screenshots/ScreenshotStore` | **4/4** `ScreenshotStoreTest` PASS (`0.07s`). | `ScreenshotManagerScreen` GUI + Open File button not visually tested. |
| Offline Account Profile Store | `accounts/AccountStore` | **3/3** `AccountStoreTest` PASS (`0.239s`); zero passwords/tokens stored. | `AccountSwitcherScreen` + `MinecraftClientAccessor` swap not tested in live MC client. |
| Portal Config & Session Validation | `api/PortalApi`, `auth/PortalSession` | **3/3** `PortalApiAndStateTest` PASS (`0.04s`). | Enforces `https://`, rejects `userInfo`, caps token at `8192` chars. |
| Player Head Rendering (Async HTTPS + Fallback) | `ui/PlayerHeadRenderer` | Host allowlist, `Redirect.NEVER`, `512 KB` cap, `128`-entry LRU, initial avatar fallback. | Live image rendering in GUI not visually tested. |
| Local Direct LAN Detection & Connection Manager | `connection/*` | **5/6** `ConnectionManagerTest` PASS (`0.067s`); 1 skipped (see §3). | Real LAN two-client Minecraft test not performed here. |

### 1.2 Partially Implemented (Code-Complete, Missing Live Deployment or Device Verification)
| Feature | Key Classes | What Works | What Is Missing / Blocked |
| --- | --- | --- | --- |
| Friends, Requests & DM Chat | `friends/FriendsApi`, `chat/ChatApi`, `ui/AbyssFriendsScreen` | Full client REST wrapper & 4-tab UI; `PlainText.fromUntrusted`. | Live `https://abyss-launcher.cloud.run` auth returns `HTTP 401` without signed-in session; backend routes unverified end-to-end. |
| Parties | `party/PartyApi`, `party/PartyState`, `ui/AbyssFriendsScreen` | Client state & UI; reference Node backend (`backend-world-share/`) + SQL migration exist locally. | Live `/api/party` returns **`HTTP 404`**; SQL migration not applied to prod Supabase. |
| World Hosting & One-Click Join (`H` / `Y`) | `world/*`, `connection/*`, `ui/WorldHostingScreen`, `net/ServerJoinHelper`, `relay-server/`, `backend-world-share/` | Complete Go TLS TCP mux relay (`6/6 -race` PASS in earlier run), Node backend (`4/4` PASS in earlier run), fail-closed TLS client proxy, invite popup + `Y` join. | Relay **not deployed**, live `/api/world-share/*` returns **`HTTP 404`**, live classification remains **`LOCAL ONLY`**. |
| Screenshot Manager GUI | `screenshots/ScreenshotTextureCache`, `ui/ScreenshotManagerScreen` | Async thumbnail loader, LRU disposal, paging, detail view, copy path, confirm-delete. | Zero live Minecraft GUI rendering or Windows/Android `Open File` tests. |
| In-Game Account Switcher GUI | `ui/AccountSwitcherScreen`, `mixin/MinecraftClientAccessor` | In-memory boot session restore, add/remove/switch offline profiles while disconnected. | Not tested in live Minecraft 1.21.4 client; Microsoft OAuth switching stays launcher-only (by design). |
| Toast & Invite Popup HUD | `notify/NotificationService`, `notify/NotificationPrefs` | DND toggle (`]`), invite popup with 1-click `[Y]` hint. | Uses **deprecated `HudRenderCallback`** (`NotificationService.java:16,40`). |
| Android Compatibility Layer | `connection/PlatformSupport` | Detects Android launcher environment heuristically and documents plan (`docs/android-integration-plan.md`). | Zero real Android device (Pojav/Zalith/AbyssLauncher) tests executed. |

### 1.3 UI-Only / Metadata-Only (Misleading if Assumed Complete)
| Feature | Key Classes | Actual Runtime Reality |
| --- | --- | --- |
| Cosmetics Catalog & Equip (`G`) | `cosmetics/CosmeticsApi`, `cosmetics/CosmeticsManager`, `ui/CosmeticsScreen` | **Metadata & local manifest sync only.** Writes `abyss_wardrobe/cosmetics_manifest.json` & `cosmetics.json` and posts `/api/cosmetics/equip`, **but `abyss_essentials` renders ZERO 3D models, capes, wings, hats, or textures in-world!** Relies on separate `AbyssWardrobeMod` if installed. |
| Emotes (`B` & Quick Emotes) | `cosmetics/CosmeticsManager.playEmote` | **Client-side only.** Spawns 20 vanilla particles + optional `swingHand(MAIN_HAND)` + action bar text. **No skeletal/bone animation, no emote wheel, no camera/body pose, and other players CANNOT see it.** |
| Pet Category Filter in `CosmeticsScreen` | `CosmeticsManager.matchesCategory` (`case "pets"`) | Filter tab exists (`slot.contains("pet")`), **but zero pet models, followers, states, or animations exist.** |

### 1.4 Not Implemented
- **Theme Engine:** Zero theme abstraction — **282 hardcoded `0xAARRGGBB` literals** across `ui/` and `notify/`.
- **3D Model Rendering Engine:** No `.geo.json` parser, no `ModelPart` builder, no `FeatureRenderer`, no model cache, no GPU budget controller inside `abyss_essentials`.
- **3D Cosmetics Rendering:** Capes, wings, hats, glasses, backpacks, auras not rendered in `abyss_essentials`.
- **Animated Pets & Pet Animation Engine:** Not started.
- **Skeletal Player Emote & Animation Engine:** Not started (`IDLE`, `WALKING`, `RUNNING`, `FLYING`, `SITTING`, `SLEEPING`, `DANCING` state machine missing).
- **Customization Studio:** Only basic slot-list `CosmeticsScreen` exists (no 3D rotatable player preview, no presets, no color/scale sliders, no live animation scrubber).
- **Multiplayer Visual Synchronization:** Zero packet/WebSocket/relay protocol for sharing equipped cosmetics, active pets, emotes, or animation states between players.
- **PC & Android Quality Profiles:** No `High Quality` / `Balanced` / `Low-End` profile switcher, no distance culling, no texture VRAM cap for 3D assets, no touch-scaled UI sizing.

### 1.5 Broken / Stale / Warnings
| Issue | Severity | Location | Exact Evidence |
| --- | --- | --- | --- |
| Live relay & backend routes missing | **High (blocker for global MP)** | `https://abyss-launcher.cloud.run` | `/api/world-share/*` and `/api/party` return `HTTP 404`. |
| Gradle 10 deprecation warning | Low | `mods/abyss-essentials/build.gradle:31` | `exceptionFormat 'full'` uses deprecated Groovy space assignment (should be `exceptionFormat = 'full'`). |
| Deprecated Fabric HUD API | Medium | `notify/NotificationService.java:16,40` | `HudRenderCallback` is deprecated in Fabric API `0.119.4+1.21.4`. |
| Bundled Wardrobe jar version drift | Medium | `public/assets/mods/` vs `electron/main.cjs` | Local bundle has `abyss-wardrobe-*-1.2.1.jar` while `electron/main.cjs:948,1083` downloads `v1.8.0` (and stale comments on lines 815/840 still say `v1.2.1`). |
| Cross-repo duplication | Medium | `Abhayni/AbyssWardrobeMod` | Both mods define Friends, Party, Screenshots, Notifications, and Cosmetics UI. |
| Missing `LICENSE` file | Medium (legal hygiene) | Repo root & `mods/abyss-essentials/` | `fabric.mod.json` declares `GPL-3.0-or-later`, but `LICENSE` file does not exist (`ls: cannot access`). |
| Backend route prefix mismatch | Medium | `Abhayni/AbyssBackend` vs `PortalApi` | Backend uses `/api/v1/*`; mod/portal expects `/api/world-share/*`, `/api/party/*`, `/api/cosmetics/*`. |
| No live Minecraft client integration tests | Medium (QA gap) | Test suite | All 6 test suites are headless JUnit 5 JVM tests; zero client rendering/GUI GameTests. |

---

## 2. Exact Gradle Build & Test Results

### 2.1 Build Execution
```text
Command: ./gradlew build --no-daemon --warning-mode all
Outcome: BUILD SUCCESSFUL in 17s
Tasks:   7 actionable tasks: 7 up-to-date
Output:  mods/abyss-essentials/build/remapped/abyss-essentials-1.21.4-0.1.0.jar (240K / 244,822 B copied in public/assets/mods/)
Warnings:
  - build.gradle:31: Gradle 10 deprecation (exceptionFormat 'full' -> exceptionFormat = 'full')
  - NotificationService.java:16,40: HudRenderCallback deprecated in Fabric API 0.119.4+1.21.4
```

### 2.2 Latest JUnit 5 Test XML Totals (Verified Directly from `build/test-results/test/TEST-*.xml`)
| Test Suite | Total | Passed | Skipped | Failed | Errors | Time |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| `AccountStoreTest` | 3 | 3 | 0 | 0 | 0 | `0.239s` |
| `PortalApiAndStateTest` | 3 | 3 | 0 | 0 | 0 | `0.040s` |
| `ConnectionManagerTest` | 6 | 5 | **1** | 0 | 0 | `0.067s` |
| `AddressValidatorTest` | 28 | 28 | 0 | 0 | 0 | `0.263s` |
| `ScreenshotStoreTest` | 4 | 4 | 0 | 0 | 0 | `0.070s` |
| `WorldInviteInboxTest` | 9 | 9 | 0 | 0 | 0 | `0.050s` |
| **TOTAL** | **53** | **52** | **1** | **0** | **0** | **`0.729s`** |

- **Exact Skipped Test Reason:** `ConnectionManagerTest.javaHostAndMultipleGuestsForwardThroughGoRelayBinary()` — `TestAbortedException: Assumption failed: Go relay binary not present at /tmp/abyss-relay` (passed in earlier session when `/tmp/abyss-relay` was compiled; binary was cleaned up afterward).
- **Separate Go & Node Test Suites (not re-run in this read-only audit; prior session verified):** `relay-server/` `6/6 -race` PASS (`1.078s`), `backend-world-share/` `4/4` PASS (`2.48s`).
