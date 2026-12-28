# PHASE 9 — BACKEND WORLD-SHARE API REFERENCE

**Implementation:** [`backend-world-share/handler.mjs`](file:///home/antigravity/Abhayni/AbyssEssentials/backend-world-share/handler.mjs), [`backend-world-share/stores.mjs`](file:///home/antigravity/Abhayni/AbyssEssentials/backend-world-share/stores.mjs), [`backend-world-share/realtime.mjs`](file:///home/antigravity/Abhayni/AbyssEssentials/backend-world-share/realtime.mjs)
**Error Envelope:** `{ "code": "STABLE_CODE", "error": "Safe player-facing message" }`
**Auth:** Bearer session resolved server-side via `resolveUser(req)` (never trusts client-supplied `hostUid` / `ownerUid`).
**Default Timeout (Java / Web clients):** 10s HTTPS request timeout, fail-closed on missing/invalid auth (`401 UNAUTHORIZED`).

---

## 1. World Share Endpoints

| Method | Path | Auth / Role | Rate Limit | Request Body | Success Response | Error Codes |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/world-share/health` | Public | Default | — | `{ ok, relayAvailable, activeSessions?, activeGuests? }` | — |
| `GET` | `/api/world-share` | Authenticated | Default | — | `{ session, invites }` | `UNAUTHORIZED` |
| `POST` | `/api/world-share/create` | Authenticated (Host) | 6/min | `{ worldName, mcVersion, gameMode, allowCheats, privacy, maxPlayers, region? }` | `{ session, invites, relay: { host, hostPort, guestPort, useTls, protocolVersion, hostToken } }` | `RATE_LIMITED`, `RELAY_NOT_CONFIGURED` |
| `POST` | `/api/world-share/allocate-relay` | Host only | Default | `{ sessionId, region? }` | `{ ok, sessionId, allocation, relay }` | `SESSION_NOT_FOUND`, `FORBIDDEN_NOT_HOST`, `RELAY_NOT_CONFIGURED` |
| `POST` | `/api/world-share/register-host` | Host only | Default | `{ sessionId }` | `{ ok, session, invites }` | `SESSION_NOT_FOUND`, `FORBIDDEN_NOT_HOST` |
| `POST` | `/api/world-share/register-guest` | Authorized guest | Default | `{ sessionId, state: "connected"\|"left" }` | `{ ok, sessionId, state }` | `SESSION_NOT_FOUND`, `GUEST_NOT_AUTHORIZED` |
| `POST` | `/api/world-share/settings` | Host only | Default | `{ sessionId, worldName?, privacy?, maxPlayers?, joinsPaused? }` | `{ ok, session, invites }` | `SESSION_NOT_FOUND`, `FORBIDDEN_NOT_HOST` |
| `POST` | `/api/world-share/heartbeat` | Host only | Default | `{ sessionId }` | `{ ok: true }` | `SESSION_NOT_FOUND`, `FORBIDDEN_NOT_HOST` |
| `POST` | `/api/world-share/refresh-host-token` | Host only | 6/min | `{ sessionId }` | `{ ok, relay }` | `RATE_LIMITED`, `SESSION_NOT_FOUND`, `FORBIDDEN_NOT_HOST`, `RELAY_NOT_CONFIGURED` |
| `GET` | `/api/world-share/invitations` | Authenticated | Default | — | `{ ok, incoming, outgoing }` | `UNAUTHORIZED` |
| `GET` | `/api/world-share/members?sessionId=...` | Host or active member | Default | Query `sessionId` | `{ ok, sessionId, maxPlayers, members }` | `SESSION_NOT_FOUND`, `FORBIDDEN_MEMBERS` |
| `POST` | `/api/world-share/invite` | Host only | 10/min | `{ sessionId, friendUid }` | `{ ok, invite: { id, sessionId, recipientUid, inviteSecret, expiresAt }, session, invites }` | `RATE_LIMITED`, `INVALID_RECIPIENT`, `RECIPIENT_NOT_ALLOWED`, `DUPLICATE_INVITE` |
| `POST` | `/api/world-share/invite-party` | Host only (party member) | 10/min | `{ sessionId }` | `{ ok, invited, skipped, session, invites }` | `RATE_LIMITED`, `PARTY_NOT_FOUND`, `FORBIDDEN_NOT_HOST` |
| `POST` | `/api/world-share/revoke` | Host only | Default | `{ sessionId, inviteId }` | `{ ok, session, invites }` | `FORBIDDEN_REVOKE` |
| `POST` | `/api/world-share/revoke-all` | Host only | Default | `{ sessionId }` | `{ ok, revokedCount, session, invites }` | `FORBIDDEN_NOT_HOST` |
| `POST` | `/api/world-share/pause` | Host only | Default | `{ sessionId, paused }` | `{ ok, session, invites }` | `FORBIDDEN_NOT_HOST` |
| `POST` | `/api/world-share/respond` | Recipient only | Default | `{ inviteId, action: "accept"\|"decline" }` | `{ ok, session, invites }` | `FORBIDDEN_INVITE`, `INVALID_ACTION`, `INVITE_REVOKED`, `INVITE_EXPIRED` |
| `POST` | `/api/world-share/join-auth` | Recipient only | 20/min | `{ inviteId, inviteSecret?, protocolVersion? }` | `{ ok, authorizationId, sessionId, inviteId, joinTicket, protocolVersion, expiresAt }` | `PROTOCOL_VERSION_MISMATCH`, `INVALID_INVITE_SECRET`, `INVITE_EXPIRED`, `INVITE_REVOKED`, `USER_BLOCKED`, `NOT_AUTHORIZED`, `SESSION_PAUSED`, `SESSION_FULL`, `HOST_HEARTBEAT_TIMEOUT` |
| `POST` | `/api/world-share/join` | Recipient only | 20/min | `{ inviteId, inviteSecret?, joinTicket?, protocolVersion? }` | `{ ok, sessionId, worldName, hostName, relay: { host, guestPort, useTls, protocolVersion, guestToken } }` | Same + `JOIN_TICKET_REPLAYED`, `JOIN_TICKET_EXPIRED`, `JOIN_TICKET_MISMATCH`, `JOIN_TICKET_FORBIDDEN` |
| `POST` | `/api/world-share/kick` | Host only | Default | `{ sessionId, guestUid }` | `{ ok, session, invites }` | `FORBIDDEN_NOT_HOST`, `INVALID_GUEST` |
| `POST` | `/api/world-share/stop` | Host only | Default | `{ sessionId }` | `{ ok, session, invites }` | `FORBIDDEN_NOT_HOST` |

---

## 2. SSE Realtime Events Added in Phase 9

Registered in `backend-world-share/realtime.mjs`:
- `world_invite_received` (sent to invited recipient only)
- `world_invite_revoked` (sent to revoked recipient only)
- `world_session_updated` (sent to host when guest connects/leaves)
- `world_guest_removed` (sent to kicked guest only)

---

## 3. Privacy & Secret Handling Guarantees

- `inviteSecret` is generated with `crypto.randomBytes(24).toString('base64url')`, returned **once** to the caller, and stored **only** as its SHA-256 hex digest (`inviteSecretHash`).
- `joinTicket` is single-use, valid for 2 minutes, stored **only** as its SHA-256 hex digest (`ticketHash`), and consumed atomically on `/join`.
- Host private/home IP addresses are **never** returned in any API response.
- Production server entrypoint [`server.mjs`](file:///home/antigravity/Abhayni/AbyssEssentials/backend-world-share/server.mjs) intentionally fails closed (`resolveUser: async () => null`) until wired to live Supabase JWT verification and a `service_role` PostgreSQL store.
