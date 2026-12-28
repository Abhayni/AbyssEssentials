# Abyss Essentials — Signaling & Security Report

**Date:** `2026-12-28` (UTC)  
**Scope:** [`IceSessionManager.java`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/p2p/IceSessionManager.java), [`PeerIdentityVerifier.java`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/p2p/PeerIdentityVerifier.java), [`RealtimeSignalingClient.java`](file:///home/antigravity/Abhayni/AbyssEssentials/mods/abyss-essentials/src/main/java/com/abysslauncher/essentials/p2p/RealtimeSignalingClient.java), [`supabase/functions/abyss-api/multiplayer.ts`](file:///home/antigravity/Abhayni/AbyssEssentials/supabase/functions/abyss-api/multiplayer.ts)

---

## 1. Secure HMAC-SHA256 ICE Probes

- **Removed:** Plaintext static `ABYSS_CHK:<tokenTag>` / `ABYSS_ACK:<tokenTag>` wire format and the static-tag `checkConnectivity(..., String tokenTag, ...)` overload.
- **Implemented:** `v1|<CHK|ACK>|<tsMs>|<nonceB64>|<hmacB64>`
  - **Key Derivation:** `deriveProbeKey(sessionKey, sessionId, ticketJti)` via HMAC-SHA256. Zero hardcoded reusable secrets in the mod or launchers. Key material is zeroed (`Arrays.fill(probeKey, (byte) 0)`) in `finally`.
  - **Freshness:** `±30,000 ms` timestamp skew window (`MAX_PROBE_SKEW_MS`).
  - **Nonce & Replay Prevention:** 16-byte CSPRNG nonce per probe frame; bounded synchronized LRU replay cache (`512` entries). Nonce is recorded **only after** signature and freshness pass.
  - **Constant-Time Verification:** `MessageDigest.isEqual(expectedMac, gotMac)`.
  - **Canonical Base64URL Enforcement:** Rejects non-canonical trailing padding-bit mutations (`canonNonce.equals(nonceB64) && canonMac.equals(macB64)`).
  - **Verified Unit Tests (`P2PNetworkingTest`):**
    - Fresh valid HMAC-SHA256 probe accepted — **PASS**
    - Replayed identical probe rejected — **PASS**
    - Wrong-key forged MAC rejected — **PASS**
    - Trailing-char / tampered Base64URL MAC rejected — **PASS**
    - Expired (`-45s`) and future (`+45s`) timestamp probes rejected — **PASS**
    - Legacy plaintext `ABYSS_CHK:deadbeef` probe rejected — **PASS**
    - Live loopback UDP: wrong session key fails, matching key succeeds — **PASS**

---

## 2. Supabase Realtime Broadcast Signaling (Zero New DB Tables)

- **Class:** `RealtimeSignalingClient.java` (pure JDK 21 `java.net.http.WebSocket`, zero external deps).
- **Channel:** Private broadcast channel `realtime:abyss-p2p:<sessionId>` (`"private": true`).
- **Auth Transport:** WSS only (`http://` rejected). User JWT is sent inside the TLS `phx_join` JSON payload (`access_token`), **never** in query strings or logs. Only the public publishable key (`sb_publishable_...`) appears in the WSS query string.
- **Allowed Events:** `offer`, `answer`, `ice_candidate`, `cancel`, `state`. Any other event (e.g., `mc_packet`, gameplay data) is rejected on both build and parse.
- **Bounded & Sanitized:** `MAX_SIGNAL_BYTES = 8192`; incoming `ice_candidate` arrays pass through `IceSessionManager.sanitizeCandidates(...)` (strips wildcards `0.0.0.0`/`::`, bad ports, expired entries, control chars, caps at `16`); self-echoed frames dropped.
- **Unit Test:** `realtimeSignalingValidatesEventsCandidatesAndRejectsGameplayPayloads()` — **PASS**.

---

## 3. Signed Session Tickets & Atomic Replay Prevention (Staged Locally)

In `supabase/functions/abyss-api/{index.ts,multiplayer.ts}` (**staged locally; NOT yet redeployed over live `v0.4.0`**):

- **Server-Side Signing Secret:** `ABYSS_P2P_TICKET_SECRET` env var (falling back to server-side `SECRET` inside Edge Function only). **Never** returned to clients. Fails closed (`HTTP 503`) if missing.
- **Ticket Format:** `ticketAlg: "HS256"`, `ticketJti` (fresh 32-hex CSPRNG per join), `ticketSig` = Base64URL-no-pad HMAC-SHA256 over `v1|<sessionId>|<ticketJti>|<hostUid>|<guestUid>|<expiresAt>` (`5 min` TTL).
- **Atomic Single-Use Redemption (Zero DB Migration):** For invite-based `POST /api/world-share/join`:
  - Conditional `PATCH world_invitations` requiring `status IN ('pending','accepted')`, `token_jti NOT LIKE 'used:%'`, and `expires_at > now()`, atomically setting `token_jti = 'used:' + ticketJti` and `status = 'accepted'`.
  - Works safely even if the player previously called `/respond` (`accept`).
  - Concurrent/replayed join requests return **`HTTP 409 Conflict`** (`"Invite ticket already consumed (replay rejected)."`).
- **Authorization & Abuse Controls:** Verifies friendship, block list, `joins_paused`, `maxPlayers <= 5`, and invite rate limit (`10/min` via `world_session_events`).
- **Live DB Status:** All `14/14` tables on `pxevwfkhrlesfsllsoqm` have RLS enabled with `0` security advisor lints (per previous verification). No schema changes were made.

---

## 4. Remaining Security Notes

1. **Staged Edge Function deployment:** Redeploy `abyss-api` (`v0.4.1`) after owner approval so live `pxevwfkhrlesfsllsoqm` enforces `ticketSig` + atomic `token_jti` replay prevention (live is currently `v0.4.0`).
2. **Host-side verification of `ticketSig` & per-guest `sessionKeyB64`:** Because only the backend holds the HMAC signing secret, the host should trust guest tickets via an authenticated backend/private-channel notification from `abyss-api` rather than sharing the signing key with clients.
3. **Secret Scan:** `SECRET_SCAN=CLEAN` across `mods/`, `electron/`, `supabase/functions/`, `src/`, `integrations/` (only the public client-safe `sb_publishable_...` key is bundled).
