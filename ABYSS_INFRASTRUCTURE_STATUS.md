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
