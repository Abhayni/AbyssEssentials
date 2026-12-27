# Abyss Essentials — Phase 1 Animation & Multiplayer Synchronization Design

**Audit Date:** 2026-12-27  
**Status:** **DESIGN ONLY** — zero networking or animation code has been implemented in Phase 1.  
**Hard Rule:** **NEVER** route Minecraft gameplay packets, animation frames, or per-tick cosmetic state through Supabase REST tables or database polling.

---

## 1. Reusable Animation Engine Design

One pure-JVM `com.abysslauncher.essentials.animation` engine drives **player emotes**, **animated cosmetics** (flapping wings, swaying capes, bobbing halos, pulsing auras), and **animated pets** — eliminating three separate ad-hoc animation systems.

### 1.1 Data Model
- **`AnimationClip`**: `id`, `version`, `durationSec`, `loopMode` (`ONCE`, `LOOP`, `HOLD_LAST`), `priority` (`0–100`), `List<BoneTrack>`.
- **`BoneTrack`**: `boneName`, `List<Keyframe>` for `position` (`Vec3f`), `rotation` (`Vec3f`, radians), `scale` (`Vec3f`).
- **`Keyframe`**: `timeSec`, `value`, `interpolation` (`STEP`, `LINEAR`, `CATMULLROM`).
- **`BonePose`**: Lightweight mutable scratch struct (zero per-frame heap allocation on Android GC!) holding interpolated `(tx, ty, tz, rx, ry, rz, sx, sy, sz)`.

### 1.2 Unified State Machine
Every animated cosmetic rig and pet evaluates a shared `AnimationState` enum:

```mermaid
stateDiagram-v2
    [*] --> IDLE
    IDLE --> WALKING : horizontalSpeed > 0.03
    WALKING --> IDLE : horizontalSpeed <= 0.02
    WALKING --> RUNNING : sprinting || speed > 0.22
    RUNNING --> WALKING : !sprinting && speed <= 0.22
    IDLE --> FLYING : !onGround && (gliding || flying)
    WALKING --> FLYING : !onGround && (gliding || flying)
    RUNNING --> FLYING : !onGround && (gliding || flying)
    FLYING --> IDLE : onGround
    IDLE --> SITTING : playerSneaking || parkedFlag
    SITTING --> IDLE : !playerSneaking && moving
    IDLE --> SLEEPING : playerSleeping || idleTimeout >= 90s
    SLEEPING --> IDLE : playerActive
    IDLE --> DANCING : emoteActive(dance)
    WALKING --> DANCING : emoteActive(dance)
    DANCING --> IDLE : emoteFinished || movedToCancel
```

| State | Trigger Condition | Blend In / Out | Typical Pet / Cosmetic Behavior |
| --- | --- | --- | --- |
| `IDLE` | Default grounded stationary | `0.20s` | Gentle breathing, wing fold twitch, subtle ear/tail sway. |
| `WALKING` | `speed > 0.03` | `0.15s` | Rhythmic trot/hop, slow cape trail angle. |
| `RUNNING` | `isSprinting()` or `speed > 0.22` | `0.12s` | Faster stride, wings angled back, dynamic aura trail. |
| `FLYING` | `isGliding()` / creative fly / pet airborne | `0.18s` | Full wing flap cycle, pet glides beside shoulder. |
| `SITTING` | `isSneaking()` or manual pet park toggle | `0.20s` | Pet sits cleanly near feet/shoulder; wings droop. |
| `SLEEPING` | `player.isSleeping()` or `90s` pet idle | `0.40s` | Pet curls down with slow breathing & optional `Zzz` particle. |
| `DANCING` | Active `dance`-tagged emote | `0.15s` | Synchronized bounce/spin synced to emote `startTick`! |

