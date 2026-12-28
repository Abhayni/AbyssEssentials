# PHASE 9.1 — TEST RESULTS

**Execution Date:** 2026-12-28
*(Every category separated cleanly — memory-store tests are NEVER labeled as PostgreSQL tests, and skipped tests are NEVER counted as passed.)*

---

## 1. Summary Table

| Category | Command / Suite | Passed | Failed | Skipped | Status |
| :--- | :--- | ---: | ---: | ---: | :--- |
| **SQL Migrations** (real `postgres:16-alpine`) | `phase33`, `phase34`, `phase8`, `phase9`, `phase8_5`, `phase9_1` (`ON_ERROR_STOP=1`) | 6/6 | 0 | 0 | `IMPLEMENTED_AND_TESTED` |
| **SQL RLS Suites** (real `postgres:16-alpine`, rolled back) | `phase8_rls_tests.sql`, `phase9_world_share_rls_tests.sql`, `phase9_1_rls_tests.sql` | 3/3 | 0 | 0 | `IMPLEMENTED_AND_TESTED` |
| **PostgreSQL Integration — Phase 8.5 Social** (`postgres:16-alpine` + `postgrest:v12.2.3`) | `node --test backend-world-share/supabase_integration.test.mjs` | 5/5 | 0 | 0 | `IMPLEMENTED_AND_TESTED` |
| **PostgreSQL Integration — Phase 9.1 World Share** (`postgres:16-alpine` + `postgrest:v12.2.3` + `/tmp/abyss-relay`) | `node --test backend-world-share/world_share_supabase.test.mjs` | 4/4 | 0 | 0 | `IMPLEMENTED_AND_TESTED` |
| **Memory-Store / Local Relay Unit Suites** | `node --test backend-world-share/social.test.mjs backend-world-share/world_share.test.mjs backend-world-share/world_share_phase9.test.mjs` | 9/9 | 0 | 0 | `IMPLEMENTED_AND_TESTED` |
| **Go TCP Relay Regression (`-race`)** | `go test -count=1 -race ./...` in `relay-server/` (fresh uncached run, `1.051s`) | 9 (+5 subtests) | 0 | 0 | `IMPLEMENTED_AND_TESTED` |
| **Java Fabric Mod Regression** | `./gradlew build --no-daemon --warning-mode=all` in `mods/abyss-essentials/` | 114/114 | 0 | 0 | `IMPLEMENTED_AND_TESTED` |
| **Hosted Supabase Cloud Staging** | External staging project | — | — | — | `BLOCKED` (no staging credentials in VM) |
| **External Launcher (`millida/launcher.git`)** | External repo | — | — | — | `BLOCKED` (repo unavailable in VM) |
| **Physical PC / Android Cross-Network Gameplay** | Real devices + public relay | — | — | — | `BLOCKED` / NOT VERIFIED |

**Build Artifact:** `mods/abyss-essentials/build/remapped/abyss-essentials-1.21.4-0.1.0.jar`
**SHA-256:** `654c998d4a8abcc0b62a866242078c53243b5c5db958ed0a228848999ae39174`

---

## 2. Key Phase 9.1 Tests Verified Against Real Postgres 16

- Concurrent one-time join-ticket race (`Promise.all` of 2 simultaneous `/join` calls) → exact **`[200, 409]`** (`JOIN_TICKET_REPLAYED`), DB `status = 'consumed'`.
- Plaintext secret check → `invite_secret_hash` and `ticket_hash` match SHA-256 digests directly in PostgreSQL.
- Backend restart persistence → stopped HTTP server & discarded stores, started brand-new server & `createSupabaseWorldShareStore`, verified session, `worldName`, `relayStatus='host_connected'`, and connected guest persisted.
- SSE isolation → `world_session_created`, `world_settings_updated`, `world_invite_received`, `world_session_terminated` delivered only to authorized recipients; stranger received `0` events.
- DB outage → `503 DB_UNAVAILABLE` JSON with zero stack trace leakage and zero memory fallback.
- Storage mode guard → `staging` and `production` throw loudly if Supabase vars are missing.
- Live Postgres → Node Backend → Go `/tmp/abyss-relay` `HOST_REGISTER` / `HOST_REGISTERED` → `/stop` → Postgres `status = 'stopped'`.
- Ephemeral Docker containers (`abyss-p85-pg`, `abyss-p85-rest`) and network (`abyss_p85_net`) cleaned up cleanly.
