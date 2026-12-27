# Backend requirements and world sharing design

## Known social API contract

The launcher currently calls these routes from `src/lib/abyssPortalClient.js`:

- `POST /api/launcher/login` with `{ identifier, password, client }`; response includes `token`.
- `POST /api/launcher/logout` with an empty object.
- `GET /api/launcher/bootstrap`; the launcher reads `profile`, `friends`, `incoming`, `outgoing`, `notifications`, `unreadNotifs`, and `messagesByPeer` from the result.
- `GET /api/friends/search?q=...`; the launcher reads `results` and each result's `uid`, `username`, and `abyssId`.
- `POST /api/friends/request` with `{ ref }`.
- `POST /api/friends/respond` with `{ requestId, action }`, where the current launcher uses `accept` or `reject`.
- `POST /api/friends/remove` with `{ friendUid }`.
- `GET /api/launcher/messages?peerUid=...`; the launcher reads `messages`. A returned message is normalized from `id`, `fromUid`, `toUid`, `body`, `readAt`, and `createdAt`.
- `POST /api/messages/send` with `{ toUid, body }`; the launcher reads `message`.
- `POST /api/messages/read` with `{ peerUid }`.
- `POST /api/presence` with `{ status, ...extra }`.

The mod uses the existing route names and request fields above. It keeps unknown response properties as JSON instead of assuming a new contract.

## Backend information still needed

The launcher friend cards only show initials, so its current UI does not establish a skin/head contract. To show Minecraft player heads, the backend needs to provide a stable Minecraft UUID or a safe skin texture reference for each friend. Please confirm whether the existing bootstrap friend entries already contain either value and give the exact field name and format.

The launcher UI reads `friend.serverIp` when present, but this does not confirm that the backend supplies a usable join address. Please confirm whether `serverIp` is part of the current bootstrap contract, whether it is public and current, and whether it includes a port. Until confirmed, the mod does not offer Join.

## Parties

Parties need backend state for membership, invitations, acceptance/decline, leader changes, presence, and expiry. The backend must authorize every mutation against the caller and party membership, rate-limit invites, and remove stale memberships.

The Phase 2 mod client (`PartyApi.java` / `PartyState.java`) expects these HTTPS routes on `https://abyss-launcher.cloud.run` (and gracefully enters "Party backend pending" mode on HTTP `404`/`405`/`501` without spamming retries):

- `GET /api/party` → `{ party: { id, leaderUid, serverIp?, expiresAt?, members: [{ uid, username, mcUuid?, skinUrl? }] } | null, invites: [{ id, fromUid, fromUsername, mcUuid?, skinUrl? }] }`
- `POST /api/party/create` with `{}` → returns updated party response
- `POST /api/party/invite` with `{ friendUid }` → returns updated party response
- `POST /api/party/respond` with `{ inviteId, action: "accept" | "decline" }` → returns updated party response
- `POST /api/party/leave` with `{}`
- `POST /api/party/disband` with `{}` (leader only)
- `POST /api/party/kick` with `{ memberUid }` (leader only)
- `POST /api/party/promote` with `{ memberUid }` (leader only)

Optional: `/api/launcher/bootstrap` may also include `party` and `partyInvites` for real-time toast notifications (`PARTY_INVITE`).

An ordinary party service can run on a small always-on API process plus the existing database. Fly.io currently lists a continuously running shared CPU 1x / 256 MB machine at about $2.19 per 30-day month and the 512 MB preset at about $3.69; outbound transfer in North America and Europe is listed at $0.02/GB. Managed database and backup costs are separate. These are planning figures only and vary by region and usage. See [Fly.io pricing](https://fly.io/pricing/) and [Fly.io Managed Postgres Developer plan](https://fly.io/docs/postgres/).

The game client can remain free with no ads or premium tier while the project owner pays hosting, or the community can run a documented self-hosted backend. The client should never charge players or embed a service key.

## World sharing and relay

World sharing needs an explicit host/guest session, invitations, access control, session expiry, and a way for guests to reach the host across NAT and firewalls. A relay service is required when direct connectivity cannot be established. LAN discovery alone does not solve remote routing and is not a substitute for a relay.

The Phase 3 client (`WorldHostingApi.java`, `WorldHostingState.java`, `WorldHostingHelper.java`, `WorldHostingScreen.java`) separates:
- **Real Local LAN Open:** opens the singleplayer integrated server via `IntegratedServer.openToLan(...)` only after explicit host confirmation (`Open Local` → `Confirm Open?`), with no automatic port-forwarding or IP exposure.
- **Relay-backed Remote Hosting (pending backend):** expects these HTTPS routes on `https://abyss-launcher.cloud.run` (gracefully enters pending mode on HTTP `404`/`405`/`501` with zero fake join codes):
  - `GET /api/world-share` → `{ session: { id, worldName, joinAddress, inviteCode?, expiresAt?, privacy, guests: [] } | null, invites: [{ id, fromUsername, worldName, joinAddress?, mcUuid?, skinUrl? }] }`
  - `POST /api/world-share/create` with `{ worldName, mcVersion, lanPort, privacy: "invite-only" | "friends", allowCheats, gameMode }`
  - `POST /api/world-share/invite` with `{ sessionId, friendUid }`
  - `POST /api/world-share/respond` with `{ inviteId, action: "accept" | "decline" }`
  - `POST /api/world-share/stop` with `{ sessionId }`
  - `POST /api/world-share/kick` with `{ sessionId, guestUid }`

Optional: `/api/launcher/bootstrap` may include `worldShare` and `worldInvites` for real-time `WORLD_INVITE` toast notifications.

A relay forwards game traffic and can become the dominant cost. As a rough floor, AWS Lightsail currently lists a $3.50/month IPv6-only Linux bundle with 1 TB of transfer; IPv4 and other regions/plans differ. Any per-player relay needs measured bandwidth, CPU, connection count, egress, and abuse limits before a real budget can be stated. See [AWS Lightsail pricing](https://aws.amazon.com/lightsail/pricing/) and its [current bundle table](https://docs.aws.amazon.com/lightsail/latest/userguide/amazon-lightsail-pricing.html).

Security risks include exposing a host's IP, unauthorized guests, replayed invites, malicious packet floods, relay abuse, and traffic metadata visible to the operator. A real design needs short-lived signed invitations, server-side authorization, an explicit host consent step, per-session quotas, rate limits, abuse reporting, and a relay that only forwards an authorized game session. Minecraft's normal account authentication, bans, and whitelists must remain in effect.

## Approval boundary (Updated in Phase 3.3)

Phase 3.3 adds the dedicated Go TCP relay server source ([`relay-server/`](../relay-server/)), the Supabase metadata-only migration ([`supabase/migrations/20261227_phase33_world_hosting.sql`](../supabase/migrations/20261227_phase33_world_hosting.sql)), the full API contract ([`docs/phase-3.3-backend-api.md`](./phase-3.3-backend-api.md)), and the modular Java `AbyssConnectionManager` inside the mod. No UPnP or automatic router port-forwarding is used. Production deployment of `relay-server/`, migration application, and portal `/api/world-share/*` handlers require explicit approval and server-side secrets (`RELAY_SIGNING_SECRET`, `RELAY_ADMIN_SECRET`).
