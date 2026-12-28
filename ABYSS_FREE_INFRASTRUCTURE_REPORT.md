# Abyss Essentials — Free Infrastructure & Cost Report (`$0 / mo` Plan)

**Date:** `2026-12-28` (UTC)  
**Target Workload:** `4–5` friends per private Minecraft session (Direct P2P + STUN first, zero paid relays)

---

## 1. Monthly Infrastructure Bill Summary

| Service | Provider / Plan | Used For | Current Status / Usage | Free-Tier Limit | Monthly Cost |
| --- | --- | --- | --- | --- | --- |
| **Auth + Database + Edge API** | **Supabase** `pxevwfkhrlesfsllsoqm` (`tier_free`, `ap-south-1` Mumbai) | User auth, friends, blocks, world sessions, invitations, parties, signed P2P tickets | `12 MB` DB, `167 KB` storage; live `abyss-api` **`v0.4.0`** (`v0.4.1` signed-ticket update staged locally) | `500 MB` DB, `1 GB` storage, `5 GB` uncached + `5 GB` cached egress, `50,000` MAUs, `500,000` Edge Fn calls/mo | **`$0.00`** |
| **Signaling (Ephemeral Only)** | **Supabase Realtime Broadcast** (`tier_free`, private channel `abyss-p2p:<sessionId>`) | `offer`, `answer`, `ice_candidate`, `cancel`, `state` JSON ONLY (**zero DB tables, zero gameplay packets**) | `RealtimeSignalingClient.java` implemented & unit-tested | `200` concurrent connections, `2M` msgs/mo, `100` msgs/sec | **`$0.00`** |
| **STUN (Public Address Discovery)** | Google (`stun.l.google.com:19302`, `stun1.l.google.com:19302`) + Cloudflare (`stun.cloudflare.com:3478`) | NAT port mapping (`20 B` Binding Requests) & Symmetric NAT detection | Wired in `IceSessionManager.DEFAULT_STUN_SERVERS` | Free public STUN (external dependency, best-effort SLA, no billing account) | **`$0.00`** |
| **Gameplay Traffic Transport** | **Direct P2P** (`HostP2PMultiplexer` + `UdpReliableStreamTransport` + `MinecraftTcpBridge`) | Encrypted AES-256-GCM Minecraft traffic between Host & up to 4 Guests | Implemented & loopback-tested (`5` players max, `128 KiB` SHA-256 OK) | Player ISP bandwidth (`~1.6–8 Mbps` host upload for 4 guests) | **`$0.00`** |
| **TCP Relay / TURN Fallback** | **NONE configured** (strict `$0` rule) | Dormant `relay-server/` Go code preserved on disk (`7/7` tests pass) | Not deployed | N/A | **`$0.00`** |
| **Domain / DNS** | Free `*.supabase.co` subdomain | HTTPS Edge API + WSS Realtime | Active | Included | **`$0.00`** |
| **Billing Card / Auto-Charge Risk** | **NONE** on `pxevwfkhrlesfsllsoqm` (`tier_free`) or GCP `gen-lang-client-0012155079` (`billingEnabled: false`) | — | No paid services enabled | Hard caps / pause (no surprise bills) | **`$0.00`** |

**Total Developer & Player Cost:** **`$0.00 / month`**

---

## 2. Bandwidth Math for 4–5 Player Direct P2P

- **Supabase traffic per 5-player session (2 hours):**
  - Auth + bootstrap + world create/invite/join + heartbeats + ephemeral ICE signaling: **< 250 KB total** (millions of sessions fit in `5 GB/mo` free egress).
- **Gameplay traffic (Direct P2P — bypasses Supabase 100%):**
  - Typical Survival Minecraft player stream: `~50–250 KB/s` (`0.4–2.0 Mbps`).
  - Host with **4 guests** (`5` total players): `~0.2–1.0 MB/s` (`1.6–8 Mbps`) host upload.
  - Cloud bandwidth consumed on Supabase/GCP for gameplay: **`0 bytes`**.

---

## 3. External Dependencies & Honest Free-Tier Caveats

1. **External STUN Dependency:** Google/Cloudflare public STUN servers have no paid uptime SLA. `IceSessionManager.queryAnyStunSrflx` tries all 3 servers in order.
2. **7-Day Inactivity Pause:** Supabase `tier_free` pauses inactive projects after 7 days (1-click resume in dashboard).
3. **2 Active Free Projects Cap:** `Abhayni's Org` uses `2/2` active projects (`AbyssEssentials` + `devfolio`).
4. **Symmetric NAT / Carrier CGNAT Limitation:** Pure `$0` STUN cannot punch through strict Symmetric↔Symmetric NAT without a relay/TURN server. Those connections fail honestly with:
   > `"Direct connection unavailable. No free relay fallback is configured."`
5. **Zero-Cost Manual Fallback:** Friends blocked by strict NAT can continue using the existing **Free Tunnel + DM Invite** flow (Playit.gg / Tailscale / ZeroTier or same-LAN) at `$0` developer cost.
