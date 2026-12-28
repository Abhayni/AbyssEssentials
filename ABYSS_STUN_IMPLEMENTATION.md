# Abyss Essentials — STUN & ICE Implementation Audit

**Date:** `2026-12-28` (UTC)  
**Primary Source:** [`IceSessionManager.java`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/p2p/IceSessionManager.java)

---

## 1. What Is Already Implemented
- **RFC 5389 STUN Binding Request / Response (`encodeStunBindingRequest`, `parseStunBindingResponse`):**
  - 20-byte Binding Request with `0x2112A442` magic cookie and 12-byte CSPRNG transaction ID.
  - Verifies response type `0x0101`, magic cookie, and matching `txId`.
  - Decodes `XOR-MAPPED-ADDRESS` (`0x0020`) with fallback to `MAPPED-ADDRESS` (`0x0001`).
- **Candidate Gathering (`gatherHostCandidates`, `queryStunSrflx`):**
  - Enumerates active IPv4 interfaces (skipping link-local, multicast, and loopback unless testing).
  - Queries STUN over the **same `DatagramSocket`** used for hole-punching and data (critical so NAT port mapping matches!).
- **Sanitization & Prioritization (`sanitizeCandidates`, `computePriority`, `computePairPriority`, `buildPairs`):**
  - Rejects `0.0.0.0`, `::`, ports outside `1..65535`, malformed chars, length `> 45`, and expired candidates (`CANDIDATE_TTL_MS = 60_000 ms`).
  - Caps at `MAX_CANDIDATES = 16`, deduplicates by `type|ip|port`, matches IPv4/IPv6 family, and sorts using RFC 8445 pair priority (`HOST` > `PRFLX` > `SRFLX` > `RELAY`).
- **Bidirectional UDP Connectivity Probe (`checkConnectivity`):**
  - Sends `ABYSS_CHK:<tokenTag>` and declares success **only** after receiving matching `ABYSS_ACK:<tokenTag>` (or simultaneous open probe).

## 2. Planned Free STUN Servers (`$0/mo`, No Billing Card)
1. `stun.l.google.com:19302` (primary)
2. `stun1.l.google.com:19302` (secondary)
3. `stun.cloudflare.com:3478` (backup)

**Estimated STUN Usage (4–5 Player Session):**
- ~1–2 Binding Requests per peer per STUN server during join (`<= 6` tiny `20 B` packets per join attempt).
- Total STUN traffic for a 5-player join: **< 2 KB**. Negligible.

## 3. Gaps To Close Before Production Direct P2P
1. **Unauthenticated probe tag:** Replace plaintext `ABYSS_CHK:<tokenTag>` with an **HMAC-SHA256 authenticated probe** derived from `PeerIdentityVerifier` session key so spoofing cannot falsely confirm a candidate pair.
2. **Symmetric NAT detection:** Query 2 STUN endpoints (`stun.l.google.com:19302` and `stun.cloudflare.com:3478`) on the same socket — if the mapped external port differs, detect Symmetric NAT early and fail fast with `"Direct connection unavailable. No free relay fallback is configured."` when the peer is also restrictive.
3. **IPv6 candidate support:** `gatherHostCandidates` currently skips IPv6 (`addr instanceof Inet4Address`). Adding global non-temporary IPv6 (`Inet6Address`) can bypass IPv4 CGNAT on dual-stack Jio/Airtel connections!
4. **Network-change restart:** Trigger one bounded ICE restart if the client switches Wi-Fi ↔ mobile data.
5. **Signaling transport:** Exchange candidates via **Supabase Realtime Broadcast** (ephemeral channel scoped to `sessionId`) instead of stateless Edge Function memory maps.
6. **Multi-guest sockets:** Allocate 1 `DatagramSocket` per guest (max `4` guests) in `HostP2PMultiplexer` so each guest gets an independent NAT mapping & encryption key pair.

## 4. Minecraft TCP Transport Compatibility Note
Minecraft Java Edition uses **TCP**, not UDP. `IceSessionManager` only discovers/opens the direct UDP path between peers; **[`MinecraftTcpBridge.java`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/p2p/MinecraftTcpBridge.java)** + **[`UdpReliableStreamTransport.java`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/p2p/UdpReliableStreamTransport.java)** preserve the exact ordered TCP byte stream over that UDP path without modifying Minecraft's protocol.