### 1.3 Smooth Transitions & Layer Blending
- **Crossfade:** Linear/smoothstep blend from `previousClip` to `targetClip` over `blendDurationSec` (`0.12s–0.40s`) using bone-local Euler lerp (or quaternion slerp if rotation delta exceeds `90°` to prevent gimbal flip).
- **Additive Secondary Motion:** Procedural cape/tail/wing inertia layered *after* keyframe evaluation so cape/wings react to velocity and wind even with a simple 1-second clip.
- **Tick Throttling (Android/LOD):**
  - Self & nearby `<12 blocks`: `60 Hz` / every frame interpolation.
  - Mid-range `12–28 blocks`: `20 Hz` bone evaluation, reused across frames.
  - Far `28–48 blocks`: `5 Hz` or static `IDLE` pose; `>48 blocks` culled.
- **Emote Cancellation:** Movement-locked emotes automatically cancel cleanly when the player sprints, jumps, takes damage, enters water, or presses movement keys (unless flagged `allowMovement = true`).

---

## 2. Multiplayer Visual Synchronization Protocol (`abyss_sync_v1`)

### 2.1 Transport Architecture (Zero Supabase Gameplay Relay!)
Two complementary, strictly separated paths:

1. **Primary Visual Sync Channel (Dedicated WebSocket / Companion Side-Channel):**
   - Connects to Abyss Backend WebSocket endpoint (`/ws/visual-sync`) **or** an authenticated control channel on the Go relay when in an Abyss-hosted world.
   - **Never** sends Minecraft movement/block/entity packets.
   - **Never** polls Supabase REST tables or writes per-tick updates to Postgres.
   - Uses short-lived opaque JWT/HMAC session token (from `PortalApi`, TTL ≤ `15 min`, refresh before expiry).
2. **Optional LAN / Direct-Mod Server Plugin Channel (`abyss_essentials:visual_sync_v1`):**
   - When both host and guest run `abyss_essentials` on an integrated LAN/relayed world, local state snapshots exchange directly as Fabric custom payloads — zero external internet traffic!
   - Server/host verifies sender UUID == player connection UUID and broadcasts **only** to nearby/session players.
   - **Vanilla / Unmodded Compatibility:** Clients without `abyss_essentials` simply ignore or never register the channel; zero disconnects, zero protocol errors, zero gameplay impact!

### 2.2 Scope of Synchronized Data
Only **declarative state changes** are sent — **never 60 FPS bone matrices!** Every receiving client runs the local `AnimationStateMachine` from its own clock.

| Message Type | Code | Max Payload | Trigger | Rate Limit |
| --- | --- | ---: | --- | --- |
| `HELLO` | `0x01` | `256 B` | Connect / world join | `1 / 5s` |
| `COSMETIC_LOADOUT` | `0x02` | `1,024 B` | Join, equip/unequip change | `1 / 1s` (burst `3`) |
| `PET_STATE` | `0x03` | `384 B` | Equip pet, rename, toggle sit/park, visibility | `1 / 1s` (burst `3`) |
| `EMOTE_TRIGGER` | `0x04` | `256 B` | Start/stop emote (`emoteId`, `startEpochMs`) | `2 / 3s` (burst `2`) |
| `VISIBILITY_PREFS` | `0x05` | `128 B` | Toggle `EVERYONE`/`FRIENDS`/`PARTY`/`SELF_ONLY` | `1 / 2s` |
| `ANIM_HINT` | `0x06` | `128 B` | Non-vanilla state hint (e.g. `DANCING`, `PET_SLEEP`) | `1 / 2s` |
| `HEARTBEAT` | `0x07` | `64 B` | Keep-alive / RTT probe | `1 / 25s` |
| `SYNC_ACK` / `REJECT` | `0x08` | `256 B` | Server ack or validation error code | Server → Client |

