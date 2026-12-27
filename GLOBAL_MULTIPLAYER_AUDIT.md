# Abyss Essentials — Global Multiplayer Connection Audit

**Audit Date:** 2026-12-27  
**Repository:** `/home/antigravity/Abhayni/AbyssEssentials` (`main`, HEAD `1697fdd` + uncommitted local Phase 1–4 / 3.1 / 3.3 edits)  
**Portal URL:** `https://abyss-launcher.cloud.run`  
**Audit Mode:** Strictly Read-Only (zero source files modified)

---

## 1. Overall Status & Classification

### **Current Deployed Classification: `LOCAL ONLY`**
*(with optional **manual** Free Tunnel + DM Invite fallback using third-party tools like Playit.gg, Tailscale, or ZeroTier)*

> **Why NOT `GLOBAL WITH RELAY` or `GLOBAL READY BUT NOT PHYSICALLY VERIFIED`?**
> 1. **Production Backend Missing (`HTTP 404`):** Live probes on 2026-12-27 proved `/api/world-share/health`, `/api/world-share`, and `/api/party` all return `HTTP 404` on `https://abyss-launcher.cloud.run`.
> 2. **Relay Server Not Deployed:** `abyss-relay.fly.dev` has no DNS record (`NO_DNS`). `relay.abyss-launcher.cloud.run` resolves to Google Cloud Run wildcard IPv6 addresses, and TCP port `:25570` is `CLOSED/TIMEOUT` (Cloud Run does not support raw TCP forwarding for arbitrary ports).
> 3. **Code-Level Gaps Remain:** Even if deployed today, automated audit found concrete defects in relay reconnect, `Y`-key / popup handling for relay invites, single-guest relay kick, Head-of-Line blocking on stalled guest writes, and TLS certificate provisioning in `relay-server/fly.toml`.
> 4. **Zero Physical Cross-Network Tests Executed:** This environment is a headless Linux VM with no GUI Minecraft client, no Windows PC, no Android device, and no second independent internet connection.

| Layer | Implemented in Repo | Deployed Live | Physically Tested (Real MC) |
| :--- | :--- | :--- | :--- |
| Local LAN Open (`openToLan`) | YES | N/A (client-side) | NO (code verified only) |
| Manual Free Tunnel + DM Invite | YES | YES (uses live `/api/messages/*`) | NO (unit-tested only) |
| Automated Portal Backend (`/api/world-share/*`) | SPEC + SQL ONLY | **NO (`HTTP 404`)** | NO |
| Dedicated Go TCP Relay (`relay-server/`) | YES (passes loopback tests) | **NO (`NO_DNS` / closed)** | NO (loopback only) |
| Supabase Packet Relay | **NO (correctly avoided)** | N/A | N/A |
| Android Foreground Service | NO (separate launcher repo) | NO | NO |

---

## 2. Implemented Features (Verified in Code)

