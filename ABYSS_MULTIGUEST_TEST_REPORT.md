# Abyss Essentials — Multi-Guest P2P Test Report

**Date:** `2026-12-28` (UTC)  
**Component:** [`HostP2PMultiplexer.java`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/p2p/HostP2PMultiplexer.java), [`MinecraftTcpBridge.java`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/p2p/MinecraftTcpBridge.java), [`UdpReliableStreamTransport.java`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/p2p/UdpReliableStreamTransport.java)

---

## 1. Concurrency & Isolation Audit

Audited `UdpReliableStreamTransport` and `MinecraftTcpBridge` before integrating `HostP2PMultiplexer`:

- **Zero `static` mutable socket or session state** in either class.
- Every `GuestSlot` inside `HostP2PMultiplexer` owns:
  - Its own `DatagramSocket`
  - Its own directional `PeerIdentityVerifier.SessionKeys` (wiped to zeroes on kick/close)
  - Its own `UdpReliableStreamTransport` (`inFlight`, `reorderBuf`, `inboundQueue`, `replayLock`, `windowLock`)
  - Its own `MinecraftTcpBridge` (2-thread daemon executor, connects to `127.0.0.1:<lanPort>`)
  - Its own `ConnectionDiagnostics` rolling RTT/throughput snapshot
- Capacity strictly enforced: `MAX_TOTAL_PLAYERS = 5` (`1` host + `MAX_GUESTS = 4`).
- Reconnecting with an existing `guestUid` cleanly closes and replaces the stale slot.
- `WorldHostingHelper.kickGuest(...)` and `kickGuestByName(...)` remove the `P2P_GUEST_UID_BY_NAME` entry and call `HOST_P2P_MUX.kickGuest(...)` immediately; `WorldHostingScreen.handleRelayBottomClick(...)` calls `WorldHostingHelper.kickP2pGuest(gUid)` before notifying the backend.

---

## 2. Automated Test Matrix

| Test Case | Environment | Result | Evidence |
| --- | --- | --- | --- |
| 1 host + 4 concurrent guests (`5` total players) bidirectional echo | Loopback JVM (`P2PNetworkingTest`) | **PASS** | `hostMultiplexerSupportsFiveTotalPlayersRejectsSixthAndKicksIndividually()` |
| 5th guest (`6th` total player) rejected & socket closed | Loopback JVM (`P2PNetworkingTest`) | **PASS** | Throws `IllegalStateException`, asserts `extraSock.isClosed() == true` |
| Individual guest kick (`guest-2`) leaves `guest-1,3,4` active (`4` total) | Loopback JVM (`P2PNetworkingTest`) | **PASS** | `activeGuestCount() == 3`, `totalPlayerCount() == 4`, second kick returns `false` |
| Exact `128 KiB` random byte stream SHA-256 integrity over encrypted UDP | Loopback JVM (`P2PNetworkingTest`) | **PASS** | `minecraftTcpBridgePreservesExact128KiBStreamOverEncryptedUdp()` |
| Non-blocking `attachGuest` (fixed deadlock via `startHostConnectorAsync`) | Loopback JVM (`P2PNetworkingTest`) | **PASS** | Full suite completed in `27s` |
| Real Minecraft `1.21.4` 1 host + 4 guests (movement/chunks) | Physical devices / LAN + WAN | **NOT_RUN** | Requires 5 real Minecraft clients (or test accounts) |
| Guest failure / packet loss isolation under real Wi-Fi drop | Separate networks | **NOT_RUN** | Requires real client network interruption test |
| Guest disconnect & automatic reconnect on mobile data switch | Android + Windows | **BLOCKED** | No physical Android/Windows devices available in VM |

---

## 3. Manual Multi-Guest Test Procedure

1. Open a singleplayer world on PC Host (`1.21.4` + Fabric + `abyss-essentials-1.21.4-0.1.0.jar`).
2. Confirm player limit is set to `5`.
3. Connect Guests 1, 2, 3, and 4 and confirm all 4 move smoothly and see chat/blocks.
4. Attempt Guest 5 → must see `"World is full (max 5 players)."` and Host must retain Guests 1–4.
5. Host kicks Guest 2 from the Abyss Guests tab → Guest 2 disconnects immediately; Guests 1, 3, and 4 remain connected with zero hiccup.
6. Host exits world → all remaining guests disconnect cleanly and active invitations are revoked.
