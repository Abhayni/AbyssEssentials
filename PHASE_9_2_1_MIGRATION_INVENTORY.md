# PHASE 9.2.1 — MIGRATION INVENTORY

**Audit Scope:** Static inspection of `/home/antigravity/Abhayni/AbyssEssentials/supabase/migrations/` (no database connections, no migration execution).  
**Status:** `PASSED`

## 1. Complete Chronological Inventory (Post-Correction)

| Order | Filename | Phase | Bytes | Lines | Git Status | SHA-256 |
| :--- | :--- | :--- | ---: | ---: | :--- | :--- |
| 1 | `supabase/migrations/20261227_phase33_world_hosting.sql` | Phase 33 | 8,244 | 172 | Committed & pushed (`6edff8b`) | `4c1fffa2e69916dac9a501be3fd92fd0bcb418cb2bfeda8e6fc80a05ef8c5d4c` |
| 2 | `supabase/migrations/20261227_phase34_parties_and_fks.sql` | Phase 34 | 6,626 | 156 | Committed & pushed (`6edff8b`, updated `de9ffc7`) | `2562ef77a112aba17dacdde1d6403a1cabd9fe320ae4502745fd98bee36ac709` |
| 3 | `supabase/migrations/20261227_phase8_social_system.sql` | Phase 8 | 21,175 | 408 | Untracked (`??`) | `7110bf2c6e7fad6f0b9e5e3015aea0644285065831f0ffa39674d31de6548bca` |
| 4 | `supabase/migrations/2026122801_phase9_world_share.sql` | Phase 9 | 15,612 | 376 | Untracked (`??`, renamed locally) | `d7e1a833626f1cd35dec93861c85921dcc34bb2fb392a4e2e3e011aed90e7b0a` |
| 5 | `supabase/migrations/2026122802_phase8_5_social_rpcs.sql` | Phase 8.5 | 36,697 | 983 | Untracked (`??`, renamed locally) | `98ae880650bf7a4ddb3aa8eef4bf28906ffc1401cad72766c7ea7974b445c5f8` |
| 6 | `supabase/migrations/2026122803_phase9_1_world_share_rpcs.sql` | Phase 9.1 | 22,762 | 564 | Untracked (`??`, renamed locally) | `f86ae5e51bfad84824b2436fdbe05cf2c432f4e1388a56076d9eb85a4ba93c68` |

> **Total:** 6 migration files, 19 tables (19/19 RLS-enabled), 5 views, 37 functions (36 `SECURITY DEFINER` + 1 trigger function `touch_world_share_updated_at`), 2 triggers, 21 RLS policies.
>
> *(Sum check — functions: `1 + 3 + 4 + 5 + 15 + 9 = 37`; `SECURITY DEFINER`: `1 + 3 + 4 + 4 + 15 + 9 = 36`.)*

## 2. Objects Defined per Migration

### 1. `20261227_phase33_world_hosting.sql` (Phase 33)
- **Extensions:** `pgcrypto`
- **Tables (4, all RLS-enabled):** `world_invitations`, `world_session_events`, `world_session_guests`, `world_sessions`
- **Views:** None
- **Functions (1, 1 `SECURITY DEFINER`):** `expire_stale_world_sessions` (`search_path=public`)
- **Triggers:** None
- **Policies (4):** `world_sessions_select_own`, `world_invitations_select_participant`, `world_session_guests_select_participant`, `world_session_events_select_host`

### 2. `20261227_phase34_parties_and_fks.sql` (Phase 34)
- **Extensions:** None
- **Tables (3, all RLS-enabled):** `parties`, `party_invites`, `party_members`
- **Views:** None
- **Functions (3, 3 `SECURITY DEFINER`):** `are_abyss_friends`, `is_abyss_blocked`, `is_party_member` (all `search_path=public`)
- **Triggers:** None
- **Policies (3):** `parties_select_member`, `party_members_select_same_party`, `party_invites_select_participant`

