# Abyss Essentials — Phase 1 Multiplayer Visual Sync Design

**Audit Date:** 2026-12-27  
**Status:** Design Specification Only — **Do NOT implement networking yet.**  
**Scope:** Real-time synchronization of cosmetics, pets, emotes, animation states, and visibility preferences **without requiring a server-side mod** (works on vanilla, Paper, Spigot, Purpur, Fabric, and Abyss-hosted worlds).

---

## 1. Architectural Separation: World Hosting vs. Visual Sync

Keep existing world gameplay hosting strictly separate from social visual sync:

| Plane | Transport | Existing Status | Carries |
| --- | --- | --- | --- |
| **Gameplay Hosting Plane** | Abyss Go TLS Relay (`9-byte` binary mux) / Direct LAN | Implemented (pending prod deploy + TLS hostname fix `SEC-01`) | Raw Minecraft TCP packets only |
| **Control / Social Plane** | HTTPS REST (`PortalApi`) | Implemented (Parties & World Share awaiting prod deploy) | Auth, friends, parties, invites, equip mutations |
| **Visual Sync Plane (`abyss_sync_v1`)** | Persistent TLS WebSocket (`wss://`) side-channel authenticated by Abyss Portal session | **Not Implemented (Designed below)** | Compact JSON/binary visual state updates only (cosmetics, pets, emotes, anim state) |

> **Privacy Rule:** Never send raw Minecraft server IPs or private residential addresses to the Visual Sync service. Group players by a **daily-salted truncated SHA-256 `worldScopeHash`** (computed locally from `dailySalt + normalizedServerAddr`, or `sessionId` for Abyss-hosted worlds). Players in the same world scope see each other's synced visuals according to visibility rules.

---

## 2. Protocol Envelope & Versioning (`abyss_sync_v1`)

All frames capped at **`1,024 bytes` UTF-8** (hard drop above cap).

```json
{
  "v": 1,
  "t": "state_patch",
  "seq": 42,
  "ts": 1766853348120,
  "from": "<verified-mc-or-abyss-uuid>",
  "scope": "<16-hex-worldScopeHash>",
  "p": { }
}
```

### Versioning Strategy
- **Handshake (`hello` / `welcome`):** Client sends `{ "v": 1, "minV": 1, "clientVer": "0.2.0", "caps": ["cosmetics", "pets", "emotes"] }`.
- Server replies with negotiated `v` (or `upgrade_required` with minimum supported version).
- Unknown optional fields inside `p` are ignored for forward compatibility.
- Breaking changes increment `v` (`abyss_sync_v2`) while maintaining a read-only downgrade adapter during migration windows.

### Message Types (`t`)

| Type | Direction | Payload (`p`) | Max Size / Notes |
| --- | --- | --- | --- |
| `hello` | C → S | `{ token, mcUuid, worldScopeHash, visibility, caps }` | Authenticates socket; server derives authoritative `from` UID from token (**ignores client-claimed UID**). |
| `welcome` | S → C | `{ v, heartbeatSec, maxPeers, rateLimits }` | Returns authoritative server clock offset (`serverTs`) for emote phase sync. |
| `snapshot_req` | C → S | `{ scope, peerUuids[] }` | Max `32` UUIDs per request. |
| `state_patch` | C ↔ S | `{ equipped: { slot: catalogId }, pet: { id, nickname, state, scale }, anim: { state, clipId, startedAt, speed } }` | Only **catalog IDs** — **zero arbitrary URLs, model files, or raw textures**! |
| `emote_start` | C ↔ S | `{ emoteId, startedAt, loop, targetUuid? }` | `emoteId` validated against server catalog. |
| `emote_stop` | C ↔ S | `{ reason }` | Sent immediately on movement/hurt/cancel. |
| `visibility` | C → S | `{ mode: "ALL" \| "FRIENDS" \| "SELF" }` | Server stops forwarding caller's visual state to unauthorized peers. |
| `ping` / `pong` | C ↔ S | `{ ts }` | `20s` keepalive; `65s` idle disconnect. |
| `error` | S → C | `{ code, msg, retryAfterMs? }` | Explicit error codes: `RATE_LIMITED`, `INVALID_PAYLOAD`, `AUTH_EXPIRED`, `VERSION_MISMATCH`. |

---

## 3. Data Models Synchronized

1. **Player Cosmetics (`equipped`):**
   - Max `12` slots (`cape`, `wings`, `head`, `face`, `back`, `shoulder_pet`, `floating_pet`, `aura`, `particles`, `trail`, `name_tag`, `emote`).
   - Values validated against regex `^[a-z0-9_]{3,48}$` and checked against the Abyss catalog.
   - Ownership check: All Abyss player-facing cosmetics are **free**, and any future event-locked item is checked server-side against `user_cosmetics`.
