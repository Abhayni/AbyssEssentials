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

Parties need backend state for membership, invitations, acceptance/decline, leader changes, presence, and expiry. The backend must authorize every mutation against the caller and party membership, rate-limit invites, and remove stale memberships. The launcher and mod should not invent routes before the existing backend contract is confirmed.

An ordinary party service can run on a small always-on API process plus the existing database. Fly.io currently lists a continuously running shared CPU 1x / 256 MB machine at about $2.19 per 30-day month and the 512 MB preset at about $3.69; outbound transfer in North America and Europe is listed at $0.02/GB. Managed database and backup costs are separate. These are planning figures only and vary by region and usage. See [Fly.io pricing](https://fly.io/pricing/) and [Fly.io Managed Postgres Developer plan](https://fly.io/docs/postgres/).

The game client can remain free with no ads or premium tier while the project owner pays hosting, or the community can run a documented self-hosted backend. The client should never charge players or embed a service key.

## World sharing and relay

World sharing needs an explicit host/guest session, invitations, access control, session expiry, and a way for guests to reach the host across NAT and firewalls. A relay service is required when direct connectivity cannot be established. LAN discovery alone does not solve remote routing and is not a substitute for a relay.

A relay forwards game traffic and can become the dominant cost. As a rough floor, AWS Lightsail currently lists a $3.50/month IPv6-only Linux bundle with 1 TB of transfer; IPv4 and other regions/plans differ. Any per-player relay needs measured bandwidth, CPU, connection count, egress, and abuse limits before a real budget can be stated. See [AWS Lightsail pricing](https://aws.amazon.com/lightsail/pricing/) and its [current bundle table](https://docs.aws.amazon.com/lightsail/latest/userguide/amazon-lightsail-pricing.html).

Security risks include exposing a host's IP, unauthorized guests, replayed invites, malicious packet floods, relay abuse, and traffic metadata visible to the operator. A real design needs short-lived signed invitations, server-side authorization, an explicit host consent step, per-session quotas, rate limits, abuse reporting, and a relay that only forwards an authorized game session. Minecraft's normal account authentication, bans, and whitelists must remain in effect. No LAN-only workaround is proposed here.

## Approval boundary

This file is design only. No party routes, relay code, port forwarding, or world-sharing behavior is implemented until the backend contract and hosting decision are approved.
