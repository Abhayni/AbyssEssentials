# Abyss Essentials — Phase 7 Release Readiness Audit

**Audit Date:** 2026-12-27  
**Project:** Abyss Essentials (`abyss_essentials` v`0.1.0`)  
**Target:** Minecraft Fabric `1.21.4` | Java `21` | Fabric Loader `>=0.20.1` | Fabric API `*`  
**Status:** **Code-Complete & Automated-Test Verified — Ready for Human Review, Real-Device QA & Optional Commit/Release**  
*(Nothing has been committed, pushed to GitHub, deployed to production, or migrated in any database.)*

---

## 1. Release Artifact

| Field | Value |
| --- | --- |
| **File** | `mods/abyss-essentials/build/remapped/abyss-essentials-1.21.4-0.1.0.jar` |
| **Size** | `441K` (`ls -lh`) |
| **SHA-256** | `678828f7dc044caf2efe98009bca02612f3fefbeb2a721961e48290642dc6b6f` |
| **Bundled License** | `LICENSE_abyss-essentials-1.21.4` (`35,149 B`, GNU GPLv3) |
| **Bundled Assets** | `8` Bedrock `.geo.json` models (`wings`, `halo`, `horns`, `crown`, `mask`, `back_pack`, `pet_winged`, `pet_spirit`) |
| **Source Scale** | `84` main Java classes, `22` JUnit test classes |
| **External Mod Deps** | **Zero** (only Fabric Loader + Fabric API; zero GeckoLib/Molang/JS eval) |

---

## 2. Automated Build & Test Summary

| Suite | Command | Result | Warnings / Skips |
| --- | --- | --- | --- |
| **Fabric Mod (`mods/abyss-essentials`)** | `./gradlew build --no-daemon --warning-mode=all` | **`BUILD SUCCESSFUL` — `103/103 PASSED`** (`0` failed) | `0` warnings, `0` skipped (live Java↔Go relay test **PASSED**) |
| **Go Relay (`relay-server`)** | `go test -v ./...` | **`6/6 PASSED`** (`0.013s`) | `0` warnings, `0` skipped |
| **Backend (`backend-world-share`)** | `node --test world_share.test.mjs` | **`4/4 PASSED`** | `0` warnings, `0` skipped (live 3-tier Node→Go relay test **PASSED**) |

*Progression across phases:* Phase 1 baseline `52` passed / `1` skipped → Phase 2 `63` / `1` → Phase 3 `74` / `1` → Phase 4 `85` / `1` → Phase 5 `92` / `1` → Phase 6 & 7 **`103` passed / `0` failed / `0` skipped**.

---

## 3. Compliance, Branding & Security Audit

| Check | Status | Details |
| --- | --- | --- |
| **GNU GPL-3.0 Compliance (`LIC-01`)** | **PASS** | Official GPLv3 `LICENSE` added to repo root, `mods/abyss-essentials/LICENSE`, and bundled inside JAR as `LICENSE_abyss-essentials-1.21.4`. `fabric.mod.json` declares `"license": "GPL-3.0-or-later"`. |
| **Hardcoded Secrets Scan** | **PASS** | `rg` scan across `mods/abyss-essentials/src`, `relay-server`, `backend-world-share`, and `supabase` found **0** API keys, private keys, service-role JWTs, or signing secrets. |
| **Original Branding & Free Features** | **PASS** | Zero references to `gg.essential`, `EssentialMod`, or `sparkuniverse`. All 26 built-in cosmetics, 10 pets, 7 emotes, 6 themes, Studio, Loadouts, Screenshot Manager, and Account Switcher are 100% free. |
| **TLS / Network Hardening** | **PASS** | `SEC-01` HTTPS endpoint identification enabled in `RelayConnectionProvider`. `VisualSyncClient` enforces `wss://` (loopback `ws://` only for tests). `TextureVault` enforces HTTPS allowlist + `Redirect.NEVER` + SHA-256 pinning. |
| **Input & Resource Hardening** | **PASS** | `PlainText.sanitize` wired across screens/toasts; bounded FIFO sets in `WorldInviteInbox` (`SEC-06`); PNG IHDR pre-decode guards (`IMG-01`); `ScreenshotTextureCache` disposed in `removed()` (`GPU-01`); `PlayerHeadRenderer` LRU fixed (`GPU-02`); `PortalSession` 2s TTL cache (`PERF-01`); `HudLayerRegistrationCallback` migration (`DEP-01`); Gradle 10 deprecation fixes (`BLD-01`). |
| **Recursive RLS Migration (`DB-01`)** | **FILE UPDATED** | `supabase/migrations/20261227_phase34_parties_and_fks.sql` updated with `SECURITY DEFINER` helper `public.is_party_member(...)`. **Not applied to any database.** |
| **Zero Fake Endpoints** | **PASS** | `EssentialsConfig.syncEndpoint` defaults to `""` (offline local-only mode) until an actual `wss://` sync service is deployed. |

---

## 4. Open / Deferred Items (Honest Status)

1. **`VER-01` (Deferred — Launcher External Artifact Pinning):** `electron/main.cjs` downloads external `abyss-wardrobe-*-1.8.0.jar` while `public/assets/mods/` bundles `1.2.1`. Left untouched intentionally until official published release SHA-256 hashes exist (avoiding fabricated checksums).
2. **Real-Hardware QA (Not Run in Headless VM):** Live Minecraft `1.21.4` client rendering (Windows PC + Android Java launchers across GL4ES/ANGLE/Zink/MobileGlues) and 15-minute FPS/RAM soak tests are **pending**. Use [PHASE_7_QA_CHECKLIST.md](PHASE_7_QA_CHECKLIST.md).
3. **Production Backend Deployments (Not Performed):**
   - `relay-server` & `backend-world-share` deployment (required for live remote hosting outside local/tunnel mode).
   - `supabase/migrations/20261227_phase34_parties_and_fks.sql` database migration.
   - Standalone `abyss_sync_v1` `wss://` WebSocket side-channel service (client protocol/validation/state store is complete and tested; server deployment is separate).
4. **Git State:** Working tree contains all uncommitted Phase 1–7 changes (plus `/tmp/abyss-relay` outside the repo). Commit, tag, push, and GitHub Release creation await explicit user approval.

---

## 5. Recommended Next Actions (User Decision)

1. Run [PHASE_7_QA_CHECKLIST.md](PHASE_7_QA_CHECKLIST.md) on Windows PC (`1280×720`) and at least one Android Java launcher device using `mods/abyss-essentials/build/remapped/abyss-essentials-1.21.4-0.1.0.jar`.
2. Decide whether to commit the Phase 1–7 changes locally (and optionally create a branch / PR on GitHub).
3. When ready to go live, deploy the Go relay / world-share backend, apply the fixed RLS migration, and optionally deploy the `abyss_sync_v1` WebSocket server.
