# PHASE 9.2.1 — TEST RESULTS

**Status Classifications Used:** `PASSED`, `FAILED`, `BLOCKED`, `NOT_RUN` (strictly honest; no PostgreSQL execution occurred during Phase 9.2.1).

## 1. Phase 9.2.1 Executed Checks

| Check | Command | Status | Exact Result |
| :--- | :--- | :--- | :--- |
| Migration filename, DDL, RLS, `SECURITY DEFINER` & dependency ordering validator | `node supabase/validate_migrations.mjs` | `PASSED` | `6` migrations checked; `19 tables, 19 RLS-enabled, 0 errors`, `11` non-blocking warnings (`8` `HARDEN_SEARCH_PATH`, `3` `EXTERNAL_BASE_DEP`) |
| Migration validator tests + Node backend regression suite | `node --test backend-world-share/migration_order.test.mjs backend-world-share/social.test.mjs backend-world-share/world_share.test.mjs backend-world-share/world_share_phase9.test.mjs` | `PASSED` | `12/12` passed, `0` failed, `0` cancelled, `0` skipped (`4275.27 ms`) |
| Active old-filename reference scan | `rg -n "20261228_phase" backend-world-share supabase mods src relay-server` | `PASSED` | Only 2 intentional negative fixture lines in `backend-world-share/migration_order.test.mjs` (`L28`, `L32`) |
| SQL byte preservation check | `sha256sum supabase/migrations/*.sql` | `PASSED` | All 3 renamed files match their pre-rename SHA-256 checksums byte-for-byte |
| PostgreSQL migration execution in Phase 9.2.1 | *(Prohibited by Phase 9.2.1 rules)* | `NOT_RUN` | Not executed in Phase 9.2.1 |
| Hosted Supabase staging verification | *(Env check: all 7 `SUPABASE_*`/`DATABASE_URL`/`RELAY_*` = `MISSING`; `psql` & `supabase` CLIs absent)* | `BLOCKED` | No staging credentials or CLIs available |
| Go relay test suite in Phase 9.2.1 | *(No Go files touched in Phase 9.2.1)* | `NOT_RUN` | Skipped intentionally as Go source is unchanged |
| Java Gradle test suite in Phase 9.2.1 | *(No Java files touched in Phase 9.2.1)* | `NOT_RUN` | Skipped intentionally as Java source is unchanged |

## 2. Node Test Breakdown (`12/12` `PASSED`)
1. `Actual supabase/migrations directory passes dependency ordering, RLS, and DDL safety validation` (`7.24 ms`) — `PASSED`
2. `Validator fails loudly when unsafe alphabetical migration order is provided` (`0.74 ms`) — `PASSED`
3. `Validator rejects destructive DDL, missing RLS, and unlocked SECURITY DEFINER functions` (`0.27 ms`) — `PASSED`
4. `Two-Account E2E: full friends -> chat -> receipts -> party -> leadership -> block -> reconnect recovery` (`99.04 ms`) — `PASSED`
5. `Security, auth, spoofing, rate-limit, cursor pagination, presence privacy, and party edge cases` (`65.30 ms`) — `PASSED`
6. `Realtime SSE stream: enforces 401, delivers live events, replays Last-Event-ID, and cleans up` (`52.26 ms`) — `PASSED`
7. `token signer rejects short secret and outputs valid Go-compatible format` (`1.34 ms`) — `PASSED`
8. `world-share enforces auth, friendship, blocks, dupes, pause, cap, revoke, and refresh` (`121.26 ms`) — `PASSED`
9. `party API enforces leadership, friendship, promote, kick, leave, and disband` (`33.42 ms`) — `PASSED`
10. `live backend API -> Go abyss-relay integration (tcp forward, single-guest kick, stop)` (`80.35 ms`) — `PASSED`
11. `Phase 9 control plane: hashed invite secrets, one-time join-auth, settings, party invite, revoke-all, members, and SSE events` (`91.14 ms`) — `PASSED`
12. `Phase 9 live Node backend -> Go relay (/tmp/abyss-relay) v1 control handshake & echo` (`129.09 ms`) — `PASSED`

## 3. Validator Warning Inventory (11 Warnings, 0 Errors)
- **`HARDEN_SEARCH_PATH` (8 warnings):** Older `SECURITY DEFINER` functions in `20261227_phase33_world_hosting.sql` (1), `20261227_phase34_parties_and_fks.sql` (3), and `20261227_phase8_social_system.sql` (4) lock `search_path=public` instead of `public, pg_temp`.
- **`EXTERNAL_BASE_DEP` (3 warnings):** `20261227_phase34_parties_and_fks.sql` references `public.friendships`, `public.user_blocks`, and `public.profiles` (provided externally by `Abhayni/AbyssBackend` base migration `20261225000001_abyss_schema.sql`; also declared `IF NOT EXISTS` in `20261227_phase8_social_system.sql`).

## 4. Prior Historical Runs (Separate From Phase 9.2.1 — Reference Only)
These were **not** re-run in Phase 9.2.1; cited solely for project context:
- Prior Phase 9.1 local Docker `postgres:16-alpine` + `postgrest:v12.2.3` verification: `4/4` World Share Supabase integration tests passed, RLS scripts passed (rolled back).
- Prior Phase 9 Go relay `-race` run: `9/9` (+ 5 subtests) passed (`1.051s` fresh uncached).
- Prior Phase 9 Java Gradle build: `114/114` JUnit passed, `0` warnings.
