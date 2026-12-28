# ABYSS REAL NETWORK TESTS

**Date:** `2026-12-28` (UTC)

## 1. NAT Detection Methodology Fix (`IceSessionManager.java`)
- **Problem identified:** Prior `detectSymmetricNat(...)` compared only two samples from different STUN servers (`google1` vs `cloudflare`), which gave a **false positive** `SYMMETRIC_NAT=True` (`34178` vs `34177`) in the earlier single-shot VM check due to transient port churn.
- **Fix applied:** Added `IceSessionManager.NatBehavior` (`UNKNOWN`, `STUN_UNREACHABLE`, `ENDPOINT_INDEPENDENT`, `ENDPOINT_DEPENDENT_OR_SYMMETRIC`) and `classifyNatBehaviorFromSamples(a1, a2, b)` requiring a **repeat query on server A** (`a1 == a2`) before comparing against server B (`b`). Two-server port differences are honestly labeled *suspected endpoint-dependent mapping* (not conclusive Symmetric NAT without RFC 5780 `CHANGE-REQUEST` or peer ICE probe results).
- **Live re-test result (3-sample same-socket check from VM):**
  `a1(google1)=34176 a2(google1)=34176 b(cloudflare)=34176 -> ENDPOINT_INDEPENDENT` (`PASS`).

| Component | Test | Expected | Actual | Evidence | Status |
| :--- | :--- | :--- | :--- | :--- | :--- |
| STUN RFC 5389 Probes | Google1, Google2, Cloudflare | Valid `XOR-MAPPED-ADDRESS` | `5.8ms`, `3.6ms`, `14.1ms` (`32B`, IP redacted) | Python UDP probe | `PASS` |
| 3-Sample Repeat-Binding NAT Check | Same socket: `google1`, `google1`, `cloudflare` | Filter churn, classify honestly | `34176 / 34176 / 34176 -> ENDPOINT_INDEPENDENT` | Python UDP probe | `PASS` |
| NAT Classifier Unit Test | All 4 `NatBehavior` states + churn case | Correct enum returned | `natBehaviorClassifierHandlesConsistentUnstableAndEndpointDependentSamples` | `P2PNetworkingTest` (`13/13`) | `PASS` |
| Failure Message Guarantee | Direct fail, no relay | Exact required string | `"Direct connection unavailable. No free relay fallback is configured."` | `P2PNetworkingTest` | `PASS` |
| Same Wi-Fi (Real Devices) | PC ↔ PC / PC ↔ Android | Direct connect | No physical devices in VM | Headless VM | `BLOCKED` |
| Different Wi-Fi ISPs | Broadband A ↔ Broadband B | Direct connect | No second network / devices | Headless VM | `BLOCKED` |
| Wi-Fi ↔ Mobile Data (CGNAT) | Broadband ↔ Jio/Airtel/Vi | Connect or honest failure msg | No mobile network / devices | Headless VM | `BLOCKED` |
| Mobile ↔ Mobile CGNAT | CGNAT ↔ CGNAT | Honest failure without relay | No mobile devices | Headless VM | `BLOCKED` |
| Real MC `1.21.4` 5-Player Gameplay | Host + 4 Survival guests, chunks, disconnect, stop | Full gameplay verified | Headless VM (no GPU / MC auth) | Headless VM | `BLOCKED` |
