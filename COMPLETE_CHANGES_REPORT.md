# Abyss Essentials — Complete Changes Report

**Date:** 2026-12-27  
**Repository:** `Abhayni/AbyssEssentials` (`main`, HEAD `1697fdd` + local uncommitted changes)  
**Main Portal URL:** `https://abyss-launcher.cloud.run`  
**Live Classification:** `LOCAL ONLY` *(+ manual Playit.gg / Tailscale / ZeroTier + DM Invite fallback)*

---

## Summary Totals

- **Modified tracked files:** **14 files** (`+1,037 / -100` lines) + bundled mod JAR (`37,542 B` → `197,864 B` / `194 KB`)
- **Newly added files:** **54 files** (`9,534` lines total before adding this report)
- **Git / Infra status:** All edits remain **local and uncommitted** — zero production deploys, zero live DB migrations, zero DNS edits, and zero `git push` actions have been executed.

---

## 1. Modified Tracked Files (14 files)

| File | Change | Purpose |
| :--- | :--- | :--- |
| `electron/main.cjs` | `+3 / -` | Default portal URL set to `https://abyss-launcher.cloud.run` |
| `src/App.jsx` | `+9 / -` | Bound `portalSession.portalUrl` to `portalClient.url` |
| `src/pages/SettingsPage.jsx` | `+6 / -` | Default portal URL display/config updated |
| `src/lib/abyssPortalClient.js` | `+10` | Added HTTPS-pinned `worldShare` API wrappers (`BUG-9`) |
| `docs/backend-and-world-sharing.md` | `33 lines` | Updated Phase 2/3/3.3 specs and relay/migration links |
| `mods/abyss-essentials/build.gradle` | `+11` | Added JUnit 5 test configuration |
| `mods/abyss-essentials/gradlew` | mode `+x` | Executable permission set |
| `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/AbyssEssentialsClient.java` | `194 lines` | 9 remappable keybinds (`O/I/J/U/H/Y/G/B/]`), `Multiplayer → Friend Worlds (count)`, `[Y]` DM + Relay invite join (`BUG-1`) |
| `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/api/PortalApi.java` | `151 lines` | 10s timeout, `Redirect.NEVER`, strict HTTPS `/api/` pinning, 1 bounded GET retry, `Retry-After`, global `401` auth-expiry tracking |
| `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/config/EssentialsConfig.java` | `8 lines` | Added `mutePartyInvite`, `muteWorldInvite`, `maxWorldPlayers`, `savedTunnelAddress`, `worldPermission`, `quickEmoteId` |
| `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/notify/NotificationPrefs.java` | `6 lines` | Added `PARTY_INVITE` & `WORLD_INVITE` categories |
| `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/notify/NotificationService.java` | `159 lines` | Bottom-right 15s actionable invite popups (DM **+** backend relay invites), countdown bar, revoke dismissal, `401` toast (`BUG-1`) |
| `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/ui/AbyssFriendsScreen.java` | `547 lines` | 4-tab UI (`Friends`, `Requests`, `Party`, `Chat`), Player Heads, `Join Server`, `Host World` pill |
| `public/assets/mods/abyss-essentials-1.21.4-0.1.0.jar` | `37,542 B → 197,864 B` (`194 KB`) | Freshly built & remapped mod JAR |

---

## 2. Newly Added Code & Infrastructure (54 files, 9,534 lines)

### A. Fabric Mod — Connection Manager (7 files, `875` lines)
- `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/connection/ConnectionProvider.java` (`41`) — pluggable transport interface + records
- `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/connection/AbyssConnectionManager.java` (`123`) — orchestrates direct/relay lifecycle, health, disconnect hook
- `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/connection/DirectConnectionProvider.java` (`77`) — TCP probe (no UPnP/port-forwarding)
- `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/connection/RelayConnectionProvider.java` (`396`) — 9-byte binary mux client, TLS enforced, zero-byte probe skip (`BUG-2`), `intentionalStop` + unexpected disconnect callback (`BUG-3`)
- `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/connection/ConnectionHealthMonitor.java` (`92`) — network interface change detector & capped backoff (`2s..30s`)
- `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/connection/ConnectionSessionManager.java` (`99`) — in-memory phases & immediate token wipe on `clear()`
- `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/connection/PlatformSupport.java` (`47`) — Windows/Linux/macOS/Android Java detection & advisories

### B. Fabric Mod — World Hosting, Net, Parties, Cosmetics, UI & Lang (14 files, `3,669` lines)
- **World Hosting:**
  - `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/world/WorldHostingApi.java` (`130`)
  - `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/world/WorldHostingHelper.java` (`416`) — `relayOnlyMode` LAN guard (`BUG-7`), `attemptHostRelayRecovery` (`BUG-3`), `kickGuestByName` (`BUG-4`), shared `joinRelayInvite`
  - `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/world/WorldHostingState.java` (`133`)
  - `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/world/WorldInviteInbox.java` (`402`) — DM + `RelayInvite` store, expiry, revoke, dedup
- **Networking:**
  - `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/net/AddressValidator.java` (`207`)
  - `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/net/ServerJoinHelper.java` (`153`) — `joinRelayed` + fresh-token reconnect (`BUG-2`)
- **Parties:**
  - `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/party/PartyApi.java` (`76`)
  - `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/party/PartyState.java` (`110`)
- **Cosmetics:**
  - `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/cosmetics/CosmeticsApi.java` (`37`)
  - `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/cosmetics/CosmeticsManager.java` (`259`)
- **Screens / Renderers:**
  - `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/ui/WorldHostingScreen.java` (`1,303`) — unified `Host World → Confirm Host?` (`BUG-8`)
  - `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/ui/CosmeticsScreen.java` (`401`)
  - `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/ui/PlayerHeadRenderer.java` (`326`)
