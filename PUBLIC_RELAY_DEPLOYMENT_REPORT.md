# Abyss Essentials — Public Go Relay Deployment Report

**Date:** 2026-12-28 (UTC)  
**Component:** `relay-server/` (Go `1.24.3`, zero external dependencies)  
**Overall Classification:** **`IMPLEMENTED` + `LOCALLY_TESTED` · Public Deployment: `BLOCKED` (`BLK-03`, `BLK-04`)**

---

## 1. Hardening Completed in This Run
- **`/readyz` Readiness Endpoint** ([relay.go](file:///home/antigravity/Abhayni/AbyssEssentials/relay-server/relay.go)): Returns `200 {"status":"ready"}` when listeners are active, `503 {"status":"not_ready"}` during shutdown.
- **Strict Production Admin Isolation** ([relay.go](file:///home/antigravity/Abhayni/AbyssEssentials/relay-server/relay.go)): Outside explicit `--dev-insecure-loopback` mode, `/internal/sessions/*` is **NEVER** mounted on the public health listener — requires dedicated `RELAY_ADMIN_ADDR`.
- **Graceful HTTP Shutdown:** `Close()` calls `Shutdown(3s ctx)` on `httpSrv` & `adminSrv` and cleanly tears down all active host/guest streams.
- **Structured JSON Logging** ([main.go](file:///home/antigravity/Abhayni/AbyssEssentials/relay-server/main.go)): Logs startup, admin isolation mode, stopping/stopped events — zero tokens or secrets logged.
- **Docker Compose Hardening** ([docker-compose.yml](file:///home/antigravity/Abhayni/AbyssEssentials/relay-server/deploy/docker-compose.yml)): Added `mem_limit: 512m`, `cpus: 1.0`, `json-file` log rotation (`10m × 3`), and `/readyz` healthcheck.
- **Dockerfile Hardening** ([Dockerfile](file:///home/antigravity/Abhayni/AbyssEssentials/relay-server/Dockerfile)): Non-root user `abyss`, static `CGO_ENABLED=0` binary, `/readyz` healthcheck.
- **Go Binary Verified:** `/tmp/abyss-relay` (`6.1 MB`).

## 2. Go Relay Verification Results
```text
go vet ./...            -> PASS (0 issues)
go test -race -v ./...  -> 7/7 PASS in 1.082s
  - TestRelayEndToEndMultipleGuestsAndHealth            PASS
  - TestRelayRejectsExpiredInvalidReplayedAndWrongRole  PASS
  - TestRelayEnforcesMaxGuestsAndHostDisconnectCleanup  PASS
  - TestRelayBandwidthLimitAndAdminStop                 PASS
  - TestRelayAdminKickSingleGuestAndSeparateAdminList.. PASS
  - TestRelaySlowGuestDoesNotBlockOtherGuests           PASS
  - TestRelayReadyAndStrictAdminIsolation               PASS
```

## 3. Why a Public Relay Is Not Deployed Yet
- **No TCP-capable hosting provider is connected** (`flyctl`, `railway`, `render` missing; `FLY_API_TOKEN`, `RAILWAY_TOKEN` unset).
- **Cloud Run & Cloudflare Workers cannot host arbitrary persistent raw TCP Minecraft traffic** (ports `25569`/`25570`).
- **No domain exists in Cloudflare** (`cloudflare:zones` returned `[]`) for Let's Encrypt TLS certificates.
- Ready-to-deploy configs are complete: `relay-server/Dockerfile`, `relay-server/fly.toml` (`bom` Mumbai), `relay-server/deploy/{docker-compose.yml,Caddyfile,abyss-relay.service,.env.relay.example}`, plus `.github/workflows/ci-multiplayer.yml`.

## 4. Exact Status
| Item | Status |
| --- | --- |
| Go relay hardened & compiled (`6.1 MB`) | **IMPLEMENTED** |
| Go `vet` + `7/7 -race` tests | **LOCALLY_TESTED** |
| Live backend → Go relay TCP kick/stop | **LOCALLY_TESTED** |
| Java `ConnectionManagerTest` → Go relay | **LOCALLY_TESTED** |
| Public DNS + Let's Encrypt TLS + external reachability | **BLOCKED** (`BLK-03`, `BLK-04`) |
