# Abyss Essentials — Complete Master Report

**Date:** 2026-12-27  
**Repository:** `/home/antigravity/Abhayni/AbyssEssentials` (`Abhayni/AbyssEssentials`, PRIVATE, `main`, HEAD `1697fdd` + local uncommitted changes)  
**Main Portal / Backend URL:** `https://abyss-launcher.cloud.run`  
**License / Pricing:** 100% FREE forever (GPL-3.0 declared; note root `LICENSE` file still missing). No VIP, premium, ads, or subscriptions.  
**Target Minecraft Version:** Fabric `1.21.4` (Java 21)

---

## 1. Executive Summary & Current Status

- **Current Live Deployed Classification:** **`LOCAL ONLY`** *(+ manual Playit.gg / Tailscale / ZeroTier + DM Invite fallback for remote play)*
- **Why NOT `GLOBAL WITH RELAY` yet?**
  1. Live backend endpoints `/api/world-share/health`, `/api/world-share`, and `/api/party` return **`HTTP 404`** on `https://abyss-launcher.cloud.run`.
  2. The dedicated Go TCP relay (`relay-server/`) is built and tested locally on loopback, **not deployed** (`abyss-relay.fly.dev` has `NO_DNS`, `relay.abyss-launcher.cloud.run:25570` is `CLOSED/TIMEOUT`).
  3. Zero physical cross-network Minecraft sessions (`Windows ↔ Windows`, `Windows ↔ Android`, `Wi-Fi ↔ mobile data`) have been run from this headless Linux VM.
- **What IS ready & verified in code today:**
  - All Phase 1–4, 3.1, 3.3, and Global Phase 1 (`BUG-1`–`BUG-10`) features compile cleanly.
  - Go TCP Relay: **6/6 tests PASSED** with `-race` (`1.090s`).
  - Fabric Mod: **`BUILD SUCCESSFUL in 25s`**, **46/46 JUnit 5 tests PASSED** (`0` skipped, `0` failures), including a **live Java ↔ Go relay loopback test**.
  - Bundled JAR updated: `public/assets/mods/abyss-essentials-1.21.4-0.1.0.jar` (**`194 KB`**).
  - Electron & Portal Client JS syntax: **`JS_SYNTAX_OK`**.
- **Git / Infra Safety:** All edits remain **local and uncommitted**. Zero production deployments, zero live database migrations, and zero `git push` actions have been executed.

---

## 2. Complete Phase & Feature Progress

| Phase | Feature | Code Status | Live Deployed? | Real MC Cross-Net Tested? |
| :--- | :--- | :--- | :--- | :--- |
| Portal Wiring | Default `https://abyss-launcher.cloud.run` in `electron/main.cjs`, `src/App.jsx`, `src/pages/SettingsPage.jsx` | Complete | Portal online (`401` unauth) | N/A |
| Keybinds | 9 remappable in-game keybinds (`Options → Controls → Key Binds → Abyss Essentials`) | Complete | Client-side | Pending GUI test |
| Phase 1 | Player Heads (`PlayerHeadRenderer`) & Join Server (`ServerJoinHelper`) | Complete | Client-side | Pending GUI test |
| Phase 2 | Parties UI & API client (`PartyApi`, `PartyState`, 4-tab `AbyssFriendsScreen`) | Complete | **No** (`/api/party` → `404`) | No |
| Phase 3 / 3.1 | World Hosting, Free Tunnel + DM Invite, bottom-right popups, `Y` key, 3 scopes (`INVITE_ONLY`/`FRIENDS_ONLY`/`PUBLIC_FRIENDS`), max players `2..16` (default `8`), pause/kick/revoke, `AddressValidator`, `PortalApi` hardening | Complete | DM path uses live `/api/messages/*` | Unit-tested only |
| Phase 4 | Cosmetics & Emotes (`CosmeticsApi`, `CosmeticsManager`, `CosmeticsScreen`, 6 free quick emotes, Wardrobe detection) | Complete | Uses portal cosmetics API | Pending GUI test |
| Phase 3.3 | Auto 1-click Hosting (`AbyssConnectionManager` + Go TCP Relay + Supabase metadata SQL + API spec) | Complete | **No** (undeployed) | Loopback only |
| Global Audit | Read-only audit + live endpoint/DNS/TCP probes (`GLOBAL_MULTIPLAYER_AUDIT.md`) | Complete | — | Live probes ran |
| Global Phase 1 | Critical fixes **`BUG-1` through `BUG-10`** (`CHANGELOG_GLOBAL_MULTIPLAYER.md`) | **Complete** | **No** (awaiting Phase 2/3 gate) | Loopback + Unit |
| Phase 5 | Screenshot Manager | **Not started** | — | — |
| Phase 6 | In-Game Account Switcher | **Not started** | — | — |

