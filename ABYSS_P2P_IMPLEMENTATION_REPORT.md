# Abyss Essentials — Direct P2P Implementation Report

**Date:** `2026-12-28` (UTC)  
**Target:** Minecraft Fabric `1.21.4` · Java `21` · `$0/mo` Free Tier (Direct P2P + STUN First, No Paid Relay)  
**Distributable JAR:** `release/abyss-essentials-0.1.0/abyss-essentials-1.21.4-0.1.0.jar` (`333,792` B, SHA-256 `a59df6bd852509aac88afe86fb22b568f253d1ef6a63d46be7c1b19082841319`)  
**Git Status:** Local workspace changes only (NOT pushed to GitHub).  
**Production Edge Function:** `supabase/functions/abyss-api/` edits (`ticketSig`, atomic single-use `token_jti` redemption, `maxPlayers <= 5`) are **staged locally only** — NOT redeployed to `pxevwfkhrlesfsllsoqm` (live remains `v0.4.0`) pending explicit owner approval.

---

## 1. Summary of the 5 P2P Gaps

| Gap | Requirement | Existing Found | Status | Key Files Changed |
| --- | --- | --- | --- | --- |
| **1. UI & Connection Integration** | Wire `P2PConnectionManager` into `WorldHostingHelper` & `WorldHostingScreen` (P2P-first) | `WorldHostingHelper` & `WorldHostingScreen` only routed through `AbyssConnectionManager` (relay-only) | **IMPLEMENTED & LOCALLY BUILT** | `WorldHostingHelper.java`, `WorldHostingScreen.java`, `P2PConnectionManager.java` |
| **2. Multi-Guest Host Multiplexer** | `HostP2PMultiplexer` for 1 host + up to 4 guests (5 max), isolated sockets/bridges | No multi-guest P2P multiplexer existed; `MinecraftTcpBridge.startHostConnector` blocked caller | **IMPLEMENTED & LOOPBACK-VERIFIED** | `HostP2PMultiplexer.java`, `MinecraftTcpBridge.java`, `WorldHostingHelper.java` |
| **3. Signaling & Signed Single-Use Tickets** | Supabase Realtime Broadcast (no DB tables) + `POST /api/world-share/join` signed tickets + atomic replay prevention | `SignalingClient.java` targeted unimplemented HTTP routes; `abyss-api` v0.4.0 returned unsigned `sessionKeyB64` without atomic single-use check | **IMPLEMENTED (CLIENT + STAGED EDGE FN)** | `RealtimeSignalingClient.java`, `supabase/functions/abyss-api/multiplayer.ts`, `supabase/functions/abyss-api/index.ts` |
| **4. Secure ICE Probes** | Remove plaintext `ABYSS_CHK:<tokenTag>`; HMAC-SHA256 + nonce + timestamp (`±30s`) + replay cache | Earlier `IceSessionManager` used static `ABYSS_CHK:<tag>` / `ABYSS_ACK:<tag>` | **IMPLEMENTED & UNIT-TESTED** | `IceSessionManager.java`, `P2PNetworkingTest.java` |
| **5. NAT Failure Behaviour** | Classify failure; never route gameplay via Supabase; exact free-only failure string | `P2PConnectionManager` returned generic error without `FailureReason` classification | **IMPLEMENTED & UNIT-TESTED** | `ConnectionDiagnostics.java`, `P2PConnectionManager.java`, `WorldHostingScreen.java` |

Exact failure string verified across `P2PConnectionManager.NO_FREE_RELAY_MESSAGE`, `WorldHostingHelper`, `WorldHostingScreen`, and `multiplayer.ts`:

> `"Direct connection unavailable. No free relay fallback is configured."`

---

## 2. Bugs Found & Fixed During Implementation

