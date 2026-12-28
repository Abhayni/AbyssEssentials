# PHASE 8.5 — RLS VERIFICATION REPORT

**Engine Tested:** Real Docker `postgres:16-alpine` + `postgrest/postgrest:v12.2.3`
**Scripts Executed:**
- [`supabase/tests/phase8_rls_tests.sql`](file:///home/antigravity/Abhayni/AbyssEssentials/supabase/tests/phase8_rls_tests.sql) — **PASSED** (rolled back)
- [`supabase/tests/phase9_world_share_rls_tests.sql`](file:///home/antigravity/Abhayni/AbyssEssentials/supabase/tests/phase9_world_share_rls_tests.sql) — **PASSED** (rolled back)
- Direct PostgREST HTTP checks with `authenticated` JWTs in [`supabase_integration.test.mjs`](file:///home/antigravity/Abhayni/AbyssEssentials/backend-world-share/supabase_integration.test.mjs) — **PASSED**

---

## 1. Verified Allow / Deny Matrix

| Check | Role | Expected | Observed |
| :--- | :--- | :--- | :--- |
| Read own profile & unblocked active profiles | `authenticated` | ALLOW | ALLOW |
| Update own safe profile columns (`display_name`, `bio`, `status_text`, `avatar_url`, `privacy_settings`, `last_active_at`) | `authenticated` | ALLOW | ALLOW |
| Spoof `id`, `username`, or `deleted_at` via UPDATE | `authenticated` | DENY | DENY (`insufficient_privilege`) |
| Read private `messages` belonging to another pair (A ↔ B queried as C) | `authenticated` | DENY (0 rows) | DENY (0 rows, verified both SQL & PostgREST HTTP) |
| Direct INSERT/UPDATE/DELETE on `friendships`, `user_blocks`, `friend_requests`, `conversations`, `message_receipts`, `social_notifications`, `user_presence`, `world_sessions`, `relay_allocations`, `join_authorizations` | `authenticated` / `anon` | DENY | DENY |
| Direct execute of `accept_friend_request_atomic`, `send_dm_message_atomic`, `consume_join_authorization_atomic`, `revoke_all_world_invitations` | `authenticated` | DENY (`403` / `insufficient_privilege`) | DENY (`403` via PostgREST + `insufficient_privilege` via SQL) |
| Read `relay_allocations` / `join_authorizations` by unrelated stranger | `authenticated` | DENY (0 rows) | DENY (0 rows) |
| Atomic join ticket replay / wrong guest UID | `service_role` | DENY | DENY (`JOIN_TICKET_REPLAYED` / `JOIN_TICKET_FORBIDDEN`) |

---

## 2. Hardened Postgres Grant Fix Discovered

During real Postgres 16 testing, `phase8_rls_tests.sql` caught that `authenticated` lacked explicit `GRANT SELECT` on social tables (which hosted Supabase Cloud normally provides via default schema privileges). Added explicit least-privilege `GRANT SELECT` statements in `supabase/migrations/20261228_phase8_5_social_rpcs.sql` so RLS works consistently on both Supabase Cloud and hardened vanilla PostgreSQL.

## 3. Remaining External Verification

- Re-run both SQL scripts on your **hosted Supabase Cloud staging** project after applying migrations (`BLOCKED` in this VM due to absent staging credentials).
