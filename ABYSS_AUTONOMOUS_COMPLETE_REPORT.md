# Abyss Essentials — Complete Autonomous Hosted Multiplayer Report

**Generated:** 2026-12-28 (UTC)  
**Repository:** `https://github.com/Abhayni/AbyssEssentials` (`main` @ `6edff8b` + local uncommitted changes)  
**Portal Probed:** `https://abyss-launcher.cloud.run` (`/` → `HTTP 200`, `/api/world-share/health` → `HTTP 404`, `/api/party` → `HTTP 404`)  
**Hosted Supabase Discovered:** `AbyssEssentials` (`pxevwfkhrlesfsllsoqm`, `ap-south-1`, `ACTIVE_HEALTHY`, PostgreSQL `17.12.0.012`)  
**Pricing Rule:** All player-facing features remain **100% FREE forever**.  
**Safety Compliance:** Zero secrets printed or committed · Zero unapproved hosted DB writes · Zero unapproved paid deploys · Zero unapproved Git pushes · Zero fabricated device tests.

---

## 1. Executive Summary

| Acceptance Criterion | Status | Evidence / Exact Blocker |
| --- | --- | --- |
| **Phase A — Infrastructure Discovery** | **`HOSTED_VERIFIED`** (read-only) | Discovered `pxevwfkhrlesfsllsoqm`, `abyss-launcher.cloud.run`, Cloudflare (`0` zones), GCP (`gen-lang-client-0012155079` only), `Abhayni/AbyssBackend`, and `millida/launcher` (`push: false`). |
| **Phase B — Hosted Supabase** | **`LOCALLY_TESTED`** / Hosted **`BLOCKED`** | Schema mismatch fixed via `supabase/migrations/20261228_abyss_essentials_hosted_alignment.sql`, verified **2×** (idempotent) on Docker PostgreSQL 17. Hosted apply awaits **`BLK-01`/`BLK-02`**. |
| **Phase C — Public Go TLS Relay** | **`LOCALLY_TESTED`** / Public **`BLOCKED`** | Hardened `/readyz`, strict admin isolation (`404` on public port), graceful shutdown, structured JSON logs, Compose limits/log rotation. `7/7 -race` + TLS benchmark PASS. Public deploy awaits **`BLK-03`/`BLK-04`**. |
| **Phase D — Backend & Relay Integration** | **`LOCALLY_TESTED`** / Portal **`BLOCKED`** | Added `supabase-auth.mjs`, `supabase-store.mjs`, SSE `/api/world-share/events`, fail-closed `server.mjs`, `docker-compose.local-staging.yml`, `ci-multiplayer.yml`. `6/6` Node tests PASS (live Go relay). Portal wiring awaits **`BLK-05`**. |
| **Phase E — Cross-Network PC Gameplay** | **`LOCALLY_TESTED`** / Live **`BLOCKED`** | **`53/53`** Java JUnit 5 tests PASS (`0` skipped, live Go relay forwarding test **PASSED**). Real separate-network Windows gameplay awaits **`BLK-03`/`BLK-07`**. |
| **Phase F — `millida/launcher` Integration** | **`IMPLEMENTED`** / External **`BLOCKED`** | Inspected `hosting.rs` SSE architecture; created typed adapter contract in `integrations/millida-launcher/`. External repo is read-only (**`BLK-06`**). |
| **Phase G — Automated Test Suites** | **`LOCALLY_TESTED`** (All Green) | Go (`7/7`), TLS E2E (PASS), Node (`6/6`), Docker PG17 (PASS + restart persistence), Java (`53/53`, `0` skipped). |
| **Phase H — Physical Android Gameplay** | **`IMPLEMENTED`** / Device **`BLOCKED`** | Pure-JVM/zero-AWT/TLS-valid `240 KB` mod. Physical Android testing awaits **`BLK-07`**. |
| **Phase I — Security & Final Reports** | **`LOCALLY_TESTED`** | Secret scan `CLEAN_NO_SECRETS`, strict TLS & RLS verified, all deliverable reports created. |

---

## 2. Critical Real-World Discoveries

1. **Hosted Supabase Already Exists (`pxevwfkhrlesfsllsoqm`) — With a Schema Mismatch!**
   - Project `AbyssEssentials` (`https://pxevwfkhrlesfsllsoqm.supabase.co`, `ap-south-1` Mumbai, `ACTIVE_HEALTHY`, Postgres `17.12`).
   - Current migration `20261227083740_create_social_schema` defines `public.users(id, ...)`, `public.friend_requests`, `public.friendships(user_low, user_high, created_at)`, `public.presence`, `public.messages`, and `public.notifications` — **NOT** `Abhayni/AbyssBackend`'s `public.profiles` / `user_a` / `user_b`.
   - All 6 tables currently have **`0` rows**, `rls_enabled = true`, and **`0` RLS policies** (`rls_enabled_no_policy`).
   - Referenced `Phase 8 / 8.5 / 9 / 9.1 / 9.2.1` SQL files do **not** exist in either repo.
