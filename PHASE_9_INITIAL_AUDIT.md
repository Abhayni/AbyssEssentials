# PHASE 9 — INITIAL CODEBASE AUDIT (World Sharing & Global Multiplayer)

**Project:** Abyss Essentials (`abyss_essentials` v`0.1.0`)
**Repository:** `https://github.com/Abhayni/AbyssEssentials` (branch `main`, base commit `de9ffc7` + preserved uncommitted Phase 8 changes)
**Minecraft / Java:** Fabric `1.21.4` / Java `21`
**Audit Date:** 2026-12-28

> **Important Distinction:** Historical and local in-memory HTTP/loopback test passes do **NOT** prove live Supabase database integration, live Cloud Run deployment, real-world multi-network NAT traversal, or physical Android/PC Minecraft rendering compatibility.

---

## 1. Repository & Git State

- Branch: `main` (pushed at `de9ffc7` for Phases 1–7).
- Uncommitted Phase 8 work preserved intact (not reset or overwritten):
  - Modified Java files: `AbyssEssentialsClient.java`, `LauncherApi.java`, `PortalApi.java`, `ChatApi.java`, `FriendsApi.java`, `NotificationService.java`, `PartyApi.java`, `PartyState.java`, `AbyssFriendsScreen.java`.
  - Added Phase 8 files: `social/*`, `backend-world-share/{realtime,social-handler,social-store,social.test}.mjs`, `supabase/migrations/20261227_phase8_social_system.sql`, `supabase/tests/phase8_rls_tests.sql`, and all Phase 8 reports.
- External launcher repo `https://github.com/millida/launcher.git` is **not** cloned in this environment (`BLOCKED` — integration contract documented instead).
- Missing local tooling/credentials: `psql` / `supabase` CLI, live Supabase credentials, live Fly.io/Cloud Run relay deployment, physical Android device / GPU display.

---

## 2. Existing World-Sharing Component Inventory

| Component | Path | Current State | Key Findings / Gaps |
| :--- | :--- | :--- | :--- |
| Go TCP Relay | `relay-server/{main,relay,framing,token}.go` | `PARTIALLY_IMPLEMENTED` | Working TLS-capable 9-byte binary mux (`FrameOpen..FrameKick`), HMAC-SHA256 single-use JTI tokens (`MaxTokenLifetime=10m`), non-blocking guest send queues (`64`), per-session bandwidth cap (`60 MB/min`), separate admin listener. **Gaps:** No `/readyz` endpoint; no structured JSON logging (without secrets); no per-IP connection rate limiter or concurrent handshake cap (goroutine flood protection); no upper bound on `TokenVerifier.used` map; no versioned JSON control protocol (`HOST_REGISTER`, `GUEST_REQUEST`, `HEARTBEAT_ACK`, etc.); limited health metrics. |
| Relay Tests & Deploy | `relay-server/{relay_test.go,Dockerfile,fly.toml}` | `IMPLEMENTED_AND_TESTED` (unit/loopback) | 6 passing Go tests, multi-stage Alpine Dockerfile, Fly.io config (`bom`). Needs expanded tests for `/readyz`, metrics, rate limiting, JTI bounds, and versioned control protocol. |
| World-Share Backend | `backend-world-share/{handler,stores,token,server}.mjs` | `PARTIALLY_IMPLEMENTED` | Core routes exist (`/health`, `/create`, `/heartbeat`, `/refresh-host-token`, `/invite`, `/revoke`, `/pause`, `/respond`, `/join`, `/kick`, `/stop`, `/api/party/*`). **Gaps:** Error responses lack stable `code` fields; missing `/revoke-all`, `/settings`, `/allocate-relay`, `/register-host`, `/register-guest`, `/members`, `/invitations`, `/join-auth`, `/invite-party`; invitations lack cryptographically hashed invite secrets & one-time `join_authorizations`; `handler.mjs` does not emit SSE notifications to `realtimeHub`; `server.mjs` is fail-closed (`resolveUser: () => null`) with memory store only. |
| Supabase Migrations | `supabase/migrations/20261227_phase33_world_hosting.sql`, `20261227_phase34_parties_and_fks.sql` | `IMPLEMENTED_NOT_FULLY_VERIFIED` | Has `world_sessions`, `world_invitations`, `world_session_guests`, `world_session_events` with RLS + `expire_stale_world_sessions()`. **Gaps:** Missing `relay_allocations` and `join_authorizations` tables, hashed invitation secret / `consumed_at` / `party_id` columns, `world_share_*` alias views, atomic `consume_join_authorization_atomic` & `revoke_all_world_invitations` RPCs, and SQL allow/deny RLS test file. |
| Java Connection Layer | `mods/abyss-essentials/.../connection/{ConnectionSessionManager,AbyssConnectionManager,RelayConnectionProvider}.java` | `PARTIALLY_IMPLEMENTED` | Real outbound TLS/TCP mux matching Go relay (`HOST_HELLO`/`GUEST_HELLO` + 9-byte binary mux), `HTTPS` endpoint guard (`SEC-01`). **Gaps:** `ConnectionSessionManager.Phase` has 11 states rather than the required 13 validated lifecycle states (`IDLE`, `PREPARING`, `AUTHENTICATING`, `REQUESTING_RELAY`, `ALLOCATING_SESSION`, `CONNECTING`, `HOSTING`, `JOINING`, `CONNECTED`, `RECONNECTING`, `STOPPING`, `DISCONNECTED`, `FAILED`); no strict transition table or duplicate-session/duplicate-join guard; no versioned v1 control-protocol codec. |
| Java World Hosting | `mods/abyss-essentials/.../world/{WorldHostingApi,WorldHostingHelper,WorldHostingState}.java` | `PARTIALLY_IMPLEMENTED` | Real Fabric server hooks (`JOIN`, `DISCONNECT`, `SERVER_STOPPING`), loopback-only guard in relay mode, host auto-recovery, one-click relay join, cleanup/revoke. **Gaps:** `WorldHostingApi` missing `revokeAll`, `updateSettings`, `listMembers`, `listInvitations`, `allocateRelay`, `requestJoinAuth`, `registerHost`, `registerGuest`, `inviteParty`; no jittered backoff bound helper integrated into centralized state machine. |
| World Hosting UI | `mods/abyss-essentials/.../ui/WorldHostingScreen.java` | `PARTIALLY_IMPLEMENTED` | Rich Obsidian/Theme-Engine screen with host/pause/kick/invite-party/copy/stop/reconnect flows. **Gaps:** Does not display exact `WorldShareStateMachine` lifecycle state, session duration, invitation count, or one-click `Revoke All` button for active relay sessions. |
| PC Web Launcher Client | `src/lib/abyssPortalClient.js` | `PARTIALLY_IMPLEMENTED` | HTTPS portal client has core world-share calls. **Gaps:** Missing `revokeAllWorldInvites`, `updateWorldSettings`, `getWorldMembers`, `getWorldInvitations`, `invitePartyToWorld`, `allocateRelay`, `requestJoinAuth`. |
| External Launcher (`millida/launcher`) | N/A (external repo) | `BLOCKED` | Repository not mounted/available in this VM. Cannot edit or claim launcher binary integration complete; integration contract documented in `PHASE_9_BACKEND_API.md` & `PHASE_9_COMPLETION_REPORT.md`. |

