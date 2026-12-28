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
