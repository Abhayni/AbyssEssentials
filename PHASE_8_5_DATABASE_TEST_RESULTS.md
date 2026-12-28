# PHASE 8.5 — DATABASE TEST RESULTS

**Execution Date:** 2026-12-28
**Real Local Stack:** Docker `postgres:16-alpine` + `postgrest/postgrest:v12.2.3` + HS256 JWTs + Node.js `v22`
**Hosted Supabase Cloud Staging:** `BLOCKED` (no hosted staging credentials in VM; all real SQL/RLS/concurrency/restart results below are from **real local PostgreSQL 16 + PostgREST v12.2.3**, NOT fabricated cloud staging results).

---

## 1. Migration Execution (Verbatim Against Stock Postgres 16)

All 5 migrations executed cleanly with `psql -v ON_ERROR_STOP=1`:
1. `supabase/migrations/20261227_phase33_world_hosting.sql` — `PASS`
2. `supabase/migrations/20261227_phase34_parties_and_fks.sql` — `PASS`
3. `supabase/migrations/20261227_phase8_social_system.sql` — `PASS`
4. `supabase/migrations/20261228_phase9_world_share.sql` — `PASS`
5. `supabase/migrations/20261228_phase8_5_social_rpcs.sql` — `PASS`

*(Prerequisite: `supabase/tests/phase8_5_local_shim.sql` supplied `auth.users`, `auth.uid()`, `anon`/`authenticated`/`service_role`/`authenticator`, and base `profiles`/`friendships`/`user_blocks` tables matching `AbyssBackend`.)*

---

## 2. Test Suites & Exact Results

| Suite | Target | Result | Status |
| :--- | :--- | :--- | :--- |
| `supabase/tests/phase8_rls_tests.sql` | Real `postgres:16-alpine` | `ALL PHASE 8 RLS ALLOW & DENY ASSERTIONS PASSED` (rolled back) | `IMPLEMENTED_AND_TESTED` |
| `supabase/tests/phase9_world_share_rls_tests.sql` | Real `postgres:16-alpine` | `Phase 9 World Share RLS & atomic RPC test suite PASSED` (rolled back) | `IMPLEMENTED_AND_TESTED` |
| `backend-world-share/supabase_integration.test.mjs` | Real `postgres:16-alpine` + `postgrest:v12.2.3` | **5/5 PASSED, 0 FAILED, 0 SKIPPED** | `IMPLEMENTED_AND_TESTED` |
| `backend-world-share/{social,world_share,world_share_phase9}.test.mjs` | Memory store + live Go relay | **9/9 PASSED, 0 FAILED, 0 SKIPPED** | `IMPLEMENTED_AND_TESTED` |
| Hosted Supabase Cloud staging execution | External Supabase Cloud | Not run (credentials unavailable) | `BLOCKED` |

---

## 3. Real Bugs Caught & Fixed by Running Real Postgres 16

1. **Missing explicit `GRANT SELECT` to `authenticated`:** Running `phase8_rls_tests.sql` against hardened Postgres 16 failed with `permission denied for table profiles`. Fixed by adding explicit least-privilege `GRANT SELECT` statements in `20261228_phase8_5_social_rpcs.sql`.
2. **Missing `auth.users` seed in `phase9_world_share_rls_tests.sql`:** Inserting directly into `public.profiles` failed `profiles_id_fkey`. Fixed by seeding `auth.users` first.
3. **Test assertion mismatch in `supabase_integration.test.mjs`:** Changed `assert.throws(() => verifyHs256Jwt('', ''))` to assert `{ ok: false, code: 'JWT_CONFIG_ERROR' }`.

---

## 4. Detailed Verification Highlights

- **PostgreSQL Constraints Verified Live:** `chk_friendships_order`, `chk_user_blocks_not_self`, `chk_friend_requests_not_self`, `profiles_avatar_url_check`, `user_presence_status_check`, `profiles_id_fkey`.
- **Concurrency & Rollback Verified Live:**
  - 5 simultaneous `sendFriendRequest(A → B)` → **1 succeeded, 4 rejected (`409 DUPLICATE_REQUEST`)**.
  - 5 simultaneous `sendMessage(A → B, same clientMsgId)` → **1 persisted row**, all returned same message ID.
  - Empty message rejected (`EMPTY_MESSAGE`) with **0 orphaned rows**.
- **Restart Persistence Verified Live:** Stopped Node server completely, created brand-new HTTP server + brand-new `createSupabaseSocialStore`, verified friendships, messages, `'read'` receipts, and post-restart block enforcement all persisted in Postgres.
- **Outage & Timeout Verified Live:** Closed port → `SocialError(503, 'DB_UNAVAILABLE')`; hanging server → `SocialError(504, 'DB_TIMEOUT')` within `200ms`.
