# PHASE 9.1 — RLS VERIFICATION REPORT

**Database Tested:** Real Docker `postgres:16-alpine` + `postgrest/postgrest:v12.2.3`.
**Hosted Supabase Cloud Staging:** `BLOCKED` (no staging credentials in VM).

## 1. SQL Suites Executed (All Rolled Back Cleanly)

| Script | Result |
| :--- | :--- |
| [`supabase/tests/phase8_rls_tests.sql`](file:///home/antigravity/Abhayni/AbyssEssentials/supabase/tests/phase8_rls_tests.sql) | `NOTICE: ALL PHASE 8 RLS ALLOW & DENY ASSERTIONS PASSED` |
| [`supabase/tests/phase9_world_share_rls_tests.sql`](file:///home/antigravity/Abhayni/AbyssEssentials/supabase/tests/phase9_world_share_rls_tests.sql) | `NOTICE: Phase 9 World Share RLS & atomic RPC test suite PASSED (rolled back).` |
| [`supabase/tests/phase9_1_rls_tests.sql`](file:///home/antigravity/Abhayni/AbyssEssentials/supabase/tests/phase9_1_rls_tests.sql) | `NOTICE: ALL PHASE 9.1 WORLD SHARE RLS & RPC SECURITY ASSERTIONS PASSED (rolled back).` |

## 2. Key Assertions Verified

- Stranger `authenticated` role sees **0 rows** on `world_sessions`, `world_invitations`, `relay_allocations`, `join_authorizations`, and `messages`.
- Direct `authenticated` execution of ALL Phase 9 & 9.1 `SECURITY DEFINER` RPCs denied with `insufficient_privilege` (and HTTP `403` via PostgREST).
- Blocked user invitation rejected (`RECIPIENT_NOT_ALLOWED`).
- Non-host termination rejected (`FORBIDDEN_NOT_HOST`).
- Terminated session rejects `register_world_host_atomic` (`SESSION_NOT_FOUND`).
- Concurrent `consume_join_authorization_atomic` race: 2 simultaneous HTTP `/join` calls for 1 ticket returned exact **`[200, 409]`** (`JOIN_TICKET_REPLAYED`).
