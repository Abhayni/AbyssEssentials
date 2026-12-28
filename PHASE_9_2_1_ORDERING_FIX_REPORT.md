# PHASE 9.2.1 — ORDERING FIX REPORT

**Status:** `PASSED` (local safe correction complete; SQL bytes preserved verbatim).

## 1. Exact Renames Performed (Untracked Files Only)

| Old Filename | New Filename | SHA-256 (Verified Identical Before & After) | SQL Bytes Modified? |
| :--- | :--- | :--- | :--- |
| `supabase/migrations/20261228_phase9_world_share.sql` | `supabase/migrations/2026122801_phase9_world_share.sql` | `d7e1a833626f1cd35dec93861c85921dcc34bb2fb392a4e2e3e011aed90e7b0a` | **No** (0 bytes changed) |
| `supabase/migrations/20261228_phase8_5_social_rpcs.sql` | `supabase/migrations/2026122802_phase8_5_social_rpcs.sql` | `98ae880650bf7a4ddb3aa8eef4bf28906ffc1401cad72766c7ea7974b445c5f8` | **No** (0 bytes changed) |
| `supabase/migrations/20261228_phase9_1_world_share_rpcs.sql` | `supabase/migrations/2026122803_phase9_1_world_share_rpcs.sql` | `f86ae5e51bfad84824b2436fdbe05cf2c432f4e1388a56076d9eb85a4ba93c68` | **No** (0 bytes changed) |

Files intentionally **NOT** renamed:
- `supabase/migrations/20261227_phase33_world_hosting.sql` (committed & pushed; already #1)
- `supabase/migrations/20261227_phase34_parties_and_fks.sql` (committed & pushed; already #2)
- `supabase/migrations/20261227_phase8_social_system.sql` (already #3)

## 2. Final Lexicographic Execution Order (Matches Dependency Order)
1. `20261227_phase33_world_hosting.sql`
2. `20261227_phase34_parties_and_fks.sql`
3. `20261227_phase8_social_system.sql`
4. `2026122801_phase9_world_share.sql`
5. `2026122802_phase8_5_social_rpcs.sql`
6. `2026122803_phase9_1_world_share_rpcs.sql`

## 3. Active Reference Updates Made
- [`backend-world-share/stores.mjs`](file:///home/antigravity/Abhayni/AbyssEssentials/backend-world-share/stores.mjs#L37) — JSDoc comment updated to `2026122801_phase9_world_share.sql`.
- [`supabase/tests/phase8_5_local_shim.sql`](file:///home/antigravity/Abhayni/AbyssEssentials/supabase/tests/phase8_5_local_shim.sql#L3) — Header comment updated to `20261227_phase33..2026122803_phase9_1`.
- [`supabase/tests/phase9_world_share_rls_tests.sql`](file:///home/antigravity/Abhayni/AbyssEssentials/supabase/tests/phase9_world_share_rls_tests.sql#L6) — Header comment updated to `2026122801_phase9_world_share.sql`.
- [`PHASE_9_DEPLOYMENT_GUIDE.md`](file:///home/antigravity/Abhayni/AbyssEssentials/PHASE_9_DEPLOYMENT_GUIDE.md#L61-L66) — Ordered staging migration checklist updated to `2026122801`, `2026122802`, `2026122803`.

Historical audit reports (`PHASE_8_5_*.md`, `PHASE_9_*.md`, `PHASE_9_1_*.md`, `PHASE_9_2_*.md`) were intentionally **left unedited** so prior point-in-time audit records remain accurate.

## 4. New Reusable Validation Tooling Added
- [`supabase/validate_migrations.mjs`](file:///home/antigravity/Abhayni/AbyssEssentials/supabase/validate_migrations.mjs) — Zero-dependency Node ESM CLI + exported `analyzeMigrations` / `analyzeMigrationList`. Checks:
  - Filename format (`<8-14 digits>_<slug>.sql`)
  - Destructive DDL (`DROP TABLE`, `DROP SCHEMA`, `TRUNCATE`)
  - Duplicate table definitions (allowing external `AbyssBackend` base-table `IF NOT EXISTS` re-declarations)
  - `ENABLE ROW LEVEL SECURITY` coverage on every created table
  - Locked `SET search_path` on every `SECURITY DEFINER` function (warns if `public` instead of `public, pg_temp`)
  - Strict lexicographic cross-file `public.<object>` dependency ordering (fails with exit code `1` on any violation)
- [`backend-world-share/migration_order.test.mjs`](file:///home/antigravity/Abhayni/AbyssEssentials/backend-world-share/migration_order.test.mjs) — Automated Node tests verifying the live `supabase/migrations/` directory passes AND that unsafe alphabetical ordering, destructive DDL, missing RLS, and unlocked `SECURITY DEFINER` functions all fail loudly.

## 5. Timestamp Format Note
- Supabase CLI accepts `<timestamp>_<slug>.sql` filenames sorted lexicographically; the validator enforces `/^\d{8,14}_[a-z0-9_]+\.sql$/i`.
- Because `2026122801`, `2026122802`, and `2026122803` are 10-digit prefixes strictly greater than `20261227` and strictly ordered relative to each other, any lexicographic runner executes them in exact dependency order.
