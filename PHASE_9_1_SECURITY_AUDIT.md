# PHASE 9.1 — SECURITY AUDIT

## 1. Security Findings & Mitigations

| Category | Check | Result / Mitigation |
| :--- | :--- | :--- |
| IDOR / Impersonation | Client supplies `hostUid: stranger.id` or `x-user-id` | Blocked — identity derived solely from verified Bearer JWT (`world_share_supabase.test.mjs`) |
| JWT Bypass | Expired, wrong `iss`/`aud`, bad sig, `alg: none`, non-UUID `sub` | Rejected with `401` (`supabase_integration.test.mjs`, `world_share_supabase.test.mjs`) |
| Asymmetric Supabase Auth | Hosted RS256/ES256 JWT keys | Supported via `SUPABASE_AUTH_MODE=remote` (`/auth/v1/user`) — never silently assumes HS256 |
| Invitation / Ticket Replay | Simultaneous double `/join` with 1 ticket | Atomic `FOR UPDATE` RPC returned exact **`[200, 409]`** (`JOIN_TICKET_REPLAYED`) |
| Plaintext Secret Storage | `inviteSecret`, `joinTicket` in DB | Stored ONLY as 64-char SHA-256 hex digests (verified directly via `psql`) |
| Unhandled DB Outage Error | Postgres down during `/api/world-share` | Added top-level `try/catch` error boundary in `handler.mjs` → clean `503 DB_UNAVAILABLE` JSON (zero stack trace leak) |
| Silent Memory Fallback | `staging` / `production` missing Supabase env | `resolveStorageMode` throws loudly on startup |
| SSE Cross-User Leakage | Friend's `world_invite_received` & `world_session_terminated` | Verified `stranger` receives **0** events (`world_share_supabase.test.mjs`) |
| Arbitrary Destination / Open Proxy | Relay v1 JSON protocol | Rejected via strict allow-list in Go & Java |
| RLS Bypass | Stranger reads / `authenticated` RPC execution | Denied (`0` rows / HTTP `403` / SQL `insufficient_privilege`) |
| Secret Hygiene | Tokens / `service_role` / relay secrets | Never logged, never exposed to Java or web clients |

## 2. Critical / High Issues Found & Fixed
1. **Hardcoded memory store in `server.mjs`** for World Share → replaced with `createSupabaseWorldShareStore` + strict `staging`/`production` fail-closed check.
2. **Missing top-level `try/catch` in `handler.mjs`** → added structured `{ code, error }` boundary covering `DB_UNAVAILABLE` / `DB_TIMEOUT` / `SocialError`.
3. **Missing Phase 9/9.1 error codes in `mapPgError` (`supabase-social-store.mjs`)** → added 17 codes so replay/forbidden/not-found RPC errors return accurate HTTP statuses (`409` instead of `403 DB_ERROR`).
