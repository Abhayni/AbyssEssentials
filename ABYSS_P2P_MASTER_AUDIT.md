# ABYSS P2P MASTER AUDIT

**Branch:** `feat/direct-p2p-matte-ui-3d-cosmetics` (base commit `af80594a90`)  
**Date:** `2026-12-28` (UTC)  
**Target:** Minecraft Fabric `1.21.4` · Java `21` · `1` host + up to `4` guests (`5` max) · `$0/mo` Direct P2P + STUN  
**Production Deploy / Git Commit / Push:** **NOT performed** (strict safety rules respected).

## 1. Required Master Status Table

| Component | Previous Status | Final Status | Evidence |
| :--- | :--- | :--- | :--- |
| **Supabase** | IMPLEMENTED BUT NOT VERIFIED | IMPLEMENTED BUT NOT VERIFIED | Live `GET /api/health` (`HTTP 200`, `v0.4.0`), `POST /api/world-share/join` unauth (`401`), RLS verified statically in `20261227_phase33_world_hosting.sql` & `20261228_abyss_essentials_hosted_alignment.sql` (`world_session_events_select_host`). Dashboard/service-role DB queries **BLOCKED BY EXTERNAL ACCESS**. |
| **Realtime** | PARTIALLY IMPLEMENTED | IMPLEMENTED BUT NOT VERIFIED | Client `RealtimeSignalingClient.java` (WSS `abyss-p2p:<sessionId>`, `ALLOWED_EVENTS`, `8192 B` cap) now shuts down `HttpClient` cleanly on `close()`. New `DirectP2PHostCoordinator.java` wired into `WorldHostingHelper` & `WorldHostingScreen`. Live Realtime Broadcast toggle & private channel RLS in Supabase Dashboard **BLOCKED BY EXTERNAL ACCESS**. |
| **API** | PARTIALLY IMPLEMENTED | IMPLEMENTED BUT NOT VERIFIED | Live `abyss-api` `v0.4.0` responds `200` on `/api/health` and `/api/world-share/health` (`p2pEnabled:true`, `maxFreePlayers:5`, `relayAvailable:false`). Staged local edits in `supabase/functions/abyss-api/multiplayer.ts` add host-only `GET /api/world-share/tickets`, `POST /api/world-share/tickets/ack`, and key redaction on `kick`/`stop` (`TS_SYNTAX_OK`, **NOT deployed** pending owner approval). |
| **STUN** | IMPLEMENTED BUT NOT VERIFIED | COMPLETE AND VERIFIED | All 3 configured free STUN servers responded live to RFC 5389 UDP Binding Requests: `stun.l.google.com:19302` (`OK 32B`), `stun1.l.google.com:19302` (`OK 32B`), `stun.cloudflare.com:3478` (`OK 32B`). |
| **P2P Manager** | IMPLEMENTED BUT NOT VERIFIED | COMPLETE AND VERIFIED | `P2PConnectionManager.java` 15-state FSM, failure classification, exact free-only failure string verified by `P2PNetworkingTest` (`12/12` PASS). Host-side `DirectP2PHostCoordinator.java` implemented & verified on loopback (incl. candidate-before-ticket race & stranger rejection). |
| **Multiplexer** | IMPLEMENTED BUT NOT VERIFIED | COMPLETE AND VERIFIED | `HostP2PMultiplexer.java` (`MAX_TOTAL_PLAYERS=5`, `MAX_GUESTS=4`, isolated UDP/keys/bridge per guest, async non-blocking attach, single-guest kick). Verified in `hostMultiplexerSupportsFiveTotalPlayersRejectsSixthAndKicksIndividually` + `hostCoordinatorCompletesCandidateBeforeTicketHandshakeAndRejectsStrangers`. |
| **TCP Bridge** | IMPLEMENTED BUT NOT VERIFIED | COMPLETE AND VERIFIED | `MinecraftTcpBridge.java` (`1100 B` chunks) + `UdpReliableStreamTransport.java` (AES-256-GCM, distinct H2G/G2H keys, 32-slot window, 64-slot inbound queue backpressure, 64-bit post-decrypt anti-replay). Verified via exact `128 KiB` stream test (`PASS`) and host-coordinator echo test (`PASS`). |
| **ICE** | PARTIALLY IMPLEMENTED | COMPLETE AND VERIFIED | `IceSessionManager.java` HMAC-SHA256 probes, canonical Base64URL check, ±30s skew, replay cache, STUN `XOR-MAPPED-ADDRESS`. Fixed loopback-only candidate filtering in `DirectP2PHostCoordinator` when `allowLoopback=true`. |
| **Security** | PARTIALLY IMPLEMENTED | COMPLETE AND VERIFIED (local) / BLOCKED BY EXTERNAL ACCESS (hosted) | Zero plaintext `ABYSS_CHK:` in runtime code (negative test only at `P2PNetworkingTest.java:274`). Zero `service_role`/`sb_secret_`/signing keys in client code. Per-ticket `sessionKeyB64` never broadcast on Realtime; redacted on ack/kick/stop. |
| **PC** | PARTIALLY IMPLEMENTED | IMPLEMENTED BUT NOT VERIFIED | `electron/session-handoff.test.mjs` **`4/4` PASS** (`0600`, base-path URL, rejections). Note: `electron/session-handoff.cjs:5` still defaults to legacy `https://abyss-launcher.cloud.run` (while `PortalSession.java` defaults to `https://pxevwfkhrlesfsllsoqm.supabase.co/functions/v1/abyss-api`). Sibling repos `AbyssLauncher-PC` & `AbyssDesktop-Tauri` not cloned in VM. |
| **Android** | IMPLEMENTED BUT NOT VERIFIED | IMPLEMENTED BUT NOT VERIFIED | Fabric mod passes static Android audit (`0` `java.awt`/`javax.swing` hits, `1150 B` MTU-safe UDP datagrams). `integrations/launcher-handoff/AbyssSessionHandoff.kt` inspected (`0600` perms, HTTPS-only, matches `PortalSession`). Physical Android device & `AbyssLauncher`/`AbyssMobile-Compose` builds **BLOCKED BY EXTERNAL ACCESS**. |
| **Fabric** | IMPLEMENTED BUT NOT VERIFIED | COMPLETE AND VERIFIED (build/tests) / BLOCKED BY EXTERNAL ACCESS (live MC window) | `./gradlew test build --no-daemon` **`BUILD SUCCESSFUL in 15s`**, **`69/69` JUnit PASS** (`0` fail, `0` skip). Remapped JAR `404,020` B, `153` entries, `126` classes, `0` dups, `testzip()=None`, SHA-256 `fb50031891bd377797dc1b6b0f95cf56f71c83847ffc9446c457df2679988e23`. |
| **Multiplayer tests** | PARTIALLY IMPLEMENTED | COMPLETE AND VERIFIED (loopback) / BLOCKED BY EXTERNAL ACCESS (cross-network) | Loopback: Go `7/7` (`-race`), Node `9/9`, Electron `4/4`, Java `69/69` (`P2PNetworkingTest` `12/12`). Real Wi-Fi/CGNAT/Android-PC tests **PENDING** (no physical devices/networks in VM). |

