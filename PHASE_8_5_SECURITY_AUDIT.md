# PHASE 8.5 — SECURITY AUDIT

## 1. Security Controls Implemented & Verified

| Control | Implementation | Verification |
| :--- | :--- | :--- |
| Server-side JWT verification | `verifyHs256Jwt` uses `crypto.timingSafeEqual`, rejects `alg: none`, wrong algorithm, bad signature, expired/`nbf` tokens, and non-UUID `sub` claims | `supabase_integration.test.mjs` (`IMPLEMENTED_AND_TESTED`) |
| Never trust client-provided UIDs | `extractBearerToken` reads `Authorization: Bearer ...` only; ignores `x-user-id`, query params, and body sender fields | `supabase_integration.test.mjs` (`401` on spoofed `x-user-id`) |
| Fail-closed production guard | `assertProductionStoreConfig` throws on startup if `NODE_ENV=production` lacks `SUPABASE_URL`, `SUPABASE_SERVICE_ROLE_KEY`, or `SUPABASE_JWT_SECRET` — **never silently falls back to memory storage** | `supabase_integration.test.mjs` (`IMPLEMENTED_AND_TESTED`) |
| `service_role` isolation | Server-only module (`supabase-social-store.mjs`); never imported by Java mod or web client | Code audit (`IMPLEMENTED_AND_TESTED`) |
| Locked `search_path` on RPCs | Every Phase 8.5 & Phase 9 `SECURITY DEFINER` RPC sets `search_path = public, pg_temp` and revokes `EXECUTE` from `public`, `anon`, and `authenticated` | Verified live on Postgres 16 (`403` on PostgREST RPC call as `authenticated`) |
| Safe error mapping | Raw Postgres errors are mapped to stable codes (`DB_UNAVAILABLE`, `DB_TIMEOUT`, `DUPLICATE_REQUEST`, etc.) without leaking SQL text, keys, or private data | `supabase-social-store.mjs` (`IMPLEMENTED_AND_TESTED`) |
| Private data non-disclosure | Email addresses never returned in `searchProfiles`, `getPublicProfile`, or `listFriends` | Verified live in `supabase_integration.test.mjs` |
| SQL / PostgREST filter safety | All IDs validated by strict `UUID_RE`; search wildcards stripped of `%*,()` | Code audit & live tests |

## 2. Advisories / Remaining Items

1. **Hosted Supabase Auth RS256/ES256:** Current `verifyHs256Jwt` covers Supabase HS256 JWTs. If your hosted project migrates to asymmetric JWKS keys, add a remote `/auth/v1/user` or JWKS verifier before cutover.
2. **Global Cleanup Endpoint:** `POST /api/party/cleanup` in `social-handler.mjs` triggers idempotent stale cleanup; consider gating behind admin secret or cron in production.
3. **Production Secret Rotation:** Ensure `SUPABASE_SERVICE_ROLE_KEY`, `SUPABASE_JWT_SECRET`, `RELAY_SIGNING_SECRET`, and `RELAY_ADMIN_SECRET` are distinct secrets stored in your cloud secret manager only.
