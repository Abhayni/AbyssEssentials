# PHASE 9.1 — AUTHENTICATION REPORT

**Module Reused:** [`backend-world-share/supabase-auth.mjs`](file:///home/antigravity/Abhayni/AbyssEssentials/backend-world-share/supabase-auth.mjs) (zero duplicate JWT code).

## 1. Modes Supported

1. **`SUPABASE_AUTH_MODE=hs256` (default):**
   - `verifyHs256Jwt` validates `Authorization: Bearer <jwt>` strictly using `crypto.timingSafeEqual`, rejects `alg: none` / wrong alg / invalid signature / expired / `nbf` / non-UUID `sub`.
   - Supports `SUPABASE_JWT_AUD` and `SUPABASE_JWT_ISS` validation (verified live in `world_share_supabase.test.mjs` — wrong `iss` rejected with `401`).
   - Resolves profile from PostgreSQL and rejects deleted accounts.
2. **`SUPABASE_AUTH_MODE=remote` (for RS256/ES256 Supabase Cloud projects):**
   - `createRemoteSupabaseUserResolver` delegates verification to Supabase Auth `GET /auth/v1/user` with strict `5s` timeout instead of silently assuming HS256.
   - Tested against a local mock `/auth/v1/user` server (`bad` token → `null`, `good` token → verified UUID).

## 2. Storage Mode Fail-Closed Policy (`resolveStorageMode`)

| `APP_ENV` / `NODE_ENV` | Missing Supabase Vars | Behavior |
| :--- | :--- | :--- |
| `test` / `development` | Allowed | Explicit `memory` mode with console warning |
| `staging` | **FORBIDDEN** | Throws startup error — zero silent fallback |
| `production` | **FORBIDDEN** | Throws startup error — zero silent fallback |

## 3. Spoofing Prevention
- `x-user-id`, JSON body `hostUid` / `ownerUid` / `fromUid`, and query parameters are never trusted. Verified live: sending `hostUid: stranger.id` in `/api/world-share/create` still persisted `host_uid = verifiedJwt.sub`.
