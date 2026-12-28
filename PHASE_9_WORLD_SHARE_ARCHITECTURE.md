# PHASE 9 — WORLD SHARING ARCHITECTURE

**Project:** Abyss Essentials (`abyss_essentials` v`0.1.0`)
**Minecraft / Java:** Fabric `1.21.4` / Java `21`
**Backend:** Supabase (metadata/auth/RLS) + Portal API (`https://abyss-launcher.cloud.run`) + Go TCP Relay (`abyss-relay`)

---

## 1. High-Level Topology

```mermaid
flowchart LR
    subgraph Host["Host Client (PC / Compatible Android)"]
        MC_H["Integrated MC Server (127.0.0.1:lanPort)"]
        MOD_H["Abyss Essentials Mod\nWorldShareStateMachine"]
    end

    subgraph Control["Control Plane (HTTPS)"]
        PORTAL["Portal API\nbackend-world-share"]
        SB["Supabase PostgreSQL\nRLS + Metadata ONLY"]
    end

    subgraph Data["Data Plane (TLS TCP Mux)"]
        RELAY["Go TCP Relay\nabyss-relay"]
    end

    subgraph Guest["Guest Client (PC / Android)"]
        MOD_G["Abyss Essentials Mod\nRelayConnectionProvider"]
        MC_G["MC Client (127.0.0.1:localPort)"]
    end

    MOD_H <-->|"HTTPS Bearer Auth\nNo Gameplay Packets"| PORTAL
    MOD_G <-->|"HTTPS Bearer Auth\nNo Gameplay Packets"| PORTAL
    PORTAL <-->|"service_role\nMetadata & Atomic RPCs"| SB
    MOD_H <-->|"TLS TCP + 9-byte Mux\nShort-lived Host Token"| RELAY
    MOD_G <-->|"TLS TCP\nSingle-use Guest Token"| RELAY
    MOD_H <-->|"Loopback TCP"| MC_H
    MOD_G <-->|"Loopback TCP"| MC_G
```

**Core Guarantees:**
- Zero manual IP entry, port entry, port forwarding, Playit.gg, Tailscale, or ZeroTier setup required when the Portal + Go relay are deployed.
- **No gameplay packets in Supabase:** Supabase stores only identity, sessions, invitations (hashed secrets), relay allocation metadata, one-time join authorizations, and audit events.
- **Zero host IP exposure:** Guests only ever see the public relay hostname/port and never receive the host's private or public home IP.

---

## 2. Centralized Lifecycle State Machine

Implemented in [`WorldShareStateMachine.java`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/connection/WorldShareStateMachine.java) with all 13 validated states:

| State | Meaning | Key Guards / Transitions |
| :--- | :--- | :--- |
| `IDLE` | No active share or join | May begin `PREPARING` (host) or `JOINING` (guest) |
| `PREPARING` | Inspecting local world & LAN socket | Prevents duplicate host creation |
| `AUTHENTICATING` | Checking `PortalSession` / Bearer auth | Transitions to `REQUESTING_RELAY` or `JOINING` |
| `REQUESTING_RELAY` | Probing relay health (`/api/world-share/health`) | Transitions to `ALLOCATING_SESSION` or `CONNECTING` |
| `ALLOCATING_SESSION` | Backend creating session + `relay_allocations` | Stores `sessionId`, moves to `CONNECTING` |
| `CONNECTING` | Opening outbound TLS socket to `abyss-relay` | Moves to `HOSTING`, `CONNECTED`, or `RECONNECTING` |
| `HOSTING` | Live host relay tunnel accepting authorized guests | Only transitions to `RECONNECTING`, `STOPPING`, `DISCONNECTED`, `FAILED` |
| `JOINING` | Guest validating invite & requesting authorization | Prevents duplicate join attempts |
| `CONNECTED` | Guest connected to host world via loopback proxy | Only transitions to `RECONNECTING`, `STOPPING`, `DISCONNECTED`, `FAILED` |
| `RECONNECTING` | Bounded jittered exponential backoff recovery | Max 5 retries by default, then `FAILED` |
| `STOPPING` | Closing sockets, revoking invites, cleaning state | Moves to `DISCONNECTED` or `IDLE` |
| `DISCONNECTED` | Cleanly terminated; session metadata cleared | Ready for next share/join |
| `FAILED` | Error state with stable `errorCode` + safe message | Allows explicit retry or reset |

---

## 3. Component Mapping

| Layer | Files | Role |
| :--- | :--- | :--- |
| State Machine | `connection/WorldShareStateMachine.java` | Validated 13-state lifecycle, duplicate guards, timeout check, jittered backoff |
| Control Protocol | `connection/RelayControlProtocol.java` & `relay-server/protocol.go` | Strict v1 JSON envelope codec (rejects unknown fields/versions/types) |
| Data Plane | `relay-server/{main,relay,framing,token,protocol}.go` | TLS TCP mux, single-use JTI replay protection, bandwidth caps, rate limiting |
| Control Plane | `backend-world-share/{handler,stores,token,realtime,server}.mjs` | Authenticated REST API, hashed invite secrets, one-time tickets, SSE events |
| Persistence | `supabase/migrations/20261228_phase9_world_share.sql` | Additive tables, `security_invoker` views, locked `search_path` atomic RPCs |
| Fabric Hooks | `world/WorldHostingHelper.java`, `world/WorldHostingApi.java` | Integrated server lifecycle, loopback guard, auto-revoke, recovery |
| UI | `ui/WorldHostingScreen.java` | Live state badge, duration timer, invite count, `Inv Party`, `Revoke All`, `Copy`, `Stop` |
| Launcher Contract | `src/lib/abyssPortalClient.js` | Shared HTTPS portal client parity (`millida/launcher.git` external repo unavailable) |

---

## 4. External Launcher Blocker

External repository `https://github.com/millida/launcher.git` is **not** cloned in this VM (`BLOCKED`). The integration contract is implemented in `src/lib/abyssPortalClient.js` and documented in `PHASE_9_BACKEND_API.md`.
