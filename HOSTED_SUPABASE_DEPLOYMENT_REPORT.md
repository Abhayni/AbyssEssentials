# Abyss Essentials — Hosted Supabase Deployment Report

**Date:** 2026-12-28 (UTC)  
**Project Discovered:** `AbyssEssentials` (`ref: pxevwfkhrlesfsllsoqm`, Org: `Abhayni's Org`, Region: `ap-south-1`, PostgreSQL `17.12.0.012`, Status: `ACTIVE_HEALTHY`)  
**API URL:** `https://pxevwfkhrlesfsllsoqm.supabase.co`  
**Overall Classification:** **`IMPLEMENTED` + `LOCALLY_TESTED` · Hosted Migration: `BLOCKED` (awaiting owner confirmation `BLK-01`)**

---

## 1. Key Findings on Hosted Project `pxevwfkhrlesfsllsoqm`
1. The project **already exists** and is healthy (`ACTIVE_HEALTHY`, Mumbai `ap-south-1` — optimal for India players!).
2. It currently contains 1 applied migration: `20261227083740_create_social_schema`.
3. **CRITICAL SCHEMA MISMATCH DISCOVERED:**
   - Live project uses `public.users(id)` and `public.friendships(user_low, user_high)` — **NOT** `Abhayni/AbyssBackend`'s `public.profiles(id)` and `public.friendships(user_a, user_b)`.
   - All 6 existing tables (`users`, `friend_requests`, `friendships`, `presence`, `messages`, `notifications`) currently have **`0` rows**, `rls_enabled = true`, and **`0` RLS policies** (`rls_enabled_no_policy` security advisor INFO lint).
   - Missing tables: `user_blocks`, `world_sessions`, `world_invitations`, `world_session_guests`, `world_session_events`, `parties`, `party_members`, `party_invites`.
4. **Referenced `Phase 8 / 8.5 / 9 / 9.1 / 9.2.1` migrations do NOT exist** anywhere in `AbyssEssentials` or `AbyssBackend`.

## 2. What Was Implemented Autonomously
- **[20261228_abyss_essentials_hosted_alignment.sql](file:///home/antigravity/Abhayni/AbyssEssentials/supabase/migrations/20261228_abyss_essentials_hosted_alignment.sql):** Strictly additive, idempotent migration matching the real `pxevwfkhrlesfsllsoqm` schema (zero `DROP` statements, preserves all existing rows, zero gameplay packet storage).
- **[supabase-auth.mjs](file:///home/antigravity/Abhayni/AbyssEssentials/backend-world-share/supabase-auth.mjs):** Real Supabase JWT verifier (local HS256 via `SUPABASE_JWT_SECRET` + fallback live `/auth/v1/user` check; fail-closed on missing/invalid/expired/`alg:none`/`role:anon` tokens).
- **[supabase-store.mjs](file:///home/antigravity/Abhayni/AbyssEssentials/backend-world-share/supabase-store.mjs):** Real PostgREST `service_role` store aligned to `public.users`, `friendships.user_low/user_high`, `user_blocks`, `world_*`, and `party_*`.

## 3. Why Hosted Migration & Live Auth Were Not Applied Yet
- We did **not** apply `20261228_abyss_essentials_hosted_alignment.sql` to `pxevwfkhrlesfsllsoqm` yet because applying schema migrations to a hosted database requires explicit owner confirmation (`BLK-01`: confirm `pxevwfkhrlesfsllsoqm` is approved for this migration).
- `SUPABASE_ANON_KEY`, `SUPABASE_SERVICE_ROLE_KEY`, `SUPABASE_JWT_SECRET`, and `DATABASE_URL` are not set in the runtime environment (`BLK-02`).

## 4. Exact Verification Matrix
| Item | Status |
| --- | --- |
| Hosted project discovered & inspected read-only | **HOSTED_VERIFIED** |
| Schema-aligned migration authored (`20261228`) | **IMPLEMENTED** |
| Idempotent double-apply on Docker PostgreSQL 17 | **LOCALLY_TESTED** |
| RLS + two-account isolation + `SECURITY DEFINER` checks | **LOCALLY_TESTED** |
| Backend restart persistence check (Docker PG17) | **LOCALLY_TESTED** |
| HS256 JWT validation (valid/expired/tampered/alg=none/anon) | **LOCALLY_TESTED** |
| Live hosted migration apply on `pxevwfkhrlesfsllsoqm` | **BLOCKED** (`BLK-01`) |
| Live hosted 2-account Supabase Auth & PostgREST E2E | **BLOCKED** (`BLK-01`, `BLK-02`) |
