# Abyss Essentials — P2P Network Security Audit

**Date:** `2026-12-28` (UTC)  
**Scope:** `p2p/`, `auth/`, `supabase/functions/abyss-api/` (`v0.3.0`), `integrations/launcher-handoff/`

---

## 1. Security Controls Verified in Existing Code

| Control | Implementation | Status |
| --- | --- | --- |
| **Account authentication** | Supabase Auth GoTrue JWT verified server-side via `GET /auth/v1/user` inside `abyss-api/index.ts`. | **PASS** |
| **No client-trusted identity** | `host_uid`, `recipient_uid`, `from_uid`, `guest_uid` derived solely from verified JWT (`me.id`), never from request body. | **PASS** |
| **Friendship & block enforcement** | `isFriend()` + `isBlocked()` (`user_blocks`) enforced on world invites, joins, and party invites in `multiplayer.ts`. | **PASS** |
| **Invitation expiry & revocation** | 30-min world invite TTL (`expires_at`), host-only revoke, auto-revoke on stop; duplicate pending invites suppressed. | **PASS** |
| **End-to-end peer encryption** | `UdpReliableStreamTransport` uses `AES-256-GCM` with distinct directional keys (`h2g`/`g2h`), 96-bit monotonic nonces, and 64-slot anti-replay window. | **PASS** |
| **Mutual peer auth & anti-replay** | `PeerIdentityVerifier` uses constant-time `MessageDigest.isEqual` HMAC-SHA256 proof binding `(sessionId, ticketJti, uid, role, nonces)` + 512-entry nonce cache. | **PASS** |
| **Candidate validation** | `IceSessionManager.sanitizeCandidates` caps at `16`, expires after `60s`, rejects wildcards/invalid ports/non-IP chars. | **PASS** |
| **Token & password hygiene** | `session.json` written atomically with `0600` POSIX perms; zero passwords saved/logged; zero `service_role` keys in client JAR or launchers. | **PASS** |
| **Database RLS** | `14/14` tables RLS-enabled on `pxevwfkhrlesfsllsoqm`, `0` security advisor lints. | **PASS** |

## 2. Open Security Gaps To Fix Before Live P2P Release

| Severity | Finding | Required Fix |
| --- | --- | --- |
| **HIGH** | **No server-issued ephemeral `sessionKey` / single-use `ticketJti` consumption in `POST /api/world-share/join` (`abyss-api` v0.3.0).** Currently `join` authorizes metadata only and returns `relay: null` without issuing a P2P handshake ticket. | Issue a CSPRNG 256-bit ephemeral `sessionKey` + mark `world_invitations.status='accepted'` / single-use `ticket_jti` redemption atomically via backend before peers connect. |
| **MEDIUM** | **Unauthenticated ICE connectivity probe (`ABYSS_CHK:<tokenTag>`)** in `IceSessionManager.checkConnectivity`. | Authenticate probe payloads with HMAC-SHA256 under the session key so third-party packets cannot spoof connectivity confirmation. |
| **MEDIUM** | **Signaling authorization:** Supabase Realtime Broadcast channels must restrict join/publish to authenticated host + invited guest(s) (private channels with RLS policies on `realtime.messages`). | Enable private Broadcast channels or authenticate signaling via `abyss-api` before shipping live ICE exchange. |
| **MEDIUM** | **No rate limit on `POST /api/world-share/invite` / `join` in Edge Function `abyss-api` v0.3.0.** | Add per-user sliding window / cooldown check using `world_session_events` (e.g., max 10 invites / min) to prevent spam & free-tier quota exhaustion. |
| **LOW** | **Home IP privacy:** Direct P2P inherently reveals peers' public IP addresses to each other. | Keep hosting **strictly friends-only / invite-only** and show a concise one-line privacy notice before clicking Host World or Join. |
| **LOW** | **Token refresh missing:** Expired Supabase JWTs currently require re-login (`401`). | Add refresh-token handling inside `PortalSession` / launcher handoff when needed. |
