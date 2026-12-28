# Abyss Essentials — Phase 8 Test Results

**Date:** 2026-12-27  
**Environment:** Headless Linux VM (OpenJDK `21`, Gradle `9.5.0`, Node `v22`, Go `1.24`, **no** `psql`/`supabase` CLI, **no** live Supabase/Portal credentials, **no** Android/GPU display).

---

## 1. Automated Test Suite Summary

| Suite | Command | Total | Passed | Failed | Skipped | Warnings | Status |
| --- | --- | ---: | ---: | ---: | ---: | ---: | --- |
| **Fabric Mod (`mods/abyss-essentials`)** | `./gradlew build --no-daemon --warning-mode=all` | `109` | **`109`** | `0` | `0` | `0` | `IMPLEMENTED_AND_TESTED` |
| **Backend (`backend-world-share`, memory store)** | `node --test backend-world-share/world_share.test.mjs backend-world-share/social.test.mjs` | `7` | **`7`** | `0` | `0` | `0` | `IMPLEMENTED_AND_TESTED` *(local contract only — NOT Supabase DB)* |
| **Go Relay (`relay-server`)** | `go test -v ./...` | `6` | **`6`** | `0` | `0` | `0` | `IMPLEMENTED_AND_TESTED` |
| **Supabase Social Store Adapter** | No full adapter or DB tests yet (`createSupabaseRestClient` helper only) | — | — | — | — | — | **`NOT_IMPLEMENTED`** |
| **Postgres RLS (`supabase/tests/phase8_rls_tests.sql`)** | Requires `psql` + staging Supabase | — | — | — | — | — | **`BLOCKED`** |
| **Live 2-Account Test on Deployed Portal + Supabase** | Requires deployed adapter + 2 authorized Portal tokens | — | — | — | — | — | **`BLOCKED`** |
| **Live MC `1.21.4` / Android UI QA** | Requires Windows PC + Android device | — | — | — | — | — | **`IMPLEMENTED_NOT_FULLY_VERIFIED`** |

> [!WARNING]
> **Passing the local HTTP/memory-store E2E test does NOT prove real Supabase/PostgreSQL integration.** SQL constraints, foreign keys, concurrent row locks (`FOR UPDATE`), RLS policies, PostgREST serialization, JWT verification, and network failure behavior against real Supabase remain **unverified**.

### Java Baseline Progression
- Phase 7 baseline: `103` passed, `0` failed, `0` skipped
- Phase 8 new Java tests (`+6`):
  - `PresenceHeartbeatTest > rateLimitsUnchangedStatusAndAllowsChangeAfterMinimumInterval()` — **PASSED**
  - `SocialModelsAndStoreTest > sanitizesUntrustedFieldsAndParsesErrorCodes()` — **PASSED**
  - `SocialModelsAndStoreTest > deduplicatesMessagesEnforcesCapAndNeverDowngradesReadReceipt()` — **PASSED**
  - `SocialModelsAndStoreTest > appliesRealtimeEventsInOrderAndIgnoresDuplicates()` — **PASSED**
  - `SocialRealtimeClientTest > parsesSseEventBlocksAndDeduplicatesByLastEventId()` — **PASSED**
  - `SocialRealtimeClientTest > reportsAdaptiveFallbackPollInterval()` — **PASSED**
- Phase 8 final JAR: `mods/abyss-essentials/build/remapped/abyss-essentials-1.21.4-0.1.0.jar` (`484K`, SHA-256 `21edab5bf29b2cf5fd8627dbd9d0d52a7b4817cb989f72a63b30413a377add86`).

---

## 2. Backend & Two-Account E2E Test Details (`backend-world-share`)

All `7` Node tests passed with `0` skipped (`4400 ms`):

1. **`Two-Account E2E: full friends -> chat -> receipts -> party -> leadership -> block -> reconnect recovery`** (`207.7 ms`) — **PASSED** *(local HTTP + SSE handler with `createSocialMemoryStore`)*:
   - Steps 1–4: Alice sends friend request to Bob → Bob sees `pendingCount=1` → Bob accepts → both see friendship, zero email leakage.
   - Steps 5–8: Alice sends message (`status="sent"`, **not** faked as `delivered`) → duplicate `clientMsgId` returns `duplicate: true` without duplication → Eve gets `403` attempting to read conversation → Bob calls `/delivered` then `/read` → Alice observes `status="read"` with `readAt`.
   - Steps 9–14: Alice creates party → invites Bob → Bob accepts (`2` members) → Alice transfers leadership to Bob → Bob leaves → deterministic succession promotes Alice back to leader.
   - Steps 15–16: Alice blocks Bob → Bob's DM (`403 USER_BLOCKED`), friend request (`403`), and Alice's party invite (`403`) are all rejected.
   - Steps 17–19: Reconnect `Last-Event-ID` replay returns Bob's events and **0** events to Eve; persistent notifications & blocklist recovered.
2. **`Security, auth, spoofing, rate-limit, cursor pagination, presence privacy, and party edge cases`** (`75.2 ms`) — **PASSED**:
   - Unauthenticated `401`, malformed JSON `400 INVALID_JSON`, `70 KB` payload `413`, self-request `400 SELF_REQUEST`, search rate-limit `429`, spoofed `fromUid` ignored, stable cursor pagination (`nextCursor`/`hasMore`), sender-only soft delete (`403` for recipient), presence privacy (`showOnlineStatus=false`, `showLastSeen=false`), duplicate party invite `409`, non-leader cancel/promote/kick `403`, `PARTY_FULL` (`409`), stale presence TTL cleanup.
3. **`Realtime SSE stream: enforces 401, delivers live events, replays Last-Event-ID, and cleans up`** (`52.1 ms`) — **PASSED**:
   - Real chunked HTTP SSE connection verified: unauth `401`, live `event: message_created` delivery, subscriber count drops to `0` on abort, `Last-Event-ID` replay isolates StreamB from StreamC.
4. `token signer rejects short secret and outputs valid Go-compatible format` — **PASSED**.
5. `world-share enforces auth, friendship, blocks, dupes, pause, cap, revoke, and refresh` — **PASSED**.
6. `party API enforces leadership, friendship, promote, kick, leave, and disband` — **PASSED**.
7. `live backend API -> Go abyss-relay integration (tcp forward, single-guest kick, stop)` — **PASSED**.

---

## 3. Honest Blockers & Manual Verification Required

- **Blocked in VM:** Running `supabase/tests/phase8_rls_tests.sql` against real PostgreSQL and running the 19-step two-account E2E flow against live `https://abyss-launcher.cloud.run` + Supabase. Neither database CLI nor test account credentials are present here.
- **Not Yet Verified on Real Hardware:** In-game rendering of the upgraded `AbyssFriendsScreen` (Online filter, Block/Unblock, Outgoing Cancel, `Older` cursor button, `[✓✓]` ticks, `LIVE`/`POLL` badge, party header) on Windows PC (`1280×720`) and Android Java launchers (PojavLauncher/Zalith/MojoLauncher).
