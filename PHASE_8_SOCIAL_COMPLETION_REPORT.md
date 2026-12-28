# Abyss Essentials — Phase 8 Social Completion Report

**Date:** 2026-12-27  
**Project:** Abyss Essentials (`abyss_essentials` v`0.1.0`)  
**Repository:** `https://github.com/Abhayni/AbyssEssentials` (branch `main`, base commit `de9ffc7`)  
**Target:** Minecraft Fabric `1.21.4` | Java `21` | Windows PC & Android Java Launchers | Supabase + Portal `https://abyss-launcher.cloud.run`  
**Production Safety:** Zero production DB migrations, zero deployments, zero secret rotations, zero DNS changes, and zero GitHub pushes performed. Existing uncommitted `PHASES_1_TO_7_COMPLETE_CHANGES_REPORT.md` preserved.

---

## 1. Status Classification Key

- `IMPLEMENTED_AND_TESTED` — Code implemented and verified by automated unit/integration/E2E tests in this environment.
- `IMPLEMENTED_NOT_FULLY_VERIFIED` — Code implemented and compiled cleanly; awaiting live Minecraft client, real Android device, or deployed staging backend verification.
- `PARTIALLY_IMPLEMENTED` — Core implemented; specific optional/live pieces remain pending.
- `BLOCKED` — Cannot be executed in this VM due to missing external credentials, CLI tooling (`psql`/`supabase`), or undeployed live backend.
- `NOT_IMPLEMENTED` — Not built.

---

## 2. Feature-to-File Audit & Completion Matrix

> [!IMPORTANT]
> **Critical Distinction (Local Memory Store vs. Real Supabase):**
> All `IMPLEMENTED_AND_TESTED` backend entries below were verified **only** against `createSocialMemoryStore` over local HTTP/SSE — **NOT** against a real PostgreSQL/Supabase database. `createSupabaseRestClient(...)` in `social-store.mjs` is only a minimal REST `fetch` helper, **not** a completed Supabase-backed social store adapter, and `backend-world-share/server.mjs` still fails closed (`resolveUser: async () => null`).

