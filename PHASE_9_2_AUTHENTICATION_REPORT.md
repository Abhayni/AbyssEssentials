# PHASE 9.2 — AUTHENTICATION REPORT

**Hosted Supabase Staging Auth Verification:** `BLOCKED` (no staging project URL, JWT secret, anon key, or staging test-user credentials in VM).

| Check | Hosted Staging | Local Verification (Ph 8.5 / 9.1) |
| :--- | :--- | :--- |
| Valid staging user JWT | `BLOCKED` | `PASSED` (local HS256 JWT) |
| Expired JWT rejection | `BLOCKED` | `PASSED` (`TOKEN_EXPIRED`) |
| Invalid signature rejection | `BLOCKED` | `PASSED` (`INVALID_SIGNATURE`) |
| Wrong audience / wrong issuer rejection | `BLOCKED` | `PASSED` (`401`) |
| Missing Bearer token / spoofed `x-user-id` / `hostUid` | `BLOCKED` | `PASSED` (`401` / ignored) |
| Invalid subject UUID / `alg: none` | `BLOCKED` | `PASSED` (`INVALID_SUB` / `INVALID_ALG`) |
| Remote `/auth/v1/user` mode (`RS256`/`ES256`) | `BLOCKED` | `PASSED` (mock `/auth/v1/user`) |
| `staging` / `production` fail-closed storage guard | `PASSED` (verified locally) | `PASSED` (`resolveStorageMode` throws loudly) |

**Required Staging Check:** Confirm whether your hosted Supabase staging project signs JWTs with `HS256` (`SUPABASE_AUTH_MODE=hs256` + `SUPABASE_JWT_SECRET`) or asymmetric `RS256`/`ES256` (`SUPABASE_AUTH_MODE=remote` + `SUPABASE_ANON_KEY`) before running staging E2E.
