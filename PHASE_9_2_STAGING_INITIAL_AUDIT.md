# PHASE 9.2 — STAGING INITIAL AUDIT

**Project:** Abyss Essentials (`abyss_essentials` v`0.1.0`)
**Date:** 2026-12-28
**Environment:** Headless Linux VM (Node `v22`, Go `1.24`, OpenJDK `21`, Docker available; `psql` = **NO**, `supabase` CLI = **NO**).

---

## 1. Staging Credential Availability Check (Values Never Printed)

| Environment Variable / Tool | Status |
| :--- | :--- |
| `SUPABASE_URL` / `SUPABASE_STAGING_URL` | `MISSING` (`BLOCKED`) |
| `SUPABASE_SERVICE_ROLE_KEY` | `MISSING` (`BLOCKED`) |
| `SUPABASE_ANON_KEY` | `MISSING` (`BLOCKED`) |
| `SUPABASE_JWT_SECRET` | `MISSING` (`BLOCKED`) |
| `SUPABASE_ACCESS_TOKEN` | `MISSING` (`BLOCKED`) |
| `DATABASE_URL` | `MISSING` (`BLOCKED`) |
| `RELAY_SIGNING_SECRET` / `RELAY_ADMIN_SECRET` | `MISSING` (`BLOCKED`) |
| `psql` / `supabase` CLI | `NO` (`BLOCKED`) |
| `.env` files on disk | `.env.example` only (public `VITE_SUPABASE_*` placeholders) |

**Decision (Per Section 2 — Staging Safety):** All external/hosted Supabase staging operations are **STOPPED** and marked **`BLOCKED`**. Zero credentials were invented, zero production resources were touched, and zero external mutations were attempted.

---

## 2. Pre-Staging Static & Schema Readiness Audit

| Audit Item | Result | Classification |
| :--- | :--- | :--- |
| Tables with `ENABLE ROW LEVEL SECURITY` | `19/19` tables enabled | `PASSED` |
| RLS Policies defined | `21` policies across migrations | `PASSED` |
| `SECURITY DEFINER` functions with locked `search_path` | `36/36` locked (`public` on Phase 3.3/3.4/8; `public, pg_temp` on Phase 8.5/9/9.1) | `PASSED` (hardening note recorded) |
| Destructive SQL check (`DROP TABLE`, `DROP SCHEMA`, `TRUNCATE`) | `0` found | `PASSED` |
| Client secret leak scan (`mods/`, `src/`) | `0` leaks in `src/main` or `src/` (1 test-only env pass in `ConnectionManagerTest.java:125`) | `PASSED` |
| **Alphabetical migration order check** | **`20261228_phase8_5_social_rpcs.sql` and `20261228_phase9_1_world_share_rpcs.sql` sort BEFORE `20261228_phase9_world_share.sql`!** | **`FAILED` (CRITICAL pre-staging finding!)** |
| Local backend regression (`social`, `world_share`, `world_share_phase9`) | Fresh run: `9/9` passed (`4.24s`) | `PASSED` |

---

## 3. Critical Finding: Fix Migration Ordering Before `supabase db push`

`ls -1 supabase/migrations/` produces:
```text
20261227_phase33_world_hosting.sql
20261227_phase34_parties_and_fks.sql
20261227_phase8_social_system.sql
20261228_phase8_5_social_rpcs.sql       <-- references public.relay_allocations & public.join_authorizations!
20261228_phase9_1_world_share_rpcs.sql  <-- references public.relay_allocations, join_authorizations, is_world_session_host!
20261228_phase9_world_share.sql         <-- creates those tables & helper!
```
**Impact:** Running `supabase db push` alphabetically on a fresh hosted staging project **will fail**. Before applying to hosted staging, apply in explicit dependency order (`phase33` → `phase34` → `phase8` → `phase9` → `phase8_5` → `phase9_1`) or approve renaming the 3 `20261228_*` files with sequential prefixes (`2026122801_`, `2026122802_`, `2026122803_`).
