# PHASE 9 — TEST RESULTS

**Execution Date:** 2026-12-28
**Environment:** Headless Linux VM, OpenJDK `21`, Gradle `9.5.0`, Node.js `v22`, Go `1.24`.

> **Critical Integrity Note:** Local unit tests, in-memory store HTTP tests, and loopback Go relay integration tests do **NOT** prove live Supabase PostgreSQL execution, Cloud Run production deployment, universal NAT traversal across distinct public networks, or physical PC/Android Minecraft `1.21.4` rendering compatibility.

---

## 1. Automated Test Summary

| Suite | Command | Passed | Failed | Skipped | Status |
| :--- | :--- | ---: | ---: | ---: | :--- |
| Go TCP Relay (`-race`) | `go test -race -v ./... && go build -o /tmp/abyss-relay .` | 9 top-level (+5 subtests) | 0 | 0 | `IMPLEMENTED_AND_TESTED` |
| Node Backend (Phase 3.3 + 8 + 9) | `node --test backend-world-share/world_share.test.mjs backend-world-share/social.test.mjs backend-world-share/world_share_phase9.test.mjs` | 9 | 0 | 0 | `IMPLEMENTED_AND_TESTED` |
| Java Fabric Mod + JUnit 5 | `./gradlew build --no-daemon --warning-mode=all` | 114 | 0 | 0 | `IMPLEMENTED_AND_TESTED` |
| Supabase SQL Migration & RLS Tests | `supabase/migrations/20261228_phase9_world_share.sql` + `supabase/tests/phase9_world_share_rls_tests.sql` | — | — | — | `BLOCKED` (no `psql`/`supabase` CLI or DB credentials in VM) |

**Artifact Output:**
- Remapped JAR: `mods/abyss-essentials/build/remapped/abyss-essentials-1.21.4-0.1.0.jar` (`500K`)
- SHA-256: `4d9683b0b5e54a74eb717c4b4ac6d32e67ecf3af75ed742a3d59fca2aee70791`
- Go Relay binary (local test build): `/tmp/abyss-relay`

---

## 2. Key New Phase 9 Tests Passed

- **Go (`relay-server/protocol_test.go`):**
  - `TestControlProtocolEndToEndAndIsolation` (`HOST_REGISTER` → `HOST_REGISTERED`, `GUEST_REQUEST` → `GUEST_AUTHORIZED`/`GUEST_CONNECTED`, cross-session isolation, `HEARTBEAT` → `HEARTBEAT_ACK`, `/readyz`, expanded `/healthz` metrics, zero token leakage in logs).
  - `TestControlProtocolSecurityRejections` (5 subtests: wrong version, unknown type, arbitrary destination injection, trailing garbage, oversized payload).
  - `TestRelayRateLimitingAndJTIBound` (per-IP `ERR rate_limited`, `ErrTokenReplayStoreFull` fail-closed JTI cap, structured logger redaction).
- **Node (`backend-world-share/world_share_phase9.test.mjs`):**
  - Control-plane suite: `401 UNAUTHORIZED`, relay allocation, `register-host`, `settings`, hashed `inviteSecret` (SHA-256 only), invalid secret rejection, protocol mismatch rejection, one-time `joinTicket` + `JOIN_TICKET_REPLAYED`, zero host IP leakage, `register-guest` + `/members` authorization, `/invite-party` (skips blocked users), `SESSION_FULL`, `/revoke-all` + `INVITE_REVOKED`, SSE `world_invite_received`, session stop closes allocation.
  - Live Node backend → Go `/tmp/abyss-relay` v1 `HOST_REGISTER` / `HOST_REGISTERED` + admin stop + `/healthz` cleanup metrics.
- **Java (new JUnit 5 tests):**
  - `WorldShareStateMachineTest` (all 13 states, duplicate host/join guards, invalid transitions, timeout check, bounded jittered backoff, duration formatting, cleanup).
  - `RelayControlProtocolTest` (round-trip encode/decode + wrong version, unknown type, destination injection, oversized, malformed JSON rejection).
  - `WorldHostingApiPhase9Test` (`parseRelayCredentials` validation).

---

## 3. Defects Found & Fixed During Testing

1. **Go `-race` test buffer race:** `bytes.Buffer` in `TestControlProtocolEndToEndAndIsolation` was read concurrently during structured logging → fixed with mutex-wrapped `syncBuffer` and re-ran cleanly under `-race`.
2. **Realtime SSE hub event registration:** `world_share_phase9.test.mjs` initially assumed `realtimeHub.subscribe()`, and `realtime.mjs` lacked the 4 Phase 9 event names → added `world_invite_received`, `world_invite_revoked`, `world_session_updated`, `world_guest_removed` to `REALTIME_EVENTS` and asserted via `replaySince`.
3. **Java record accessor mismatch:** `WorldHostingApiPhase9Test` called `creds.host()` instead of `creds.relayHost()` → fixed and rebuilt cleanly.

---

## 4. Real-World Multiplayer Verification Matrix (`NOT VERIFIED`)

All live multi-device / cross-network checks require deployed staging infrastructure and physical devices:
- Two PC clients (same LAN & distinct networks): `BLOCKED` / NOT VERIFIED
- PC host ↔ Android guest: `BLOCKED` / NOT VERIFIED
- Android host ↔ PC guest / two Android clients: `BLOCKED` / NOT VERIFIED
- Live Supabase DB migration + RLS execution: `BLOCKED` / NOT VERIFIED
- External `millida/launcher.git` UI integration: `BLOCKED` / NOT VERIFIED