| Domain / Feature | Local Contract Status | Live Supabase / Portal Status | Key Files |
| --- | --- | --- | --- |
| **Account & Profile System** (stable UUID, username, display name, avatar HTTPS check, bio, status text, privacy settings, created/last active, deleted account handling) | `IMPLEMENTED_AND_TESTED` (memory store + API) | `PARTIALLY_IMPLEMENTED` / `BLOCKED` (SQL written; no Supabase store adapter or live DB test) | `supabase/migrations/20261227_phase8_social_system.sql`, `backend-world-share/social-store.mjs`, `backend-world-share/social-handler.mjs`, `mods/.../api/LauncherApi.java`, `mods/.../social/SocialModels.java` |
| **Friend Request System** (send, receive, atomic accept, reject, cancel outgoing, remove, list, search, online filter, pending count, 14d expiration, self/dup/block/spam guards) | `IMPLEMENTED_AND_TESTED` (memory store + HTTP) | `PARTIALLY_IMPLEMENTED` / `BLOCKED` (no live Supabase store adapter/RPC call tested) | `backend-world-share/social-store.mjs`, `backend-world-share/social-handler.mjs`, `mods/.../friends/FriendsApi.java`, `mods/.../ui/AbyssFriendsScreen.java` |
| **Block & Privacy System** (block/unblock, list blocked, friend-request/DM/party-invite restrictions, hide online status & last seen, profile visibility, bidirectional backend enforcement) | `IMPLEMENTED_AND_TESTED` (memory store + HTTP) | `PARTIALLY_IMPLEMENTED` / `BLOCKED` (not verified on live Supabase/RLS) | `supabase/migrations/20261227_phase8_social_system.sql`, `backend-world-share/social-store.mjs`, `backend-world-share/social-handler.mjs`, `mods/.../friends/FriendsApi.java`, `mods/.../ui/AbyssFriendsScreen.java` |
| **User Search** (case-insensitive username & display-name match, pagination, min length 2, rate limit `20/min`, safe fields only — zero email/secret exposure) | `IMPLEMENTED_AND_TESTED` (memory store + HTTP) | `PARTIALLY_IMPLEMENTED` / `BLOCKED` (not verified on live Postgres indexes) | `backend-world-share/social-store.mjs`, `backend-world-share/social-handler.mjs`, `mods/.../friends/FriendsApi.java` |
| **Private 1:1 Chat System** (conversation create/reuse, list, cursor pagination, `clientMsgId` idempotency, sent/delivered/read receipts, never fakes delivery on insert, sender-only soft delete, block & membership checks) | `IMPLEMENTED_AND_TESTED` (memory store + Java store) | `PARTIALLY_IMPLEMENTED` / `BLOCKED` (no live Supabase store adapter or DB E2E) | `supabase/migrations/20261227_phase8_social_system.sql`, `backend-world-share/social-store.mjs`, `backend-world-share/social-handler.mjs`, `mods/.../chat/ChatApi.java`, `mods/.../social/SocialStateStore.java`, `mods/.../ui/AbyssFriendsScreen.java` |
| **Party System** (create with `maxMembers` `2..16`, invite, duplicate/block guards, cancel invite, accept/decline, leave, kick, promote/transfer leadership, deterministic succession, states `active/full/disbanded/expired/recovering`, abandoned cleanup) | `IMPLEMENTED_AND_TESTED` (memory store + HTTP) | `PARTIALLY_IMPLEMENTED` / `BLOCKED` (not verified on live Supabase transactions) | `supabase/migrations/20261227_phase34_parties_and_fks.sql`, `supabase/migrations/20261227_phase8_social_system.sql`, `backend-world-share/social-store.mjs`, `backend-world-share/social-handler.mjs`, `mods/.../party/PartyApi.java`, `mods/.../party/PartyState.java`, `mods/.../ui/AbyssFriendsScreen.java` |
| **Supabase Social Store Adapter & JWT Auth Wiring** (`createSupabaseSocialStore` calling real PostgREST/RPCs + real `resolveUser` in `server.mjs`) | `NOT_IMPLEMENTED` *(only `createSupabaseRestClient` fetch helper exists)* | `NOT_IMPLEMENTED` / `BLOCKED` | `backend-world-share/social-store.mjs`, `backend-world-share/server.mjs` |
| **Database Schema & Migrations** (all 13 logical entities, PK/FK/CHECK/UNIQUE/indexes, `party_invitations` view reusing `party_invites`, atomic RPCs) | `IMPLEMENTED_NOT_FULLY_VERIFIED` *(SQL written only; `psql`/`supabase` unavailable)* | `BLOCKED` *(not executed on any Postgres/Supabase DB)* | `supabase/migrations/20261227_phase8_social_system.sql` |
| **Row-Level Security (RLS)** (safe `SECURITY DEFINER` helpers with locked `search_path`, non-recursive policies, column-restricted profile updates, deny-all direct sensitive writes) | `BLOCKED` *(SQL test written, never executed)* | `BLOCKED` *(requires real Postgres/Supabase)* | `supabase/migrations/20261227_phase8_social_system.sql`, `supabase/tests/phase8_rls_tests.sql` |
| **Realtime System (SSE)** (all 15 events, authenticated user-scoped stream, `Last-Event-ID` ring-buffer replay, keepalive, jittered backoff, cleanup, adaptive fallback polling) | `IMPLEMENTED_AND_TESTED` (single-node in-memory hub + SSE wire test + Java parser) | `PARTIALLY_IMPLEMENTED` / `BLOCKED` (needs multi-instance pub/sub + live Cloud Run/Supabase auth) | `backend-world-share/realtime.mjs`, `backend-world-share/social-handler.mjs`, `mods/.../social/SocialRealtimeClient.java`, `mods/.../social/SocialStateStore.java` |
| **Presence System** (multi-device `online/away/offline/in_minecraft/in_world/in_party`, rate-limited heartbeat, offline on disconnect, TTL cleanup, privacy filtering) | `IMPLEMENTED_AND_TESTED` (memory store + Java tracker) | `PARTIALLY_IMPLEMENTED` / `BLOCKED` (not verified against `user_presence` DB table) | `backend-world-share/social-store.mjs`, `mods/.../social/PresenceHeartbeat.java`, `mods/.../AbyssEssentialsClient.java` |
| **Notifications System** (bounded FIFO dedupe sets fixing unbounded `HashSet` growth, unread count, realtime event handler, read state API, mute prefs) | `IMPLEMENTED_AND_TESTED` (Java build + memory-store API) | `IMPLEMENTED_NOT_FULLY_VERIFIED` (not verified on live DB or in-game HUD) | `mods/.../notify/NotificationService.java`, `backend-world-share/social-store.mjs`, `backend-world-share/social-handler.mjs` |
| **Friends / Chat / Party UI** (`LIVE`/`SYNC`/`POLL` badge, Online filter, Block/Unblock, Outgoing Cancel, `Older` cursor pagination, `[✓]`/`[✓✓]` receipts, `Party (n/max) • STATUS • ROLE`, pending request count) | `IMPLEMENTED_NOT_FULLY_VERIFIED` *(compiles cleanly)* | `IMPLEMENTED_NOT_FULLY_VERIFIED` *(pending live MC/Android QA)* | `mods/.../ui/AbyssFriendsScreen.java` |
| **Two-Account End-to-End Test (Local HTTP/SSE + Memory Store)** | `IMPLEMENTED_AND_TESTED` *(proves API/handler contract only, NOT DB integration)* | — | `backend-world-share/social.test.mjs` |
| **Two-Account End-to-End Test (Live Supabase/Portal)** | — | `BLOCKED` *(no live Supabase DB adapter, deployed routes, or test tokens)* | See `PHASE_8_DEPLOYMENT_REQUIREMENTS.md` |

