# PHASE 9.2 — RLS TEST RESULTS

**Hosted Supabase Staging RLS Execution:** `BLOCKED` (no staging DB credentials or `psql` in VM; zero fabricated results).

| Suite | Hosted Staging | Local Docker `postgres:16-alpine` (Prior Ph 9.1 Run) |
| :--- | :--- | :--- |
| `supabase/tests/phase8_rls_tests.sql` | `BLOCKED` | `PASSED` (rolled back) |
| `supabase/tests/phase9_world_share_rls_tests.sql` | `BLOCKED` | `PASSED` (rolled back) |
| `supabase/tests/phase9_1_rls_tests.sql` | `BLOCKED` | `PASSED` (rolled back) |
| Direct PostgREST `authenticated` JWT checks | `BLOCKED` | `PASSED` (stranger sees 0 rows; RPC returns `403`) |

## Required Commands Once Staging Access Is Provided
```bash
psql "$STAGING_DATABASE_URL" -v ON_ERROR_STOP=1 -f supabase/tests/phase8_rls_tests.sql
psql "$STAGING_DATABASE_URL" -v ON_ERROR_STOP=1 -f supabase/tests/phase9_world_share_rls_tests.sql
psql "$STAGING_DATABASE_URL" -v ON_ERROR_STOP=1 -f supabase/tests/phase9_1_rls_tests.sql
```
*(All three scripts wrap mutations in `BEGIN ... ROLLBACK;` so no test data persists in staging.)*
