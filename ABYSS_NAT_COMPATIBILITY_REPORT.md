# Abyss Essentials — NAT & Cross-Platform Compatibility Report

**Date:** `2026-12-28` (UTC)  
**Classification:** **`LOCAL + STUN/ICE PROTOTYPE (NOT CROSS-NETWORK VERIFIED)`**

---

## 1. NAT Failure Classification & Free-Only Behaviour

- Added `ConnectionDiagnostics.FailureReason` enum: `NONE`, `SYMMETRIC_NAT`, `NO_CANDIDATES`, `PROBE_TIMEOUT`, `TICKET_INVALID`, `RELAY_NOT_CONFIGURED`.
- `P2PConnectionManager.classifyFailure(Throwable)` maps direct-connect errors accurately and **never** claims STUN guarantees connectivity.
- `IceSessionManager.detectSymmetricNat(...)` compares mapped external ports from two independent free STUN servers (`stun.l.google.com:19302` and `stun.cloudflare.com:3478`).
- **Strict `$0` Fallback Rule:** When direct P2P fails and no free relay is configured:
  - Gameplay traffic is **never** routed through Supabase.
  - No paid relay/TURN server is activated.
  - Exact user-facing error displayed:
    > `"Direct connection unavailable. No free relay fallback is configured."`

Unit tests: `p2pManagerClassifiesNatFailureReasonsAccurately()` (**PASS**), `p2pManagerShowsExactFreeOnlyFailureMessageWhenNoRelayConfigured()` (**PASS**), `p2pManagerEnforcesStateMachineAndFallsBackToRelayAutomatically()` (**PASS**).

---

## 2. Network & Platform Compatibility Matrix (Honest Status)

| Scenario | Direct P2P / STUN Expected | Free Relay Needed? | Status | Evidence / Notes |
| --- | --- | --- | --- | --- |
| Loopback (single machine JVM tests) | Yes (host candidates) | No | **PASS** | `P2PNetworkingTest` `11/11` (incl. `128 KiB` + `5`-player mux) |
| Same Wi-Fi / LAN (PC ↔ PC) | Yes (host candidates) | No | **NOT_RUN** | Requires 2 physical PCs on same router |
| Different Home Wi-Fi (Full/Restricted Cone NAT) | Usually Yes (STUN hole-punch) | Sometimes | **NOT_RUN** | Requires 2 separate broadband connections |
| Broadband ↔ Mobile Hotspot (4G/5G CGNAT) | Often Fails if both restrictive | Yes (for Symmetric↔Symmetric) | **NOT_RUN** | Shows exact free-only message if direct fails |
| Mobile ↔ Mobile (Carrier CGNAT / Symmetric NAT) | Usually No (STUN alone cannot punch) | Yes | **NOT_RUN** | Will honestly display `"Direct connection unavailable. No free relay fallback is configured."` |
| Windows Host → Windows Guest (`Java 21`) | Supported design (no AWT) | Depends on NAT | **NOT_RUN** | JAR builds cleanly; no live PC-to-PC run in VM |
| Windows Host → Android Guest (`Pojav`/`Zalith` etc.) | Pure Java 21, zero native libs, zero AWT | Depends on NAT | **NOT_RUN** | Verify `java.net.http.WebSocket` availability on target Android Java runtime |
| Android Host → Windows Guest | Advisory shown (`PlatformSupport`) | Depends on NAT | **NOT_RUN** | Android background/battery limits may suspend hosting |
| Android Host → Android Guest | Advisory shown | Depends on NAT | **NOT_RUN** | No physical Android devices available |
| 1 Host + 4 Guests (`5` max) | Supported by `HostP2PMultiplexer` | Depends on NAT | **LOOPBACK PASS / REAL NOT_RUN** | Loopback echo verified; real MC traffic pending |

---

## 3. Manual Cross-Network Verification Checklist

Run on two real devices with `abyss-essentials-1.21.4-0.1.0.jar` (`SHA-256: a59df6bd852509aac88afe86fb22b568f253d1ef6a63d46be7c1b19082841319`):
1. Same Wi-Fi PC→PC: verify ping, chunk loading, movement, and kick isolation.
2. Home Wi-Fi ↔ Mobile hotspot: record whether `DIRECT_P2P` succeeds or displays exact `"Direct connection unavailable. No free relay fallback is configured."`.
3. Android launcher (ARM64): confirm JAR loads, `WorldHostingScreen` renders cleanly without double-blur, and `RealtimeSignalingClient` connects (no missing `java.net.http` class errors).
4. Optional `$0` manual fallback when Symmetric NAT blocks direct P2P: use existing Free Tunnel + DM Invite flow (Playit.gg / Tailscale / ZeroTier).
