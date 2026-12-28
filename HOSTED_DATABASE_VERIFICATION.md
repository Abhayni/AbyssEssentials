# Abyss Essentials — Hosted Database Verification Report

**Date:** 2026-12-28 (UTC)  
**Hosted Target:** `pxevwfkhrlesfsllsoqm` (read-only inspected)  
**Local Mirror Engine:** Docker `postgres:17-alpine` (matching hosted PostgreSQL `17.12` major version)

---

## 1. Hosted Schema Audit (Read-Only MCP Inspection)

| Table | Rows | RLS Enabled | Policies | Notes |
| --- | ---: | --- | ---: | --- |
| `public.users` | 0 | true | **0** | FKs target `public.users(id)` (not `profiles`) |
| `public.friend_requests` | 0 | true | **0** | status check: `pending/accepted/rejected/cancelled` |
| `public.friendships` | 0 | true | **0** | columns: `user_low`, `user_high`, `created_at` |
| `public.presence` | 0 | true | **0** | status: `online/in_game/offline`; source: `launcher/mod` |
| `public.messages` | 0 | true | **0** | `char_length(body)` 1..1000 |
| `public.notifications` | 0 | true | **0** | owner-scoped |

**Security Advisor Result (`get_advisors`):** 6 `INFO` lints (`rls_enabled_no_policy`) on all 6 tables above. **Fixed** in `20261228_abyss_essentials_hosted_alignment.sql`.

---

## 2. Local PostgreSQL 17 Verification Results (`verify_pg17.sql`)

Executed against a fresh `postgres:17-alpine` container seeded with the **exact** live `pxevwfkhrlesfsllsoqm` base schema, applying `20261228_abyss_essentials_hosted_alignment.sql` **twice** (`ON_ERROR_STOP=1`):

| Check | Result | Status |
| --- | --- | --- |
| Migration applies cleanly (1st pass) | Exit 0, zero errors | **LOCALLY_TESTED** |
| Migration idempotency (2nd pass) | Exit 0, notices only (`already exists, skipping`) | **LOCALLY_TESTED** |
| `are_abyss_friends(Alice, Bob)` / `(Alice, Eve)` | `true` / `false` | **LOCALLY_TESTED** |
| Eve (`authenticated`) RLS isolation | Read **0** messages, **0** sessions, **0** invites | **LOCALLY_TESTED** |
| Eve (`authenticated`) direct `INSERT` on `world_sessions` | Blocked (`insufficient_privilege`) | **LOCALLY_TESTED** |
| Eve (`authenticated`) execute `expire_stale_world_sessions()` | Blocked (`insufficient_privilege`) | **LOCALLY_TESTED** |
| Bob (`authenticated`, invited friend) RLS read access | Read **1** message, **1** session, **1** invite | **LOCALLY_TESTED** |
| Non-recursive `is_party_member` helper | Verified cleanly | **LOCALLY_TESTED** |
| All `SECURITY DEFINER` functions lock `search_path=public` | **0** unlocked functions | **LOCALLY_TESTED** |
| `service_role` runs `expire_stale_world_sessions()` | Expired 1 stale session & revoked pending invite | **LOCALLY_TESTED** |
| Data persistence across `docker restart` | `persisted_sessions=1`, `persisted_invites=1`, `persisted_users=3` | **LOCALLY_TESTED** |
| Hosted `pxevwfkhrlesfsllsoqm` post-migration verification | Awaits `BLK-01` approval | **BLOCKED** |