---

## 3. Summary of Gaps Discovered During Initial Audit

1. `mods/abyss-essentials/` previously had no `cancelRequest`, `block`/`unblock`/`listBlocked`, `listConversations`/`history`/`markDelivered`/`deleteMessage`, `cancelInvite`, `PresenceHeartbeat`, `SocialRealtimeClient`, or bounded `SocialStateStore`.
2. `NotificationService` previously used unbounded `HashSet`s (`REQUESTS`, `MESSAGES`, `PARTY_INVITES`, `WORLD_INVITES`) and fixed `25s` polling with no realtime event hook or unread counter.
3. `PortalApi` did not parse structured JSON `{ code, error }` fields from non-2xx responses.
4. `backend-world-share/` only exposed `/api/world-share/*` and basic `/api/party/*` with no friends, blocks, profiles, search, chat, receipts, notifications, presence, or SSE realtime routes.
5. `supabase/migrations/` lacked versioned migrations for `friend_requests`, `conversations`, `conversation_members`, `messages`, `message_receipts`, `social_notifications`, `user_presence`, profile privacy/bio columns, and party `max_members`/`status`.

All five gaps are now implemented locally (with live Supabase/Postgres deployment and hardware UI testing honestly marked `BLOCKED` / `IMPLEMENTED_NOT_FULLY_VERIFIED`).

---

## 4. Files Added & Modified in Phase 8

### Added (`13` files)
- `supabase/migrations/20261227_phase8_social_system.sql`
- `supabase/tests/phase8_rls_tests.sql`
- `backend-world-share/realtime.mjs`
- `backend-world-share/social-store.mjs`
- `backend-world-share/social-handler.mjs`
- `backend-world-share/social.test.mjs`
- `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/social/SocialModels.java`
- `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/social/SocialStateStore.java`
- `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/social/SocialRealtimeClient.java`
- `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/social/PresenceHeartbeat.java`
- `mods/abyss-essentials/src/test/java/com/abysslauncher/essentials/social/SocialModelsAndStoreTest.java`
- `mods/abyss-essentials/src/test/java/com/abysslauncher/essentials/social/SocialRealtimeClientTest.java`
- `mods/abyss-essentials/src/test/java/com/abysslauncher/essentials/social/PresenceHeartbeatTest.java`
*(Total: `13` new source/migration/test files, plus these `5` Phase 8 report files.)*

### Modified (`9` files)
- `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/api/PortalApi.java`
- `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/api/LauncherApi.java`
- `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/friends/FriendsApi.java`
- `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/chat/ChatApi.java`
- `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/party/PartyApi.java`
- `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/party/PartyState.java`
- `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/notify/NotificationService.java`
- `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/AbyssEssentialsClient.java`
- `mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/ui/AbyssFriendsScreen.java`
*(Total: `9` modified Java files.)*

---

## 5. Build, Security & Performance Highlights

- **Build & Tests:** Java `109/109 PASSED` (`0` warnings, `0` skipped, JAR `484K`, SHA-256 `21edab5bf29b2cf5fd8627dbd9d0d52a7b4817cb989f72a63b30413a377add86`); Node `7/7 PASSED` (`0` skipped); Go `6/6 PASSED`.
- **Security:** Fail-closed bearer auth (`resolveUser(req)`), server never trusts client-supplied `fromUid`/`userId`, bidirectional block enforcement across friends/chat/party/presence, `https://`-only avatar URLs, `PlainText.sanitize` everywhere, `64 KB` payload cap, per-user rate limits, zero email/secret exposure, zero service-role keys in client code, column-restricted profile updates, locked `search_path` on all `SECURITY DEFINER` functions.
- **Performance:** Cursor-based chat pagination, bounded caches (`200` msgs/peer, `64` conversations, `100` notifications, `1024` seen notification IDs), adaptive polling (`60s` when SSE live vs. `18s` fallback), rate-limited presence heartbeats (`30s` / `3s` on change), zero render-thread network blocking, zero unbounded executors.