---

## 3. Remappable In-Game Keybinds

Defined in `mods/abyss-essentials/src/main/resources/assets/abyss_essentials/lang/en_us.json` and `AbyssEssentialsClient.java` (all saved in Minecraft's `options.txt`):

| Default Key | Action | Translation Key |
| :--- | :--- | :--- |
| `O` | Open Friends | `key.abyss_essentials.open_friends` |
| `I` | Open Friend Requests | `key.abyss_essentials.open_requests` |
| `J` | Open Party | `key.abyss_essentials.open_party` |
| `U` | Open Chat | `key.abyss_essentials.open_chat` |
| `H` | Open World Hosting | `key.abyss_essentials.open_world_host` |
| `Y` | Join Latest World Invite (DM **or** Relay) | `key.abyss_essentials.join_world_invite` |
| `G` | Open Cosmetics & Emotes | `key.abyss_essentials.open_cosmetics` |
| `B` | Play Quick Emote | `key.abyss_essentials.play_emote` |
| `]` | Toggle Do Not Disturb | `key.abyss_essentials.toggle_dnd` |

---

## 4. Connection Architecture (Supabase vs Relay Separation)

- **Supabase (Auth, DB, RLS):** Stores **metadata ONLY** (`world_sessions`, `world_invitations`, `world_session_guests`, `world_session_events`). **Never** relays raw Minecraft TCP gameplay packets.
- **Dedicated Go 1.24 TCP Relay (`relay-server/`):**
  - `:25569` — Host Control Tunnel (outbound TLS; `HOST_HELLO <hostToken>`, 9-byte binary mux: `[1B type][4B streamId][4B len ≤ 32768][payload]`)
  - `:25570` — Single-port Guest Gateway (TLS; `GUEST_HELLO <guestToken>`, bridged to host local LAN port via guest loopback proxy `127.0.0.1:<ephemeral>`)
  - `:8080` — Public Health (`GET /healthz`)
  - `RELAY_ADMIN_ADDR` (optional separate private port, e.g. `127.0.0.1:9090`) — Authenticated admin `POST /internal/sessions/<sid>/stop` & `POST /internal/sessions/<sid>/kick/<guestUid>` (requires `RELAY_ADMIN_SECRET` ≥32 bytes)
- **Fail-Closed Security:** Both Go server and Java client refuse unencrypted TCP for non-loopback hosts. Tokens are HMAC-SHA256, short-lived, single-use (`jti`), constant-time verified, and wiped from memory on stop.
- **No UPnP / No Router Hacks:** Zero automatic port-forwarding or silent app installs.

---

## 5. User Flows

### Host Flow
1. Open singleplayer world → `Abyss Friends` (`O`) → **Host World** (or press `H`).
2. Click **Host World** → **Confirm Host?** (explicit consent required).
   - Opens local LAN port and **automatically starts Abyss Relay** when backend + relay are available (enabling `relayOnlyMode` to block direct non-loopback public Wi-Fi joins).
   - If backend returns `404` / relay offline, gracefully falls back to **Free Tunnel + DM Invite** mode (Playit.gg / Tailscale / ZeroTier).
3. Select friends → **Invite** (or **Invite Party**).
4. Controls available: **Pause / Resume Joins**, **Max Players (`-`/`+`, 2..16 default 8)**, **Perm (`Invite Only` / `Friends Only` / `Public Friends`)**, **Kick**, **Revoke**, **Stop** (auto-cleans on exit).

### Friend / Guest Flow
1. Receive actionable **bottom-right 15s popup** (works for **both** DM invites and backend relay invites) → press **`Y`** for 1-click join.
2. Or open **Host World → Worlds** / **Multiplayer → Friend Worlds (count)** → click **Join / Accept**.
3. Mod validates invite via `/api/world-share/join`, starts local TLS loopback proxy if relayed, and connects Minecraft automatically with zero manual IP/port entry (once Phase 2 & 3 are deployed).

---

## 6. Global Phase 1 Critical Fixes (`BUG-1` through `BUG-10`)

| Bug ID | Issue | Fix Applied | Verification |
| :--- | :--- | :--- | :--- |
| `BUG-1` | `Y` key & bottom-right popup ignored backend relay invites | Added `RelayInvite` store, `latestAny()`, `totalCount()` in `WorldInviteInbox`, bottom-right popup in `NotificationService`, and relay join in `AbyssEssentialsClient` | `WorldInviteInboxTest` **9/9 PASS** |
| `BUG-2` | Guest proxy closed on 1 socket; reconnect hit dead port | Added zero-byte readiness probe skipping in `RelayConnectionProvider` + `ServerJoinHelper.joinRelayed()` fresh-token reconnect handler | Live Java ↔ Go loopback test w/ probe **PASS** |
| `BUG-3` | Host network switch only sent heartbeat (no tunnel reopen) | Added `POST /api/world-share/refresh-host-token`, `intentionalStop` / `onUnexpectedDisconnect`, and bounded 3-attempt `attemptHostRelayRecovery()` | Compiled cleanly; needs backend route + live test |
| `BUG-4` | No single-guest relay kick mapping | Added `uidToStream` map + `POST /internal/sessions/<sid>/kick/<guestUid>` in `relay.go` + `kickGuestByName()` in `WorldHostingHelper` | Go `TestRelayAdminKickSingleGuestAndSeparateAdminListener` **PASS** |
| `BUG-5` | Head-of-Line blocking & public admin route in `relay.go` | Added bounded `64`-chunk per-guest send queue + writer goroutine (`5s` deadline), non-blocking enqueue, race-free `closeConn()` counter, optional `RELAY_ADMIN_ADDR` | Go `TestRelaySlowGuestDoesNotBlockOtherGuests` (`-race`) **PASS** |
| `BUG-6` | SQL `SECURITY DEFINER` function executable by public | Added `revoke execute ... from public, anon, authenticated;` and `grant execute ... to service_role;` in migration SQL | Ready for live Supabase review |
| `BUG-7` | `openToLan` binds `0.0.0.0` on public Wi-Fi | Added `relayOnlyMode` guard in `ServerPlayConnectionEvents.JOIN` rejecting non-loopback direct LAN joins | Compiled cleanly; live Wi-Fi test pending |
| `BUG-8` | Host flow took 4 clicks across 2 separate buttons | Unified **`Host World` → `Confirm Host?`** auto-opens LAN and starts relay if available | Compiled cleanly; live GUI test pending |
| `BUG-9` | Electron launcher lacked `world-share` API helpers | Added HTTPS-pinned `worldShare` methods in `src/lib/abyssPortalClient.js` | `node --check` **PASS** |
| `BUG-10` | Companion Android launcher repo missing foreground service | Documented concrete integration spec in `docs/android-integration-plan.md` | Needs `Abhayni/AbyssLauncher` repo |

---

## 7. Live Production Probes (Verified 2026-12-27)

| Endpoint / Host | Result | Latency | Meaning |
| :--- | :--- | :--- | :--- |
| `GET https://abyss-launcher.cloud.run/api/launcher/bootstrap` (unauth) | **`HTTP 401`** | `0.91s` | Portal is **live** and enforcing auth |
| `GET https://abyss-launcher.cloud.run/api/world-share/health` | **`HTTP 404`** | `2.86s` | Endpoint **not deployed** |
| `GET https://abyss-launcher.cloud.run/api/world-share` | **`HTTP 404`** | `0.87s` | Endpoint **not deployed** |
| `GET https://abyss-launcher.cloud.run/api/party` | **`HTTP 404`** | `0.90s` | Endpoint **not deployed** |
| `relay.abyss-launcher.cloud.run:25570` (TCP) | **`CLOSED/TIMEOUT`** | `3.0s` | Resolves to Cloud Run wildcard IPv6 (not a TCP relay) |
| `abyss-relay.fly.dev` (DNS) | **`NO_DNS`** | — | Fly.io relay **not deployed** |

---

## 8. Network Compatibility Matrix (10 Scenarios)

| # | Scenario | Status Today (Live) | Relay Needed? | Manual Setup Today? | Test Evidence |
| :--- | :--- | :--- | :--- | :--- | :--- |
| 1 | Same Wi-Fi | Partially Supported | No | Yes (LAN `IP:port` DM) | NOT TESTED live |
| 2 | Different Wi-Fi networks | Not Supported out-of-the-box | **Yes** | **Yes** (3rd-party tunnel) | NOT TESTED live (`404`/undeployed) |
| 3 | Home Wi-Fi ↔ Mobile data | Not Supported out-of-the-box | **Yes** (CGNAT) | **Yes** | NOT TESTED live |
| 4 | Mobile hotspot ↔ Wi-Fi | Not Supported out-of-the-box | **Yes** (CGNAT) | **Yes** | NOT TESTED live |
| 5 | Delhi ↔ Mumbai | Not Supported out-of-the-box | **Yes** (`bom`) | **Yes** | NOT TESTED live |
| 6 | India ↔ Another country | Not Supported out-of-the-box | **Yes** (multi-region) | **Yes** | NOT TESTED live |
| 7 | Windows host → Windows guest | Partially Supported (LAN/tunnel) | Yes (internet) | Yes (internet) | NOT TESTED (no Win PC) |
| 8 | Windows host → Android guest | Not Tested / Partially Supported | Yes (internet) | Yes (internet) | NOT TESTED (no device/repo) |
| 9 | Android host → Windows guest | Not Supported reliably | Yes | Yes | NOT TESTED (OS sleep/bg kill) |
| 10 | Android host → Android guest | Not Supported reliably | Yes | Yes | NOT TESTED (no device/repo) |

---

## 9. Latest Verified Build & Automated Test Results

### Go Relay (`relay-server/`)
- Command: `go test -race -v ./... && go build -o /tmp/abyss-relay .`
- Result: **6/6 PASS (`1.090s`, zero data races)**
  1. `TestRelayEndToEndMultipleGuestsAndHealth` — PASS (`0.01s`)
  2. `TestRelayRejectsExpiredInvalidReplayedAndWrongRoleTokens` — PASS (`0.00s`)
  3. `TestRelayEnforcesMaxGuestsAndHostDisconnectCleanup` — PASS (`0.00s`)
  4. `TestRelayBandwidthLimitAndAdminStop` — PASS (`0.01s`)
  5. `TestRelayAdminKickSingleGuestAndSeparateAdminListener` — PASS (`0.01s`)
  6. `TestRelaySlowGuestDoesNotBlockOtherGuests` — PASS (`0.02s`)

### Fabric Mod (`mods/abyss-essentials/`)
- Command: `./gradlew build --no-daemon`
- Result: **`BUILD SUCCESSFUL in 25s`** (`7 actionable tasks: 5 executed, 2 up-to-date`)
- **JUnit 5 Total: 46/46 PASS (`0` skipped, `0` failures, `0` errors)**
  - `PortalApiAndStateTest`: **3/3 PASS** (`0.118s`)
  - `ConnectionManagerTest`: **6/6 PASS** (`0.301s`) — includes live **`javaHostAndMultipleGuestsForwardThroughGoRelayBinary()`** (`0.242s`: 2 simultaneous guests, 48 KB multi-frame mux payload, zero-byte probe check, replay/expired/wrong-role rejection, credential wipe on stop)
  - `AddressValidatorTest`: **28/28 PASS** (`0.217s`)
  - `WorldInviteInboxTest`: **9/9 PASS** (`0.050s`)
- **JS Syntax:** `node --check src/lib/abyssPortalClient.js && node --check electron/main.cjs` → **`JS_SYNTAX_OK`**
- **Bundled Mod JARs in `public/assets/mods/`:**
  - `abyss-essentials-1.21.4-0.1.0.jar` — **`194 KB`** (freshly built)
  - `abyss-wardrobe-1.21.1-1.2.1.jar` — `22 KB` (pre-existing; note `electron/main.cjs` expects `1.8.0`)
  - `abyss-wardrobe-1.21.4-1.2.1.jar` — `22 KB` (pre-existing)
  - `abyss-wardrobe-1.21.11-1.2.1.jar` — `22 KB` (pre-existing)

---

## 10. Bandwidth & Infrastructure Cost Estimate (100% Free for Players)

| Usage Scenario | Typical Bandwidth | Est. Monthly Egress | Reference Infra Cost (Planning Only) |
| :--- | :--- | :--- | :--- |
| 1 active guest (survival) | ~150–400 kbps (~1.1–3.0 MB/min) | ~65–180 MB/hr | — |
| 4-player world (3 guests, 2 hr) | ~0.45–1.2 Mbps (bursts 1–2 Mbps) | ~0.4–1.1 GB/session | — |
| 100 × 2-hr sessions / month | — | ~40–110 GB/mo | Fly.io `shared-cpu-1x / 256MB` ~$2.19/mo + egress (~$0.02/GB NA/EU; APAC/India higher). AWS Lightsail: $3.50/mo (IPv6) / $5/mo (IPv4) w/ 1 TB transfer. |
| 1,000 × 2-hr sessions / month | — | ~400 GB–1.1 TB/mo | ~$5–$40+/mo depending on region egress |

- Fair-use default: **`60 MB/min` per session** prevents runaway bills/abuse without affecting normal survival gameplay.
- **No unlimited free relay traffic is promised** without funded infrastructure.

---

## 11. Security Review Summary

- **Zero Secrets in Mod/Launcher:** No Supabase service-role keys, `RELAY_SIGNING_SECRET`, or `RELAY_ADMIN_SECRET` embedded in client code.
- **Short-Lived Single-Use Tokens:** HMAC-SHA256 tokens (`jti`, `sid`, `role`, `uid`, `maxConn`, `maxBytesPerMin`, `exp`), constant-time verify, ≥32B secret enforced, replay/expired/wrong-role rejected.
- **Transport Encryption:** TLS required for all non-loopback hosts on both Go server and Java client.
- **RLS & Client Write Lock:** Supabase tables enable RLS with `(select auth.uid())`, revoke client `insert`/`update`/`delete`, and restrict `expire_stale_world_sessions()` execute to `service_role`.
- **Client Validation:** `AddressValidator` (28 tests) blocks URL/injection/control chars; `WorldInviteInbox` enforces friend-only auth, self-invite block, TTL clamping (`5m..2h`), dedup cooldown, and original-host-only revocation.
- **Portal API Hardening:** `PortalApi` enforces HTTPS same-host `/api/` pinning, `Redirect.NEVER`, 10s timeout, 1 bounded retry for transient GETs, `Retry-After` clamping, and global `401` auth-expiry detection.

---

## 12. Complete Source & Docs Inventory

### Mod Source (`mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/`) — 32 files
- Root: `AbyssEssentialsClient.java`
- `api/`: `LauncherApi.java`, `PortalApi.java`
- `auth/`: `PortalSession.java`
- `chat/`: `ChatApi.java`
- `config/`: `EssentialsConfig.java`
- `connection/`: `AbyssConnectionManager.java`, `ConnectionHealthMonitor.java`, `ConnectionProvider.java`, `ConnectionSessionManager.java`, `DirectConnectionProvider.java`, `PlatformSupport.java`, `RelayConnectionProvider.java`
- `cosmetics/`: `CosmeticsApi.java`, `CosmeticsManager.java`
- `friends/`: `FriendsApi.java`
- `mixin/`: `ScreenInvoker.java`
- `net/`: `AddressValidator.java`, `ServerJoinHelper.java`
- `notify/`: `NotificationPrefs.java`, `NotificationService.java`
- `party/`: `PartyApi.java`, `PartyState.java`
- `ui/`: `AbyssFriendsScreen.java`, `CosmeticsScreen.java`, `PlainText.java`, `PlayerHeadRenderer.java`, `WorldHostingScreen.java`
- `world/`: `WorldHostingApi.java`, `WorldHostingHelper.java`, `WorldHostingState.java`, `WorldInviteInbox.java`

### Mod Tests (`mods/abyss-essentials/src/test/`) — 4 files
- `api/PortalApiAndStateTest.java` (3 tests)
- `connection/ConnectionManagerTest.java` (6 tests)
- `net/AddressValidatorTest.java` (28 tests)
- `world/WorldInviteInboxTest.java` (9 tests)

### Relay Server (`relay-server/`) — 9 files
- `go.mod`, `main.go`, `relay.go`, `framing.go`, `token.go`, `relay_test.go`, `Dockerfile`, `fly.toml`, `README.md`

### Database, Docs & Reports
- `supabase/migrations/20261227_phase33_world_hosting.sql`
- `docs/backend-and-world-sharing.md`
- `docs/phase-3.3-backend-api.md`
- `docs/android-integration-plan.md`
- `GLOBAL_MULTIPLAYER_AUDIT.md`
- `CHANGELOG_GLOBAL_MULTIPLAYER.md`
- `ABYSS_ESSENTIALS_MASTER_REPORT.md` (this file)

### Local Git Status (Uncommitted)
- **Modified (14):** `docs/backend-and-world-sharing.md`, `electron/main.cjs`, `mods/abyss-essentials/build.gradle`, `mods/abyss-essentials/gradlew` (mode `+x`), `AbyssEssentialsClient.java`, `PortalApi.java`, `EssentialsConfig.java`, `NotificationPrefs.java`, `NotificationService.java`, `AbyssFriendsScreen.java`, `public/assets/mods/abyss-essentials-1.21.4-0.1.0.jar`, `src/App.jsx`, `src/lib/abyssPortalClient.js`, `src/pages/SettingsPage.jsx`
- **Untracked new modules/docs:** `CHANGELOG_GLOBAL_MULTIPLAYER.md`, `GLOBAL_MULTIPLAYER_AUDIT.md`, `ABYSS_ESSENTIALS_MASTER_REPORT.md`, `docs/android-integration-plan.md`, `docs/phase-3.3-backend-api.md`, `connection/`, `cosmetics/`, `net/`, `party/`, `ui/CosmeticsScreen.java`, `ui/PlayerHeadRenderer.java`, `ui/WorldHostingScreen.java`, `world/`, `src/main/resources/assets/`, `src/test/`, `relay-server/`, `supabase/`

---

## 13. Phase 2 & 3 Deployment Plan + Required Configuration (Approval Gate)

To move from **`LOCAL ONLY`** → **`GLOBAL WITH RELAY`**:

1. **Choose Relay Host (Phase 2):**
   - Option A: **Fly.io `bom` (Mumbai)** (~$2.19/mo + egress) using `relay-server/fly.toml` + `Dockerfile`
   - Option B: **AWS Lightsail** ($3.50/mo IPv6 or $5/mo IPv4 w/ 1 TB transfer)
   - Requirement: Custom domain/DNS (e.g. `relay.<your-domain>`) + valid TLS certificate (`RELAY_TLS_CERT` / `RELAY_TLS_KEY`). `.cloud.run` cannot forward raw TCP `:25569`/`:25570`.
2. **Server-Side Secrets (never put in client or chat):**
   - `RELAY_SIGNING_SECRET` (≥32 random bytes, shared between Portal backend & relay)
   - `RELAY_ADMIN_SECRET` (≥32 random bytes, for `/internal/sessions/*` stop & kick)
   - `RELAY_PUBLIC_HOST` (DNS of deployed relay)
   - `RELAY_ADMIN_ADDR` (keep private, e.g. `127.0.0.1:9090` or private VPC/6PN)
3. **Backend API & Supabase Migration (Phase 3):**
   - Attach the `https://abyss-launcher.cloud.run` backend repo (or Supabase project) to review & apply `supabase/migrations/20261227_phase33_world_hosting.sql` (attach FKs to live `auth.users(id)` / `profiles` table) and implement `/api/world-share/{health,create,heartbeat,refresh-host-token,invite,join,revoke,pause,respond,kick,stop}` + `/api/party/*`.
4. **Android Companion App (Optional):**
   - Attach `Abhayni/AbyssLauncher` repo to implement foreground service & `NetworkCallback` per `docs/android-integration-plan.md`.
5. **Phase 5 Physical Testing (Manual 2-Device Procedure):**
   - Test A: Same Wi-Fi (LAN)
   - Test B: Different Wi-Fi / Mobile data (Abyss Relay, zero manual IP/port)
   - Test C: Host close / disconnect → verify guest drops, `/api/world-share` returns `session: null`, `/healthz` shows `activeSessions: 0`
   - Test D: Security (expired invite, revoked invite, non-friend, 9th player at limit `8`, public Wi-Fi neighbor blocked by `relayOnlyMode`)
   - Test E: Android guest + Android host (screen off 60s)
   - Collect: host & guest `logs/latest.log`, relay `/healthz` JSON, RTT/ping, and `Host World` status strip screenshots.

---

## 14. Known Minor Limitations
- `NotificationService.java` uses Fabric's deprecated `HudRenderCallback` API (still functional in 1.21.4).
- Root GPL-3.0 `LICENSE` file is not present in the repo yet.
- `public/assets/mods/` contains older `abyss-wardrobe-*-1.2.1.jar` files while `electron/main.cjs` downloads `1.8.0`.
- Phase 5 (Screenshot Manager) & Phase 6 (In-Game Account Switcher) have not been started.