### Core Files Audited
- [`WorldHostingHelper.java`](mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/world/WorldHostingHelper.java) — Explicit-consent `IntegratedServer.openToLan(...)`, `maxPlayers` clamping (`2..16`, default `8`), `joinsPaused` kick on `ServerPlayConnectionEvents.JOIN`, host action-bar join/leave notices, guest kick (`ServerPlayerEntity.networkHandler.disconnect`), and `SERVER_STOPPING` cleanup (`CONNECTION_MANAGER.stop()`, best-effort relay `/stop`, and revoke DMs).
- [`WorldHostingApi.java`](mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/world/WorldHostingApi.java) — REST client for `/api/world-share{,/health,/create,/heartbeat,/invite,/join,/revoke,/pause,/respond,/kick,/stop}` plus `parseRelayCredentials(...)` defaulting to TLS `true`.
- [`WorldHostingState.java`](mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/world/WorldHostingState.java) — Tracks session, guests, pause state, player limit, privacy scope, incoming relay invites, and `BackendStatus` (`UNKNOWN`, `AVAILABLE`, `UNAVAILABLE`).
- [`WorldHostingScreen.java`](mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/ui/WorldHostingScreen.java) — Full Obsidian UI for Local Open, Pause/Resume, Max Players (`-`/`+`), 3 permission scopes (`INVITE_ONLY`, `FRIENDS_ONLY`, `PUBLIC_FRIENDS`), Tunnel address save/clear/validation, DM Invite, Share Friends, Party Invite, Relay Health check, `startRelaySession`, `joinRelayInvite`, and Android Java advisory.
- [`WorldInviteInbox.java`](mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/world/WorldInviteInbox.java) — Pure-JVM DM invite inbox with friend-only authorization, self-invite rejection, `[exp:<epochSec>]` TTL (`5m..2h`, default `30m`), original-host-only revocation (`[Abyss World Closed]`), messageId + 60s dedup cooldown, and address injection blocking.
- [`ServerJoinHelper.java`](mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/net/ServerJoinHelper.java) — Validates addresses via `AddressValidator` & `ServerAddress.isValid`, tracks `ConnectionState` via `ClientPlayConnectionEvents`, cooldown-guarded `reconnect()`, calls vanilla `ConnectScreen.connect(...)`.
- [`AbyssConnectionManager.java`](mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/connection/AbyssConnectionManager.java) — Modular provider orchestrator with `DirectConnectionProvider`, `RelayConnectionProvider`, `ConnectionHealthMonitor`, `ConnectionSessionManager`, and `PlatformSupport`.
- [`DirectConnectionProvider.java`](mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/connection/DirectConnectionProvider.java) — TCP reachability probe (`1500ms` timeout) for local LAN or explicitly provided addresses. Correctly **does not** attempt router UPnP or automatic port forwarding.
- [`RelayConnectionProvider.java`](mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/connection/RelayConnectionProvider.java) — Implements the 9-byte binary mux protocol matching `relay-server/framing.go`, refuses plain TCP to non-loopback hosts, and runs a local `127.0.0.1:<ephemeral>` proxy for unmodified Minecraft clients.
- [`NotificationService.java`](mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/notify/NotificationService.java) — Polls `/api/launcher/bootstrap` every `25s` (with exponential backoff), triggers bottom-right 15s invite popup with `[Y]` hint for DM invites, and auto-dismisses revoked popups.
- [`PortalApi.java`](mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/api/PortalApi.java) — 10s timeout, `Redirect.NEVER`, strict HTTPS same-host `/api/` pinning, 1 bounded retry for transient `GET` errors, `Retry-After` clamping, and global `AUTH_EXPIRED` flag on `401`.
- [`abyssPortalClient.js`](src/lib/abyssPortalClient.js) — Electron launcher API client (social/cosmetics only; zero `world-share` or `relay` integration).
- [`relay-server/`](relay-server/) — Standalone Go 1.24 zero-dependency TCP mux relay (`token.go`, `framing.go`, `relay.go`, `main.go`, `relay_test.go`, `Dockerfile`, `fly.toml`).
- [`supabase/migrations/20261227_phase33_world_hosting.sql`](supabase/migrations/20261227_phase33_world_hosting.sql) — Metadata-only schema with RLS and deny-all client writes.

### Live Production Probe Results (Executed 2026-12-27)
| Probe | Result | Latency | Meaning |
| :--- | :--- | :--- | :--- |
| `GET https://abyss-launcher.cloud.run/api/launcher/bootstrap` (unauth) | `HTTP 401` | `0.91s` | Portal is online & enforcing auth |
| `GET https://abyss-launcher.cloud.run/api/world-share/health` | `HTTP 404` | `2.86s` | Endpoint **not deployed** (`Cannot GET /api/world-share/health`) |
| `GET https://abyss-launcher.cloud.run/api/world-share` | `HTTP 404` | `0.87s` | Endpoint **not deployed** |
| `GET https://abyss-launcher.cloud.run/api/party` | `HTTP 404` | `0.90s` | Endpoint **not deployed** |
| `relay.abyss-launcher.cloud.run:25570` TCP | `CLOSED/TIMEOUT` | `3.0s` | Resolves to Cloud Run wildcard IPv6, **not** a TCP relay |
| `abyss-relay.fly.dev` DNS | `NO_DNS` | — | Fly.io relay **not deployed** |

---

## 3. Missing Features & Concrete Code Gaps