---

## 3. Security Issues & Design Observations

1. **No Open Proxy / No Raw IP Leak:** Go relay only forwards to authenticated registered `SessionID`s — never accepts arbitrary host/port destinations. Backend never sends host private IP to guests.
2. **Goroutine / Handshake Flood Risk (Fixed in Phase 9):** `acceptLoop` previously spawned unbounded goroutines per accepted TCP connection without a semaphore or per-IP rate limiter.
3. **Unbounded JTI Replay Map (Fixed in Phase 9):** `TokenVerifier.used` purged expired JTIs on verify, but had no hard cap against valid-token floods.
4. **Control-Plane Secret Exposure Prevention:** Invitations need cryptographically random secrets stored as SHA-256 hashes only, with one-time `join_authorizations` tickets to prevent replay.
5. **No Gameplay Packets in Supabase:** Strictly enforced; Supabase stores metadata/auth/invitations/allocations/audit events only.
6. **Production Auth Gap (Honest Disclosure):** `backend-world-share/server.mjs` intentionally fails closed (`resolveUser: async () => null`) and uses in-memory storage until wired to live Supabase JWT verification and a `service_role` PostgreSQL adapter.

---

## 4. Phase 9 Implementation Plan

1. **DB Migration & RLS Tests:** Additive `20261228_phase9_world_share.sql` + `phase9_world_share_rls_tests.sql` (reusing existing `world_*` tables via extensions and `security_invoker` views — zero duplication).
2. **Go Relay Hardening & Control Protocol v1:** Add `protocol.go`, `/readyz`, structured secret-safe JSON logger, bounded handshake semaphore, per-IP rate limiter, JTI cap, expanded metrics, and comprehensive `-race` tests.
3. **Backend World-Share API Upgrades:** Stable `{ code, error }` envelopes, hashed invite secrets, one-time `join_authorizations`, `relay_allocations`, 9 new endpoints, optional `realtimeHub` SSE notifications, and comprehensive Node tests + live Go relay integration test.
4. **Java Client, State Machine, Protocol & UI:** Add `WorldShareStateMachine`, `RelayControlProtocol`, extend `WorldHostingApi` & `WorldHostingScreen`, update `src/lib/abyssPortalClient.js`, and add JUnit tests.
5. **Verify & Report:** Rebuild `/tmp/abyss-relay`, run Go (`-race`), Node, and Gradle (`--warning-mode=all`) suites, and produce all 10 required Phase 9 reports.
