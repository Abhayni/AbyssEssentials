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
