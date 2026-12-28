# Abyss Essentials — NAT Traversal Test Report

**Date:** 2026-12-28 (UTC)  
**Honest Scope:** We do **NOT** claim universal NAT traversal. STUN discovery or candidate gathering alone is **NOT** reported as P2P success — only verified bidirectional packet exchange counts.

| Test Case | Layer | Status | Evidence / Reason |
| --- | --- | --- | --- |
| Candidate validation (wildcard, bad port, injection, expiry) | Unit (`P2PNetworkingTest`) | **PASS** | Rejects `0.0.0.0`, port `70000`, `1.2.3.4;rm`, expired entries |
| Candidate deduplication, cap (`16`), RFC 8445 priority & pair scoring | Unit (`P2PNetworkingTest`) | **PASS** | `HOST` ranked above `SRFLX`; dups stripped |
| RFC 5389 STUN `XOR-MAPPED-ADDRESS` parser | Unit (`P2PNetworkingTest`) | **PASS** | Decodes `203.0.113.42:49152` matching `txId` |
| Backend signaling auth, privacy, dedup & cleanup on `/stop` | Local Node (`world_share.test.mjs`) | **PASS** | Stranger/blocked `403`; friend reads host candidates; `/stop` clears (`404`) |
| Bidirectional UDP connectivity check (`ABYSS_CHK`/`ABYSS_ACK`) | Local loopback (`P2PNetworkingTest`) | **PASS** | Both sockets confirm bidirectional reachability |
| Same Wi-Fi (two separate devices) | Real Network | **BLOCKED** | Physical devices unavailable in VM (`BLK-07`) |
| Different home routers / broadband ↔ mobile hotspot | Real Network | **BLOCKED** | Physical devices unavailable (`BLK-07`) |
| Different mobile networks / Symmetric / CGNAT | Real Network | **BLOCKED** | Expected to trigger automatic Go relay fallback (`RELAY_CONNECTED`); requires physical devices |
| UDP-blocked / strict firewall networks | Real Network | **BLOCKED** | Expected to trigger automatic Go TCP relay fallback |
