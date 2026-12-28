# PHASE 9.2 FIX — SECURITY REPORT

**Local Static Scan & Security Regression:** `PASSED` (0 critical/high findings remaining locally)  
**Hosted Staging Security Verification:** `BLOCKED` (no staging infra/credentials).

## 1. Static Security Scan Results (Executed Freshly)
| Check | Scope | Status | Finding |
| :--- | :--- | :--- | :--- |
| Hardcoded secrets (`eyJ...`, `sk_live_`, `ghp_`, `AIza`, `postgres://user:pass@`) | `backend-world-share/`, `mods/`, `relay-server/`, `src/` (non-test) | `PASSED` | 0 secrets (2 JSDoc prose lines mentioning `service_role` in `social-store.mjs:83` & `stores.mjs:39`) |
| Client-side server secret references | `mods/`, `src/` | `PASSED` | 0 runtime leaks (1 test hit: `ConnectionManagerTest.java:125` passes ephemeral secret to local relay test subprocess) |
| Dangerous code execution / XSS (`eval`, `new Function`, `child_process`, `innerHTML`) | `backend-world-share/` (non-test) | `PASSED` | `CLEAN` |
| Dynamic SQL `EXECUTE` in migrations | `supabase/migrations/` | `PASSED` | `CLEAN` |
| Destructive DDL (`DROP TABLE`, `DROP SCHEMA`, `TRUNCATE`) | `supabase/migrations/` | `PASSED` | `CLEAN` |
| Wildcard CORS (`Access-Control-Allow-Origin`) | `backend-world-share/` | `PASSED` | `NONE` |
| `SECURITY DEFINER` locked `search_path` (live Postgres 16 catalog) | `public` schema | `PASSED` | `secdef_total=36`, `secdef_unlocked=0` (8 older functions use `public`; follow-up option: `public, pg_temp`) |
| RLS coverage (live Postgres 16 catalog) | `public` schema | `PASSED` | `tables_total=19`, `tables_rls=19`, `policies_total=21` |

## 2. Vulnerabilities Fixed in Phase 9.2 Fix
1. **Non-expiring JWT acceptance (`supabase-auth.mjs`):** Fixed `verifyHs256Jwt` so missing or non-numeric `exp` is rejected (`TOKEN_EXPIRED`).
2. **Null/array JWT claims crash (`supabase-auth.mjs`):** Rejected non-object `header` and `claims` before property access.
3. **`APP_ENV=development` masking `NODE_ENV=production` (`supabase-auth.mjs`):** Now fails closed whenever **either** `APP_ENV` or `NODE_ENV` is `production` or `staging`.
4. **Silent fallback on invalid `SUPABASE_AUTH_MODE` (`supabase-auth.mjs`, `server.mjs`):** Now rejects unsupported modes explicitly.
5. **Bearer whitespace injection (`supabase-auth.mjs`):** Tightened regex to `/^Bearer\s+([^\s]+)$/i`.
6. **Empty-string SSE replay & unbounded user history (`realtime.mjs`):** Fixed `replaySince(uid, '')` and added `maxUsers = 10_000` LRU cap.
7. **Rate-limit map pruning (`social-handler.mjs`):** Added stale-entry eviction above `5000` keys.

## 3. Privacy & Free-Feature Compliance
- All player-facing features remain free; zero paid third-party services introduced.
- Zero credentials printed, logged, or committed.
