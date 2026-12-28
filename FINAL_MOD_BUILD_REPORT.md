# Abyss Essentials — Final Mod Build, QA & Delivery Report

**Date:** 2026-12-28 (UTC)  
**Repository:** `https://github.com/Abhayni/AbyssEssentials`  
**Build Command:** `./gradlew clean test build --no-daemon` (in `mods/abyss-essentials/`)  
**Build Result:** **`PASS` (`BUILD SUCCESSFUL in 42s`, `8 actionable tasks: 8 executed`)**

---

## 1. Distributable Release JAR
| Field | Verified Value |
| --- | --- |
| **Release Copy Path** | `release/abyss-essentials-0.1.0/abyss-essentials-1.21.4-0.1.0.jar` |
| **Gradle Source Path** | `mods/abyss-essentials/build/remapped/abyss-essentials-1.21.4-0.1.0.jar` |
| **SHA-256** | `419949c92c2ca1e9458ed40a27fb94b749857ed931c038ff91fee943e19f598e` |
| **File Size** | `305,028` bytes (`296 KB`) |
| **Build Timestamp** | `2026-12-28 09:56:38 UTC` |
| **Mod ID / Version** | `abyss_essentials` / `0.1.0` |
| **Minecraft Version** | `~1.21.4` (Yarn `1.21.4+build.8`) |
| **Java / Bytecode** | `Java >= 21` (bytecode major `65`) |
| **Fabric Loader / API** | `fabricloader >= 0.20.1` · `fabric-api *` (built against `0.119.4+1.21.4`) |
| **ZIP / Contents Check** | `ZIP_TEST: OK`, `124` entries, `97` classes, `0` duplicates, `0` dev/test files, `0` nested JARs, `0` AWT/Swing hits, `0` secrets |
| **Remapped Mixins (`javap -v`)** | `ScreenInvoker` → `Lnet/minecraft/class_437;` `method_37063` · `MinecraftClientAccessor` → `Lnet/minecraft/class_310;` `field_1726` |
| **Stale Bundle Note** | `public/assets/mods/abyss-essentials-1.21.4-0.1.0.jar` is now **synced** to this exact release JAR (identical SHA-256). |

---

## 2. Exact Test Suite Results
| Suite | Result | Time | Status |
| --- | --- | --- | --- |
| **Go Relay (`go vet` + `go test -race -count=1`)** | **`7/7` PASS** (0 warnings) | `1.068s` | **PASS** |
| **Node Backend (`node --check` + `node --test`)** | **`9/9` PASS** (incl. live Go relay, JWT, SSE, friends-only, signaling) | `2.365s` | **PASS** |
| **Java Fabric Mod (`./gradlew clean test build --no-daemon`)** | **`63/63` PASS** (`0` skipped, `0` failed, `0` errors; incl. `PortalAuthAndSessionTest` `4/4`) | `42s` | **PASS** |
| **Client Startup (Live Minecraft 1.21.4 Window)** | Headless Linux VM (no GPU / MC launcher auth) | — | **BLOCKED** |

---

