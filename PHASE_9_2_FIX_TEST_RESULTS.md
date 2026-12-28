# PHASE 9.2 FIX — TEST RESULTS

**Status Classifications Used:** `PASSED`, `FAILED`, `BLOCKED`, `NOT_RUN`.  
**Summary:** **All local suites `PASSED` (`0` failed, `0` skipped in executed suites).** **All hosted Supabase staging & live relay tests `BLOCKED` (credentials/CLIs/infra unavailable).**

## 1. Freshly Executed Local Tests

| Suite | Command | Env | Status | Exact Result |
| :--- | :--- | :--- | :--- | :--- |
| Migration validator | `node supabase/validate_migrations.mjs` | Local | `PASSED` | `6` migrations, `19 tables, 19 RLS-enabled, 0 errors`, `11` warnings |
| Migration + Social + World Share Node tests | `node --test backend-world-share/migration_order.test.mjs backend-world-share/social.test.mjs backend-world-share/world_share.test.mjs backend-world-share/world_share_phase9.test.mjs` | Local | `PASSED` | `12/12` passed, `0` failed, `0` skipped (`4248.49 ms`) |
| Auth & SSE hardening regression tests (NEW) | `node --test backend-world-share/auth_hardening.test.mjs` | Local | `PASSED` | `4/4` passed, `0` failed, `0` skipped (`70.30 ms`) |
| Ordered migration apply (`ls -1 \| sort`) | `psql -v ON_ERROR_STOP=1` inside `postgres:16-alpine` | Local Docker PG16 | `PASSED` | `6/6` applied cleanly; `tables=19`, `rls=19`, `policies=21`, `views=5`, `secdef=36`, `secdef_unlocked=0` |
| RLS rollback-wrapped scripts | `phase8_rls_tests.sql`, `phase9_world_share_rls_tests.sql`, `phase9_1_rls_tests.sql` | Local Docker PG16 | `PASSED` | `3/3` passed and rolled back |
| Social + World Share PG16 + PostgREST + Relay E2E | `node --test backend-world-share/supabase_integration.test.mjs backend-world-share/world_share_supabase.test.mjs` | Local Docker PG16 + PostgREST v12.2.3 + `/tmp/abyss-relay` | `PASSED` | `9/9` passed, `0` failed, `0` skipped (`2890.08 ms`) |
| Go relay race tests + vet | `go test -v -race -count=1 ./... && go vet ./...` | Local | `PASSED` | `9/9` (+ `5` subtests) passed (`1.046s`), `go vet` clean |
| Fabric 1.21.4 Gradle build & check | `./gradlew build --no-daemon --warning-mode=all` | Local | `PASSED` | `BUILD SUCCESSFUL in 6s` (`7 actionable tasks: 7 up-to-date`; JUnit XML on disk: `suites=28 tests=114 failures=0 errors=0 skipped=0`) |
| Static security scan | `rg` secret, client-leak, eval/XSS, SQL `EXECUTE`, DDL, CORS checks | Local | `PASSED` | `0` runtime vulnerabilities / `0` secret leaks |

*(Note: `mods/abyss-essentials/build/libs/` was not present during post-build `ls`, while Gradle reported `jar UP-TO-DATE` / `remapJar UP-TO-DATE`; no JAR SHA-256 is asserted in this run.)*

## 2. Blocked / Not Run Tests

| Suite | Status | Blocker / Reason |
| :--- | :--- | :--- |
| Hosted Supabase staging migration history check & apply | `BLOCKED` | Missing `SUPABASE_URL`, `DATABASE_URL`, `SUPABASE_SERVICE_ROLE_KEY`, `psql`, `supabase` CLI |
| Hosted Supabase staging RLS & DB catalog verification | `BLOCKED` | Same as above |
| Hosted Supabase staging JWT / GoTrue auth tests | `BLOCKED` | Missing `SUPABASE_URL`, `SUPABASE_ANON_KEY`, `SUPABASE_JWT_SECRET`, `STAGING_TEST_USER_A_JWT`, `STAGING_TEST_USER_B_JWT` |
| Hosted two-account Social E2E | `BLOCKED` | Same as above |
| Hosted two-account World Share E2E | `BLOCKED` | Missing staging backend/DB + public TLS staging relay |
| Hosted public TLS staging relay verification | `BLOCKED` | Missing `RELAY_URL`, `RELAY_SIGNING_SECRET`, `RELAY_ADMIN_URL`, `RELAY_ADMIN_SECRET` |
| Hosted SSE cross-user isolation | `BLOCKED` | Same as above |
| Hosted concurrency / outage injection | `BLOCKED` | Same as above |
| External `millida/launcher` integration | `BLOCKED` | `/home/antigravity/millida/launcher` absent in VM |
| Real cross-network PC/Android gameplay | `NOT_RUN` | Physical devices & hosted staging relay unavailable |
| Real revoked Supabase GoTrue session check | `NOT_RUN` | No local GoTrue / hosted staging access |
