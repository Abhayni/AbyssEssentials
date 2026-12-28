# ABYSS RELEASE READINESS

**Date:** `2026-12-28` (UTC)  
**Branch:** `feat/direct-p2p-matte-ui-3d-cosmetics`  
**Final Verdict:** **`BLOCKED`** *(not yet `READY FOR CONTROLLED MULTIPLAYER TESTING` or `PRODUCTION READY` until hosted `v0.4.1` is deployed with a mandatory `ABYSS_P2P_TICKET_SECRET`, Realtime Broadcast auth is verified live, and real PC/Android MC `1.21.4` testing finishes)*.  
**Paid Infrastructure Required:** **NO (`$0/mo`).**

## 1. Release Artifact Comparison (Public Asset NOT Overwritten)

| Artifact | Path | Bytes | Entries | Classes | 3D Assets | Dups | ZIP Check | SHA-256 |
| :--- | :--- | ---: | ---: | ---: | :--- | ---: | :--- | :--- |
| Newly Built JAR | `mods/abyss-essentials/build/remapped/abyss-essentials-1.21.4-0.1.0.jar` | `1,205,374` | `606` | `148` | `105` models / `105` tex / `105` anim / `105` mat | `0` | `None` | `1a73f61d76f7456fce8ba6a3375c5cffc5fd9c992dac999c116e6970889b966b` |
| Existing Public Asset | `public/assets/mods/abyss-essentials-1.21.4-0.1.0.jar` | `389,660` | `150` | `123` | `0` | `0` | `None` | `9c96a131e7e6f03590a1f786667b12688b36c8d6454fd2be13c82d7d58b46c4e` |

- `awt_hits = 0` in all `148` compiled classes.
- Public asset **preserved untouched** pending explicit owner release approval.

## 2. Final Regression Totals (`101/101` Local Automated Tests `PASS`)

- **Cosmetics Asset Validator (`scripts/validate_cosmetics.py`):** **PASS** (`105/105` unique IDs & geometries, `30/30` legacy preserved, `773` cubes, `800.0 KiB`)
- **Fabric Mod (`./gradlew clean test build --no-daemon`):** **`78/78` PASS** (`BUILD SUCCESSFUL in 19s`, incl. `CosmeticsSystemTest` `8/8`)
- **Staged Edge Function (`multiplayer.test.mjs`):** **`3/3` PASS** (`248ms`)
- **Node Backend (`world_share.test.mjs`):** **`9/9` PASS**
- **Electron Handoff (`electron/session-handoff.test.mjs`):** **`4/4` PASS**
- **Go Relay (`go vet ./... && go test -race -count=1 ./...`):** **`7/7` PASS** (`1.050s`)

## 3. Gate Summary

| Area | Status |
| :--- | :--- |
| 105 Unique 3D Cosmetics + Studio + Sync + Staged SQL | **PASS (local)** / **BLOCKED (live GPU & DB apply)** |
| Direct P2P + `DirectP2PHostCoordinator` + 3-Sample STUN | **PASS (local)** |
| `abyss-api` `v0.4.1` Mandatory Secret (`503` fail-closed) | **PASS (local)** / **BLOCKED (owner deploy)** |
| Live 2-User Supabase Realtime & RLS | **BLOCKED (missing creds)** |
| 4 Sibling Repos (`PC` PASS, `Tauri` pre-existing budget FAIL, `Compose` Maven 429 BLOCKED, `Android` NOT TESTED) | **PARTIAL / BLOCKED** |
| Real PC/Android MC `1.21.4` Gameplay (1+4 players) | **BLOCKED (no physical devices)** |
| Public JAR Overwrite & Git Commit/Push | **BLOCKED (awaiting explicit approval)** |