1. **Unimplemented Backend API Handlers:** `/api/world-share/{health,create,heartbeat,invite,join,revoke,pause,respond,kick,stop}` do not exist in production (`HTTP 404`). The Portal backend repo is outside this workspace.
2. **Relay Server Not Deployed & TLS Provisioning Missing:** `relay-server/` is built/tested locally only. `fly.toml` references `/certs/fullchain.pem` & `/certs/privkey.pem` with no ACME/cert mount in `Dockerfile`.
3. **BUG-1 — `Y` Key & Actionable Popup Do Not Support Relay Invites:**
   - `AbyssEssentialsClient.joinLatestWorldInvite()` (`L153-165`) reads only `WorldInviteInbox.latest()` (DM invites).
   - `NotificationService.observe()` (`L155-168`) shows only a passive top-right toast for `worldInvites` (backend relay invites), not the bottom-right `[Y]` actionable popup.
4. **BUG-2 — Guest Relay Proxy Single-Accept Breaks Reconnect:**
   - `RelayConnectionProvider.runGuestProxy()` (`L248-275`) calls `loopback.accept()` once and shuts down after 1 socket. Clicking **Reconnect** in `ServerJoinHelper.reconnect()` tries `127.0.0.1:<deadProxyPort>` and fails instead of calling `/api/world-share/join` for a fresh single-use token.
5. **BUG-3 — No Automatic Host Relay Tunnel Reconnect on Network Switch:**
   - `AbyssConnectionManager.startHost()` (`L56-59`) detects network changes and sets `Phase.RECONNECTING`, but `WorldHostingScreen.startRelaySession()` (`L1109-1114`) only sends a heartbeat and updates `notice` — it does **not** fetch a new `hostToken` or re-establish the TCP tunnel.
6. **BUG-4 — Single-Guest Relay Kick Not Wired End-to-End:**
   - `WorldHostingScreen.java:909` calls `worldApi.kick(sessionId, guestUid)`, but neither `relay-server/relay.go` nor `RelayConnectionProvider.java` maps `guestUid → streamId` or exposes a single-guest kick endpoint.
7. **BUG-5 — Head-of-Line Blocking in Relay Mux Read Loop:**
   - `relay-server/relay.go:284` writes directly to `gs.conn.Write(frame.Payload)` with no write deadline or per-guest queue. One slow/stalled guest on mobile data can stall **every** guest in that session.
8. **BUG-6 — SQL Security Definer Execute Grant:**
   - `supabase/migrations/20261227_phase33_world_hosting.sql:138` defines `expire_stale_world_sessions()` as `security definer` with `set search_path = public`, **but** omits `revoke execute ... from public, anon, authenticated;`.
9. **BUG-7 — LAN Binds All Interfaces (`0.0.0.0`):**
   - `IntegratedServer.openToLan(...)` exposes the world port on the entire local Wi-Fi subnet rather than loopback-only when relay mode is chosen (joins are still filtered on `JOIN` event for `joinsPaused` and `maxPlayers`).
10. **BUG-8 — Host Flow Takes 4 Clicks Instead of 1:**
    - Current UI requires `Open Local → Confirm Open? → Host Relay → Confirm?` rather than a single automatic `Host World` confirmation dialog.
11. **BUG-9 — No Automatic Direct Internet NAT Traversal:**
    - No STUN/ICE/hole-punching/UPnP/IPv6 direct punch exists (relay is required whenever players are behind NAT/CGNAT).
12. **BUG-10 — Launcher UI Integration & Android Repo Missing:**
    - `electron/` and `src/` have no `world-share` views/status; companion Android launcher repo (`Abhayni/AbyssLauncher`) is not in this workspace, so no Android foreground service is implemented.

---

## 4. Network Compatibility Matrix (10 Required Scenarios)

> **Evidence Key:** Only loopback unit/integration tests were run in this VM. No two-device or real-internet Minecraft sessions were executed.