2. **Cloud Hosting & Domain Constraints**
   - Cloudflare has **`0` zones/domains** (`[]`); Workers/HTTP-only cannot host raw TCP ports `25569`/`25570`.
   - Connected Google Cloud (`shalinin312@gmail.com`) sees `gen-lang-client-0012155079` only (not `abyss-launcher.cloud.run`). Cloud Run is also HTTP/gRPC-only.
   - `flyctl`, `railway`, `render`, `caddy`, `psql`, `supabase` CLI not installed; `FLY_API_TOKEN`, `RAILWAY_TOKEN`, `SUPABASE_*`, `DATABASE_URL`, `RELAY_*` env vars unset.
3. **`millida/launcher` Inspection**
   - Public Tauri 2 + Rust + React repo (`pull: true`, **`push: false`**); `hosting.rs` consumes authenticated SSE streams (`Accept: text/event-stream`, `: ping`, `data:`), matching our new `GET /api/world-share/events`.

---

## 3. Code & Configuration Changes Made Locally

- `supabase/migrations/20261228_abyss_essentials_hosted_alignment.sql`
- `relay-server/{relay.go,main.go,Dockerfile,relay_test.go,deploy/docker-compose.yml}`
- `backend-world-share/{supabase-auth.mjs,supabase-store.mjs,handler.mjs,server.mjs,world_share.test.mjs}`
- `docker-compose.local-staging.yml`
- `.github/workflows/ci-multiplayer.yml`
- `integrations/millida-launcher/{README.md,abyssWorldShareClient.ts}`

---

## 4. Exact Verified Test & Benchmark Results

- **Go Relay:** `go vet ./...` clean · **`7/7 -race` PASS (`1.082s`)** · `6.1 MB` static binary
- **CA-Signed TLS E2E Benchmark:** `/readyz` `200` · Public admin `404` · Connect `18.82 ms` · RTT `0.471 ms` med / `1.063 ms` p95 · Throughput `66.99 MiB/s` · RAM `12.43 MiB` · Replay `ERR unauthorized` · Untrusted cert rejected
- **Node Backend:** **`6/6` PASS (`2.84s`)** (incl. HS256 JWT + SSE + live Go relay kick/stop)
- **Docker PostgreSQL 17:** Double-apply idempotent PASS · Eve isolated · Bob reads `1/1/1` · Direct writes/RPC blocked · `SECURITY DEFINER` `search_path=public` · Restart persistence (`1/1/3`)
- **Java Fabric 1.21.4 Mod:** **`BUILD SUCCESSFUL` (`38s`) · `53/53` PASS (`0` skipped, `0` failed)** — live Go relay forwarding test **PASSED**!
- **Secret Scan:** **`CLEAN_NO_SECRETS`**

---

## 5. Exact Blockers & Minimum Owner Actions Required to Go Live

1. **`BLK-01`** Confirm `pxevwfkhrlesfsllsoqm` is approved to apply `20261228_abyss_essentials_hosted_alignment.sql`.
2. **`BLK-02`** Store `SUPABASE_ANON_KEY`, `SUPABASE_SERVICE_ROLE_KEY`, `SUPABASE_JWT_SECRET`, `DATABASE_URL` in backend secret manager.
3. **`BLK-03`** Approve/connect a persistent TCP relay host (Fly.io `bom` / Oracle Always Free ARM VPS / VPS).
4. **`BLK-04`** Point a DNS A/AAAA record (`relay.yourdomain.com`) to relay IP for Let's Encrypt TLS.
5. **`BLK-05`** Grant access to `abyss-launcher.cloud.run` GCP project or deploy `backend-world-share/` behind it.
6. **`BLK-06`** Fork `millida/launcher` if direct commits/PR are desired.
7. **`BLK-07`** Run cross-network test on 2 real Windows PCs + 1 physical Android phone.
8. **`BLK-08`** Approve pushing local changes to `Abhayni/AbyssEssentials` `main`.

---

## 6. All Individual Reports in Repo
- `AUTONOMOUS_MASTER_COMPLETION_REPORT.md`
- `AUTONOMOUS_INFRASTRUCTURE_INVENTORY.md`
- `AUTONOMOUS_DEPLOYMENT_STATUS.md`
- `AUTONOMOUS_BLOCKER_TRACKER.md`
- `HOSTED_SUPABASE_DEPLOYMENT_REPORT.md`
- `HOSTED_DATABASE_VERIFICATION.md`
- `PUBLIC_RELAY_DEPLOYMENT_REPORT.md`
- `PUBLIC_RELAY_SECURITY_REPORT.md`
- `WORLD_SHARE_HOSTED_INTEGRATION.md`
- `CROSS_NETWORK_PC_TEST_REPORT.md`
- `CROSS_NETWORK_ANDROID_TEST_REPORT.md`
- `LAUNCHER_INTEGRATION_REPORT.md`
- `MULTIPLAYER_PERFORMANCE_REPORT.md`
- `FINAL_BLOCKERS_AND_OWNER_ACTIONS.md`
