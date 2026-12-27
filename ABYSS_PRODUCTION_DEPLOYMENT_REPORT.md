# Abyss Essentials — Production Deployment Report (Pre-Deployment Gate)

**Date:** 2026-12-27  
**Status:** **STOPPED AT PRE-DEPLOYMENT APPROVAL GATE** *(No production infra deployed, no DB modified, no DNS changed, no Git pushed)*  
**Current Live Classification:** **`LOCAL ONLY`** *(+ manual Playit.gg / Tailscale / ZeroTier + DM Invite fallback)*

---

## 1. Exact Changes Completed Locally

### New Backend API Package (`backend-world-share/`, zero dependencies)
- [`backend-world-share/token.mjs`](backend-world-share/token.mjs) — HMAC-SHA256 single-use token signer matching `relay-server/token.go` byte-for-byte (≥32B secret, `≤120s` TTL).
- [`backend-world-share/stores.mjs`](backend-world-share/stores.mjs) — Pluggable data store contract + `MemoryStore` matching Supabase schema.
- [`backend-world-share/handler.mjs`](backend-world-share/handler.mjs) — Full Express/Node-HTTP handler for:
  - `/api/world-share/{health,create,heartbeat,refresh-host-token,invite,revoke,pause,join,respond,kick,stop}`
  - `/api/party{,/create,/invite,/respond,/leave,/disband,/kick,/promote}`
  - Includes server-side auth, friendship & blocklist checks, per-user rate limits, duplicate prevention, pause/capacity/expiry/revoke enforcement, and relay admin stop/kick calls. Never leaks host home IP.
- [`backend-world-share/server.mjs`](backend-world-share/server.mjs) — Fail-closed standalone reference server.
- [`backend-world-share/world_share.test.mjs`](backend-world-share/world_share.test.mjs) — Automated tests including **live Node Backend → Go `abyss-relay` TCP test**.

### New Schema-Aligned Additive Supabase Migration
- [`supabase/migrations/20261227_phase34_parties_and_fks.sql`](supabase/migrations/20261227_phase34_parties_and_fks.sql) — Aligned to **actual verified** `Abhayni/AbyssBackend` schema (`public.profiles(id)`, `public.friendships(user_a, user_b)`, `public.user_blocks(blocker_id, blocked_id)`). Adds `parties`, `party_members`, `party_invites`, `are_abyss_friends()`, `is_abyss_blocked()`, RLS policies, client write revokes, and non-destructive FK constraints on `world_*` tables. Zero `DROP` statements.

