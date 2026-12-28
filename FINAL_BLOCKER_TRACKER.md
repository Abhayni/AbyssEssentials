# Abyss Essentials — Final Blocker Tracker

**Date:** 2026-12-28 (UTC)

| ID | Blocker | Status | Owner Action Required | Unblocks |
| --- | --- | --- | --- | --- |
| `BLK-01` | Hosted Supabase migration approval (`pxevwfkhrlesfsllsoqm`) | **PASS (`HOSTED_VERIFIED`)** | Applied `20261228042957_abyss_essentials_hosted_alignment` + `20261228043029_harden_private_helpers`. 14/14 tables RLS-enabled, **0 security lints**, rollback RLS test PASS. | Complete |
| `BLK-02` | Hosted backend secrets (`SUPABASE_ANON_KEY`, `SUPABASE_SERVICE_ROLE_KEY`, `SUPABASE_JWT_SECRET`, `DATABASE_URL`) | **BLOCKED** | Store secrets in backend host's secret manager (never commit/paste). | Live backend DB reads/writes + 2-account auth E2E |
| `BLK-03` | Public persistent TCP relay host | **DEFERRED (Owner)** | Deferred by owner for now. When ready, approve Oracle Always Free ARM VPS / Fly.io `bom` / VPS. | Public Go TCP relay (`25569`/`25570`) |
| `BLK-04` | Relay DNS and TLS certificate | **DEFERRED (Owner)** | Deferred alongside `BLK-03`. Point a DNS A/AAAA record to relay IP when ready. | Let's Encrypt TLS + strict client validation |
| `BLK-05` | Portal backend integration (`abyss-launcher.cloud.run`) | **BLOCKED** | Connect the GCP project hosting `abyss-launcher.cloud.run` (or deploy `backend-world-share/` behind it with `SUPABASE_*` + `RELAY_*`). | Fixes `HTTP 404` on `/api/world-share/*` & `/api/party/*` |
| `BLK-06` | `millida/launcher` write access | **BLOCKED** | Fork `millida/launcher` to enable commits/PRs (upstream is `push: false`). | Live Tauri 2 + React integration (`integrations/millida-launcher/`) |
| `BLK-07` | Physical Windows & Android devices | **BLOCKED** | Run cross-network test on 2 Windows PCs (broadband + hotspot) + 1 Android phone (`AbyssLauncher`/ZalithLauncher). | Real MC gameplay, RTT, packet loss, reconnect certification |
| `BLK-08` | GitHub push approval (`Abhayni/AbyssEssentials`) | **BLOCKED** | Confirm pushing local changes & reports to `origin/main`. | Triggers `.github/workflows/ci-multiplayer.yml` |
