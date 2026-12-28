# Abyss Essentials — P2P Security Audit

**Date:** 2026-12-28 (UTC)

| Security Control | Status | Verification Evidence |
| --- | --- | --- |
| **Encrypted Direct Transport** | **PASS** (local) | `AES/GCM/NoPadding` 256-bit, distinct HKDF-SHA256 keys per direction (`H2G1`/`G2H1`), 96-bit monotonic nonce, GCM auth tag rejects tampered datagrams. |
| **Mutual Peer Identity & Anti-Replay** | **PASS** (local) | `PeerIdentityVerifier` binds HMAC-SHA256 proof to `(sessionId, ticketJti, senderUid, role, nonces)`, constant-time compare, nonce replay cache (`512` cap). Rejects wrong UIDs & replays. |
| **UDP Packet Replay Window** | **PASS** (local) | 64-slot sliding anti-replay bitmap in `UdpReliableStreamTransport`. |
| **Hosted Supabase RLS & Private Helpers** | **PASS** (`HOSTED_VERIFIED`) | Re-verified live on `pxevwfkhrlesfsllsoqm`: 3 migrations applied, **`get_advisors(type="security")` = `[]` (0 ERROR/WARN/INFO)**, rollback-only Alice/Bob/Eve isolation PASS. |
| **Signaling Authorization & Privacy** | **PASS** (local) | `world_share.test.mjs` confirms strangers/blocked users get `HTTP 403`, guests see **only** host's candidates (never other guests), wildcard/expired/dup/injected candidates dropped, wiped on `/stop`. |
| **Zero Gameplay Packets in Supabase** | **PASS** | Gameplay uses direct encrypted UDP or Go TLS TCP relay; signaling candidates are ephemeral in-memory only. |
| **Single-Use Relay Tickets & Admin Isolation** | **PASS** (local) | Reused guest ticket rejected over TLS (`ERR unauthorized`); `/internal/sessions/*` returns `HTTP 404` on public health port. |
| **No Secrets Exposed / 100% Free** | **PASS** | Zero service-role keys, JWT secrets, or relay admin secrets in client mod; zero paid gates/ads/subscriptions. |
| **Known Limitation** | Info | `UdpReliableStreamTransport` uses symmetric HKDF keys derived from the backend-issued single-use session secret; an optional future `Kwik` (QUIC/TLS 1.3) adapter can add PFS (ephemeral ECDHE) if desired. |
