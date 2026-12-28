# Abyss Essentials — Free Direct P2P + STUN Architecture & Implementation Plan

**Date:** `2026-12-28` (UTC)  
**Target Scale:** `4–5` friends per private session (`maxPlayers = 5`, including host)  
**Cost Target:** **`$0 / mo`** for both developer and players (no paid relay, no subscription, no billing card)  
**Status:** Phase 1 Audit + Implementation Plan (no production infra, DB schema, or deployment changes made)

---

## 1. Existing Code Audit (No Duplication)

| Existing Module | Status | Reuse Decision |
| --- | --- | --- |
| [`p2p/P2PConnectionManager.java`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/p2p/P2PConnectionManager.java) | Implemented (15-state FSM, `P2PNetworkingTest` `6/6` PASS) | **REUSE** — update no-relay failure message & wire into `WorldHostingHelper` |
| [`p2p/IceSessionManager.java`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/p2p/IceSessionManager.java) | Implemented (RFC 5389 STUN, host/srflx gather, dedup/cap `16`/TTL `60s`, pair priority, UDP probe) | **REUSE & HARDEN** — add HMAC-authenticated connectivity probe + multi-STUN fallback list |
| [`p2p/PeerIdentityVerifier.java`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/p2p/PeerIdentityVerifier.java) | Implemented (HMAC-SHA256 mutual proof, 512-nonce anti-replay, HKDF-SHA256 keys) | **REUSE** |
| [`p2p/UdpReliableStreamTransport.java`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/p2p/UdpReliableStreamTransport.java) | Implemented (AES-256-GCM, 64-slot anti-replay, ARQ window `32`, `1150 B` payload, half-close `FIN`, `PING`/`PONG`) | **REUSE** (pure Java WebRTC DataChannel equivalent — Windows + Android ARM64 safe!) |
| [`p2p/MinecraftTcpBridge.java`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/p2p/MinecraftTcpBridge.java) | Implemented (1:1 localhost `127.0.0.1` TCP ↔ `ReliableStreamTransport`, 128 KiB SHA-256 verified) | **REUSE** (spawn 1 instance per guest for 4–5 player hosting) |
| [`p2p/SignalingClient.java`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/p2p/SignalingClient.java) | Implemented (`/api/world-share/signal{,/candidates,/state}`) | **REUSE** (point to Supabase Realtime Broadcast or Edge Fn signaling) |
| [`p2p/ConnectionDiagnostics.java`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/p2p/ConnectionDiagnostics.java) | Implemented (128-sample RTT median/p95, bytes, retransmits, fallback reason) | **REUSE** |
| [`connection/`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/connection) | Implemented (`AbyssConnectionManager`, `RelayConnectionProvider`, `PlatformSupport`) | **KEEP** — leave relay opt-in only; never silently activate paid relays |
| `relay-server/` (Go TLS relay) | Built & tested (`7/7 -race`), **NOT deployed** | **DEFERRED** (do not deploy paid infrastructure) |
| `backend-world-share/handler.mjs` | Local Node backend (`9/9` PASS, incl. ephemeral signaling) | **REFERENCE** for moving signaling contract to Supabase |
| `supabase/functions/abyss-api/` (`v0.3.0`) | **LIVE** on `pxevwfkhrlesfsllsoqm` (auth + friends + world-share + party; **no `/signal` routes yet**) | **EXTEND** after approval (no DB schema migration required if using Realtime Broadcast) |
| `PortalSession.java` & `PortalAuthClient.java` | Default = Supabase `abyss-api` (`v0.3.0`), GoTrue JWT login + `session.json` | **REUSE** |
| `Abhayni/AbyssLauncher-PC` & `Abhayni/AbyssLauncher` | Missing `session.json` handoff (patches staged locally in `integrations/launcher-handoff/`) | **PATCH** after push approval |

---

## 2. Target Architecture (Free Direct P2P First — Zero Paid Relay)

```text
Host MC 1.21.4 (Singleplayer LAN 127.0.0.1:<lanPort>)
   │  (up to 4 guests = 5 players total incl. host)
   ▼
HostP2PMultiplexer (1 per-guest DatagramSocket + MinecraftTcpBridge)
   │  AES-256-GCM encrypted reliable ordered UDP (1150 B chunks)
   │  Mutual HMAC-SHA256 identity + HKDF-SHA256 directional keys
   ▼
Direct P2P over Internet (RFC 5389 STUN + ICE hole-punching)
   ▲
   │  Tiny JSON ICE candidates & single-use join ticket ONLY
   │  (NEVER Minecraft gameplay packets!)
Supabase pxevwfkhrlesfsllsoqm (Free Tier: Auth + Friends + World Share + Realtime Broadcast Signaling)
   ▲
   │
Guest MC 1.21.4 (ConnectScreen → 127.0.0.1:<loopbackPort>)
   ▲
   └── MinecraftTcpBridge ↔ UdpReliableStreamTransport ↔ Guest DatagramSocket
```

