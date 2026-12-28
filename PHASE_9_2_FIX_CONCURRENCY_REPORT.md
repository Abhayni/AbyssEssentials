# PHASE 9.2 FIX — CONCURRENCY AND FAILURE REPORT

**Local Docker PG16 + PostgREST + Go `-race`:** `PASSED`  
**Hosted Staging Concurrency & Failure Injection:** `BLOCKED` (no staging database/relay credentials).

## 1. Local Verified Concurrency & Atomicity Tests
- **Concurrent double-redeem of single-use World Share join ticket:** `world_share_supabase.test.mjs` test #7 (`PASSED`, `2104.45 ms` on real `postgres:16-alpine` + PostgREST). Exactly one succeeds; replay is atomically rejected.
- **Concurrent friend requests, concurrent idempotent messages & DB rollback atomicity:** `supabase_integration.test.mjs` test #4 (`PASSED`, `550.61 ms` on real `postgres:16-alpine` + PostgREST).
- **Database unavailable / timeout fail-closed (no memory fallback):**
  - `supabase_integration.test.mjs` test #5 (`PASSED`, `206.03 ms`)
  - `world_share_supabase.test.mjs` test #9 (`PASSED`, `5.82 ms`, returns `503 DB_UNAVAILABLE`)
- **Backend restart persistence (real Postgres 16):**
  - Social: `supabase_integration.test.mjs` test #3 (`PASSED`, `780.87 ms`)
  - World Share: `world_share_supabase.test.mjs` test #7 (`PASSED`, `2104.45 ms`)
- **Go relay race detector (`-race`):** `9/9` (+ 5 subtests) `PASSED` (`1.046s`, 0 data races).
- **Rate-limit bucket memory pruning:** Added pruning guard when `buckets.size > 5000` in [`backend-world-share/social-handler.mjs`](file:///home/antigravity/Abhayni/AbyssEssentials/backend-world-share/social-handler.mjs#L42-L52).

## 2. Blocked Hosted Scenarios
- Real hosted Supabase outage/latency injection, hosted relay restart during active session, and concurrent multi-client gameplay across networks: **`BLOCKED`**.
