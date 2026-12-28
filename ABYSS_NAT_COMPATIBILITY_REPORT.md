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
