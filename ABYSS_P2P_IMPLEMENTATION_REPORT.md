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
