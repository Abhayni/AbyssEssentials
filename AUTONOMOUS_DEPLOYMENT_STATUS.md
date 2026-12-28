# Abyss Essentials — Autonomous Deployment Status (Final Snapshot)

**Updated:** 2026-12-28 (UTC)  
**Legend:** `IMPLEMENTED` · `LOCALLY_TESTED` · `HOSTED_VERIFIED` · `DEVICE_VERIFIED` · `BLOCKED` · `FAILED` · `NOT_RUN`

| Phase | Component | Status | Evidence / Blocker |
| --- | --- | --- | --- |
| A | Infrastructure Discovery | **HOSTED_VERIFIED** (read-only) | Found `pxevwfkhrlesfsllsoqm`, `abyss-launcher.cloud.run`, Cloudflare (`0` zones), `gcloud`, `millida/launcher` (`push: false`). |
| B | Supabase Migration (`20261228`) | **LOCALLY_TESTED** (Hosted: **BLOCKED** `BLK-01`/`BLK-02`) | Double-apply idempotent on Docker PG17, RLS/FK/SECURITY DEFINER/restart persistence PASS. |
| C | Go TLS Relay (`relay-server/`) | **LOCALLY_TESTED** (Public: **BLOCKED** `BLK-03`/`BLK-04`) | `go vet` clean, `7/7 -race` PASS, TLS E2E (`66.99 MiB/s`, `0.471 ms` RTT, `12.43 MiB` RSS, admin `404`). |
| D | World-Share Backend + SSE + JWT | **LOCALLY_TESTED** (Portal: **BLOCKED** `BLK-05`) | `6/6` Node tests PASS (live Go relay kick/stop + HS256 JWT + live SSE). |
| E | Fabric 1.21.4 Mod Relay Client | **LOCALLY_TESTED** | `BUILD SUCCESSFUL`, **`53/53` JUnit 5 PASS (0 skipped)** incl. live Go relay test. |
| F | `millida/launcher` Integration | **IMPLEMENTED** (External: **BLOCKED** `BLK-06`) | Typed adapter contract + SSE spec in `integrations/millida-launcher/`. |
| G | Automated Test Suite + CI | **LOCALLY_TESTED** | Go + Node + PG17 + Java + TLS E2E all PASS; `.github/workflows/ci-multiplayer.yml` created. |
| H | Real Cross-Network PC & Android | **BLOCKED** (`BLK-03`, `BLK-07`) | No public TCP relay or physical Windows/Android devices in VM. |
| I | Security Audit & Final Reports | **LOCALLY_TESTED** | Zero secrets committed, strict TLS & RLS verified, all 11 reports written. |