### Why Pure-Java `UdpReliableStreamTransport` Instead of Native WebRTC JNI?
Minecraft Java Edition uses **TCP**. Neither raw STUN nor WebRTC UDP alone connects Minecraft sockets — a **local TCP bridge** is required either way.
- `dev.onvoid.webrtc:webrtc-java` has **no verified Android ARM64 Maven artifact** and adds tens of MB of native `libwebrtc` binaries (breaking Android Pojav/Zalith compatibility).
- `com.abysslauncher.essentials.p2p.UdpReliableStreamTransport` already provides **WebRTC DataChannel-equivalent semantics** (ordered, reliable, retransmit backoff, bounded backpressure, half-close, `AES-256-GCM` encryption, anti-replay) in **`~30 KB` of pure Java 21** — identical on Windows PC and Android ARM64.
- Optional future upgrade: `tech.kwik:kwik` (`0.12.5`, pure Java QUIC/TLS 1.3, LGPL-3.0) plugs directly behind `ReliableStreamTransport`.

---

## 3. Connection Priority Policy (Strict Free-Only)
1. **Direct P2P — Primary ICE candidate pair** (LAN `HOST`↔`HOST` first, then `SRFLX`↔`SRFLX`).
2. **Direct P2P — Alternative ICE candidate pairs** (secondary STUN server / alternate local interface / ICE restart once).
3. **Honest failure (NO silent paid relay):**
   > `"Direct connection unavailable. No free relay fallback is configured."`

---

## 4. Phased Implementation Plan (Awaiting Approval Before Executing)

| Step | Scope | DB Schema Change? | Cost |
| --- | --- | --- | --- |
| **Step 1** | Add `HostP2PMultiplexer` (max `4` concurrent guests = `5` players incl. host, per-guest kick & clean teardown) reusing `MinecraftTcpBridge` + `UdpReliableStreamTransport`. | No | `$0` |
| **Step 2** | Harden `IceSessionManager` with HMAC-authenticated connectivity probes + free multi-STUN list (`stun.l.google.com:19302`, `stun1.l.google.com:19302`, `stun.cloudflare.com:3478`). | No | `$0` |
| **Step 3** | Add P2P handshake ticket issuance (`sessionKey` derived per `(sessionId, inviteId, guestUid)` or random ephemeral 256-bit key) + ephemeral signaling via **Supabase Realtime Broadcast** (or `abyss-api` v0.4.0) — **zero gameplay packets, zero new DB tables**. | No | `$0` |
| **Step 4** | Wire `P2PConnectionManager` into `WorldHostingHelper` + `WorldHostingScreen` (cap default `maxPlayers = 5`, show exact failure message when direct P2P fails and no free relay is configured). | No | `$0` |
| **Step 5** | Run automated tests (multi-guest 4 & 5 players, invalid/replayed tickets, kick, close, fallback message) + publish real-device test checklist for Windows↔Windows, Android↔Android, Windows↔Android, Wi-Fi↔Mobile. | No | `$0` |

---

## 5. Technical Blockers (Honest Assessment)
1. **Symmetric / Carrier-Grade NAT (CGNAT):** Pure STUN **cannot** traverse Symmetric↔Symmetric NAT (common on Jio/Airtel mobile data). Those pairs **will** fail honestly with `"Direct connection unavailable. No free relay fallback is configured."` unless a free community/self-hosted TURN/relay is added later.
2. **Stateless Edge Functions for Signaling:** `abyss-api` cannot rely on an in-memory `Map` across isolates — use **Supabase Realtime Broadcast** (ephemeral, `$0`, no DB writes) for exchanging tiny ICE candidate JSON payloads.
3. **1:1 vs Multi-Guest Host:** Current `MinecraftTcpBridge` handles 1 guest; `HostP2PMultiplexer` is required for 4–5 players.
4. **External Launcher Handoff:** `Abhayni/AbyssLauncher-PC` and `Abhayni/AbyssLauncher` still need the prepared `session.json` handoff pushed.
5. **Headless VM:** Real NAT traversal, ping, packet loss, and Android ARM64 tests cannot execute inside this VM — physical devices on separate networks are required.
