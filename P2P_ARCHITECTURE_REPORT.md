# Abyss Essentials — P2P Networking Architecture Report

**Date:** 2026-12-28 (UTC)  
**Project:** `abyss_essentials` (Fabric `1.21.4` · Java `21` · Windows PC + Android Java Launchers)  
**Model:** **P2P-FIRST + AUTOMATIC GO TCP RELAY FALLBACK**  
**Pricing:** 100% FREE player-facing features forever.

---

## 1. End-to-End Architecture

```mermaid
flowchart TD
    HostMC["Host Minecraft 1.21.4 LAN (127.0.0.1:lanPort)"]
    GuestMC["Guest Minecraft 1.21.4 Client"]
    HBridge["MinecraftTcpBridge (Host)"]
    GBridge["MinecraftTcpBridge (Guest 127.0.0.1:0)"]
    HTrans["UdpReliableStreamTransport<br/>(AES-256-GCM + Ordered ARQ)"]
    GTrans["UdpReliableStreamTransport<br/>(AES-256-GCM + Ordered ARQ)"]
    Relay["Existing Go TLS TCP Relay<br/>(relay-server/)"]
    Portal["World-Share Backend + SSE<br/>(backend-world-share/)"]
    Supa["Hosted Supabase<br/>(pxevwfkhrlesfsllsoqm)"]

    HostMC <--> HBridge
    HBridge <--> HTrans
    HTrans <==>|"Direct P2P (Preferred)"| GTrans
    GTrans <--> GBridge
    GBridge <--> GuestMC

    HBridge -.->|"Automatic Fallback"| Relay
    Relay -.->|"Automatic Fallback"| GBridge

    HBridge -.->|"Signaling / Tickets / Auth ONLY"| Portal
    GBridge -.->|"Signaling / Tickets / Auth ONLY"| Portal
    Portal <-->|"Identity, Friends, Blocks, Metadata ONLY"| Supa
```

**Strict Separation:** Supabase **NEVER** carries Minecraft gameplay packets. Signaling candidates are ephemeral, bounded, and wiped on session stop.

## 2. Package Layout (`com.abysslauncher.essentials.p2p`)
All existing `connection/*` classes (`AbyssConnectionManager`, `RelayConnectionProvider`, `DirectConnectionProvider`, `ConnectionHealthMonitor`, `ConnectionSessionManager`, `PlatformSupport`) are **preserved untouched**.

| Class | Responsibility |
| --- | --- |
| `P2PConnectionManager` | Strict 15-state FSM (`IDLE` → `STOPPED`), bounded direct attempt, automatic fallback to `RelayFallbackTransport`. |
| `IceSessionManager` | Pure-Java RFC 5389 STUN Binding codec, candidate gathering, validation, dedup, expiration, priority/pair scoring, bidirectional connectivity probe. |
| `PeerIdentityVerifier` | Mutual HMAC-SHA256 challenge-response bound to `(sessionId, ticketJti, peerUid, role, nonces)`, replay guard, HKDF-SHA256 key derivation. |
| `ReliableStreamTransport` | Pluggable interface decoupling `MinecraftTcpBridge` from underlying transport (allows future `Kwik` QUIC adapter). |
| `UdpReliableStreamTransport` | Pure-Java AES-256-GCM encrypted, ordered, reliable UDP stream with 64-slot anti-replay window, sliding ARQ (`32`), backpressure, half-close `FIN`, and RTT `PING`/`PONG`. |
| `MinecraftTcpBridge` | Bridges unmodified Minecraft TCP sockets (`127.0.0.1:0` guest / `127.0.0.1:<lanPort>` host) ↔ `ReliableStreamTransport`. |
| `RelayFallbackTransport` | Wraps existing verified `RelayConnectionProvider` (Go TLS TCP mux relay). |
| `SignalingClient` | Authenticated HTTPS client for `/api/world-share/signal/{candidates,state}` and `/api/world-share/signal`. |
| `ConnectionDiagnostics` | Reports `DIRECT_P2P`, `RELAY_CONNECTED`, `CONNECTING`, `RECONNECTING`, `FAILED` + rolling RTT & counters. |
