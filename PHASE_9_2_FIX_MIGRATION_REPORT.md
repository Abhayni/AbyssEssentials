# PHASE 9.2 FIX — MIGRATION REPORT

**Local Lexicographic + PostgreSQL 16 Verification:** `PASSED`  
**Hosted Supabase Staging Application:** `BLOCKED` (no staging credentials, `DATABASE_URL`, `psql`, or `supabase` CLI).

## 1. Preserved Phase 9.2.1 Migration Order (Unchanged)

| # | Migration File | Static Validator | Local Docker PG16 (`ON_ERROR_STOP=1`) | Hosted Staging |
| :--- | :--- | :--- | :--- | :--- |
| 1 | `supabase/migrations/20261227_phase33_world_hosting.sql` | `PASSED` | `PASSED` | `BLOCKED` |
| 2 | `supabase/migrations/20261227_phase34_parties_and_fks.sql` | `PASSED` | `PASSED` | `BLOCKED` |
| 3 | `supabase/migrations/20261227_phase8_social_system.sql` | `PASSED` | `PASSED` | `BLOCKED` |
| 4 | `supabase/migrations/2026122801_phase9_world_share.sql` | `PASSED` | `PASSED` | `BLOCKED` |
| 5 | `supabase/migrations/2026122802_phase8_5_social_rpcs.sql` | `PASSED` | `PASSED` | `BLOCKED` |
| 6 | `supabase/migrations/2026122803_phase9_1_world_share_rpcs.sql` | `PASSED` | `PASSED` | `BLOCKED` |

> **Important:** `supabase/tests/phase8_5_local_shim.sql` was used **only** inside the ephemeral local Docker `postgres:16-alpine` container and must **never** be applied to Supabase Cloud.

## 2. Local Verification Evidence
- **Static check:** `node supabase/validate_migrations.mjs` → `Validation PASSED (19 tables, 19 RLS-enabled, 0 errors)` (11 non-blocking warnings: 8 `HARDEN_SEARCH_PATH` on older `search_path=public` helpers + 3 `EXTERNAL_BASE_DEP` for `AbyssBackend` base tables `profiles`, `friendships`, `user_blocks`).
- **Live PostgreSQL 16 ordered apply:** Applied `ls -1 supabase/migrations/*.sql | sort` verbatim with `psql -v ON_ERROR_STOP=1` inside `postgres:16-alpine`. All 6 succeeded cleanly with 0 errors.
- **No files renamed or modified** in `supabase/migrations/`; all Phase 9.2.1 checksums remain preserved.

## 3. Required Owner Pre-Check Before Hosted Staging Apply
```sql
SELECT version, name
FROM supabase_migrations.schema_migrations
ORDER BY version;
```
Confirm:
1. Base migration `20261225000001_abyss_schema.sql` (`profiles`, `friendships`, `user_blocks`) is present.
2. None of the old `20261228_phase9_world_share`, `20261228_phase8_5_social_rpcs`, or `20261228_phase9_1_world_share_rpcs` versions were applied out-of-band.
3. Target project is the authorized **staging** project (never production).
