# ABYSS MULTIGUEST TEST REPORT

**Date:** `2026-12-28` (UTC)  
**Capacity Target:** `1` host + up to `4` guests (`5` total players max)

## 1. Automated Loopback Verification (`VERIFIED`)
| Test | Suite | Result | What Was Proven |
| :--- | :--- | :--- | :--- |
| 4 concurrent guests + reject 5th guest (6th player) + kick `guest-2` without dropping others | `P2PNetworkingTest > hostMultiplexerSupportsFiveTotalPlayersRejectsSixthAndKicksIndividually` | **PASS** | Independent sockets, keys, bridges, and encrypted echo per guest; 5th guest rejected (`IllegalStateException`) and socket closed; kicking `guest-2` leaves `3` active guests (`4` total). |
| Host coordinator candidate-before-ticket + stranger rejection + cancel wipe + encrypted TCP echo | `P2PNetworkingTest > hostCoordinatorCompletesCandidateBeforeTicketHandshakeAndRejectsStrangers` | **PASS** | Buffers early guest ICE candidates until ticket arrives, drops unauthenticated strangers, wipes ticket on `cancel`, completes HMAC probe, fires `onTicketConsumed`, and echoes `ABYSS_P2P_HOST_RESPONDER_OK` end-to-end. |
| Exact `128 KiB` stream reliability, ordering & encryption over UDP | `P2PNetworkingTest > minecraftTcpBridgePreservesExact128KiBStreamOverEncryptedUdp` | **PASS** | Zero byte loss, exact ordering, AES-256-GCM integrity across fragmentation. |
| Dormant Go relay multi-guest forwarding & single-guest kick | `relay-server` (`go test -race -count=1`) + `world_share.test.mjs` | **PASS** (`7/7` Go, `9/9` Node) | Multi-guest forwarding, slow-guest isolation, and admin single-guest kick without data races. |

## 2. Physical Multi-Device Matrix (`PENDING`)
| Scenario | Status |
| :--- | :--- |
| PC host → PC guest (same Wi-Fi) | `PENDING` (no physical PCs / MC window in VM) |
| PC host → PC guest (different Wi-Fi) | `PENDING` |
| PC host → Android guest | `PENDING` |
| Android host → PC guest | `PENDING` |
| Android host → Android guest | `PENDING` |
| 4–5 concurrent real Minecraft Survival players + chunk load | `PENDING` |
