# PHASE 9.2 FIX — REALTIME SSE REPORT

**Local Unit + Integration SSE Verification:** `PASSED`  
**Hosted Staging SSE Verification:** `BLOCKED` (no hosted staging backend or two staging test accounts).

## 1. Local Hardening Fixes Applied (`backend-world-share/realtime.mjs`)
1. **`replaySince(uid, '')` guard (MEDIUM):** Previously `Number('') === 0` caused direct empty-string calls to replay all events. **Fixed:** explicitly returns `[]` for `''`, `null`, or `undefined`.
2. **Bounded user map (LOW):** Added `maxUsers = 10_000` LRU eviction in `recordEvent` so `history` stays memory-bounded even across large numbers of distinct UIDs (in addition to `maxHistoryPerUser = 128`).
3. **Graceful shutdown (`server.mjs`):** `SIGTERM`/`SIGINT` now calls `realtimeHub.closeAll()` before closing the HTTP server.

## 2. Verification Matrix
| Check | Local | Hosted Staging |
| :--- | :--- | :--- |
| Unauthenticated SSE rejected with `401` | `PASSED` (`social.test.mjs`) | `BLOCKED` |
| Strict per-user event filtering & private isolation | `PASSED` (`social.test.mjs`, `world_share_supabase.test.mjs`) | `BLOCKED` |
| Monotonic event IDs & `Last-Event-ID` replay | `PASSED` (`social.test.mjs`, `auth_hardening.test.mjs`) | `BLOCKED` |
| Empty/null/undefined `Last-Event-ID` does not dump history | `PASSED` (`auth_hardening.test.mjs`) | `BLOCKED` |
| `maxUsers` LRU eviction bound enforced | `PASSED` (`auth_hardening.test.mjs`) | `BLOCKED` |
| Keepalive heartbeat & socket-close timer cleanup | `PASSED` (`social.test.mjs`) | `BLOCKED` |
| World Share lifecycle events emitted on real PG16 mutations | `PASSED` (`world_share_supabase.test.mjs`) | `BLOCKED` |
| Multi-instance cross-pod SSE fanout (Redis/Supabase Realtime) | `NOT_RUN` (single-node hub) | `BLOCKED` |
