# Abyss Essentials — Automatic Go Relay Fallback Report

**Date:** 2026-12-28 (UTC)  
**Fallback Adapter:** [RelayFallbackTransport.java](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/p2p/RelayFallbackTransport.java) wrapping existing **untouched** [RelayConnectionProvider.java](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/connection/RelayConnectionProvider.java) + `relay-server/` (Go `1.24.3`).

## Fallback Guarantees
1. `P2PConnectionManager.connectGuestWithFallback(...)` **always attempts direct P2P first** (records `directAttempts++`).
2. On direct failure/timeout (e.g. symmetric NAT, CGNAT, UDP-blocked firewall), automatically transitions `CONNECTING_DIRECT → RELAY_FALLBACK → CONNECTED` and reports `ConnectionDiagnostics.Mode.RELAY_CONNECTED` with the exact `fallbackReason`.
3. Preserves single-use HMAC-SHA256 join tickets (`120s` TTL), replay rejection, TLS validation, and private admin isolation (`HTTP 404` on public port).
4. Zero manual IP, port, tunnel, Playit.gg, or Tailscale setup required.
5. Never silently downgrades to plaintext/insecure transport.

## Status
- Unit fallback test (`P2PNetworkingTest.p2pManagerEnforcesStateMachineAndFallsBackToRelayAutomatically`): **PASS**
- Go relay `go vet` + `7/7 -race`: **PASS** (`1.195s`)
- Node backend → Go relay live TCP kick/stop: **PASS** (`world_share.test.mjs` `9/9`)
- Public production relay deployment: **DEFERRED by owner (`BLK-03`/`BLK-04`)**
