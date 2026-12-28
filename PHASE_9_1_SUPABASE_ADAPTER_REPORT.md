# PHASE 9.1 — SUPABASE WORLD SHARE ADAPTER REPORT

**Status:** `IMPLEMENTED_AND_TESTED` (real local Docker `postgres:16-alpine` + `postgrest/postgrest:v12.2.3`; hosted Supabase Cloud staging remains `BLOCKED`).

## 1. Architecture & Reuse

- **New Adapter:** [`backend-world-share/supabase-world-share-store.mjs`](file:///home/antigravity/Abhayni/AbyssEssentials/backend-world-share/supabase-world-share-store.mjs) (`createSupabaseWorldShareStore`).
- **Reused Phase 8.5 Infrastructure (Zero Duplication):**
  - Reuses `createSupabaseHttpClient` from [`supabase-social-store.mjs`](file:///home/antigravity/Abhayni/AbyssEssentials/backend-world-share/supabase-social-store.mjs) (shared HTTP client, timeout, abort handling, and PostgreSQL RPC error mapping).
  - Reuses `clampPlayers`, `normalizePrivacy`, `sanitizeWorldName` from [`stores.mjs`](file:///home/antigravity/Abhayni/AbyssEssentials/backend-world-share/stores.mjs).
  - Reuses `parties` / `party_members` tables directly so `/api/world-share/invite-party` works persistently.
- **No Silent Memory Fallback:** `resolveStorageMode` in [`supabase-auth.mjs`](file:///home/antigravity/Abhayni/AbyssEssentials/backend-world-share/supabase-auth.mjs) requires Supabase for both `staging` and `production`; `memory` is permitted only in `test` / `development`.

## 2. Error-Mapping Bug Caught & Fixed

During concurrent join-ticket testing against live Postgres 16, the losing request failed atomically with HTTP `403 DB_ERROR` instead of `409 JOIN_TICKET_REPLAYED` because `RPC_CODE_TO_STATUS` in `supabase-social-store.mjs` lacked the Phase 9 / 9.1 RPC codes. Added all 17 World Share and join-ticket error codes to `RPC_CODE_TO_STATUS`; re-run confirmed exact `[200, 409]` results.
