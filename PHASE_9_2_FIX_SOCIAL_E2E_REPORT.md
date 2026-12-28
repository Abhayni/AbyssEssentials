# PHASE 9.2 FIX — SOCIAL E2E REPORT

**Local Memory-Store Suite:** `PASSED` (`social.test.mjs`: `3/3`)  
**Local Real Docker `postgres:16-alpine` + PostgREST v12.2.3 Two-Account E2E:** `PASSED` (`supabase_integration.test.mjs`: `5/5`)  
**Hosted Supabase Staging Two-Account E2E:** `BLOCKED` (no staging credentials or authorized `STAGING_TEST_USER_A_JWT` / `STAGING_TEST_USER_B_JWT`).

## 1. Local Verified Two-Account Coverage
- Executed freshly against ephemeral Docker `postgres:16-alpine` + `postgrest:v12.2.3` with HS256 JWTs (`createSupabaseSocialStore`, **no** in-memory store):
  - `Two-Account E2E over REAL Postgres 16 + PostgREST + HS256 JWT + Backend Restart Persistence` (`780.87 ms`) — `PASSED`
  - `Concurrent friend requests, concurrent idempotent messages & DB rollback atomicity` (`550.61 ms`) — `PASSED`
  - `Real Postgres constraints reject invalid rows` (`766.53 ms`) — `PASSED`
  - `Database unavailable and timeout scenarios fail cleanly without silent fallback` (`206.03 ms`) — `PASSED`
- Covers: profile retrieval & privacy, search, friend request send/accept/remove, block/unblock, private DM conversations, message persistence, read receipts, presence, parties, leadership transfer, notifications, unauthorized access rejection, and persistence across backend restart.

## 2. Hosted Staging Status
- Real hosted two-account social E2E (`Account A` and `Account B` on hosted Supabase Auth + Postgres): **`BLOCKED`** — requires authorized staging env vars and two real staging test accounts.
