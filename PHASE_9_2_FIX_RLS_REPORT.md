# PHASE 9.2 FIX — RLS REPORT

**Local Ephemeral Docker `postgres:16-alpine`:** `PASSED` (all 3 rollback-wrapped suites passed)  
**Hosted Supabase Staging RLS:** `BLOCKED` (no staging database credentials or `psql`/`supabase` CLI).

## 1. Executed Rollback-Wrapped RLS Test Scripts (Local PG16)

| Script | Environment | Status | Exact Output |
| :--- | :--- | :--- | :--- |
| `supabase/tests/phase8_rls_tests.sql` | Local Docker `postgres:16-alpine` | `PASSED` | `NOTICE: ALL PHASE 8 RLS ALLOW & DENY ASSERTIONS PASSED` (rolled back) |
| `supabase/tests/phase9_world_share_rls_tests.sql` | Local Docker `postgres:16-alpine` | `PASSED` | `NOTICE: Phase 9 World Share RLS & atomic RPC test suite PASSED (rolled back).` (rolled back) |
| `supabase/tests/phase9_1_rls_tests.sql` | Local Docker `postgres:16-alpine` | `PASSED` | `NOTICE: ALL PHASE 9.1 WORLD SHARE RLS & RPC SECURITY ASSERTIONS PASSED (rolled back).` (rolled back) |
| Same 3 scripts against hosted staging | Hosted Supabase Staging | `BLOCKED` | Missing `DATABASE_URL` and `psql` CLI |

## 2. Policy Coverage Summary
- **Tables:** 19 total, 19 RLS-enabled (`100%`).
- **Policies:** 21 (`phase33`: 4, `phase34`: 3, `phase8`: 12, `phase9`: 2).
- **Direct client writes:** Restricted via deny-by-default RLS + explicit `GRANT SELECT` grants in `2026122802_phase8_5_social_rpcs.sql`; privileged mutations route through atomic `SECURITY DEFINER` RPCs with locked `search_path`.
- **No RLS rules were disabled or weakened.**
