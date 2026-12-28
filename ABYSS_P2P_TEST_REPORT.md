# Abyss Essentials — Free Direct P2P Test Report

**Date:** `2026-12-28` (UTC)  
**Environment:** Headless Linux VM (no GPU, no second ISP, no physical Android phone)  
**Strict Rule:** Zero fabricated metrics. Unrun physical/cross-network tests are explicitly marked `BLOCKED` or `NOT_RUN`.

---

## 1. Automated Tests Actually Executed

| Test | Command / Suite | Result | Measured Value |
| --- | --- | --- | --- |
| **STUN `XOR-MAPPED-ADDRESS` parser** | `P2PNetworkingTest > stunParserDecodesXorMappedAddressCorrectly` | **PASS** | Valid IPv4 + port decoded |
| **ICE candidate validation, dedup, expiry, cap (`16`), priority** | `P2PNetworkingTest > iceValidatesDedupsExpiresCapsAndPrioritizesCandidates` | **PASS** | Wildcards/expired/dups rejected |
| **ICE bidirectional connectivity probe (loopback)** | `P2PNetworkingTest > iceBidirectionalConnectivityCheckSucceedsOverLoopback` | **PASS** | Loopback UDP ACK confirmed |
| **Mutual peer auth, replay & tamper rejection** | `P2PNetworkingTest > peerIdentityVerifierAuthenticatesMutuallyAndBlocksReplayAndTampering` | **PASS** | Constant-time HMAC + nonce block |
| **128 KiB Minecraft TCP bridge over encrypted UDP** | `P2PNetworkingTest > minecraftTcpBridgePreservesExact128KiBStreamOverEncryptedUdp` | **PASS** | Exact SHA-256 match, AES-256-GCM |
| **15-state FSM + fallback orchestration** | `P2PNetworkingTest > p2pManagerEnforcesStateMachineAndFallsBackToRelayAutomatically` | **PASS** | Invalid transitions rejected |
| **Full Java suite (`task-1586`)** | `./gradlew test build --no-daemon` | **PASS (`63/63`)** | `0` failed, `0` skipped (`39s`) |
| **Electron `session.json` handoff** | `node --test electron/session-handoff.test.mjs` | **PASS (`4/4`)** | `0600` mode, base-path URLs |
| **Live Supabase `abyss-api` v0.3.0 routes** | `curl` read-only probes | **PASS** | `/api/health` `200`, `/api/world-share/health` `200`, `/api/world-share` `401`, `/api/party` `401` |

## 2. Required Real-World Matrix (Not Fabricated)

| Scenario | Status | Measured Ping / Loss / Connect Time / Bandwidth |
| --- | --- | --- |
| **Windows ↔ Windows (same Wi-Fi)** | **BLOCKED** (headless VM) | `NOT_RUN` |
| **Windows ↔ Windows (different Wi-Fi)** | **BLOCKED** (single network in VM) | `NOT_RUN` |
| **Wi-Fi ↔ Mobile data (Jio / Airtel / Vi CGNAT)** | **BLOCKED** (no mobile network in VM) | `NOT_RUN` (expect partial direct success due to Symmetric NAT) |
| **Android ↔ Android** | **BLOCKED** (no physical Android devices) | `NOT_RUN` |
| **Windows ↔ Android** | **BLOCKED** (no physical devices) | `NOT_RUN` |
| **4-player & 5-player concurrent direct P2P session** | **NOT_RUN** (`HostP2PMultiplexer` not yet implemented) | `NOT_RUN` |
| **Live STUN request count & direct success rate** | **NOT_RUN** (awaiting multi-network devices) | Expected: `<= 6` x `20 B` Binding Requests per join |
| **Host upload / Guest download bandwidth** | **NOT_RUN** (awaiting real MC gameplay) | Estimated Minecraft Java: ~`50–250 KB/s` per guest → ~`0.2–1.0 MB/s` (`1.6–8 Mbps`) host upload for 4 guests |

## 3. Manual Real-Device Verification Procedure (After Implementation)
1. **Test A (Same Wi-Fi):** Windows Host + Windows/Android Guest → record `connectTimeMs`, in-game ping, 0 packet loss.
2. **Test B (Different Wi-Fi):** Home Fiber A ↔ Home Fiber B → confirm `DIRECT_P2P` mode badge (no manual IP/port).
3. **Test C (Wi-Fi ↔ Mobile Hotspot):** Broadband ↔ 4G/5G hotspot → record whether `DIRECT_P2P` succeeds or displays exact message `"Direct connection unavailable. No free relay fallback is configured."`.
4. **Test D (4–5 Player Load):** Host + 3 guests, then + 4th guest → measure host upload Mbps, chunk loading smoothness, tick rate (TPS), kick guest, and host close cleanup.
5. Record actual `ConnectionDiagnostics.Snapshot` values (`connectTimeMs`, `rttMedianMs`, `rttP95Ms`, `bytesSent`, `bytesReceived`, `retransmits`).
