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
