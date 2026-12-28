# Abyss Essentials — Multiplayer Performance Report

**Date:** 2026-12-28 (UTC)  
**Benchmark Environment:** Localhost loopback on Ubuntu 24.04 Linux VM (`go1.24.3`, Node `v22.23.5`, OpenSSL ECDSA P-256 CA-signed TLS 1.2/1.3)  
**Note:** Loopback numbers measure relay overhead ONLY — real internet RTT/packet loss/throughput must be re-measured across separate networks (`BLK-07`).

## Real Measured Go TLS Relay Metrics (`/tmp/abyss-relay`, `6.1 MB` binary)
| Metric | Measured Value | Status |
| --- | --- | --- |
| Full Host + Guest TLS connect + auth | **`18.82 ms`** | **LOCALLY_TESTED** |
| Echo RTT Median (50 × 128 B over TLS) | **`0.471 ms`** | **LOCALLY_TESTED** |
| Echo RTT P95 (50 × 128 B over TLS) | **`1.063 ms`** | **LOCALLY_TESTED** |
| Loopback TLS throughput (4 MiB in 16 KiB chunks) | **`66.99 MiB/s`** | **LOCALLY_TESTED** |
| Relay RAM footprint (`VmRSS`) | **`12.43 MiB`** | **LOCALLY_TESTED** |
| Untrusted TLS cert handling | **`UNABLE_TO_VERIFY_LEAF_SIGNATURE`** (fail-closed) | **LOCALLY_TESTED** |
| Single-use token replay over TLS | **`ERR unauthorized`** | **LOCALLY_TESTED** |
| `/internal/sessions/*` on public health listener | **`HTTP 404`** (isolated) | **LOCALLY_TESTED** |
| Reconnect time (real Wi-Fi ↔ 4G/5G handoff) | — | **NOT_RUN** (`BLK-07`) |
| Cross-network RTT / packet loss (Windows & Android) | — | **NOT_RUN** (`BLK-03`/`BLK-07`) |

## Capacity & Bandwidth Notes
- At `12.43 MiB` RSS baseline and `66.99 MiB/s` loopback TLS forwarding, a small `256–512 MB` RAM VM (`1 vCPU`) can easily hold dozens of simultaneous 8-player worlds.
- Default fair-use cap per session is `60 MB/min` (`RELAY_DEFAULT_BYTES_PER_MIN`), adjustable via env var.
- Typical Minecraft gameplay bandwidth is ~`5–30 KB/s` per player (~`40–240 KB/s` per 8-player world during normal play, higher during chunk loads).
