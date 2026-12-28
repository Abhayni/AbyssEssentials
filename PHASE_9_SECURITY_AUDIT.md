# PHASE 9 — SECURITY AUDIT

**Scope:** Go TCP Relay (`relay-server/`), Node Backend (`backend-world-share/`), Supabase Migration & RLS (`supabase/`), Java Client (`mods/abyss-essentials/`).

---

## 1. Threat Model & Mitigations Matrix

| Threat | Mitigation Implemented | Verified By |
| :--- | :--- | :--- |
| Unauthorized host / guest registration | Short-lived HMAC-SHA256 tokens (`MaxTokenLifetime=10m`), role claim check (`host` vs `guest`), `sessionId` binding | Go `TestRelayRejectsExpiredInvalidReplayedAndWrongRoleTokens` (`IMPLEMENTED_AND_TESTED`) |
| Token replay | Single-use `jti` map (`TokenVerifier.used`, bounded at `50,000` entries, fail-closed `ErrTokenReplayStoreFull`) | Go `TestRelayRejectsExpiredInvalidReplayedAndWrongRoleTokens`, `TestRelayRateLimitingAndJTIBound` (`IMPLEMENTED_AND_TESTED`) |
| Open proxy / arbitrary destination injection | Strict JSON allow-list (`DisallowUnknownFields` in Go, `ALLOWED_FIELDS` in Java); relay pairs only registered `sessionId`s | Go `TestControlProtocolSecurityRejections`, Java `RelayControlProtocolTest` (`IMPLEMENTED_AND_TESTED`) |
| Oversized control frames / DoS | `4096`-byte max JSON control line, `32768`-byte max binary mux frame, `64 KB` HTTP body limit | Go `TestControlProtocolSecurityRejections/oversized`, Java `RelayControlProtocolTest` (`IMPLEMENTED_AND_TESTED`) |
| Goroutine / connection flood | `MaxHandshakes` semaphore held through handshake, `MaxGlobalConns` cap, per-IP sliding-window `ConnRateLimiter` | Go `TestRelayRateLimitingAndJTIBound` (`IMPLEMENTED_AND_TESTED`) |
| Cross-session data leakage | Isolated `hostSession` maps and guest stream queues per `sessionId` | Go `TestControlProtocolEndToEndAndIsolation` (`IMPLEMENTED_AND_TESTED`) |
| Invite secret disclosure / replay | `inviteSecret` returned once, stored as SHA-256 hex digest only; `joinTicket` single-use, 2m TTL, hashed | Node `world_share_phase9.test.mjs`, SQL `phase9_world_share_rls_tests.sql` (local Node `IMPLEMENTED_AND_TESTED`; SQL `BLOCKED` on live DB) |
| Host home IP exposure | Backend returns public relay hostname/port only; never returns host private/home IP | Node `world_share_phase9.test.mjs` (`IMPLEMENTED_AND_TESTED`) |
| Blocked / unauthorized user bypass | Friend + block + party checks enforced server-side in `/invite`, `/invite-party`, `/join-auth`, `/join`, and `consume_join_authorization_atomic` | Node `world_share_phase9.test.mjs` (`IMPLEMENTED_AND_TESTED`) |
| Capacity bypass | Enforced in backend API, Go relay (`hs.maxGuests`), and atomic SQL RPC (`FOR UPDATE`) | Go `TestRelayEnforcesMaxGuestsAndHostDisconnectCleanup`, Node `world_share_phase9.test.mjs` (`IMPLEMENTED_AND_TESTED`) |
| Secret leakage in logs | `StructuredLogger` automatically redacts any key containing `token`, `secret`, `password`, `auth`, `invite`, `ticket`, `cookie` | Go `TestRelayRateLimitingAndJTIBound`, `TestControlProtocolEndToEndAndIsolation` (`IMPLEMENTED_AND_TESTED`) |
| Admin endpoint exposure | Separate `RELAY_ADMIN_ADDR` listener + constant-time `Authorization: Bearer <RELAY_ADMIN_SECRET>` check | Go `TestRelayAdminKickSingleGuestAndSeparateAdminListener` (`IMPLEMENTED_AND_TESTED`) |
| Public Wi-Fi LAN neighbor join | `WorldHostingHelper` blocks non-loopback joins when `relayOnlyMode == true` | Code audit (`IMPLEMENTED_NOT_FULLY_VERIFIED` — requires live MC client test) |
| Direct client DB writes / RLS bypass | All direct writes revoked from `anon`/`authenticated`; `SECURITY DEFINER` RPCs lock `search_path = public, pg_temp` and allow `service_role` only | SQL authored (`BLOCKED` awaiting staging Postgres execution) |

---

## 2. Remaining Production Security Requirements

1. **TLS Certificates:** Production `abyss-relay` MUST mount valid TLS certs (`RELAY_TLS_CERT` / `RELAY_TLS_KEY`); `--dev-insecure-loopback` must never be enabled in production.
2. **Auth Middleware Wiring:** `backend-world-share/server.mjs` intentionally fails closed (`resolveUser: async () => null`). Must be wired to real Portal/Supabase JWT verification before production deployment.
3. **Secrets Hygiene:** `RELAY_SIGNING_SECRET` and `RELAY_ADMIN_SECRET` must be distinct CSPRNG values (`>= 32` bytes each), injected via environment/secret manager only. Never place `service_role` keys in client code.
4. **External `VER-01` (Deferred from Phases 1–7):** `electron/main.cjs` still references an external `abyss-wardrobe-*-1.8.0.jar` download while `public/assets/mods/` bundles `1.2.1`; align with real release SHA-256 checksums before shipping launcher installer.
