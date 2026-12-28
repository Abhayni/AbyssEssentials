# Abyss Essentials — Final Hosted Deployment Report

**Date:** 2026-12-28 (UTC)  
**Repository:** `https://github.com/Abhayni/AbyssEssentials` (`main` @ `6edff8b` + local verified changes)  
**Final Verdict:** **NOT LIVE YET** — all autonomous local code, hardening, tests, and read-only cloud audits are **PASS**. Hosted writes, public TCP relay deployment, portal routing, and physical-device gameplay remain **`BLOCKED`** pending owner approvals (`BLK-01`–`BLK-08`).

---

## 1. Final Acceptance Checklist (Honest Evidence-Based Status)

| Acceptance Item | Status | Evidence Layer | Exact Evidence / Blocker |
| --- | --- | --- | --- |
| Hosted Supabase migration applied and verified | **PASS** (`HOSTED_VERIFIED`) | Hosted (`pxevwfkhrlesfsllsoqm`) | Applied **`20261228042957_abyss_essentials_hosted_alignment`** & **`20261228043029_harden_private_helpers`**. **14/14 tables** RLS-enabled, **1 policy each**, **`0` security lints (`get_advisors`)**, rollback-only **Alice/Bob/Eve RLS isolation PASS** (`0` leftover rows). |
| Hosted authentication works with two real test accounts | **BLOCKED** | Hosted | Live `abyss-api` Edge Function returns `HTTP 200` on `/api/health` and `HTTP 401` on `/api/launcher/bootstrap`. Awaits **`BLK-02`** (backend secrets) for live 2-account auth E2E. |
| Public TCP relay reachable externally with valid TLS | **BLOCKED** (Deferred) | Public Internet | Locally **PASS** (CA-signed ECDSA P-256 TLS, `66.99 MiB/s`, `0.471 ms` RTT, `12.43 MiB` RSS). Owner deferred public relay deploy (**`BLK-03`/`BLK-04`**). |
| Private relay admin interface inaccessible publicly | **PASS** (local) / **NOT_RUN** (public) | Local TLS E2E | `TestRelayReadyAndStrictAdminIsolation` + TLS E2E probe returned **`HTTP 404`** on public health listener. Re-verify externally after **`BLK-03`**. |
| Portal health and party APIs return correct responses | **FAIL** (live) / **PASS** (local) | Live Probe | `https://abyss-launcher.cloud.run/api/world-share/health` → **`HTTP 404`**, `/api/party` → **`HTTP 404`**. Local backend **`8/8` PASS**. Awaits **`BLK-05`**. |
| Friend invitation and acceptance work | **PASS** (local) / **BLOCKED** (hosted) | Local Node/Java | Verified in `world_share.test.mjs` (`8/8`), `WorldInviteInboxTest` (`9/9`), and SSE `world_invite`/`world_invite_revoked` live stream. |
| Friends-only join authorization works | **PASS** (local) / **BLOCKED** (hosted) | Local Node | **Fixed gap & added regression test:** `/api/world-share/join` now accepts `{ sessionId }` for `friends-only`/`public-friends`, returns `friendWorlds`, and rejects strangers/blocked/invite-only (`403`). |
| Real Minecraft packets pass through the public relay | **BLOCKED** | Public Internet | Local Java↔Go relay TCP mux forwarding **PASS** (`ConnectionManagerTest`). Public Minecraft gameplay awaits **`BLK-03`/`BLK-07`**. |
| Windows-to-Windows cross-network gameplay works | **BLOCKED** | Physical Device | No Windows PCs on separate networks in VM (**`BLK-07`**). |
| Windows-to-Android cross-network gameplay works | **BLOCKED** | Physical Device | No physical Android device in VM (**`BLK-07`**). |
| Reconnect and disconnect handling work | **PASS** (local) / **BLOCKED** (physical) | Local Go/Node/Java | Tested in Go (`7/7 -race`), Node (`8/8`), and Java (`53/53`). Real Wi-Fi↔mobile handoff awaits **`BLK-07`**. |
| No secrets leaked | **PASS** | Local Repo | Secret scan **`CLEAN_NO_SECRETS`**; tokens never logged or committed. |
| All regression tests pass | **PASS** | Local CI Suites | Go `7/7`, Node `8/8`, Docker PG17 `ALL_POSTGRES_CHECKS_PASSED`, Java `53/53` (`0` skipped). |

---

## 2. Live Hosted Infrastructure Discovered (Read-Only Verified)

### 2.1 Supabase Project: `AbyssEssentials` (`pxevwfkhrlesfsllsoqm`)
- **Region:** `ap-south-1` (Mumbai) · **Status:** `ACTIVE_HEALTHY` · **Engine:** PostgreSQL `17.12.0.012`
- **API URL:** `https://pxevwfkhrlesfsllsoqm.supabase.co`
- **Live Edge Function Discovered:** **`abyss-api`** (`version: 2`, `ACTIVE`, `verify_jwt: false` at gateway, enforces `HTTP 401` internally on protected endpoints)
  - `GET /functions/v1/abyss-api/api/health` → **`HTTP 200`** `{"ok":true,"service":"abyss-social-api","version":"0.2.0"}`
  - `GET /functions/v1/abyss-api/api/launcher/bootstrap` → **`HTTP 401`** `{"error":"Your Supabase login expired. Sign in again."}`
  - Implements: `/api/launcher/{register,login,logout,bootstrap,messages}`, `/api/presence`, `/api/friends/{search,request,respond,remove}`, `/api/messages/{send,read}`, `/api/notifications/read`.
  - **Missing from `abyss-api`:** `/api/world-share/*` and `/api/party/*`!
- **Catalog Audit (`pg_tables`, `pg_constraint`, `pg_policies`, `role_table_grants`):**
  - 6 existing tables (`users`, `friend_requests`, `friendships`, `presence`, `messages`, `notifications`), **all `0` rows**, all `rowsecurity = true`, **`0` policies**, **`0` triggers**, **`0` functions**, **`0` duplicate/conflicting tables**.
  - Verified `CHECK (user_low < user_high)` on `public.friendships` — matches `are_abyss_friends` & `supabase-store.mjs` `pairLowHigh`!
  - Only `service_role` currently holds table grants on the 6 base tables (safe default).
  - Exact staging migration ready: [20261228_abyss_essentials_hosted_alignment.sql](file:///home/antigravity/Abhayni/AbyssEssentials/supabase/migrations/20261228_abyss_essentials_hosted_alignment.sql) (no `DROP`, no data deletion).

### 2.2 Portal & Relay Hosting
- `https://abyss-launcher.cloud.run`: `/`=`200`, `/api/world-share/health`=`404`, `/api/party`=`404`. Accessible GCP project list only shows `gen-lang-client-0012155079`.
- Cloudflare (`e4c222a5f0055147b8c1e12d2c3f564c`): `0` zones/domains.
- `Cloud Run` and `Cloudflare Workers` cannot carry raw persistent TCP (`25569`/`25570`). Ready deploy configs exist in `relay-server/fly.toml` (`bom` Mumbai) and `relay-server/deploy/docker-compose.yml`.

### 2.3 Launcher Repository (`millida/launcher`)
- Public Tauri 2 + Rust + React repo (`pull: true`, **`push: false`**). Ready-to-drop adapter updated with `friendWorlds` and `joinFriendWorld` in [abyssWorldShareClient.ts](file:///home/antigravity/Abhayni/AbyssEssentials/integrations/millida-launcher/abyssWorldShareClient.ts).
