# PHASE 9.1 — INITIAL AUDIT (World Share Supabase Integration)

**Project:** Abyss Essentials (`abyss_essentials` v`0.1.0`)
**Date:** 2026-12-28
**Branch:** `main` (uncommitted Phases 8, 8.5, and 9 changes preserved intact)

---

## 1. Storage Usage Audit (Memory vs. PostgreSQL)

| Subsystem | Current Store in `server.mjs` | Status Before Phase 9.1 | Target After Phase 9.1 |
| :--- | :--- | :--- | :--- |
| Social (Profiles, Friends, Blocks, Chat, Parties, Presence, Notifications) | `createSupabaseSocialStore` (when Supabase env set) | `IMPLEMENTED_AND_TESTED` (Phase 8.5) | Reuse unchanged |
| World Share Sessions, Allocations, Invitations, Members, Join Tickets, Events | `createMemoryStore()` (hardcoded on line 48 of `server.mjs`!) | **GAP — Memory only!** | `createSupabaseWorldShareStore` (required in `staging` & `production`) |
| Party API inside `handler.mjs` | Shared `store` passed to `createWorldShareHandler` | Uses `createMemoryStore()` | Wired to PostgreSQL `parties` / `party_members` / `party_invites` via Phase 8.5 RPCs |
| Authentication Middleware | `createJwtUserResolver` (`supabase-auth.mjs`) | HS256 only; `assertProductionStoreConfig` checks `production` only | Reuse unchanged + support `staging` enforcement, optional `aud`/`iss` env vars, and optional remote `/auth/v1/user` mode for asymmetric Supabase keys |
| Realtime SSE Events | `realtime.mjs` | Has `world_invite_received`, `world_invite_revoked`, `world_session_updated`, `world_guest_removed` | Add `world_session_created`, `world_session_terminated`, `world_settings_updated` |

---

## 2. Exact Phase 9.1 Gaps Found

1. **No PostgreSQL adapter for World Share:** `backend-world-share/stores.mjs` only provides `createMemoryStore`.
2. **Missing World Share atomic RPCs:** Phase 9 migration `20261228_phase9_world_share.sql` created `revoke_all_world_invitations`, `consume_join_authorization_atomic`, and `expire_stale_world_share_resources`, but lacked atomic RPCs for session creation, relay allocation, host/guest registration, invite creation, single-invite revocation, settings update, guest kick, and session termination.
3. **`server.mjs` hardcoded memory store for World Share** and only enforced Supabase in `NODE_ENV=production` (not `staging`).
4. **Java `WorldHostingApi` & `WorldHostingHelper`:** All 9 Phase 9 REST paths match `handler.mjs`; `WorldHostingHelper` can chain `revokeAll`/`stop` cleanly and add optional one-time-ticket join helper without altering UI layout.
5. **External Launcher Repo (`https://github.com/millida/launcher.git`):** Not accessible/cloned in this VM (`BLOCKED`).

---

## 3. Reuse Plan (Zero Duplication)

- Reuse `createSupabaseHttpClient` from `backend-world-share/supabase-social-store.mjs`.
- Reuse `verifyHs256Jwt`, `extractBearerToken`, `createJwtUserResolver`, `assertProductionStoreConfig` from `backend-world-share/supabase-auth.mjs`.
- Reuse existing Phase 9 tables/views (`world_sessions`, `world_invitations`, `world_session_guests`, `world_session_events`, `relay_allocations`, `join_authorizations`) and existing RPCs (`revoke_all_world_invitations`, `consume_join_authorization_atomic`, `expire_stale_world_share_resources`).
- Keep `createMemoryStore` and `createSocialMemoryStore` strictly for unit/local memory tests.