## 3. Honest Feature Regression Status
| Area | Feature | Status | Evidence |
| --- | --- | --- | --- |
| **AUTH** | In-game login (`AbyssLoginScreen`: ID/Password + Session Token, `PortalAuthClient`, Edge Function URL path-prefix support, zero passwords saved) | **PASS** (`PortalAuthAndSessionTest` `4/4`) / **NOT_RUN** (GUI) | Verified HTTPS-only, `0600` session file, auto-prompt on missing/expired session |
| **SOCIAL** | Friends, requests, accept/reject, blocking, profiles, DMs | **NOT_RUN** (UI/live) / **PASS** (backend `9/9`, hosted DB `0` lints) | Live portal `abyss-api` healthy (`200`), auth `401`; in-game GUI untested |
| **SOCIAL** | Parties | **PASS** (backend `9/9`) / **BLOCKED** (live portal `404`) | Live `/api/party` returns `404` |
| **COSMETICS** | Metadata catalog / local manifest / 6 particle emotes | **NOT_RUN** (GUI) | Client UI & particle burst only (no real 3D models/pets/sync yet) |
| **COSMETICS** | 3D models, textures, animations, pets, Customization Studio | **NOT_RUN** (not implemented in `0.1.0`) | Planned in earlier Phase 1 architecture audit |
| **SCREENSHOTS** | Store, search, sort, rename, favorite, safe delete | **PASS** (`ScreenshotStoreTest` `4/4`) / **NOT_RUN** (GUI) | `Util.getOperatingSystem().open(...)` desktop-oriented |
| **MULTIPLAYER** | Host world, invite, revoke, expiry, dedup, auth | **PASS** (`WorldInviteInboxTest` `9/9`, `node` `9/9`) | Live portal `/api/world-share/*` returns `404` |
| **MULTIPLAYER** | P2P transport, ICE/STUN, peer auth, 128 KiB TCP bridge | **PASS** (`P2PNetworkingTest` `6/6`) | Real separate-network NAT **BLOCKED** |
| **MULTIPLAYER** | Go relay fallback, disconnect/reconnect | **PASS** (Go `7/7`, Java `ConnectionManagerTest` `6/6`) | Public relay deploy deferred (`BLK-03`/`BLK-04`) |
| **ACCOUNTS** | Offline profile store (zero passwords/tokens) | **PASS** (`AccountStoreTest` `3/3`) / **NOT_RUN** (live swap) | Needs manual MC client test |

---

## 4. Windows & Android Compatibility
- **Windows PC (Java 21):** **PASS** (static/bytecode/build verified; manual GUI launch pending).
- **Android Java Launchers (`ARM64`):** **PASS** (static: zero AWT/Swing, zero native `.so`/`.dll` libs, `1,185 B` mobile-MTU-safe UDP datagrams, bounded queues) / **BLOCKED** (physical Android device test not run). Note: `ScreenshotManagerScreen` uses `Util.getOperatingSystem().open(...)` for Open File/Folder (desktop-oriented).

## 5. Known Bugs / Hygiene Notes
- `NotificationService.java` uses deprecated Fabric `HudRenderCallback` (works on `1.21.4`, non-blocking).
- `build.gradle:31` triggers Gradle 10 deprecation notice (`exceptionFormat 'full'`).
- Root `LICENSE` file is missing from repo/JAR despite `fabric.mod.json` declaring `GPL-3.0-or-later`.
- `public/assets/mods/abyss-essentials-1.21.4-0.1.0.jar` is now updated to match `release/abyss-essentials-0.1.0/abyss-essentials-1.21.4-0.1.0.jar`.

## 6. Release Package Contents (`release/abyss-essentials-0.1.0/`)
- `abyss-essentials-1.21.4-0.1.0.jar` (`305,028` bytes)
- `SHA256SUMS.txt` (`sha256sum -c` verified OK)
- `INSTALLATION_GUIDE.md`
- `TEST_RESULTS.md`
- `DEPENDENCIES.md`
- `RELEASE_NOTES.md`

## 7. Manual Testing Still Required
1. Install in Minecraft `1.21.4` + Fabric Loader `>=0.20.1` + Fabric API and confirm clean startup & mixin application.
2. Press `O`/`H`/`G` or click **Abyss Login** on the Multiplayer screen and verify in-game sign-in (ID/Password on `https://abyss-launcher.cloud.run` or Session Token mode).
3. Open Pause Menu (`Abyss Friends`, `World Host`), Multiplayer (`Accounts`, `Friend Worlds`), and test all 11 keybinds (`O/I/J/U/H/Y/G/B/K/[/]`).
4. Test `Screenshot Manager` and `Account Switcher` (offline profile switch + Restore Main).
5. Once `BLK-03`/`BLK-04`/`BLK-05` go live, test real Windows↔Windows and Windows↔Android cross-network gameplay.
