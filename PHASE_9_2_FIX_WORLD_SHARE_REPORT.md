# PHASE 9.2 FIX — WORLD SHARE REPORT

**Local Memory-Store Suites:** `PASSED` (`world_share.test.mjs` + `world_share_phase9.test.mjs`: `6/6`)  
**Local Real Docker `postgres:16-alpine` + PostgREST + Live `/tmp/abyss-relay`:** `PASSED` (`world_share_supabase.test.mjs`: `4/4`)  
**Hosted Supabase Staging + Hosted Relay E2E:** `BLOCKED` (no staging credentials, no public staging relay, no launcher repo, no cross-network PC/Android devices).

## 1. Freshly Verified Local Flows (Real Postgres 16 + PostgREST)
- `Phase 9.1 REAL Postgres 16 + PostgREST: full World Share lifecycle, concurrent ticket race, SSE isolation & backend restart persistence` (`2104.45 ms`) — `PASSED`
- `Phase 9.1 live Postgres -> Node Backend -> Go abyss-relay v1 handshake & admin stop` (`642.04 ms`) — `PASSED`
- `Phase 9.1 handler returns 503 DB_UNAVAILABLE when Postgres is unreachable (no silent memory fallback)` (`5.82 ms`) — `PASSED`
- `Phase 9.1 storage mode & auth guards: staging/production refuse memory fallback; remote auth mode verifies /auth/v1/user` (`37.71 ms`) — `PASSED`

Covers: session creation, relay allocation persistence, host registration, hashed invitation secrets, single-use join ticket issuance & concurrent double-redeem rejection, revocation/revoke-all, capacity/pause/block enforcement, guest registration, SSE lifecycle events, backend restart persistence, and admin session stop.

## 2. Blocked Real-World Requirements
- Hosted Supabase staging two-account World Share E2E: `BLOCKED`
- Public TLS staging relay host/guest verification: `BLOCKED`
- External Abyss Launcher (`https://github.com/millida/launcher.git`) integration: `BLOCKED`
- Cross-network PC-to-PC and PC-to-Android gameplay verification: `BLOCKED`
