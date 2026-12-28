# ABYSS ESSENTIALS — COMPLETE P2P INFRASTRUCTURE REPORTS (ALL 8 IN ONE)

**Branch:** `feat/direct-p2p-matte-ui-3d-cosmetics` (`af80594a90`)  
**Date:** `2026-12-28` (UTC)

## Table of Contents
1. [ABYSS_P2P_MASTER_AUDIT.md](#1-abyss-p2p-master-auditmd)
2. [ABYSS_INFRASTRUCTURE_STATUS.md](#2-abyss-infrastructure-statusmd)
3. [ABYSS_P2P_IMPLEMENTATION_REPORT.md](#3-abyss-p2p-implementation-reportmd)
4. [ABYSS_MULTIGUEST_TEST_REPORT.md](#4-abyss-multiguest-test-reportmd)
5. [ABYSS_SIGNALING_SECURITY_REPORT.md](#5-abyss-signaling-security-reportmd)
6. [ABYSS_NAT_COMPATIBILITY_REPORT.md](#6-abyss-nat-compatibility-reportmd)
7. [ABYSS_FREE_INFRASTRUCTURE_REPORT.md](#7-abyss-free-infrastructure-reportmd)
8. [ABYSS_MANUAL_ACTIONS_REQUIRED.md](#8-abyss-manual-actions-requiredmd)

---

## 1. ABYSS_P2P_MASTER_AUDIT.md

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

---

## 2. ABYSS_INFRASTRUCTURE_STATUS.md

# ABYSS INFRASTRUCTURE STATUS

**Date:** `2026-12-28` (UTC)  
**Secrets Exposure Check:** Zero credentials, keys, passwords, or tokens printed.

| # | Infrastructure Component | Status | Observed Evidence |
| :--- | :--- | :--- | :--- |
| 1 | Supabase project (`pxevwfkhrlesfsllsoqm`) connectivity | `IMPLEMENTED BUT NOT VERIFIED` (DB) / `COMPLETE AND VERIFIED` (Edge Function reachability) | `GET .../functions/v1/abyss-api/api/health` → `HTTP 200` (`{"ok":true,"service":"abyss-social-api","version":"0.4.0"}`). Direct DB/Dashboard inspection requires external owner access. |
| 2 | Supabase Realtime availability | `BLOCKED BY EXTERNAL ACCESS` | Cannot inspect project Realtime settings from this VM. |
| 3 | Realtime Broadcast private channel authorization (`abyss-p2p:<sessionId>`) | `BLOCKED BY EXTERNAL ACCESS` | Client sends `private: true` with JWT in `phx_join` TLS payload (`RealtimeSignalingClient.java:105-109`). Dashboard Broadcast policy must be verified manually. |
| 4 | Supabase authentication | `IMPLEMENTED BUT NOT VERIFIED` | Unauthenticated `POST /api/world-share/join` → `HTTP 401`; `GET /api/world-share/tickets` → `HTTP 401`. Authenticated E2E requires test account credentials. |
| 5 | RLS policies & room authorization | `IMPLEMENTED BUT NOT VERIFIED` | `world_session_events_select_host` (`20261227_phase33_world_hosting.sql:121`, `20261228_abyss_essentials_hosted_alignment.sql:259`) restricts SELECT strictly to `ws.host_uid = (select auth.uid())` and revokes direct `INSERT/UPDATE/DELETE` from `anon`/`authenticated`. |
| 6 | Deployed `abyss-api` health | `COMPLETE AND VERIFIED` | `GET /api/world-share/health` → `HTTP 200` (`p2pEnabled:true`, `maxFreePlayers:5`, `relayAvailable:false`, `mode:"p2p-stun-only"`). |
| 7 | `POST /api/world-share/join` | `IMPLEMENTED BUT NOT VERIFIED` | Live unauth returns `401`. Staged local `multiplayer.ts` adds atomic single-use `token_jti` swap, `ticketSig` (HMAC-SHA256), and host-only `p2p_ticket` event (**NOT deployed**). |
| 8 | `GET /api/world-share/tickets` + `POST /api/world-share/tickets/ack` | `IMPLEMENTED BUT NOT VERIFIED` (staged locally) | Implemented in `supabase/functions/abyss-api/multiplayer.ts` (`TS_SYNTAX_OK`), wired in `WorldHostingApi.java` & `WorldHostingHelper.java`. Awaiting approved Edge Function deploy. |
| 9 | Server-side ticket signing & atomic single-use `ticketJti` | `IMPLEMENTED BUT NOT VERIFIED` | Implemented in `multiplayer.ts:213-282` (`token_jti: "not.like.used:%"` atomic PATCH + HMAC-SHA256 `ticketSig`). Not yet live-tested on deployed `v0.4.1`. |
| 10 | STUN provider availability | `COMPLETE AND VERIFIED` | Live RFC 5389 UDP checks: `stun.l.google.com:19302` (`OK 32B`), `stun1.l.google.com:19302` (`OK 32B`), `stun.cloudflare.com:3478` (`OK 32B`). |
| 11 | HTTPS & domain configuration | `COMPLETE AND VERIFIED` (Supabase Edge) | `https://pxevwfkhrlesfsllsoqm.supabase.co/functions/v1/abyss-api` valid TLS; `PortalSession.supabaseBaseUrl()` now derives HTTPS origin dynamically for custom staging URLs. |
| 12 | Secret management (`ABYSS_P2P_TICKET_SECRET`) | `BLOCKED BY EXTERNAL ACCESS` | Code reads `Deno.env.get("ABYSS_P2P_TICKET_SECRET") || SECRET` (`index.ts:248`). Confirm dedicated secret is set in Supabase Edge Function secrets manually. |
| 13 | PC & Android endpoint consistency | `PARTIALLY IMPLEMENTED` | `PortalSession.java` defaults to Supabase Edge Function URL; `electron/session-handoff.cjs` still defaults to legacy `https://abyss-launcher.cloud.run`. |

---

## 3. ABYSS_P2P_IMPLEMENTATION_REPORT.md

# ABYSS P2P IMPLEMENTATION REPORT

**Date:** `2026-12-28` (UTC)  
**Branch:** `feat/direct-p2p-matte-ui-3d-cosmetics`  
**Build & Tests:** `./gradlew test build --no-daemon` → **`BUILD SUCCESSFUL in 15s` (`69/69` PASS, `0` fail, `0` skip)**  
**Newly Built Remapped JAR:** `mods/abyss-essentials/build/remapped/abyss-essentials-1.21.4-0.1.0.jar` (`404,020` B, `153` entries, `126` classes, SHA-256 `fb50031891bd377797dc1b6b0f95cf56f71c83847ffc9446c457df2679988e23`)

## 1. Newly Implemented & Fixed in This Run
1. **Host-side Direct P2P Signaling & Per-Ticket Handshake (`DirectP2PHostCoordinator.java` — NEW):**
   - Pure Java 21, zero Minecraft deps, bounded 4-worker pool matching `MAX_GUESTS = 4`.
   - Pairs incoming guest `ice_candidate` frames with host-authenticated single-use tickets from `/api/world-share/tickets`.
   - Handles **candidate-before-ticket** races via bounded short-lived buffering (8 guests max, 15s TTL) and triggers immediate off-cycle ticket refresh via `onUnknownGuestCandidate`.
   - Rejects unauthenticated/unknown guests, expired tickets, and handles `cancel` signals by immediately wiping pending key material.
   - Derives exact matching directional AES-256-GCM `SessionKeys` (`hNonce`/`gNonce`) via `PeerIdentityVerifier`, runs HMAC-SHA256 ICE connectivity probes, attaches guest to `HostP2PMultiplexer`, and zeroes all key/nonce copies in `finally`.
   - Fixed loopback candidate filtering so `allowLoopback=true` only advertises `127.0.0.1` (matching the loopback-bound test socket) rather than unlisten-bound `eth0` addresses.
2. **Host-Only Per-Ticket Backend Delivery (`supabase/functions/abyss-api/multiplayer.ts` — staged locally, NOT deployed):**
   - `POST /api/world-share/join` records short-lived `p2p_ticket` event in host-RLS-protected `world_session_events`.
   - Added `GET /api/world-share/tickets?sessionId=<uuid>` (host-only, unexpired, active guests only).
   - Added `POST /api/world-share/tickets/ack` to redact `sessionKeyB64` immediately after attach.
   - Added automatic `sessionKeyB64` redaction on `POST /api/world-share/kick` and `POST /api/world-share/stop`.
3. **Fabric Mod Wiring & Hardening:**
   - `PortalSession.java`: added `supabaseBaseUrl()` so custom staging Supabase origins replace the hardcoded default URL in both host and guest signaling.
   - `WorldHostingApi.java`: added `listHostTickets(sessionId)` and `ackHostTicket(sessionId, ticketJti)`.
   - `RealtimeSignalingClient.java`: retained `HttpClient` reference and invoked `client.shutdown()` on `close()` to stop selector thread leaks across reconnects.
   - `WorldHostingHelper.java`: added `startDirectP2pHostResponder` / `stopDirectP2pHostResponder` (auto-stopped in `cleanupAndRevokeActiveSession()`), switched guest signaling to `session.supabaseBaseUrl()`, wrapped `Base64.getDecoder().decode(...)` safely, guarded missing `port` field in candidate JSON.
   - `WorldHostingScreen.java`: auto-starts Direct P2P host listener when `createSession` returns no relay credentials.
4. **New Automated Regression Tests:**
   - `P2PNetworkingTest.hostCoordinatorCompletesCandidateBeforeTicketHandshakeAndRejectsStrangers()` — verifies candidate-before-ticket buffering, stranger rejection, cancel key wipe, HMAC probe handshake, ticket consumption callback, and end-to-end encrypted TCP echo.
   - `PortalAuthAndSessionTest` — verifies `PortalSession.supabaseBaseUrl()` for custom staging & legacy URLs.

## 2. Preserved & Verified Components
- `HostP2PMultiplexer.java` (`5` players max, async attach, isolated slots & kicks)
- `MinecraftTcpBridge.java` (`1100 B` chunks, half-close, clean teardown)
- `UdpReliableStreamTransport.java` (AES-256-GCM, H2G/G2H distinct keys, 32-slot window, 64-slot backpressure queue, post-decrypt 64-bit replay bitmap)
- `P2PConnectionManager.java` (15-state FSM, exact failure string `"Direct connection unavailable. No free relay fallback is configured."`)
- `relay-server/` (dormant fallback preserved intact; `7/7` Go `-race` PASS)
- `electron/session-handoff.cjs` (`4/4` PASS)

## 3. Still Pending / External Approval Required
- Deploy staged `supabase/functions/abyss-api/` (`v0.4.1` changes) after owner approval.
- Sync `public/assets/mods/abyss-essentials-1.21.4-0.1.0.jar` after release approval.
- Run real-device cross-network Wi-Fi, CGNAT, and Android tests (unavailable in headless VM).

---

## 4. ABYSS_MULTIGUEST_TEST_REPORT.md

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

---

## 5. ABYSS_SIGNALING_SECURITY_REPORT.md

# ABYSS SIGNALING SECURITY REPORT

**Date:** `2026-12-28` (UTC)  
**Overall Local Security Status:** **`PASS`** (hosted Supabase Dashboard Broadcast RLS remains `BLOCKED BY EXTERNAL ACCESS`)

## 1. Security Controls Verified in Code & Scans
| # | Control | Status | Evidence |
| :--- | :--- | :--- | :--- |
| 1 | Server-side signed session tickets (`HMAC-SHA256`, `ticketSig`) | `IMPLEMENTED BUT NOT VERIFIED` (staged) | `supabase/functions/abyss-api/multiplayer.ts:257-266` (`ticketPayload = v1|sid|jti|host|guest|exp`). Secret read from `ABYSS_P2P_TICKET_SECRET` env fallback (`index.ts:248`). |
| 2 | Short ticket expiry (`5 min`) & unique `ticketJti` | `IMPLEMENTED BUT NOT VERIFIED` | `multiplayer.ts:218,256`. |
| 3 | Atomic single-use `token_jti` redemption | `IMPLEMENTED BUT NOT VERIFIED` | `multiplayer.ts:223-239` swaps `token_jti -> "used:<ticketJti>"` with `not.like.used:%` guard; replays return `409`. |
| 4 | Per-ticket `sessionKeyB64` never broadcast on Realtime | `COMPLETE AND VERIFIED` (code) | Delivered to host exclusively over authenticated HTTPS `GET /api/world-share/tickets` (`host_uid === me.id` + `world_session_events_select_host` RLS); immediately redacted on `POST /tickets/ack`, `/kick`, and `/stop`. |
| 5 | Plaintext `ABYSS_CHK:<tokenTag>` removed | `COMPLETE AND VERIFIED` | `rg` scan shows **0** runtime hits (only negative test at `P2PNetworkingTest.java:274`). |
| 6 | HMAC-SHA256 ICE probes + canonical Base64URL + ±30s skew + replay cache | `COMPLETE AND VERIFIED` | `IceSessionManager.java:320-360` + `authenticatedIceProbeAcceptsValidHmacRejectsForgedExpiredReplayedAndPlaintext` (`PASS`). |
| 7 | Per-direction AES-256-GCM transport keys + post-decrypt 64-bit replay window | `COMPLETE AND VERIFIED` | `PeerIdentityVerifier.java` + `UdpReliableStreamTransport.java:220-236` (replay window updated **after** GCM auth succeeds). |
| 8 | Signaling event allowlist (`offer`, `answer`, `ice_candidate`, `cancel`, `state`) + `8192 B` cap | `COMPLETE AND VERIFIED` | `RealtimeSignalingClient.java:31-34,148-198` + `realtimeSignalingValidatesEventsCandidatesAndRejectsGameplayPayloads` (`PASS`). |
| 9 | Host rejects unauthenticated strangers & wipes keys on `cancel` / `close` | `COMPLETE AND VERIFIED` | `DirectP2PHostCoordinator.java` + `hostCoordinatorCompletesCandidateBeforeTicketHandshakeAndRejectsStrangers` (`PASS`). |
| 10 | Zero private secrets in client code | `COMPLETE AND VERIFIED` | `rg` across `mods/abyss-essentials/src/main/`, `electron/`, `src/`, `integrations/` → **CLEAN**. Only public `sb_publishable_*` key present in client. |
| 11 | Invite rate limit (`10/min`), friendship & block enforcement | `COMPLETE AND VERIFIED` (code) | `multiplayer.ts:171-176,250`. |
| 12 | No gameplay TCP packets over Supabase / Edge Functions | `COMPLETE AND VERIFIED` | All gameplay runs over `UdpReliableStreamTransport` (or optional dormant Go relay). |
| 13 | Hosted Realtime private channel policy | `BLOCKED BY EXTERNAL ACCESS` | Must be verified manually in Supabase Dashboard (`private: true` Broadcast authorization). |

---

## 6. ABYSS_NAT_COMPATIBILITY_REPORT.md

# ABYSS NAT COMPATIBILITY REPORT

**Date:** `2026-12-28` (UTC)  
**Target Mode:** Direct P2P + Free STUN First (no paid TURN / relay)

## 1. Live STUN Reachability (Verified from VM)
| STUN Server | Protocol | Result |
| :--- | :--- | :--- |
| `stun.l.google.com:19302` | UDP RFC 5389 Binding Request | **PASS** (`32 B` response) |
| `stun1.l.google.com:19302` | UDP RFC 5389 Binding Request | **PASS** (`32 B` response) |
| `stun.cloudflare.com:3478` | UDP RFC 5389 Binding Request | **PASS** (`32 B` response) |

## 2. Honest NAT Traversal Expectations & Failure Handling
- **Full-Cone / Restricted / Port-Restricted NATs (most home Wi-Fi ↔ home Wi-Fi):** Expected high direct-connect success rate via simultaneous UDP hole punching + HMAC-SHA256 ICE probes (requires real-network confirmation).
- **Symmetric NAT / Carrier-Grade NAT (common on Jio / Airtel / Vi 4G/5G mobile data):** STUN alone **cannot** guarantee direct connectivity when both peers have symmetric NATs. `IceSessionManager.detectSymmetricNat(...)` flags differing mapped ports across independent STUN servers.
- **Honest Failure Behavior (Zero Fake Connections):** When direct ICE probes fail and no free relay is configured, `P2PConnectionManager` returns `Mode.FAILED` with exact message:
  > `"Direct connection unavailable. No free relay fallback is configured."`

## 3. Physical Network Test Matrix (`PENDING`)
| Scenario | Status |
| :--- | :--- |
| Wi-Fi → Wi-Fi (same LAN) | `PENDING` |
| Wi-Fi → Wi-Fi (different ISPs) | `PENDING` |
| Wi-Fi → mobile data (Jio / Airtel / Vi CGNAT) | `PENDING` |
| Different mobile networks (CGNAT ↔ CGNAT) | `PENDING` |
| PC ↔ Android launcher (ARM64) | `PENDING` |
| Android ↔ Android launcher | `PENDING` |

---

## 7. ABYSS_FREE_INFRASTRUCTURE_REPORT.md

# ABYSS FREE INFRASTRUCTURE REPORT

**Date:** `2026-12-28` (UTC)  
**Billing / Paid Services Introduced:** **NONE (`$0/mo` strict free-tier compliance)**

## 1. Zero-Cost Dependency Audit
| Layer | Provider / Mechanism | Paid Required? | Role | Notes / Free-Tier Limits |
| :--- | :--- | :--- | :--- | :--- |
| Accounts, Friends, Membership, Tickets | Existing Supabase Free project (`pxevwfkhrlesfsllsoqm`) + `abyss-api` Edge Function | **No** | Auth, RLS metadata, single-use P2P tickets | Subject to Supabase Free tier quotas (do not store gameplay traffic or ephemeral signaling in DB). |
| Ephemeral Signaling | Supabase Realtime Broadcast (`abyss-p2p:<sessionId>`, `private: true`) | **No** | Offer, answer, ICE candidates, cancel, state | No DB tables created for signaling; max `8192 B` per frame. Subject to Supabase Free concurrent connection / message limits. |
| Public Address Discovery | `stun.l.google.com:19302`, `stun1.l.google.com:19302`, `stun.cloudflare.com:3478` | **No** | RFC 5389 UDP STUN binding | All 3 verified live (`OK 32B`). Public STUN services carry no SLA — multiple providers configured for resilience. |
| Gameplay Transport | Direct UDP AES-256-GCM (`UdpReliableStreamTransport` + `MinecraftTcpBridge`) | **No** | Actual Minecraft TCP stream bytes | Peer-to-peer (`1` host + up to `4` guests = `5` max). Host upload bandwidth handles guest traffic. |
| Optional Fallback Relay | `relay-server/` (Go TCP/TLS relay) | **Dormant / NOT deployed** | Optional future fallback | Preserved intact (`7/7` Go `-race` PASS); NOT deployed to stay strictly `$0/mo`. |

## 2. Explicit Non-Usage Confirmation
- Paid VPS: **NOT used / NOT required**
- Paid TURN server: **NOT used / NOT required**
- Paid TCP relay: **NOT used / NOT deployed**
- Paid database / Cloud SQL: **NOT used / NOT created**
- Automatic billing enabled: **No**
- Gameplay traffic routed through Supabase: **No**

> **Honest Free-Tier Limitation:** Direct P2P without a paid TURN/relay server cannot guarantee 100% connectivity across double Symmetric NAT / strict CGNAT pairs. When direct hole-punching fails, the client honestly displays `"Direct connection unavailable. No free relay fallback is configured."`.

---

## 8. ABYSS_MANUAL_ACTIONS_REQUIRED.md

# ABYSS MANUAL ACTIONS REQUIRED

**Date:** `2026-12-28` (UTC)  
These items cannot be completed automatically from this headless VM without explicit owner approval, external dashboard access, or physical devices.

## 1. Supabase Dashboard & Edge Function Deployment (Approval Required)
1. **Verify `ABYSS_P2P_TICKET_SECRET`:** In Supabase Dashboard → Edge Functions → Secrets (`pxevwfkhrlesfsllsoqm`), confirm a dedicated 32+ byte random `ABYSS_P2P_TICKET_SECRET` is configured (do not reuse or print `service_role` keys).
2. **Verify Realtime Broadcast Private Channel Policy:** Confirm Realtime is enabled and private channel authorization allows only authenticated session participants to subscribe/broadcast on `abyss-p2p:<sessionId>`.
3. **Approve & Deploy Staged `supabase/functions/abyss-api/` (`v0.4.1`):** Currently live is `v0.4.0`. Deploying the local edits enables:
   - Atomic single-use `token_jti` redemption + HMAC-SHA256 `ticketSig` on `POST /api/world-share/join`
   - Host-only `GET /api/world-share/tickets` and `POST /api/world-share/tickets/ack`
   - Automatic `sessionKeyB64` redaction on `kick` and `stop`
4. **Optionally bump `version` string** in `supabase/functions/abyss-api/index.ts` (`0.4.0` → `0.4.1`) during approved deploy.

## 2. Release & Repository Alignment
1. **Sync bundled JAR:** When ready to ship, copy `mods/abyss-essentials/build/remapped/abyss-essentials-1.21.4-0.1.0.jar` (`404,020` B, SHA-256 `fb50031891bd377797dc1b6b0f95cf56f71c83847ffc9446c457df2679988e23`) to `public/assets/mods/abyss-essentials-1.21.4-0.1.0.jar` (and update `release/` if used).
2. **Align legacy URL default in `electron/session-handoff.cjs`:** Update `DEFAULT_PORTAL_URL` (and its unit test) from `https://abyss-launcher.cloud.run` to `https://pxevwfkhrlesfsllsoqm.supabase.co/functions/v1/abyss-api` if the legacy Cloud Run domain is retired.
3. **Clone & verify sibling repos** (`AbyssLauncher-PC`, `AbyssLauncher`, `AbyssBackend`, `AbyssDesktop-Tauri`, `AbyssMobile-Compose`) to run Android/Tauri builds and confirm `AbyssSessionHandoff.kt` integration.
4. **Update `integrations/millida-launcher/abyssWorldShareClient.ts`** if Tauri/Web clients should use Supabase Realtime Broadcast + `/api/world-share/tickets` directly.
5. **Commit/push decision:** Review all local uncommitted edits on `feat/direct-p2p-matte-ui-3d-cosmetics` before committing or merging with `main`.

## 3. Physical Cross-Network & Device Testing (`PENDING`)
1. Test real Minecraft `1.21.4` startup & login (`AbyssLoginScreen` + `WorldHostingScreen`) on Windows PC and Android Java launcher (ARM64).
2. Execute cross-network matrix:
   - PC ↔ PC (same Wi-Fi)
   - PC ↔ PC (different Wi-Fi ISPs)
   - Wi-Fi ↔ mobile hotspot (Jio / Airtel / Vi CGNAT)
   - PC ↔ Android and Android ↔ Android
   - 1 host + 4 concurrent guests + single-guest kick + host shutdown cleanup
3. Record real `ConnectionDiagnostics.Snapshot` metrics (`connectTimeMs`, `rttMedianMs`, `rttP95Ms`, `retransmits`, `bytesSent`, `bytesReceived`).

---