### Relay Server Hardening & Turn-Key VPS TLS Deployment Bundle
- [`relay-server/main.go`](relay-server/main.go) — Added zero-downtime `certReloader` (auto-reloads renewed Let's Encrypt TLS certs every 5m without dropping players) + `RELAY_ADMIN_ADDR` private admin port.
- [`relay-server/deploy/docker-compose.yml`](relay-server/deploy/docker-compose.yml) — Non-root `abyss-relay` + `caddy:2-alpine` bundle (ports `80`/`443` for `/healthz`, `25569`/`25570` for TLS MC relay, `127.0.0.1:9090` private admin).
- [`relay-server/deploy/Caddyfile`](relay-server/deploy/Caddyfile) — Exposes `/healthz` only; never exposes `/internal/*`.
- [`relay-server/deploy/abyss-relay.service`](relay-server/deploy/abyss-relay.service) — Hardened systemd unit for Ubuntu/Lightsail.
- [`relay-server/deploy/.env.relay.example`](relay-server/deploy/.env.relay.example) — Secret-free template with explicit `/certs/{fullchain,privkey}.pem` paths.

### Earlier Local Mod & Client Changes (Preserved)
- All Phase 1–4, 3.1, 3.3, and `BUG-1`–`BUG-10` fixes remain intact; bundled JAR at [`public/assets/mods/abyss-essentials-1.21.4-0.1.0.jar`](public/assets/mods/abyss-essentials-1.21.4-0.1.0.jar) (`194 KB`).

---

## 2. Verified Automated Test Results (`56 / 56 PASS`, `0` skipped, `0` failed)

| Suite | Command | Result | Highlights |
| :--- | :--- | :--- | :--- |
| **Go TCP Relay** | `go test -race -v ./...` | **6/6 PASS** (`1.078s`) | Multi-guest mux, replay/expired/wrong-role reject, max cap, disconnect cleanup, bw cap, single-guest admin kick, separate admin listener, slow-guest HOL isolation |
| **Node Backend API** | `node --test backend-world-share/world_share.test.mjs` | **4/4 PASS** (`2.48s`) | Token format, full world-share auth/security matrix, full party lifecycle, **live Node Backend → Go `abyss-relay` TCP kick & stop test** |
| **Java Fabric Mod** | `./gradlew test --rerun-tasks --no-daemon` | **46/46 PASS** (`21s`) | `PortalApiAndStateTest` (3), `ConnectionManagerTest` (6, incl. **live Java ↔ Go relay loopback test w/ zero-byte probe check**), `AddressValidatorTest` (28), `WorldInviteInboxTest` (9) |
| **JS Syntax** | `node --check` (3 files) | **`JS_SYNTAX_OK`** | `abyssPortalClient.js`, `electron/main.cjs`, `backend-world-share/server.mjs` |

> **Not Tested (Honestly Marked):** Live cross-network Windows ↔ Windows, Windows ↔ Android, mobile data handoff, Delhi ↔ Mumbai, and India ↔ International gameplay tests **cannot** run until the relay and backend are deployed and tested on real devices.

---

## 3. Hosting & Bandwidth Cost Breakdown (100% Free for Players)

| Usage Level | Est. Bandwidth / Session | Est. Monthly Egress | AWS Lightsail (`ap-south-1` Mumbai) | Fly.io (`bom` Mumbai) |
| :--- | :--- | :--- | :--- | :--- |
| 1 active guest | ~150–400 kbps (~1.1–3.0 MB/min) | ~65–180 MB/hr | — | — |
| 4-player world (2 hr) | ~0.45–1.2 Mbps | ~0.4–1.1 GB | — | — |
| Small alpha (100 × 2-hr sessions/mo) | — | ~40–110 GB/mo | **\$5/mo** (IPv4, 1 TB transfer) or **\$3.50/mo** (IPv6-only) | ~\$2.19/mo VM + egress (~\$0.02/GB NA/EU; APAC/India higher) |
| Growing (1,000 × 2-hr sessions/mo) | — | ~400 GB–1.1 TB/mo | **\$5–\$12/mo** (watch overage & CPU) | ~\$5–\$40+/mo (regional egress dominates) |

**Fair-Use Protection:** Relay enforces **`60 MB/min` per session** default cap (`RELAY_DEFAULT_BYTES_PER_MIN`) to prevent runaway bills/abuse while staying 100% free for every player.

---

## 4. Risks & Mitigations

| Risk | Severity | Mitigation |
| :--- | :--- | :--- |
| **Portal repo mismatch (`abyss-launcher.cloud.run` vs `Abhayni/AbyssBackend`)** | **HIGH** | Confirm which repo deploys `https://abyss-launcher.cloud.run` before mounting `backend-world-share/` so auth & routes match exactly |
| **Surprise bandwidth egress bills** | MEDIUM | Lightsail fixed bundle w/ 1 TB cap + relay `60 MB/min` session limit + `RELAY_MAX_SESSIONS=100` |
| **Admin endpoint exposure (`/internal/*`)** | HIGH (if misconfigured) | Bound to `127.0.0.1:9090` / private VPC + `RELAY_ADMIN_SECRET` ≥32B constant-time check + Caddy blocks `/internal/*` |
| **TLS cert expiry / non-root read perms** | MEDIUM | `certReloader` auto-reloads every 5m; deploy hook sets `chown 100:101` + `chmod 640` |
| **Android OS killing background host socket** | MEDIUM | `Abhayni/AbyssLauncher` already has `WAKE_LOCK` & `specialUse` foreground services; wire hosting notification & `NetworkCallback` before claiming reliable Android hosting |
| **DB schema FK conflict on apply** | LOW | Both migrations are additive (`IF NOT EXISTS`) and check `pg_constraint`; take a Supabase backup before running |

---

## 5. Exact Approval Checklist Before Any Production Action

Please approve or adjust these **5 items** before I touch any live infrastructure:
1. **Relay Hosting & Cost:** Approve **AWS Lightsail Mumbai (`\$5/mo` IPv4, 1 TB)** or **Fly.io `bom` (`~\$2.19/mo` + egress)**, and provide the **domain** to use for `relay.<your-domain>` (DNS edit required).
2. **Portal Backend Target:** Confirm/attach the repo powering `https://abyss-launcher.cloud.run` (or confirm whether to integrate `backend-world-share/` into `Abhayni/AbyssBackend`).
3. **Supabase Database:** Approve backing up and applying the 2 **additive** migrations (`20261227_phase33_world_hosting.sql` and `20261227_phase34_parties_and_fks.sql`) via Supabase.
4. **Git Commit / Push:** Approve committing & pushing local changes in `Abhayni/AbyssEssentials`.
5. **Phase 5 Live Testing:** Confirm availability of **2 devices on separate networks** (Windows PC + Android or 2nd PC on mobile hotspot) for final cross-network acceptance testing.

### All 4 Required Reports Created
1. [`PRODUCTION_DEPLOYMENT_AUDIT.md`](PRODUCTION_DEPLOYMENT_AUDIT.md)
2. [`ABYSS_PRODUCTION_DEPLOYMENT_REPORT.md`](ABYSS_PRODUCTION_DEPLOYMENT_REPORT.md) *(this file)*
3. [`DEPLOYMENT_GUIDE.md`](DEPLOYMENT_GUIDE.md)
4. [`ROLLBACK_GUIDE.md`](ROLLBACK_GUIDE.md)