| # | Scenario | Status | Required Method | Relay Required? | Manual Config Today? | Actual Test Evidence |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| 1 | Host & friend on **same Wi-Fi** | **Partially Supported** (untested live) | Local LAN (`openToLan`) + DM invite with LAN `IP:port` | No | Yes (paste LAN `IP:port` in DM box or use MC LAN list) | **NOT TESTED** live (code verified) |
| 2 | Host & friend on **different Wi-Fi networks** | **Not Supported out-of-the-box** | Dedicated Relay (`relay-server/`) or 3rd-party tunnel | **Yes** (typical home NAT) | **Yes** (must install Playit.gg/Tailscale/ZeroTier until relay deployed) | **NOT TESTED** live (`404` backend, relay undeployed) |
| 3 | Host on **home Wi-Fi**, friend on **mobile data** | **Not Supported out-of-the-box** | Dedicated Relay or 3rd-party tunnel | **Yes** (CGNAT) | **Yes** | **NOT TESTED** live |
| 4 | Host on **mobile hotspot**, friend on **Wi-Fi** | **Not Supported out-of-the-box** | Dedicated Relay or 3rd-party tunnel | **Yes** (carrier CGNAT) | **Yes** | **NOT TESTED** live |
| 5 | Host in **Delhi**, friend in **Mumbai** | **Not Supported out-of-the-box** | Dedicated Relay (`bom` Mumbai) or tunnel | **Yes** | **Yes** | **NOT TESTED** live |
| 6 | Host in **India**, friend in **another country** | **Not Supported out-of-the-box** | Dedicated Relay (multi-region/GeoDNS recommended) or tunnel | **Yes** | **Yes** | **NOT TESTED** live |
| 7 | **Windows host → Windows guest** | **Partially Supported** (LAN/tunnel only) | Local LAN, 3rd-party tunnel, or future Abyss Relay | Yes across internet | **Yes** across internet | **NOT TESTED** (no Windows PC available) |
| 8 | **Windows host → Android guest** | **Not Tested / Partially Supported** | LAN / tunnel / future Abyss Relay | Yes across internet | **Yes** across internet | **NOT TESTED** (no Android device or repo) |
| 9 | **Android host → Windows guest** | **Not Supported reliably** | Foreground service + Relay | **Yes** | **Yes** | **NOT TESTED** (Android OS sleep/background kills host TCP) |
| 10 | **Android host → Android guest** | **Not Supported reliably** | Foreground service + Relay | **Yes** | **Yes** | **NOT TESTED** (no Android device or repo) |

---

## 5. Connection Architecture Verification