2. **Pet Appearance & State (`pet`):**
   - `id`: catalog pet ID (`^[a-z0-9_]{3,48}$`).
   - `nickname`: optional UTF-8 string, max `24` chars, control codes stripped, rendered via `PlainText.fromUntrusted(...)`, profanity-filterable server-side.
   - `state`: enum `IDLE | WALK | RUN | FLY | SIT | SLEEP | DANCE | HIDDEN`.
   - `scale`: clamped float `[0.5, 1.5]` (prevents giant view-blocking pets).
   - **Never** transmit per-tick pet XYZ positions — remote clients run deterministic local follow physics around the owner's Minecraft entity position!
3. **Emotes & Animation States (`anim` / `emote_start`):**
   - Compact discrete transitions only (`clipId`, `startedAt` epoch ms using server-offset clock, `speed` clamped `[0.5, 2.0]`).
   - Receivers compute elapsed phase as `(serverNowMs - startedAt) / 1000.0 * speed` for tight dance/emote sync with minimal bandwidth.
4. **Visibility Settings (`VisibilityPolicy`):**
   - **Outbound (my privacy):** `ALL` (everyone in world scope), `FRIENDS_ONLY` (verified `friendships` only), `SELF_ONLY` (no broadcast).
   - **Inbound (client render preference):** Toggle rendering for `All Players`, `Friends Only`, or `Self Only`; separate toggles for `Show Other Pets` and `Show Other Particles`.
   - **Blocklist Enforcement:** Server **never** relays packets between users present in `public.user_blocks` (bidirectional), and client double-checks against local mute/hide list.

---

## 4. Validation, Rate Limiting & Anti-Abuse

| Control | Limit / Rule | Enforcement Layer |
| --- | --- | --- |
| Frame size | `<= 1,024 bytes` | Client + Server (close on repeated violation) |
| Auth binding | `from` overwritten with token-verified UID | Server only |
| Replay protection | Strictly monotonic `seq` per connection; `ts` within `±30s` of server clock | Server + Client cache |
| `state_patch` rate limit | `1` burst `3`, then `1 / 2s` per UID | Server token bucket + Client debounce |
| `emote_start` rate limit | `1 / 1.5s` (max `20 / min`) per UID | Server token bucket + Client cooldown |
| `snapshot_req` rate limit | `1 / 5s`, max `32` peer UUIDs | Server |
| `visibility` rate limit | `1 / 2s` | Server |
| URL / Injection defense | Reject any value containing `://`, `/`, `\`, `<`, `>`, `\u00A7` (`§`), control chars | Server + Client (`PlainText.fromUntrusted`) |
| Scale / Duration clamping | Pet scale `[0.5, 1.5]`, anim speed `[0.5, 2.0]`, emote max duration `30s` (non-looping) | Server + Client |
| Fan-out cap | Max `64` nearby/scoped peers receive updates per broadcast; prioritize party/friends | Server |

---

## 5. Reconnect Handling & Offline Compatibility

- **State Machine:** `DISCONNECTED → CONNECTING → AUTHENTICATING → ACTIVE → BACKOFF_WAIT → RECONNECTING`.
- **Exponential Backoff with Jitter:** `2s → 4s → 8s → 16s → 30s` (+ `0–20%` random jitter). Stops automatically on `AUTH_EXPIRED` (`401`) or `VERSION_MISMATCH`.
- **Network Switch Awareness:** Reuse `ConnectionHealthMonitor.computeNetworkSignature()` to detect Wi-Fi ↔ mobile data transitions (especially on Android) and trigger immediate reconnect instead of waiting for TCP timeout.
- **Graceful Degradation (Zero Crash / Zero Gameplay Block):**
  - If the sync server is down, player still sees **their own** cosmetics, pets, and emotes locally (loaded from `abyss_wardrobe/cosmetics_manifest.json`).
  - Cached remote player states expire cleanly after `TTL = 120s` (or immediately on `ClientPlayConnectionEvents.DISCONNECT`).
- **World / Server Switch Hygiene:**
  - On `DISCONNECT` or `JOIN`, clear `RemotePlayerStateStore`, recompute `worldScopeHash`, and re-send `hello` / `scope_switch`.
- **Compatibility with Vanilla / Non-Abyss Servers:**
  - Zero custom Minecraft plugin-channel packets (`CustomPayload`) sent to third-party servers — prevents anti-cheat flags, kicks, or BungeeCord/Velocity rejections.

---

## 6. Estimated Bandwidth Budget (per Player)

| Event | Payload | Frequency | Bandwidth |
| --- | --- | --- | --- |
| Keepalive `ping`/`pong` | ~30 B | Every 20s | ~1.5 B/s |
| Equip cosmetic / pet change | ~180 B | Rare (~1/min) | ~3 B/s |
| Emote start/stop | ~100 B | Occasional | < 5 B/s |
| Idle steady state (16 peers in scope) | Snapshots + pings | — | **< 0.5 KB/s** (safe for mobile data) |
