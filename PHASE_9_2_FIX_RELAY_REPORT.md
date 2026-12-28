# PHASE 9.2 FIX — RELAY REPORT

**Local Go Relay (`-race` + `go vet` + Live Local Integration):** `PASSED`  
**Hosted Staging TLS Relay Verification:** `BLOCKED` (no `RELAY_URL`, `RELAY_SIGNING_SECRET`, `RELAY_ADMIN_URL`, or `RELAY_ADMIN_SECRET`).

## 1. Local Relay Code Audit (`relay-server/`)
- **TLS enforcement:** `main.go` refuses to start without `RELAY_TLS_CERT` + `RELAY_TLS_KEY` unless explicit `--dev-insecure-loopback` is passed (TLS 1.2+ minimum, periodic cert reload). (`PASSED`)
- **Signing secret:** Enforces `MinSecretBytes = 32` (`RELAY_SIGNING_SECRET`). (`PASSED`)
- **Replay protection:** `TokenVerifier` uses HMAC-SHA256 constant-time comparison (`hmac.Equal`), max token TTL (`10m`), and bounded single-use JTI map (`DefaultMaxJTIs = 50_000`). (`PASSED`)
- **Admin listener:** Separate `RELAY_ADMIN_ADDR` authenticated by `RELAY_ADMIN_SECRET` (not mounted on public health listener). (`PASSED`)
- **Protocol v1 validation:** Rejects wrong version, unknown message type, arbitrary destination attempts, trailing garbage, and oversized frames. (`PASSED`)
- **Isolation & limits:** Per-session guest caps, bandwidth cap, slow-guest head-of-line isolation, rate limiting, heartbeats, idle timeouts, and host-disconnect cleanup. (`PASSED`)

## 2. Freshly Executed Local Test Results
Command: `go test -v -race -count=1 ./... && go vet ./...` (exit `0`, `1.046s`):
- `TestControlProtocolEndToEndAndIsolation` (`0.01s`) — `PASSED`
- `TestControlProtocolSecurityRejections` (5 subtests: `wrong_version`, `unknown_type`, `arbitrary_destination`, `trailing_garbage`, `oversized`) — `PASSED`
- `TestRelayRateLimitingAndJTIBound` — `PASSED`
- `TestRelayEndToEndMultipleGuestsAndHealth` — `PASSED`
- `TestRelayRejectsExpiredInvalidReplayedAndWrongRoleTokens` — `PASSED`
- `TestRelayEnforcesMaxGuestsAndHostDisconnectCleanup` — `PASSED`
- `TestRelayBandwidthLimitAndAdminStop` — `PASSED`
- `TestRelayAdminKickSingleGuestAndSeparateAdminListener` — `PASSED`
- `TestRelaySlowGuestDoesNotBlockOtherGuests` (`0.01s`) — `PASSED`
- `go vet ./...` — `PASSED` (0 issues)
- Live Node backend + `/tmp/abyss-relay` integration (`world_share_phase9.test.mjs`, `world_share.test.mjs`, `world_share_supabase.test.mjs`) — `PASSED`

## 3. Blocked Hosted Requirement
- Public staging TLS relay deployment & cross-network connectivity check: **`BLOCKED`** (not provisioned / env vars absent). Local loopback relay tests do **not** prove hosted relay availability.
