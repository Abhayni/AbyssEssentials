# Abyss Essentials — Final Cross-Network Test Report

**Date:** 2026-12-28 (UTC)  
**Evidence Policy:** Local loopback/unit evidence is strictly separated from hosted and physical-device evidence. **Zero fabricated results.**

## 1. Local Automated Evidence (Executed in This Environment)
| Test Suite | Layer | Result | Measured Details |
| --- | --- | --- | --- |
| Go Relay `go vet ./...` | Local | **PASS** | 0 warnings / 0 errors |
| Go Relay `go test -race -v ./...` | Local | **PASS** | `7/7` PASS (`1.082s`) |
| CA-Signed TLS Relay E2E Benchmark | Local loopback | **PASS** | Connect `18.82 ms` · RTT `0.471 ms` med / `1.063 ms` p95 · `66.99 MiB/s` · `12.43 MiB` RSS · replay rejected · untrusted cert rejected · public admin `404` |
| Node World-Share Backend (`world_share.test.mjs`) | Local | **PASS** | **`8/8` PASS (`2.407s`)** — incl. **friends-only join auth**, **`createSupabaseStore` PostgREST contract**, **HS256 JWT**, **SSE live stream**, and **live Go relay kick/stop** |
| Docker PostgreSQL 17 (`verify_pg17.sql`) | Local Docker | **PASS** | Exact `pxevwfkhrlesfsllsoqm` schema + migration ×2 (idempotent), Eve isolated, Bob reads `1/1/1`, direct write/RPC blocked, restart persistence (`1/1/3`) |
| Java Fabric `1.21.4` (`./gradlew clean test build`) | Local | **PASS** | `BUILD SUCCESSFUL` (`38s`), **`53/53` PASS (`0` skipped)** incl. live Go relay forwarding |

## 2. Hosted & External Evidence
| Test | Layer | Status | Evidence / Reason |
| --- | --- | --- | --- |
| `GET https://pxevwfkhrlesfsllsoqm.supabase.co/functions/v1/abyss-api/api/health` | Hosted | **PASS** | `HTTP 200` `{"ok":true,"service":"abyss-social-api","version":"0.2.0"}` |
| `GET https://pxevwfkhrlesfsllsoqm.supabase.co/functions/v1/abyss-api/api/launcher/bootstrap` (no auth) | Hosted | **PASS** | `HTTP 401` (fail-closed) |
| `GET https://abyss-launcher.cloud.run/api/world-share/health` | Hosted | **FAIL** | `HTTP 404` (route missing — `BLK-05`) |
| `GET https://abyss-launcher.cloud.run/api/party` | Hosted | **FAIL** | `HTTP 404` (route missing — `BLK-05`) |
| External client → public Go TLS relay | Public Internet | **BLOCKED** | Relay not deployed (`BLK-03`, `BLK-04`) |

## 3. Physical Cross-Network Gameplay Matrix
| Scenario | Status | Why |
| --- | --- | --- |
| Windows PC Host → Windows PC Guest (separate ISPs / hotspot) | **BLOCKED** | Requires public relay (`BLK-03`/`BLK-04`) + 2 Windows PCs (`BLK-07`) |
| Windows PC Host → Android Guest (mobile data) | **BLOCKED** | Requires public relay + physical Android device (`BLK-07`) |
| Android Host → Windows PC / Android Guest | **BLOCKED** | Requires physical Android device (`BLK-07`) |
| Real internet latency, packet loss & Wi-Fi↔mobile reconnect | **NOT_RUN** | Requires physical devices & public relay |