### 3. `20261227_phase8_social_system.sql` (Phase 8)
- **Extensions:** `pgcrypto`
- **Tables (10, all RLS-enabled):** `conversation_members`, `conversations`, `friend_requests`, `friendships`, `message_receipts`, `messages`, `profiles`, `social_notifications`, `user_blocks`, `user_presence`
  - *(Note: `profiles`, `friendships`, `user_blocks` use `CREATE TABLE IF NOT EXISTS` for standalone compatibility with external `Abhayni/AbyssBackend` base migration `20261225000001_abyss_schema.sql`.)*
- **Views (1):** `party_invitations`
- **Functions (4, 4 `SECURITY DEFINER`):** `accept_friend_request_atomic`, `can_view_presence`, `cleanup_stale_social_state`, `is_conversation_member` (all `search_path=public`)
- **Triggers:** None
- **Policies (12):** `profiles_select_safe`, `profiles_update_own`, `friendships_select_own`, `user_blocks_select_own`, `friend_requests_select_participant`, `conversations_select_member`, `conversation_members_select_member`, `messages_select_member`, `messages_insert_member`, `message_receipts_select_member`, `social_notifications_select_own`, `user_presence_select_allowed`

### 4. `2026122801_phase9_world_share.sql` (Phase 9)
- **Extensions:** `pgcrypto`
- **Tables (2, all RLS-enabled):** `join_authorizations`, `relay_allocations`
- **Views (4):** `world_share_events`, `world_share_invitations`, `world_share_members`, `world_share_sessions`
- **Functions (5, 4 `SECURITY DEFINER`):** `consume_join_authorization_atomic`, `expire_stale_world_share_resources`, `is_world_session_host`, `revoke_all_world_invitations`, `touch_world_share_updated_at`
- **Triggers (2):** `trg_relay_allocations_updated_at`, `trg_world_sessions_updated_at`
- **Policies (2):** `relay_allocations_select_participant`, `join_authorizations_select_participant`

### 5. `2026122802_phase8_5_social_rpcs.sql` (Phase 8.5)
- **Extensions:** None
- **Tables / Views / Triggers / Policies:** None (adds least-privilege `GRANT SELECT` grants across all 19 tables to `authenticated`)
- **Functions (15, 15 `SECURITY DEFINER`):** `block_user_atomic`, `create_party_atomic`, `delete_message_atomic`, `disband_party_atomic`, `invite_to_party_atomic`, `kick_party_member_atomic`, `leave_party_atomic`, `mark_conversation_read_atomic`, `mark_messages_delivered_atomic`, `open_dm_conversation_atomic`, `promote_party_member_atomic`, `respond_friend_request_atomic`, `respond_party_invite_atomic`, `send_dm_message_atomic`, `send_friend_request_atomic`

### 6. `2026122803_phase9_1_world_share_rpcs.sql` (Phase 9.1)
- **Extensions:** None
- **Tables / Views / Triggers / Policies:** None
- **Functions (9, 9 `SECURITY DEFINER`):** `allocate_world_relay_atomic`, `create_world_invitation_atomic`, `create_world_session_atomic`, `kick_world_guest_atomic`, `register_world_guest_atomic`, `register_world_host_atomic`, `revoke_world_invitation_atomic`, `terminate_world_session_atomic`, `update_world_session_settings_atomic`

## 3. Non-Migration SQL Files Excluded from `supabase/migrations/`
- `supabase/tests/phase8_5_local_shim.sql` — local `postgres:16-alpine` test shim only (**never** apply to Supabase Cloud/staging/production).
- `supabase/tests/phase8_rls_tests.sql` — rollback-wrapped RLS verification script.
- `supabase/tests/phase9_world_share_rls_tests.sql` — rollback-wrapped RLS verification script.
- `supabase/tests/phase9_1_rls_tests.sql` — rollback-wrapped RLS verification script.
