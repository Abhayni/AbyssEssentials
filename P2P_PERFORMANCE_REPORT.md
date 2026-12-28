# Abyss Essentials — P2P vs Go Relay Performance Report

**Date:** 2026-12-28 (UTC)  
**Environment:** Headless Ubuntu 24.04 Linux VM (localhost loopback; real internet/mobile metrics remain **`NOT_RUN`** until `BLK-03`/`BLK-07`).

## Side-by-Side Verified Local Measurements
| Metric | Direct P2P (`UdpReliableStreamTransport` AES-256-GCM) | Go TLS Relay Fallback (`relay-server/`) |
| --- | --- | --- |
| **Mod JAR delta / Server size** | **`+42 KB`** (`240 KB` → **`282 KB`** total Fabric JAR, 0 native deps) | `6.1 MB` static Go binary |
| **Test suite runtime** | **`0.307 s`** (`6/6` `P2PNetworkingTest` PASS) | **`1.195 s`** (`7/7 -race` PASS) |
| **Bidirectional 128 KiB TCP→Encrypted→TCP echo** | **`228 ms`** (`~1.12 MiB/s` combined incl. socket setup & SHA-256) | `66.99 MiB/s` sustained 4 MiB loopback TLS |
| **Handshake / Connect** | `3 ms` ICE probe (`0.003s`) + `9 ms` mutual auth | `18.82 ms` (Host + Guest TLS) |
| **Memory Bounds** | `32`-chunk send window (~`36.8 KB`), `32`-chunk reorder, `64`-chunk queue (~`73.6 KB`) | `12.43 MiB` `VmRSS` baseline |
| **MTU Safety** | Max datagram `1,185 B` (no fragmentation on `1,280 B` IPv6/4G/5G) | TCP stream (kernel MSS) |
| **Real Internet Latency / Loss / Reconnect** | **`NOT_RUN`** (`BLK-07`) | **`NOT_RUN`** (`BLK-03`/`BLK-07`) |

**Honest Trade-Off Note:** P2P eliminates relay bandwidth cost and hop latency when direct UDP succeeds, while the Go TLS relay handles restrictive/symmetric NAT, CGNAT, UDP-blocked firewalls, and high-throughput TCP congestion control seamlessly. Do **not** assume P2P is always faster on every ISP route.
