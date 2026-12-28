# PHASE 8.5 — SUPABASE ADAPTER REPORT

**Project:** Abyss Essentials (`abyss_essentials` v`0.1.0`)
**Date:** 2026-12-28
**Status:** `IMPLEMENTED_AND_TESTED` (verified against **real local Docker `postgres:16-alpine` + `postgrest/postgrest:v12.2.3` + HS256 JWTs**; hosted Supabase Cloud staging remains `BLOCKED` due to missing cloud credentials).

---

## 1. Files Implemented / Upgraded

| File | Role |
| :--- | :--- |
| [`backend-world-share/supabase-social-store.mjs`](file:///home/antigravity/Abhayni/AbyssEssentials/backend-world-share/supabase-social-store.mjs) | Complete `createSupabaseSocialStore` + `createSupabaseHttpClient` implementing 100% of `createSocialMemoryStore`'s contract |
| [`backend-world-share/supabase-auth.mjs`](file:///home/antigravity/Abhayni/AbyssEssentials/backend-world-share/supabase-auth.mjs) | Zero-dependency HS256 JWT verifier (`verifyHs256Jwt`), Bearer-only `createJwtUserResolver`, and fail-closed `assertProductionStoreConfig` |
| [`supabase/migrations/20261228_phase8_5_social_rpcs.sql`](file:///home/antigravity/Abhayni/AbyssEssentials/supabase/migrations/20261228_phase8_5_social_rpcs.sql) | 15 atomic, row-locked `SECURITY DEFINER` PostgreSQL RPCs (`search_path = public, pg_temp`, `service_role` only) + explicit least-privilege `GRANT SELECT` to `authenticated` |
| [`backend-world-share/server.mjs`](file:///home/antigravity/Abhayni/AbyssEssentials/backend-world-share/server.mjs) | Refuses silent memory fallback when `NODE_ENV=production`; wires `createSupabaseSocialStore` + `createJwtUserResolver` + `createSocialHandler` + `createWorldShareHandler` |
| [`backend-world-share/supabase_integration.test.mjs`](file:///home/antigravity/Abhayni/AbyssEssentials/backend-world-share/supabase_integration.test.mjs) | Real Postgres 16 + PostgREST v12.2.3 integration suite (JWT, constraints, RLS, concurrency, rollback, restart persistence, DB outage/timeout, two-account E2E) |
| [`supabase/tests/phase8_5_local_shim.sql`](file:///home/antigravity/Abhayni/AbyssEssentials/supabase/tests/phase8_5_local_shim.sql) | **Local-only** test shim for running verbatim migrations on stock `postgres:16-alpine` (do NOT apply to Supabase Cloud) |

---

## 2. Full Contract Coverage

- **Profiles & Privacy:** `getUser`, `getPublicProfile`, `updateProfile`, `searchProfiles` (case-insensitive, hides private emails, enforces block & `profileVisibility`).
- **Blocks:** `isBlocked`, `blockUser` (`block_user_atomic`), `unblockUser`, `listBlocked`.
- **Friends & Requests:** `areFriends`, `findUserByRef`, `sendFriendRequest` (`send_friend_request_atomic`), `respondFriendRequest` (`respond_friend_request_atomic`), `cancelFriendRequest`, `removeFriend`, `listFriends` (batched unread counts, no N+1), `listFriendRequests`.
- **Private Chat:** `openConversation` (`open_dm_conversation_atomic`), `listConversations`, `sendMessage` (`send_dm_message_atomic`, idempotent `clientMsgId`, starts strictly at `'sent'`), `getMessages` (cursor pagination), `markDelivered` (`mark_messages_delivered_atomic`, never downgrades), `markRead` (`mark_conversation_read_atomic`), `deleteMessage` (`delete_message_atomic`).
- **Parties:** `getPartySnapshot`, `createParty` (`create_party_atomic`), `inviteToParty` (`invite_to_party_atomic`), `cancelPartyInvite`, `respondPartyInvite` (`respond_party_invite_atomic`), `leaveParty` (`leave_party_atomic`, deterministic succession), `disbandParty` (`disband_party_atomic`), `kickPartyMember` (`kick_party_member_atomic`), `promotePartyMember` (`promote_party_member_atomic`), `cleanupStale` (`cleanup_stale_social_state`).
- **Presence & Notifications:** `setPresence` (multi-device upsert), `getPresenceForViewer` (privacy + block aware), `listNotifications`, `markNotificationsRead`.

---

## 3. Compatibility Note (`restPathPrefix`)

- Hosted Supabase Cloud serves PostgREST under `/rest/v1` (the default `restPathPrefix: '/rest/v1'`).
- Standalone PostgREST serves at `/` (`SUPABASE_REST_PREFIX=''`). Both are supported cleanly without changing store logic.
- `createSocialMemoryStore` remains preserved as the unit/memory test adapter; `assertProductionStoreConfig` forbids silent fallback to memory storage in production.
