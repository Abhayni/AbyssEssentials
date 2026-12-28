# Abyss Essentials — Cross-Network P2P Gameplay Report

**Date:** 2026-12-28 (UTC)  
**Evidence Policy:** Local loopback/unit evidence is **strictly separated** from real cross-network gameplay.

| Scenario | Layer | Status | Notes |
| --- | --- | --- | --- |
| 128 KiB bidirectional stream over `MinecraftTcpBridge` + AES-256-GCM UDP | Local loopback | **PASS** | Exact SHA-256 byte-stream match (run in `P2PNetworkingTest`) |
| Java host + multiple Java guests via Go relay fallback | Local loopback | **PASS** | `ConnectionManagerTest.javaHostAndMultipleGuestsForwardThroughGoRelayBinary` |
| Backend ICE signaling host↔guest + SSE + cleanup on stop | Local Node | **PASS** | `world_share.test.mjs` (`9/9`) |
| Windows PC Host → Windows PC Guest (different routers / ISP) | Real cross-network | **BLOCKED** | Requires 2 Windows PCs on separate networks (`BLK-07`) |
| Windows PC Host → Android Guest (mobile data / hotspot) | Real cross-network | **BLOCKED** | Requires physical Android phone (`BLK-07`) |
| Restrictive / Symmetric NAT automatic relay fallback | Real cross-network | **BLOCKED** | Public Go relay deferred (`BLK-03`/`BLK-04`) + physical devices (`BLK-07`) |
| Real internet RTT, packet loss & reconnect time | Real cross-network | **NOT_RUN** | Requires `BLK-03`/`BLK-07` |