## 2. Ecosystem Repository Availability
| Repository | Local Clone? | Latest GitHub Push (Metadata Only) |
| :--- | :--- | :--- |
| `Abhayni/AbyssEssentials` | Yes (`feat/direct-p2p-matte-ui-3d-cosmetics`) | `2026-12-28T10:49:34Z` |
| `Abhayni/AbyssLauncher-PC` | No (`BLOCKED BY EXTERNAL ACCESS` / not cloned) | `2026-12-26T02:04:39Z` |
| `Abhayni/AbyssLauncher` | No (not cloned; integration snippet in `integrations/launcher-handoff/`) | `2026-12-26T01:41:05Z` |
| `Abhayni/AbyssBackend` | No (not cloned) | `2026-12-25T06:49:24Z` |
| `Abhayni/AbyssDesktop-Tauri` | No (not cloned) | `2026-12-25T06:49:23Z` |
| `Abhayni/AbyssMobile-Compose` | No (not cloned) | `2026-12-25T06:49:28Z` |

## 3. Exact Client Consistency Gaps Found
1. `electron/session-handoff.cjs:5` uses `DEFAULT_PORTAL_URL = 'https://abyss-launcher.cloud.run'` while `PortalSession.java:23` uses `https://pxevwfkhrlesfsllsoqm.supabase.co/functions/v1/abyss-api`.
2. `integrations/millida-launcher/abyssWorldShareClient.ts:108-115` still points signaling helpers at `/api/world-share/signal*` (`backend-world-share/`) rather than Supabase Realtime Broadcast + `/api/world-share/tickets`.
3. `public/assets/mods/abyss-essentials-1.21.4-0.1.0.jar` (`389,660` B, SHA-256 `9c96a131...`) predates this turn's newly built remapped JAR (`404,020` B, SHA-256 `fb500318...`) — sync at release time after Edge Function `v0.4.1` deployment approval.