| Capability | Implemented? | Verified? | Notes |
| :--- | :--- | :--- | :--- |
| Local LAN connection | YES | Code only | `IntegratedServer.openToLan` with explicit confirmation |
| Automatic direct internet connectivity | **NO** | N/A | No UPnP/NAT-PMP/STUN/ICE; only TCP probe in `DirectConnectionProvider` |
| NAT / firewall compatibility | **DESIGNED** (relay) | Loopback only | Outbound-only host TLS tunnel bypasses NAT/CGNAT once relay is deployed |
| Dedicated TCP relay for MC gameplay | **YES** (source) | Loopback PASS | Go `relay-server/` binary; **NOT** Supabase DB/REST/Realtime |
| Automatic relay fallback | **PARTIAL** | Code only | Runs relay when `/create` returns `relay.hostToken`; falls back to Free Tunnel + DM on `404` |
| Temporary connection addresses | **PARTIAL** | Loopback PASS | Guest gets `127.0.0.1:<ephemeral>` local proxy; no home IP exposed in relay mode |
| Secure session authentication | **YES** (relay/client) | Automated PASS | HMAC-SHA256 `jti` single-use tokens, constant-time verify, TLS enforced on non-loopback |
| Automatic reconnection | **NO** (incomplete) | Gaps found | BUG-2 (dead guest loopback port) & BUG-3 (host doesn't reopen relay tunnel on net switch) |
| Host disconnect cleanup | **YES** | Loopback + Unit PASS | `SERVER_STOPPING` stops tunnel, wipes tokens, calls `/stop`, sends revoke DMs |

**Supabase Separation Verified:** Zero gameplay packets touch Supabase DB, REST API, or Realtime anywhere in the codebase.

**Relay-to-Host Traffic Proof (Loopback Only):** Previous Phase 3.3 JUnit run (`ConnectionManagerTest.javaHostAndMultipleGuestsForwardThroughGoRelayBinary`) verified a Java `AbyssConnectionManager` host + 2 simultaneous guests forwarding a **48 KB multi-frame payload byte-for-byte** through the real compiled Go `abyss-relay` binary on `127.0.0.1`. This proves wire-protocol compatibility, **NOT** real-world internet connectivity.

---

## 6. Automatic Join Flow Check

| Step | Today (Live Backend `404`) | After Phase 3.3 Deployment + BUG-1 Fix |
| :--- | :--- | :--- |
| Host opens singleplayer world | Manual | Manual |
| Host clicks `Host World` | Works (requires `Open Local → Confirm Open?`) | Still 4 clicks until BUG-8 unified |
| Host invites friends | **Requires manual tunnel install + pasting `IP:port`** | Automatic via `/api/world-share/invite` |
| Friend receives invite | DM popup works (bottom-right, 15s, `[Y]`) | Backend `worldInvites` **needs BUG-1 fix** for bottom-right popup & `[Y]` |
| Friend clicks `Join Game` | Works **only** if host provided working LAN/tunnel addr | Calls `/api/world-share/join` → starts local proxy → auto-joins MC |

**Bottom line:** Manual IP, port, tunnel installation, and third-party account creation **ARE STILL REQUIRED TODAY** for internet play.

---

## 7. Real Network Testing & Manual 2-Device Test Procedure

### Tests NOT Executed in This Environment (Honestly Marked)
- Same Wi-Fi (2 real MC clients) — **NOT TESTED**
- Different Wi-Fi networks — **NOT TESTED**
- Home Wi-Fi ↔ Mobile data — **NOT TESTED**
- Mobile hotspot ↔ Wi-Fi — **NOT TESTED**
- Delhi ↔ Mumbai / India ↔ International — **NOT TESTED**
- Windows ↔ Windows / Windows ↔ Android / Android ↔ Android — **NOT TESTED**
- Wi-Fi ↔ Mobile handoff during active session — **NOT TESTED**

### Exact Manual Test Procedure (Run After Backend + Relay Deployment)
1. **Prerequisites:** Two separate devices/accounts signed in via Abyss Launcher (`https://abyss-launcher.cloud.run`), mutually added as friends, both running `abyss-essentials-1.21.4-0.1.0.jar` on MC 1.21.4.
2. **Test A — Same Wi-Fi (LAN):** Host opens world → `H` → `Open Local` → `Confirm Open?` → pastes LAN IP:port → `DM Invite`. Guest presses `Y` on popup. Record join time, F3 ping, and server log line.
3. **Test B — Different Wi-Fi / Mobile Data (Relay):** Put Guest on mobile hotspot (airplane toggle off Wi-Fi). Host clicks `Host Relay` → `Confirm?` → `Invite` Guest. Guest joins via `Host World → Worlds → Accept` (or `Y` after BUG-1 fix). Verify **zero manual IP/port** entry.
4. **Test C — Host Disconnect / Reconnect:** Host closes world → verify Guest disconnects, `/api/world-share` returns `session: null`, and `/healthz` shows `activeSessions: 0`.
5. **Test D — Security Checks:** Attempt join with expired invite, revoked invite, non-friend account, and 9th player at limit `8`.
6. **Test E — Android Compatibility:** Run Test B with Android Pojav/compatible launcher as guest, then as host with screen locked for 60s to measure OS background termination.
7. **Required Evidence to Save:** MC `logs/latest.log` from host & guest, relay `GET /healthz` JSON before/during/after, `ping` / RTT measurements, and screenshots of `Host World` status strip (`Relay Active` / `PAUSED` / `Error`).

---

## 8. Security & Reliability Findings

| Check | Status | Notes |
| :--- | :--- | :--- |
| Invitation expiration | PASS (unit) | `WorldInviteInbox`: default `30m`, clamped `5m..2h`; SQL `expires_at` |
| Invalid invitation rejection | PASS (unit) | `AddressValidator` (28 tests) blocks injection/URLs/bad ports |
| Revoked invitation rejection | PASS (unit) | Original-host-only revocation in inbox + SQL `status = 'revoked'` |
| UUID / account validation | PARTIAL | Verified in Go token claims (`uid`) & API spec; **live backend unverified** |
| Session token expiration | PASS (automated) | Go relay rejects expired/over-TTL (`>10m`) tokens; backend spec `≤120s` |
| Host authorization | PARTIAL | Client checks friend list & original host; live server-side check pending |
| Guest permissions | PASS (client/SQL) | 3 scopes + `joinsPaused` + `maxPlayers` (`2..16`) |
| Relay authentication | PASS (automated) | HMAC-SHA256 constant-time, single-use `jti`, fail-closed TLS, ≥32B secret |
| Network interruption recovery | **FAIL (BUG-2/3)** | Needs fresh token re-dial on both host and guest |
| Session cleanup | PASS (loopback/unit) | Wipes tokens, stops relay, calls `/stop`, revokes DMs |
| Rate limits | PARTIAL | Relay has `60 MB/min`, max sessions, max guests; **HTTP API rate limits pending backend** |
| No exposed permanent creds | PASS | Zero service-role keys, signing secrets, or admin secrets in mod/launcher |
| SQL `security definer` hardening | **WARN (BUG-6)** | Add `revoke execute` on `expire_stale_world_sessions()` |

---

## 9. Performance & Infrastructure Findings

- **Relay Bandwidth:** ~150–400 kbps/guest typical survival (~1.1–3.0 MB/min; bursts 1–2 Mbps on chunk load). 4-player 2-hr world ≈ **0.4–1.1 GB** egress.
- **Latency:** Depends on relay region. `fly.toml` targets `bom` (Mumbai), which gives low RTT (~15–50 ms) for Delhi ↔ Mumbai, but **high RTT (120–250 ms+)** for international players unless regional relay nodes are added.
- **Concurrent Limits:** Default `100` sessions × `15` max guests (`2..16` configurable per world, default `8`). At `60 MB/min` cap per session, worst-case egress could saturate a small VPS NIC if many sessions burst simultaneously.
- **Relay Availability:** Currently **0% (not deployed)**. No multi-node failover or auto-scaling exists.
- **Stability Risk:** BUG-5 (no write deadline / per-guest queue in `relay.go`) risks session-wide lag spikes when one guest stalls.
- **Android Restrictions:** Without a foreground service in the companion Android launcher, Android Doze/battery optimization will kill hosted TCP tunnels quickly.

---

## 10. Infrastructure Cost Estimate (100% Free for Players)

| Usage Level | Est. Monthly Egress | Fly.io (`bom` Mumbai / NA-EU ref) | AWS Lightsail Reference |
| :--- | :--- | :--- | :--- |
| Small alpha (100 × 2-hr sessions/mo) | ~40–110 GB | `shared-cpu-1x / 256MB` ~$2.19/mo + egress (~$0.80–$2.20 NA/EU; India/APAC higher) | $3.50/mo (IPv6) or $5/mo (IPv4) w/ 1 TB transfer |
| Growing (1,000 × 2-hr sessions/mo) | ~400 GB–1.1 TB | ~$5–$40+/mo depending on region egress | $5–$12/mo bundle (watch bandwidth overages & CPU) |

*(Verify live regional egress pricing before deploying; APAC/India transfer rates are higher than NA/EU.)*

---

## 11. Exact Files Requiring Changes

1. **External Portal Backend Repo (`https://abyss-launcher.cloud.run`)** — Implement `/api/world-share/*` per [`docs/phase-3.3-backend-api.md`](docs/phase-3.3-backend-api.md).
2. [`supabase/migrations/20261227_phase33_world_hosting.sql`](supabase/migrations/20261227_phase33_world_hosting.sql) — Revoke public/anon/authenticated execute on `expire_stale_world_sessions()`, add FKs to live schema once inspected, and apply to Supabase.
3. [`relay-server/relay.go`](relay-server/relay.go), [`relay-server/Dockerfile`](relay-server/Dockerfile), [`relay-server/fly.toml`](relay-server/fly.toml) — Fix Head-of-Line blocking (per-guest write queue + write deadline), add single-guest kick endpoint (`/internal/sessions/<sid>/kick/<uid>`), separate admin listener or private network, and configure real TLS certificate provisioning.
4. [`mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/notify/NotificationService.java`](mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/notify/NotificationService.java) & [`AbyssEssentialsClient.java`](mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/AbyssEssentialsClient.java) — Promote backend `worldInvites` to actionable bottom-right popup & wire `Y` key to `worldApi.join(inviteId)`.
5. [`mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/connection/RelayConnectionProvider.java`](mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/connection/RelayConnectionProvider.java) & [`AbyssConnectionManager.java`](mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/connection/AbyssConnectionManager.java) — Handle reconnect with fresh tokens on both host and guest, support stream-kick callback, and gracefully guard against stalled sockets.
6. [`mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/ui/WorldHostingScreen.java`](mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/ui/WorldHostingScreen.java) — Unify `Open Local` + `Host Relay` into one explicit-consent **Host World** button when relay is healthy, trigger automatic tunnel re-dial on network change, and wire `Reconnect` to fetch a fresh guest token.
7. [`mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/net/ServerJoinHelper.java`](mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/net/ServerJoinHelper.java) — Avoid blindly reconnecting to dead `127.0.0.1:<ephemeral>` relay proxy ports; delegate relay reconnects to `WorldHostingApi.join(...)`.
8. **External Android Launcher Repo (`Abhayni/AbyssLauncher`)** — Add foreground service & Wi-Fi/cellular handoff notification if Android hosting is desired.

---

## 12. Recommended Fixes in Priority Order

1. **P0 — Implement & Deploy Backend + Migration + Relay:** Deploy `/api/world-share/*` on `https://abyss-launcher.cloud.run`, harden & apply Supabase migration (BUG-6), configure real TLS certs, and deploy `relay-server/` (e.g., Fly.io `bom` or Lightsail).
2. **P0 — Fix Relay Reliability & Security Defects (BUG-2, BUG-3, BUG-5):** Add per-guest buffered writes + write deadlines in `relay.go`, automatic fresh-token host tunnel reconnect on network switch, and fresh-token guest reconnect instead of dead loopback port.
3. **P1 — Fix One-Click UX for Relay Invites (BUG-1, BUG-4, BUG-8):** Show bottom-right actionable popup + `Y` join for backend relay invites, wire single-guest kick (`guestUid → streamId` / admin kick endpoint), and offer a single explicit-consent `Host World` button when relay is healthy.
4. **P1 — Execute Manual 2-Device Cross-Network Verification:** Run Tests A–E across real Windows PC, separate Wi-Fi, mobile data, and Android devices before changing classification to `GLOBAL WITH RELAY`.
5. **P2 — Polish & Multi-Region Scaling:** Add multi-region relay node selection (for India ↔ International), migrate `NotificationService` off deprecated `HudRenderCallback`, add root GPL-3.0 `LICENSE` file, and add Android foreground service in the Android launcher repo.

---

*No working code was modified during the initial audit.*

---

## 13. Phase 1 Remediation Update (2026-12-27)

See [`CHANGELOG_GLOBAL_MULTIPLAYER.md`](CHANGELOG_GLOBAL_MULTIPLAYER.md) for full details.

| ID | Status After Phase 1 | Verification |
| :--- | :--- | :--- |
| `BUG-1` (Relay popup + `Y`-key) | **FIXED IN CODE** | `WorldInviteInboxTest` (9/9 PASS) + `BUILD SUCCESSFUL` |
| `BUG-2` (Guest probe + fresh-token reconnect) | **FIXED IN CODE** | Live Java ↔ Go loopback test w/ zero-byte probe PASS |
| `BUG-3` (Host net-switch recovery + token refresh) | **FIXED IN CODE** | Needs backend `/refresh-host-token` (Phase 3) + live handoff test |
| `BUG-4` (Single-guest relay kick + UID mapping) | **FIXED IN CODE** | Go `TestRelayAdminKickSingleGuestAndSeparateAdminListener` PASS |
| `BUG-5` (HOL blocking + race-free count + admin port) | **FIXED IN CODE** | Go `TestRelaySlowGuestDoesNotBlockOtherGuests` (`-race`) PASS |
| `BUG-6` (SQL `SECURITY DEFINER` execute revoke) | **FIXED IN MIGRATION** | Pending live Supabase application (Phase 3) |
| `BUG-7` (Relay-mode non-loopback LAN guard) | **FIXED IN CODE** | Compiled cleanly; live Wi-Fi test pending (Phase 5) |
| `BUG-8` (Unified `Host World` flow) | **FIXED IN CODE** | Compiled cleanly; live MC GUI test pending (Phase 5) |
| `BUG-9` (Electron `abyssPortalClient.js` methods) | **FIXED IN CODE** | `node --check` PASS |
| `BUG-10` (Android integration assessment) | **DOCUMENTED** | [`docs/android-integration-plan.md`](docs/android-integration-plan.md) (companion repo not attached) |

**Live Deployed Classification (Unchanged until Phase 2 & 3 deploy + Phase 5 live tests):** **`LOCAL ONLY`** *(+ manual 3rd-party tunnel & DM invite fallback)*  
**Automated Build & Test Evidence (Phase 1):** Go Relay `6/6 PASS` (`-race`, `1.090s`), Gradle `BUILD SUCCESSFUL in 25s`, JUnit 5 `46/46 PASS` (`0` skipped, `0` failures), bundled JAR `194 KB`.

