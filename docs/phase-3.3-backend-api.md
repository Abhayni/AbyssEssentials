# Phase 3.3 Backend API Contract (`https://abyss-launcher.cloud.run`)

> **Separation Rule:** Supabase Auth/DB/RLS handles identity, friends, invitations, session metadata, permissions, and audit events ONLY. Raw Minecraft TCP gameplay packets flow **exclusively** through the dedicated Go TCP relay (`relay-server/`).

## Server-Side Secrets (NEVER ship in client mod or launcher)
- `RELAY_SIGNING_SECRET` — ≥32 random bytes, shared between Portal API and `relay-server/`
- `RELAY_ADMIN_SECRET` — ≥32 random bytes, used by Portal API to call `POST /internal/sessions/<sid>/stop`
- `RELAY_PUBLIC_HOST` — DNS name of deployed relay (e.g. `relay.abyss-launcher.cloud.run`)
- `RELAY_HOST_PORT` (default `25569`), `RELAY_GUEST_PORT` (default `25570`)

## Endpoints

| Route | Auth | Request Body | Response / Side Effect |
| :--- | :--- | :--- | :--- |
| `GET /api/world-share/health` | Optional | — | `{ ok: true, relayAvailable: true, activeSessions }` |
| `GET /api/world-share` | Bearer | — | `{ session: {...} \| null, invites: [...] }` (caller's active hosted session & pending friend invites) |
| `POST /api/world-share/create` | Bearer | `{ worldName, mcVersion, lanPort, privacy, allowCheats, gameMode, maxPlayers }` | Verifies caller session, stops stale host sessions, creates `world_sessions` row, signs 2-min `hostToken` (`role: "host"`, `jti`, `maxConn: maxPlayers-1`, `maxBytesPerMin`), returns `{ session, relay: { host, hostPort, guestPort, useTls, hostToken } }`. |
| `POST /api/world-share/heartbeat` | Bearer | `{ sessionId }` | Verifies `host_uid == caller`, updates `last_heartbeat_at`. Returns `404`/`409` if session stopped/expired. |
| `POST /api/world-share/refresh-host-token` | Bearer | `{ sessionId }` | Verifies `host_uid == caller` and session active, signs a fresh 2-min single-use `hostToken` for network-switch tunnel recovery (`BUG-3`). Returns `{ relay: { host, hostPort, guestPort, useTls, hostToken } }`. |
| `POST /api/world-share/invite` | Bearer | `{ sessionId, friendUid }` | Verifies `host_uid == caller` **and** server-side friendship with `friendUid`, rate-limits invites (e.g. 10/min), inserts `world_invitations` row with unique `token_jti`, returns `{ invite }`. |
| `POST /api/world-share/revoke` | Bearer | `{ sessionId, inviteId }` | Verifies `host_uid == caller`, sets `status = 'revoked'`. |
| `POST /api/world-share/pause` | Bearer | `{ sessionId, paused }` | Verifies `host_uid == caller`, toggles `joins_paused`. |
| `POST /api/world-share/join` | Bearer | `{ inviteId }` | Verifies invitation belongs to caller (or session `privacy` is `friends-only`/`public-friends` and caller is a verified friend), not expired/revoked, `joins_paused == false`, host online, capacity `< max_players`. Signs 2-min single-use `guestToken` (`role: "guest"`, `jti`, `sid`, `uid`). Returns `{ relay: { host, guestPort, useTls, guestToken }, worldName, hostName }`. |
| `POST /api/world-share/respond` | Bearer | `{ inviteId, action: "accept" \| "decline" }` | Verifies `recipient_uid == caller`, updates invitation state. |
| `POST /api/world-share/kick` | Bearer | `{ sessionId, guestUid }` | Verifies `host_uid == caller`, marks guest `kicked` in `world_session_guests`, calls relay `POST /internal/sessions/<sid>/kick/<guestUid>` with `RELAY_ADMIN_SECRET` (`BUG-4`). |
| `POST /api/world-share/stop` | Bearer | `{ sessionId }` | Verifies `host_uid == caller`, marks session `stopped`, revokes pending invites, calls relay `/internal/sessions/<sid>/stop` with `RELAY_ADMIN_SECRET`. |

## Security Rules
1. Never accept client-supplied `hostUid`, `role`, `expiresAt`, or `guestToken`.
2. Re-check friendship and blocklists server-side on every `invite` and `join`.
3. Every `hostToken` and `guestToken` is single-use (`jti`) and expires in **≤ 120 seconds**.
4. Rate limit `create`, `invite`, and `join` per user UID and IP.
5. Do not return the host's private or public home IP to guests.
