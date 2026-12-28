# PHASE 9 — RELAY PROTOCOL SPECIFICATION (v1)

**Protocol Version:** `1`
**Implementations:**
- Server: [`relay-server/protocol.go`](file:///home/antigravity/Abhayni/AbyssEssentials/relay-server/protocol.go), [`relay-server/relay.go`](file:///home/antigravity/Abhayni/AbyssEssentials/relay-server/relay.go), [`relay-server/framing.go`](file:///home/antigravity/Abhayni/AbyssEssentials/relay-server/framing.go), [`relay-server/token.go`](file:///home/antigravity/Abhayni/AbyssEssentials/relay-server/token.go)
- Client: [`RelayControlProtocol.java`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/connection/RelayControlProtocol.java)

---

## 1. Transport Security

- **TLS required in production** on host (`:25569`) and guest (`:25570`) listeners. Non-TLS requires explicit `--dev-insecure-loopback` flag for localhost tests.
- **No arbitrary destinations:** Clients cannot pass target IP/port fields. Unknown JSON fields are rejected (`DisallowUnknownFields` in Go, strict allow-list in Java).
- **Maximum control frame size:** `4096` bytes (`MaxControlMessageBytes`).
- **Maximum auth token length:** `2048` bytes (`MaxTokenLength`).
- **Token format:** `<base64url(JSON claims)>.<base64url(HMAC-SHA256)>`, max lifetime `10m`, single-use `jti` replay protection (bounded store cap: `50,000` JTIs).

---

## 2. Versioned v1 JSON Control Messages (Newline-Delimited)

All envelopes require `"v": 1` and a valid `"type"`.

| Type | Direction | Fields | Purpose |
| :--- | :--- | :--- | :--- |
| `HOST_REGISTER` | Host → Relay | `v`, `type`, `sessionId`, `requestId`, `auth` | Registers host using single-use `role="host"` token |
| `HOST_REGISTERED` | Relay → Host | `v`, `type`, `sessionId`, `requestId`, `maxGuests`, `expiresAt` | Confirms host registration and enters 9-byte binary mux |
| `GUEST_REQUEST` | Guest → Relay | `v`, `type`, `sessionId`, `requestId`, `auth` | Requests pairing using single-use `role="guest"` token |
| `GUEST_AUTHORIZED` | Relay → Guest | `v`, `type`, `sessionId`, `requestId`, `streamId`, `expiresAt` | Confirms guest token validated and stream allocated |
| `GUEST_CONNECTED` | Relay → Guest | `v`, `type`, `sessionId`, `requestId`, `streamId` | Confirms host stream opened; raw TCP forwarding begins |
| `SESSION_STATUS` | Relay ↔ Client | `v`, `type`, `sessionId`, `guests`, `maxGuests` | Reserved status envelope |
| `HEARTBEAT` | Client → Relay | `v`, `type`, `requestId` | Liveness probe |
| `HEARTBEAT_ACK` | Relay → Client | `v`, `type`, `requestId` | Liveness response |
| `CONNECTION_CLOSED` | Relay ↔ Client | `v`, `type`, `sessionId`, `streamId`, `code` | Stream termination notification |
| `SESSION_CLOSED` | Relay → Host | `v`, `type`, `sessionId` | Sent on host session teardown |
| `ERROR` | Relay → Client | `v`, `type`, `requestId`, `code`, `message` | Safe error response (never echoes tokens/secrets) |

### Error Codes
- `bad_control`, `unsupported_version`, `message_too_large`, `unknown_message_type`, `unexpected_message_type`
- `unauthorized`, `relay_full`, `session_offline`, `session_closed`, `session_full`, `host_unreachable`
- `rate_limited`, `relay_at_capacity`, `handshake_busy`

---

## 3. Backward-Compatible Legacy Handshake

To preserve existing Java `RelayConnectionProvider` clients without breaking compatibility:
- Host: `HOST_HELLO <token>\n` → `OK <sessionId>\n` (or `ERR <code>\n`)
- Guest: `GUEST_HELLO <token>\n` → `OK\n` (or `ERR <code>\n`)

---

## 4. Binary Multiplexed Data Plane (Host ↔ Relay)

After handshake succeeds, the host connection speaks fixed 9-byte headers:
`[1B type][4B big-endian streamId][4B big-endian payloadLen <= 32768][payload]`

- `1` = `FrameOpen`, `2` = `FrameData`, `3` = `FrameClose`, `4` = `FramePing`, `5` = `FramePong`, `6` = `FrameKick`.
- Each guest stream gets a bounded non-blocking send queue (`64` chunks) so a stalled guest cannot head-of-line block healthy guests.

---

## 5. Health, Readiness & Resource Limits

- `GET /healthz`: Returns `status`, `ready`, `protocolVersion`, `activeSessions`, `totalSessions`, `activeGuests`, `activeConnections`, `relayAllocations`, `failedConnections`, `cleanedSessions`, `rateLimitedConns`, `bytesRelayed`, `lastSessionDurationMs`, `uptimeSeconds`.
- `GET /readyz`: Returns HTTP `200` when accepting new sessions, HTTP `503` otherwise.
- Concurrency limits: `MaxSessions`, `MaxGlobalConns`, `MaxHandshakes` (semaphore held through full handshake), `MaxConnsPerIPPerMin` sliding-window limiter, per-session bandwidth cap (`60 MB/min` default), heartbeat `20s`, idle `65s`.
- Admin endpoints (`/internal/sessions/{sid}/stop`, `/internal/sessions/{sid}/kick/{uid}`): Dedicated `RELAY_ADMIN_ADDR` listener + constant-time `Authorization: Bearer <RELAY_ADMIN_SECRET>` check.