### 2.3 Canonical Envelope Schema (Versioned & Bounded)
```json
{
  "v": 1,
  "type": "COSMETIC_LOADOUT",
  "seq": 42,
  "worldHash": "sha256-trunc-16-hex",
  "senderUuid": "550e8400-e29b-41d4-a716-446655440000",
  "ts": 1766850000000,
  "payload": {
    "equipped": {
      "cape": "cape_obsidian_wave",
      "wings": "wings_void_ember",
      "hat": "hat_abyss_crown"
    },
    "manifestHash": "a1b2c3d4e5f6"
  }
}
```
> **Privacy Note (`worldHash`):** Clients hash `(serverAddress + dimension)` with a daily rotating salt (`SHA-256` truncated) so the visual-sync backend can group players in the same server **without ever learning private home IPs or unverified server hostnames**.

### 2.4 Server-Side Validation Rules (Zero Trust in Client Data!)
1. **Identity Binding:** Overwrite/verify `senderUuid` from the authenticated session token — reject if payload UUID mismatches token UUID.
2. **Protocol Version Gate:** Accept only `v == 1`; return `REJECT(UNSUPPORTED_VERSION)` otherwise. Unknown optional JSON fields are dropped safely (forward-compatibility).
3. **Catalog & Allowlist Check:** Every `cosmeticId`, `petId`, and `emoteId` must match `^[a-z0-9_]{3,64}$` and exist in the free Abyss catalog (or be marked `custom_local` which is **never** broadcast as a remote URL!).
4. **Hard Caps:** Max `12` equipped slots per player, max `16` chars sanitized plain-text pet nickname (rendered via `PlainText.fromUntrusted`), max `1,024 B` total frame size, reject nested JSON depth `> 4`.
5. **Replay & Ordering Guard:** Track `seq` monotonically per connection; drop duplicate/stale frames (`seq <= lastSeq`) and timestamps skewed `> ±30s`.
6. **Per-Player Token Bucket:** Enforce limits above; excess packets silently drop with temporary `10s` mute after 5 consecutive violations.
7. **Visibility Enforcement (Server + Client Double-Check):**
   - `EVERYONE` — any synced player in the same `worldHash`.
   - `FRIENDS` — only verified friends from `friendships` table.
   - `PARTY` — only active members in the sender's party.
   - `SELF_ONLY` — never broadcast to others.
   - Blocked users (`user_blocks`) are **strictly stripped** server-side and ignored client-side!
8. **No Arbitrary Remote URLs:** A malicious player **cannot** push a texture URL or `.geo.json` URL in a sync packet — only catalog IDs + optional RGB tint ints (`0x000000`–`0xFFFFFF`).

### 2.5 Disconnect, Reconnect & Bandwidth Budget
- **Reconnect Strategy:** Exponential backoff (`1s → 2s → 4s → 8s → 15s → 30s` cap) with jitter; resend `HELLO` + `COSMETIC_LOADOUT` + `PET_STATE` once upon reconnect (single burst).
- **World Leave / Account Switch:** Immediately emit `LEAVE`, close socket cleanly, clear remote player visual caches, and destroy LRU textures not referenced locally.
- **Estimated Bandwidth (Tiny!):**
  - Steady state (no changes): ~`64 B / 25s` ≈ **`2.6 B/s` per player**.
  - Typical active play (1 emote every 20s + occasional equip): ~`25 B/s` per player.
  - 100 concurrent players in a hub ≈ **2.5–8 KB/s** server fan-out (orders of magnitude lighter than voice/gameplay relays!).

### 2.6 Legacy & Non-Modded Compatibility
- **Vanilla servers:** Works passively via optional WebSocket visual-sync side-channel if user opts in; zero server mod required.
- **Modded Abyss-hosted worlds:** Uses direct Fabric payload when available (works offline/LAN too!).
- **Older `abyss_essentials` versions:** Version negotiation (`v: 1`) + ignore-unknown-keys ensures older clients keep rendering known slots safely without crashing.
- **Incompatible client (`AbyssWardrobeMod`):** If `abyss_wardrobe` handles rendering locally, `abyss_essentials` suppresses duplicate layer rendering while keeping visibility preferences consistent.
