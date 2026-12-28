# PHASE 9.2 — MIGRATION REPORT

**Hosted Supabase Staging Status:** `BLOCKED` (no staging credentials, `DATABASE_URL`, `psql`, or `supabase` CLI in VM).

## 1. Required Dependency Order vs. Current Filename Order

| Step | Migration File | Hosted Staging | Prior Local Docker `postgres:16-alpine` (Ph 9.1) |
| :--- | :--- | :--- | :--- |
| 1 | `supabase/migrations/20261227_phase33_world_hosting.sql` | `BLOCKED` | `PASSED` |
| 2 | `supabase/migrations/20261227_phase34_parties_and_fks.sql` | `BLOCKED` | `PASSED` |
| 3 | `supabase/migrations/20261227_phase8_social_system.sql` | `BLOCKED` | `PASSED` |
| 4 | `supabase/migrations/20261228_phase9_world_share.sql` | `BLOCKED` | `PASSED` |
| 5 | `supabase/migrations/20261228_phase8_5_social_rpcs.sql` | `BLOCKED` | `PASSED` |
| 6 | `supabase/migrations/20261228_phase9_1_world_share_rpcs.sql` | `BLOCKED` | `PASSED` |

## 2. CRITICAL Pre-Staging Finding (`FAILED`)
- **Issue:** Lexicographic filename order puts `20261228_phase8_5_social_rpcs.sql` and `20261228_phase9_1_world_share_rpcs.sql` **before** `20261228_phase9_world_share.sql`.
- **Root Cause:** Both RPC files depend on `public.relay_allocations`, `public.join_authorizations`, and/or `public.is_world_session_host` created in `20261228_phase9_world_share.sql`.
- **Required Fix (Requires Approval Before Renaming):** Either rename to `2026122801_phase9_world_share.sql`, `2026122802_phase8_5_social_rpcs.sql`, `2026122803_phase9_1_world_share_rpcs.sql`, OR execute via an explicit ordered staging SQL runner.
- **Note:** Do **NOT** apply `supabase/tests/phase8_5_local_shim.sql` to hosted Supabase Cloud.

## 3. Destructive SQL Check
- `rg -i "\b(drop table|drop schema|truncate)\b" supabase/migrations/` → **0 matches** (`PASSED`).
- No production migration was executed (`PASSED` safety compliance).
