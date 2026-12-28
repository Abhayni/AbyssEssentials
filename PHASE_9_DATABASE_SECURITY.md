# PHASE 9 — DATABASE SCHEMA & RLS SECURITY

**Migration:** [`supabase/migrations/20261228_phase9_world_share.sql`](file:///home/antigravity/Abhayni/AbyssEssentials/supabase/migrations/20261228_phase9_world_share.sql) (strictly additive — zero `DROP` statements, reuses Phase 3.3 `world_*` tables)
**RLS Test Script:** [`supabase/tests/phase9_world_share_rls_tests.sql`](file:///home/antigravity/Abhayni/AbyssEssentials/supabase/tests/phase9_world_share_rls_tests.sql) (rollback-wrapped)
**Live DB Status:** `BLOCKED` (no `psql`/`supabase` CLI or live Supabase credentials in this VM — migration and tests are authored and ready for staging review/execution, NOT executed against production).

---

## 1. Schema Design (Zero Duplication, Zero Gameplay Packets)

| Logical Entity | Physical Object | Notes |
| :--- | :--- | :--- |
| `world_share_sessions` | View (`security_invoker = true`) over `public.world_sessions` | Extended with `updated_at`, `protocol_version`, `relay_allocation_id`, `relay_region` |
| `world_share_invitations` | View (`security_invoker = true`) over `public.world_invitations` | Extended with `invite_secret_hash` (unique 64-char SHA-256 hex), `party_id` FK, `consumed_at` |
| `world_share_members` | View (`security_invoker = true`) over `public.world_session_guests` | Connected/historical guest metadata |
| `world_share_events` | View (`security_invoker = true`) over `public.world_session_events` | Audit trail only |
| `relay_allocations` | New table `public.relay_allocations` | Relay endpoint, region, TLS flag, protocol version, status, limits, timestamps (no secrets / no host IP) |
| `join_authorizations` | New table `public.join_authorizations` | One-time `ticket_hash` (64-char SHA-256 hex), `protocol_version`, 2-minute default expiry, `status` check |

---

## 2. Row-Level Security Policies (Deny-by-Default)

- **All direct writes revoked** from `anon` and `authenticated` on `world_sessions`, `world_invitations`, `world_session_guests`, `world_session_events`, `relay_allocations`, and `join_authorizations`.
- All mutations execute exclusively through trusted `service_role` backend endpoints / atomic RPCs.
- `relay_allocations_select_participant`: readable only by `host_uid` or active (`joining`/`connected`) guest.
- `join_authorizations_select_participant`: readable only by `host_uid` or `guest_uid`.
- Non-recursive `SECURITY DEFINER` helper `public.is_world_session_host(uuid, uuid)` locks `search_path = public, pg_temp`.

---

## 3. Atomic `SECURITY DEFINER` RPCs (`service_role` ONLY)

All RPCs lock `search_path = public, pg_temp` and revoke `EXECUTE` from `public`, `anon`, and `authenticated`:
1. `revoke_all_world_invitations(p_session_id, p_host_uid)` — verifies host ownership, revokes pending invites and issued join authorizations, logs audit event.
2. `consume_join_authorization_atomic(p_ticket_hash, p_guest_uid, p_expected_protocol)` — `FOR UPDATE` row lock, verifies guest identity, replay status, expiry, protocol version, active session, pause flag, block check, friend/party check, and capacity before atomically consuming the ticket and invitation.
3. `expire_stale_world_share_resources()` — expires stale sessions, allocations, and join authorizations in one pass.

---

## 4. Verification Note

`supabase/tests/phase9_world_share_rls_tests.sql` verifies ALLOW and DENY cases for host, invited friend, uninvited stranger, blocked user, direct write denial, RPC execute denial, wrong guest UID, replay rejection, and non-host revoke denial. It is **NOT** executed yet in this VM (`BLOCKED` awaiting staging Postgres/Supabase).