- **Resources:**
  - `mods/abyss-essentials/src/main/resources/assets/abyss_essentials/lang/en_us.json` (`12`)

### C. Dedicated Go 1.24 TCP Relay (`relay-server/`, 13 files, `1,550` lines)
- **Core:**
  - `relay-server/go.mod` (`3`)
  - `relay-server/main.go` (`144`) — fail-closed TLS + `certReloader` auto-reload + `RELAY_ADMIN_ADDR`
  - `relay-server/framing.go` (`72`)
  - `relay-server/token.go` (`136`)
  - `relay-server/relay.go` (`657`) — buffered per-guest writer (`BUG-5`), `uidToStream` + `/kick/<guestUid>` (`BUG-4`), race-free counter
  - `relay-server/relay_test.go` (`467`)
- **Deploy configs:**
  - `relay-server/Dockerfile` (`13`)
  - `relay-server/fly.toml` (`49`)
  - `relay-server/README.md` (`30`)
  - `relay-server/deploy/docker-compose.yml` (`40`)
  - `relay-server/deploy/Caddyfile` (`7`)
  - `relay-server/deploy/abyss-relay.service` (`21`)
  - `relay-server/deploy/.env.relay.example` (`21`)

### D. Drop-in Backend API Package (`backend-world-share/`, 5 files, `1,234` lines)
- `backend-world-share/token.mjs` (`33`)
- `backend-world-share/stores.mjs` (`264`)
- `backend-world-share/handler.mjs` (`608`) — all `/api/world-share/*` & `/api/party/*` endpoints
- `backend-world-share/server.mjs` (`32`)
- `backend-world-share/world_share.test.mjs` (`297`) — incl. live Node Backend → Go relay TCP kick/stop test

### E. Additive Supabase Migrations (2 files, `317` lines)
- `supabase/migrations/20261227_phase33_world_hosting.sql` (`172`) — `world_*` metadata tables, RLS, `service_role`-only `expire_stale_world_sessions()`
- `supabase/migrations/20261227_phase34_parties_and_fks.sql` (`145`) — `parties*` tables + `are_abyss_friends`/`is_abyss_blocked` + FKs aligned to verified `Abhayni/AbyssBackend` `public.profiles` schema

### F. Automated Java Test Suite (4 files, `607` lines)
- `mods/abyss-essentials/src/test/java/com/abysslauncher/essentials/api/PortalApiAndStateTest.java` (`67`, **3/3 PASS**)
- `mods/abyss-essentials/src/test/java/com/abysslauncher/essentials/connection/ConnectionManagerTest.java` (`272`, **6/6 PASS** — incl. live Java ↔ Go relay loopback test)
- `mods/abyss-essentials/src/test/java/com/abysslauncher/essentials/net/AddressValidatorTest.java` (`87`, **28/28 PASS**)
- `mods/abyss-essentials/src/test/java/com/abysslauncher/essentials/world/WorldInviteInboxTest.java` (`181`, **9/9 PASS**)

### G. Documentation & Audit Reports (9 files, `863` lines)
- `ABYSS_ESSENTIALS_MASTER_REPORT.md` (`268`)
- `GLOBAL_MULTIPLAYER_AUDIT.md` (`253`)
- `ABYSS_PRODUCTION_DEPLOYMENT_REPORT.md` (`88`)
- `DEPLOYMENT_GUIDE.md` (`85`)
- `PRODUCTION_DEPLOYMENT_AUDIT.md` (`46`)
- `CHANGELOG_GLOBAL_MULTIPLAYER.md` (`41`)
- `ROLLBACK_GUIDE.md` (`33`)
- `docs/phase-3.3-backend-api.md` (`33`)
- `docs/android-integration-plan.md` (`29`)

---

## 3. Exact Line-Count Reconciliation
Notice section subtotals above from `wc -l`:
- Connection Manager (`connection/`): `41 + 123 + 77 + 396 + 92 + 99 + 47 = 875` lines
- World Hosting, Net, Parties, Cosmetics, UI & Lang: `130 + 416 + 133 + 402 + 207 + 153 + 76 + 110 + 37 + 259 + 1303 + 401 + 326 + 12 = 3,965` lines
- Go Relay (`relay-server/`): `3 + 144 + 72 + 136 + 657 + 467 + 13 + 49 + 30 + 40 + 7 + 21 + 21 = 1,660` lines
- Backend API (`backend-world-share/`): `33 + 264 + 608 + 32 + 297 = 1,234` lines
- Supabase Migrations: `172 + 145 = 317` lines
- Java Tests: `67 + 272 + 87 + 181 = 607` lines
- Docs & Audit Reports: `268 + 253 + 88 + 85 + 46 + 41 + 33 + 33 + 29 = 876` lines
- **Grand Total:** `875 + 3,965 + 1,660 + 1,234 + 317 + 607 + 876 = 9,534` lines across **54** untracked files (exact match with `wc -l`).

---

## 4. Latest Verified Test Totals (`56 / 56 PASS`)

- **Go Relay (`go test -race -v ./...`):** **6/6 PASS** (`1.078s`)
- **Node Backend API (`node --test backend-world-share/world_share.test.mjs`):** **4/4 PASS** (`2.48s`)
- **Java Fabric Mod (`./gradlew test --rerun-tasks --no-daemon`):** **46/46 PASS** (`21s`, `0` skipped, `0` failures)
- **JS Syntax (`node --check`):** **`JS_SYNTAX_OK`**
- **Live Deployed Classification:** Still **`LOCAL ONLY`** until hosting, domain/TLS, backend target, Supabase migrations, and live 2-device cross-network tests are approved and executed.
