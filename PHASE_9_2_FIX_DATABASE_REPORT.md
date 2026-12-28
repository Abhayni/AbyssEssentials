# PHASE 9.2 FIX — DATABASE REPORT

**Local Ephemeral Docker `postgres:16-alpine`:** `PASSED`  
**Hosted Supabase Staging Database:** `BLOCKED` (no `SUPABASE_URL`, `DATABASE_URL`, `SUPABASE_SERVICE_ROLE_KEY`, or CLIs).

## 1. Live PostgreSQL 16 Catalog Evidence (Local Docker)
Command executed inside ephemeral container `abyss-p85-pg` (`postgres:16-alpine`) immediately after applying all 6 migrations in strict lexicographic order:

```text
tables_total=19
tables_rls=19
policies_total=21
views_total=5
secdef_total=36
secdef_unlocked=0
```

| Verification Item | Local Docker PG16 | Hosted Staging |
| :--- | :--- | :--- |
| All 19 tables created | `PASSED` | `BLOCKED` |
| RLS enabled on 19/19 tables | `PASSED` | `BLOCKED` |
| 21 RLS policies registered | `PASSED` | `BLOCKED` |
| 5 compatibility views created | `PASSED` | `BLOCKED` |
| 36/36 `SECURITY DEFINER` functions have locked `search_path` (`secdef_unlocked=0`) | `PASSED` | `BLOCKED` |
| Check constraints & FK enforcement (`chk_friendships_order`, `chk_user_blocks_not_self`, `chk_friend_requests_not_self`, `profiles_avatar_url_check`, `user_presence_status_check`, `profiles_id_fkey`) | `PASSED` (`Real Postgres constraints reject invalid rows`) | `BLOCKED` |
| Zero destructive DDL / zero dynamic `EXECUTE` | `PASSED` | `BLOCKED` |
| PostgREST v12.2.3 RPC calls & error mapping | `PASSED` | `BLOCKED` |
| Backend restart persistence | `PASSED` (local Docker PG16) | `BLOCKED` |
| DB unreachable / timeout returns `503 DB_UNAVAILABLE` (no memory fallback) | `PASSED` (local Docker PG16) | `BLOCKED` |
| Ephemeral containers cleaned up after run | `PASSED` | — |

## 2. Non-Blocking Hardening Note
8 older `SECURITY DEFINER` functions in Phases 33, 34, and 8 lock `search_path=public` rather than `public, pg_temp` (used by Phases 8.5, 9, and 9.1). Tracked as optional follow-up hardening to avoid modifying existing committed migrations during Phase 9.2.
