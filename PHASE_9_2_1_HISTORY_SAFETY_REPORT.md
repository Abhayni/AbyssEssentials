# PHASE 9.2.1 — MIGRATION HISTORY SAFETY REPORT

**Status:** `PASSED` (local Git safety verified) / `BLOCKED` (remote `supabase_migrations.schema_migrations` cannot be queried without credentials).

## 1. Git History Proof (`git log --stat -- supabase/migrations/`)

| Migration File | Tracked in Git? | Pushed to `origin/main`? | Commits | Renamed in Phase 9.2.1? |
| :--- | :--- | :--- | :--- | :--- |
| `20261227_phase33_world_hosting.sql` | Yes | Yes | `6edff8b` | **No** (preserved) |
| `20261227_phase34_parties_and_fks.sql` | Yes | Yes | `6edff8b`, `de9ffc7` | **No** (preserved) |
| `20261227_phase8_social_system.sql` | No (`??`) | No | — | **No** (already sorts #3) |
| `20261228_phase9_world_share.sql` → `2026122801_phase9_world_share.sql` | No (`??`) | No | — | **Yes** (untracked local file) |
| `20261228_phase8_5_social_rpcs.sql` → `2026122802_phase8_5_social_rpcs.sql` | No (`??`) | No | — | **Yes** (untracked local file) |
| `20261228_phase9_1_world_share_rpcs.sql` → `2026122803_phase9_1_world_share_rpcs.sql` | No (`??`) | No | — | **Yes** (untracked local file) |

Latest commits checked via `git log -n 5 --oneline`:
- `de9ffc7` — `Complete Phases 1-7: hardening, theme engine, 3D cosmetics, animation/pets/emotes, studio UI, abyss_sync_v1, and release audit` (modifies `20261227_phase34_parties_and_fks.sql`)
- `6edff8b` — `Add Phases 1-6, Go TLS relay, world-share backend, SQL migrations, and Phase 1 architecture audit reports` (adds `20261227_phase33_world_hosting.sql` and `20261227_phase34_parties_and_fks.sql`)

## 2. Out-of-Band Remote Application Caveat (`BLOCKED` to Disprove Locally)

Because hosted staging/production credentials are unavailable in this VM, this audit **does NOT assume** the three untracked migrations were never manually copied or applied out-of-band to a remote Supabase project.

Before running `supabase db push` on **any** remote Supabase database (staging or production), the repository owner must execute this read-only check:

```sql
SELECT version, name
FROM supabase_migrations.schema_migrations
ORDER BY version;
```

### Decision Matrix for Owner
- **Case A — None of `20261228_phase9_world_share`, `20261228_phase8_5_social_rpcs`, or `20261228_phase9_1_world_share_rpcs` appear in `schema_migrations`:**  
  Safe to apply all pending migrations cleanly using the new `2026122801` / `2026122802` / `2026122803` filenames.
- **Case B — Any of the old `20261228` versions already appear in `schema_migrations`:**  
  Do **not** blindly run `supabase db push` (it would treat the renamed versions as new migrations). First reconcile `schema_migrations` with an explicit approved staging migration-history plan (or revert the local filenames for that environment if preferred).

## 3. Repository Reference Audit
- **Active code/test/deployment references updated:** Yes — see `PHASE_9_2_1_ORDERING_FIX_REPORT.md`.
- **Remaining active references to old `20261228_phase*` names:** Verified via `rg -n "20261228_phase" backend-world-share supabase mods src relay-server` — only 2 intentional negative test fixtures in `backend-world-share/migration_order.test.mjs` (lines 28 and 32) that assert the validator **rejects** the old unsafe order.
- **Historical phase reports referencing old names (intentionally preserved as immutable audit trail):** 16 files (`PHASE_8_5_COMPLETION_REPORT.md`, `PHASE_8_5_DATABASE_TEST_RESULTS.md`, `PHASE_8_5_RLS_VERIFICATION.md`, `PHASE_8_5_SUPABASE_ADAPTER_REPORT.md`, `PHASE_9_1_COMPLETION_REPORT.md`, `PHASE_9_1_INITIAL_AUDIT.md`, `PHASE_9_1_WORLD_SHARE_DATABASE_REPORT.md`, `PHASE_9_2_COMPLETION_REPORT.md`, `PHASE_9_2_MIGRATION_REPORT.md`, `PHASE_9_2_SECURITY_REPORT.md`, `PHASE_9_2_STAGING_INITIAL_AUDIT.md`, `PHASE_9_COMPLETION_REPORT.md`, `PHASE_9_DATABASE_SECURITY.md`, `PHASE_9_INITIAL_AUDIT.md`, `PHASE_9_TEST_RESULTS.md`, `PHASE_9_WORLD_SHARE_ARCHITECTURE.md`).

## 4. Safety Compliance
- Production database accessed: **No**
- Staging database accessed: **No**
- Existing committed migrations altered/renamed: **No**
- Git history rewritten/reset: **No**
- GitHub push performed: **No**
