# Abyss Essentials — P2P Transport Implementation Report

**Date:** 2026-12-28 (UTC)

## Wire Protocol (`UdpReliableStreamTransport`)
- **Encryption:** `AES/GCM/NoPadding`, **256-bit** distinct per-direction keys derived by `PeerIdentityVerifier.deriveTransportKeys(hostNonce, guestNonce)` via HKDF-SHA256.
- **Nonce:** 96-bit deterministic unique IV `[4B directionTag ("H2G1" | "G2H1")][8B monotonic pktCounter]`.
- **Anti-Replay:** 64-slot sliding bitmap rejecting duplicate/old packet counters before decrypting or processing.
- **Frame Format (Encrypted Inner Plaintext):**
  - `[1B type: DATA=1 | ACK=2 | FIN=3 | PING=4 | PONG=5]`
  - `[4B seq][4B ack][2B payloadLen <= 1150][payload]`
  - Outer wire packet: `[8B pktCounter][ciphertext + 16B GCM auth tag]` → max datagram `1,185 B` (safely below IPv4/IPv6/mobile MTU `1,280 B` — avoids fragmentation!).
- **Reliability & Flow Control:**
  - Bounded sliding send window: `WINDOW_SIZE = 32` chunks (~`36.8 KB` max in-flight per peer).
  - Bounded inbound queue: `MAX_INBOUND_QUEUE = 64` chunks (applies backpressure by withholding ACK when full!).
  - Bounded out-of-order reorder buffer: `32` chunks.
  - Exponential retransmission timer: `70 ms` initial → `400 ms` cap (`diagnostics.recordRetransmit()`).
  - Clean half-close via `FIN` frame → `shutdownOutput()` on remote TCP socket.
  - Built-in `PING`/`PONG` RTT sampling every `3s`.
  - Atomic idempotent `close()` (`open.compareAndSet(true, false)`).

## Files Added
- `ConnectionDiagnostics.java`
- `PeerIdentityVerifier.java`
- `ReliableStreamTransport.java`
- `UdpReliableStreamTransport.java`
- `IceSessionManager.java`
- `MinecraftTcpBridge.java`
- `RelayFallbackTransport.java`
- `SignalingClient.java`
- `P2PConnectionManager.java`
- `src/test/java/com/abysslauncher/essentials/p2p/P2PNetworkingTest.java`
