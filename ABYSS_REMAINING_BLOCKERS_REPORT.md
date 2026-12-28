# Abyss Essentials — Remaining Blockers Report

**Date:** `2026-12-28` (UTC)  
**Branch:** `feat/direct-p2p-matte-ui-3d-cosmetics`  
**Verdict:** **`BLOCKED`** *(all local code, 105 3D cosmetics, and `101/101` local automated tests PASS; external credentials, deploy approval, and physical devices remain blocked)*.

## 1. Local Automated Regression Baseline (`101/101` PASS)

| Suite | Command | Result | Status |
| :--- | :--- | :--- | :--- |
| **Cosmetics Asset Validator** | `python3 scripts/validate_cosmetics.py` | `105/105` unique IDs & geometries, `30/30` legacy preserved, `773` cubes | **PASS** |
| **Fabric Mod (`mods/abyss-essentials/`)** | `./gradlew clean test build --no-daemon` | **`78/78` PASS** (`BUILD SUCCESSFUL in 19s`, incl. `8/8` `CosmeticsSystemTest`) | **PASS** |
| **Edge Function (`abyss-api` `v0.4.1`)** | `node --experimental-strip-types --test supabase/functions/abyss-api/multiplayer.test.mjs` | **`3/3` PASS** (`248ms`, mandatory `ABYSS_P2P_TICKET_SECRET` fail-closed `503`) | **PASS** |
| **Node Backend + Electron Handoff** | `node --test backend-world-share/world_share.test.mjs electron/session-handoff.test.mjs` | **`13/13` PASS** (`9/9` backend + `4/4` Electron) | **PASS** |
| **Go Relay (`relay-server/`)** | `go vet ./... && go test -race -count=1 ./...` | **`7/7` PASS** (`1.050s`, 0 warnings) | **PASS** |
| **Electron PC Launcher (`AbyssLauncher-PC`)** | `session-handoff.test.mjs` + `npm run build` | `4/4` PASS, Vite PASS (`9.05s`) | **PASS** |
| **Desktop Tauri (`AbyssDesktop-Tauri`)** | `typecheck` + `vite build` + `check-startup-budget.mjs` | `tsc`/Vite/gate PASS; pre-existing startup budget exceeded (`888>857 KB` JS, `417>414 KB` CSS) | **FAIL (pre-existing)** |
| **Mobile Compose (`AbyssMobile-Compose`)** | `./gradlew :core:test --no-daemon` (`task-1314`) | Failed on Maven Central HTTP `429 Too Many Requests` (`3m 34s`) | **BLOCKED (Maven 429)** |
| **Android Launcher (`AbyssLauncher`)** | Gradle build | Not run after Maven `429` | **NOT TESTED** |

## 2. Active Remaining Blockers

1. **Hosted `abyss-api` Still `v0.4.0` (`BLOCKED`):** `v0.4.1` (mandatory `>=32B` `ABYSS_P2P_TICKET_SECRET`, zero `service_role` fallback, `503` fail-closed, host-only `/tickets` + `/tickets/ack`, kick/stop redaction) is staged locally and awaits explicit owner approval + secret setup to deploy to `pxevwfkhrlesfsllsoqm`.
2. **Authenticated Live 2-User Supabase Tests (`BLOCKED`):** Missing `SUPABASE_ACCESS_TOKEN`, `SUPABASE_DB_PASSWORD`, `SUPABASE_URL`, `SUPABASE_ANON_KEY`, `SUPABASE_SERVICE_ROLE_KEY`, `ABYSS_P2P_TICKET_SECRET`, `TEST_HOST_JWT`, `TEST_GUEST_JWT`, `STAGING_TEST_USER_{A,B}_JWT`.
3. **Staged Cosmetics Migration (`BLOCKED`):** `supabase/migrations/20261229_abyss_cosmetics_schema.sql` (9 normalized metadata-only tables, RLS enabled) is staged locally and NOT applied to production.
4. **Physical Cross-Network MC `1.21.4` & Cosmetic GPU Testing (`BLOCKED`):** Headless Linux VM has no GPU, no MC launcher auth, no physical Windows PC / Android phone, and no mobile carrier network.
5. **Public Asset Release & Git Push (`BLOCKED`):** `public/assets/mods/abyss-essentials-1.21.4-0.1.0.jar` (`389,660` B) has NOT been overwritten by the new remapped JAR (`1,205,374` B), and no repo has been committed/pushed without explicit owner approval.
6. **Note on `POST /api/world-share/tickets/ack`:** Intentionally **host-only** (not guest) so a guest cannot prematurely redact `sessionKeyB64` before the host fetches it.
