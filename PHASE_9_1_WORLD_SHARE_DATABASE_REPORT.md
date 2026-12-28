# PHASE 9.1 — WORLD SHARE DATABASE REPORT

**Migration Added:** [`supabase/migrations/20261228_phase9_1_world_share_rpcs.sql`](file:///home/antigravity/Abhayni/AbyssEssentials/supabase/migrations/20261228_phase9_1_world_share_rpcs.sql) (strictly additive, zero `DROP` statements, `service_role` ONLY).
**Verified Order (Verbatim on `postgres:16-alpine`):**
1. `20261227_phase33_world_hosting.sql`
2. `20261227_phase34_parties_and_fks.sql`
3. `20261227_phase8_social_system.sql`
4. `20261228_phase9_world_share.sql`
5. `20261228_phase8_5_social_rpcs.sql`
6. `20261228_phase9_1_world_share_rpcs.sql`

## 1. Atomic RPC Inventory (Zero Duplication)

**New in Phase 9.1 (`search_path = public, pg_temp`, `service_role` ONLY):**
- `create_world_session_atomic` — stops prior host sessions, closes allocations, revokes pending invites/tickets, inserts session + allocation + `'created'` event.
- `allocate_world_relay_atomic` — host-only upsert into `relay_allocations`, links `world_sessions.relay_allocation_id`.
- `register_world_host_atomic` — host-only, transitions allocation to `'host_connected'`, refreshes heartbeat, logs `'started'`.
- `register_world_guest_atomic` — authorized guest only, transitions `'connected'`/`'left'`, logs `'guest_joined'`/`'guest_left'`.
- `create_world_invitation_atomic` — host-only, friend/block/party/duplicate validation, stores SHA-256 `invite_secret_hash` only, logs `'invited'`.
- `revoke_world_invitation_atomic` — host-only, revokes invite + issued join tickets, logs `'revoked'`.
- `update_world_session_settings_atomic` — host-only, updates name/privacy/maxPlayers/joinsPaused + syncs allocation `max_connections`.
- `kick_world_guest_atomic` — host-only, kicks guest + revokes issued join tickets, logs `'guest_kicked'`.
- `terminate_world_session_atomic` — host-only, stops session, revokes pending invites/tickets, closes allocation, marks guests `'left'`, logs `'stopped'`.

**Reused from Phase 9 (NOT duplicated):**
- `consume_join_authorization_atomic(text, uuid, integer)`
- `revoke_all_world_invitations(uuid, uuid)`
- `expire_stale_world_share_resources()`

## 2. Plaintext Secret Guarantee
- Neither plaintext `inviteSecret` nor plaintext `joinTicket` is ever persisted; both are stored strictly as 64-character SHA-256 hex digests.