1. **`HostP2PMultiplexer` Monitor Deadlock:** `MinecraftTcpBridge.startHostConnector(...)` blocks the calling thread while pumping TCP bytes. Calling it inside `synchronized HostP2PMultiplexer.attachGuest(...)` deadlocked during the 5-player test. Fixed by adding non-blocking `MinecraftTcpBridge.startHostConnectorAsync(...)` (connects synchronously to fail fast on bad port/refused, then runs the bidirectional pump on the bridge's 2-thread executor).
2. **Base64URL Padding-Bit Malleability in ICE Probe MACs:** Flipping the last character of a 43-char Base64URL-encoded 32-byte HMAC mutated unused trailing padding bits silently ignored by `Base64.getUrlDecoder()`. Fixed in `IceSessionManager.verifyProbeFrame(...)` by asserting canonical round-trip encoding (`canonNonce.equals(nonceB64) && canonMac.equals(macB64)`).

---

## 3. Build & Automated Test Results

| Suite | Command | Result |
| --- | --- | --- |
| **Go Relay (`relay-server/`)** | `go vet ./... && go test -race -count=1 ./...` | **PASS — `7/7`** (`1.075s`, dormant fallback preserved) |
| **Java Mod (`mods/abyss-essentials/`)** | `./gradlew test build --no-daemon` | **PASS — `68/68`** (`0` fail, `0` skip, `P2PNetworkingTest` `11/11`) |
| **Node World-Share + Live Go Binary** | `node --test backend-world-share/world_share.test.mjs` | **PASS — `9/9`** (`0` fail, `0` skip) |
| **Node Launcher Session Handoff** | `node --test electron/session-handoff.test.mjs` | **PASS — `4/4`** (`0` fail, `0` skip) |
| **Secret Scan** | `rg` across `mods/`, `electron/`, `supabase/functions/`, `src/`, `integrations/` | **CLEAN** (no `service_role`, `sb_secret_`, or JWTs in client code) |
| **JAR Integrity** | `sha256sum -c release/abyss-essentials-0.1.0/SHA256SUMS.txt` | **OK** (`333,792` bytes) |

---

## 4. Remaining Limitations (Honest Disclosure)

1. **Host-side Realtime Broadcast responder & key distribution:** `WorldHostingHelper.establishDirectP2pGuest(...)` connects the guest to `RealtimeSignalingClient` and derives directional AES-256-GCM keys via `PeerIdentityVerifier`, while `HostP2PMultiplexer` handles isolated multi-guest slots + kicks. However, a live host-side `RealtimeSignalingClient` listener that receives each guest's join notification & shared per-ticket `sessionKeyB64` (delivered securely over HTTPS/authenticated channel from backend, NOT broadcast to unauthorized peers) still needs to be wired end-to-end before unattended 1-click PC-to-PC internet play works without manual tunnel fallback.
2. **Edge Function v0.4.1 not yet deployed:** The HMAC `ticketSig` + atomic `token_jti` replay-prevention changes in `supabase/functions/abyss-api/` are staged locally and must be deployed after owner approval.
3. **Custom Supabase URL in guest signaling:** `establishDirectP2pGuest` currently uses `PortalSession.DEFAULT_SUPABASE_URL` (`pxevwfkhrlesfsllsoqm`).
4. **No physical cross-network / Android device testing:** All P2P/STUN/multiplexer tests ran on loopback in this Linux VM (`BLOCKED` / `NOT_RUN` for real-device Wi-Fi, mobile data, and Android ARM64 launchers).
5. **Dormant Go relay (`relay-server/`):** Preserved intact on disk (7/7 tests pass) but NOT deployed (strict `$0/mo` rule).

---

## 5. Manual Testing Still Required

- Deploy staged `supabase/functions/abyss-api/` (`v0.4.1`) after owner approval.
- Wire host-side `RealtimeSignalingClient` session-key handshake + test 2 real Minecraft `1.21.4` clients on: (a) same Wi-Fi, (b) different Wi-Fi networks, (c) broadband ↔ mobile hotspot, (d) Windows ↔ Android launcher.
- Verify 1 host + 4 concurrent guests under real Survival movement/chunk traffic and host kick of 1 guest without dropping the other 3.
