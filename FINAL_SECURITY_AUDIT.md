# Abyss Essentials — Final Security Audit

**Date:** 2026-12-28 (UTC)  
**Scope:** Hosted Supabase (`pxevwfkhrlesfsllsoqm`), live Edge Function (`abyss-api`), `backend-world-share/`, `relay-server/`, `mods/abyss-essentials/`, and Git working tree.

| Control | Status | Evidence / Finding |
| --- | --- | --- |
| **No secrets in Git** | **PASS** | Automated regex scan returned `CLEAN_NO_SECRETS`; zero keys/tokens printed or committed. |
| **Private relay admin isolation** | **PASS** (local) / **NOT_RUN** (public) | `/internal/sessions/*` returns `HTTP 404` on public health listener when `AllowInsecure=false` and `AdminAddr` is unset (`TestRelayReadyAndStrictAdminIsolation` + TLS E2E). |
| **TLS validation enabled** | **PASS** (local) / **BLOCKED** (public) | Relay refuses startup without TLS cert unless `--dev-insecure-loopback`; untrusted certs rejected with `UNABLE_TO_VERIFY_LEAF_SIGNATURE`; Java client fails closed on insecure non-loopback hosts. |
| **RLS enforced on Supabase** | **PASS** (`HOSTED_VERIFIED`) | **14/14** hosted tables have `rowsecurity = true` and **1 strict policy each**; `get_advisors(type="security")` returned **`[]` (0 ERROR, 0 WARN, 0 INFO)**. Rollback-only hosted test verified `anon`=0, Bob=1/1, Eve=0/0 (`0` leftover rows). |
| **`SECURITY DEFINER` `search_path` & RPC isolation** | **PASS** (`HOSTED_VERIFIED`) | Moved `are_abyss_friends`, `is_abyss_blocked`, and `is_party_member` into non-exposed `private` schema with `auth.uid()` guards (`20261228043029_harden_private_helpers`). Revoked all `public.*` `SECURITY DEFINER` execute grants from `anon`/`authenticated`; all lock `search_path = public`. |
| **Live `abyss-api` Edge Function `verify_jwt: false`** | **PASS** (with advisory note) | Confirmed `/api/launcher/bootstrap` returns `HTTP 401` internally. Note: Gateway-level `verify_jwt` is `false` so `/api/health`, `/api/launcher/login`, and `/api/launcher/register` remain reachable — verify every new route added to `abyss-api` calls auth check first! |
| **JWT verification (`supabase-auth.mjs`)** | **PASS** (local) | Rejects missing, expired, tampered, `alg: "none"`, `role: "anon"`, and missing-`sub` JWTs (`world_share.test.mjs`). |
| **Single-use tickets & replay prevention** | **PASS** (local) | 120s TTL HMAC-SHA256 `jti` tokens; reused guest token rejected over TLS with `ERR unauthorized`. |
| **Friends-only & invite-only authorization** | **PASS** (local) | Verified in `world_share.test.mjs` — strangers, blocked users, and uninvited `invite-only` attempts all return `HTTP 403`. |
| **Private chat & host IP isolation** | **PASS** (local) | `messages` RLS restricts SELECT to `from_uid`/`to_uid` (Eve sees `0`); backend never returns host residential IP to guests. |
| **Fail-closed backend startup** | **PASS** (local) | `server.mjs` refuses to start with `MemoryStore` unless `ALLOW_MEMORY_STORE=true` is explicitly set. |
| **100% free player-facing policy** | **PASS** | Zero VIP, subscriptions, paid cosmetics, ads, or loot boxes anywhere in codebase. |
| **No unapproved GitHub push** | **PASS** | All changes kept local pending approval (`BLK-08`). |
