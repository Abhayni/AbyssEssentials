# PHASE 9.2.1 — DEPENDENCY GRAPH

**Audit Method:** Static cross-file `public.<object>` reference analysis via [`supabase/validate_migrations.mjs`](file:///home/antigravity/Abhayni/AbyssEssentials/supabase/validate_migrations.mjs).  
**Status:** `PASSED` (0 internal ordering violations; 3 documented external `AbyssBackend` base-table warnings).

## 1. Visual Dependency Graph

```mermaid
flowchart TD
    EXT["External: Abhayni/AbyssBackend<br/>20261225000001_abyss_schema.sql<br/>(profiles, friendships, user_blocks)"]
    P33["1. 20261227_phase33_world_hosting.sql<br/>(world_* tables, expire_stale_world_sessions)"]
    P34["2. 20261227_phase34_parties_and_fks.sql<br/>(parties, party_*, friend/block helpers)"]
    P8["3. 20261227_phase8_social_system.sql<br/>(social tables, IF NOT EXISTS base tables,<br/>party_invitations view, social helpers)"]
    P9["4. 2026122801_phase9_world_share.sql<br/>(relay_allocations, join_authorizations,<br/>world_share_* views, triggers, RPC helpers)"]
    P85["5. 2026122802_phase8_5_social_rpcs.sql<br/>(15 social RPCs + GRANT SELECT on 19 tables)"]
    P91["6. 2026122803_phase9_1_world_share_rpcs.sql<br/>(9 world-share RPCs)"]

    EXT -.->|"base tables (also IF NOT EXISTS in P8)"| P34
    P33 --> P34
    P34 --> P8
    P33 --> P9
    P34 --> P9
    P33 --> P85
    P34 --> P85
    P8 --> P85
    P9 --> P85
    P33 --> P91
    P34 --> P91
    P8 --> P91
    P9 --> P91
```

## 2. Exact Cross-File Dependency Edges

| Source Migration | Target Migration | Referenced `public.*` Objects | Conflict? |
| :--- | :--- | :--- | :--- |
| `20261227_phase34_parties_and_fks.sql` | `20261227_phase33_world_hosting.sql` | `world_invitations`, `world_session_events`, `world_session_guests`, `world_sessions` | No (P33 runs #1) |
| `20261227_phase34_parties_and_fks.sql` | External `AbyssBackend` *(re-declared `IF NOT EXISTS` in `20261227_phase8_social_system.sql`)* | `friendships`, `profiles`, `user_blocks` | Warning (`EXTERNAL_BASE_DEP`) — requires external `AbyssBackend` base migration in hosted Supabase or `phase8_5_local_shim.sql` in stock local Postgres |
| `20261227_phase8_social_system.sql` | `20261227_phase34_parties_and_fks.sql` | `are_abyss_friends`, `is_abyss_blocked`, `parties`, `party_invites`, `party_members` | No (P34 runs #2) |
| `2026122801_phase9_world_share.sql` | `20261227_phase33_world_hosting.sql` | `expire_stale_world_sessions`, `world_invitations`, `world_session_events`, `world_session_guests`, `world_sessions` | No (P33 runs #1) |
| `2026122801_phase9_world_share.sql` | `20261227_phase34_parties_and_fks.sql` | `are_abyss_friends`, `is_abyss_blocked`, `is_party_member`, `parties` | No (P34 runs #2) |
| `2026122802_phase8_5_social_rpcs.sql` | `20261227_phase33_world_hosting.sql` | `world_invitations`, `world_session_events`, `world_session_guests`, `world_sessions` | No (P33 runs #1) |
| `2026122802_phase8_5_social_rpcs.sql` | `20261227_phase34_parties_and_fks.sql` | `are_abyss_friends`, `is_abyss_blocked`, `parties`, `party_invites`, `party_members` | No (P34 runs #2) |
| `2026122802_phase8_5_social_rpcs.sql` | `20261227_phase8_social_system.sql` | `accept_friend_request_atomic`, `conversation_members`, `conversations`, `friend_requests`, `friendships`, `is_conversation_member`, `message_receipts`, `messages`, `profiles`, `social_notifications`, `user_blocks`, `user_presence` | No (P8 runs #3) |
| `2026122802_phase8_5_social_rpcs.sql` | `2026122801_phase9_world_share.sql` | `join_authorizations`, `relay_allocations` | **Previously conflicted** (fixed by rename `20261228` → `2026122801` / `2026122802`) |
| `2026122803_phase9_1_world_share_rpcs.sql` | `20261227_phase33_world_hosting.sql` | `world_invitations`, `world_session_events`, `world_session_guests`, `world_sessions` | No (P33 runs #1) |
| `2026122803_phase9_1_world_share_rpcs.sql` | `20261227_phase34_parties_and_fks.sql` | `are_abyss_friends`, `is_abyss_blocked`, `is_party_member` | No (P34 runs #2) |
| `2026122803_phase9_1_world_share_rpcs.sql` | `20261227_phase8_social_system.sql` | `profiles` | No (P8 runs #3) |
| `2026122803_phase9_1_world_share_rpcs.sql` | `2026122801_phase9_world_share.sql` | `is_world_session_host`, `join_authorizations`, `relay_allocations` | **Previously conflicted** (fixed by rename `20261228` → `2026122801` / `2026122803`) |

## 3. Exact Conflict That Existed Before Phase 9.2.1

Under the original `20261228_*` prefix, standard lexicographic migration runners (including `supabase db push`) executed:
1. `20261228_phase8_5_social_rpcs.sql` — **FAILED** on missing `public.relay_allocations` and `public.join_authorizations` (`GRANT SELECT` statements).
2. `20261228_phase9_1_world_share_rpcs.sql` — **FAILED** on missing `public.relay_allocations`, `public.join_authorizations`, and `public.is_world_session_host`.
3. `20261228_phase9_world_share.sql` — ran last, too late for both RPC files.

Why `phase8_5` depends on `phase9`: `2026122802_phase8_5_social_rpcs.sql` contains the consolidated least-privilege `GRANT SELECT` statements for all 19 tables, including Phase 9's `join_authorizations` and `relay_allocations`.

## 4. Secondary Hardening Observations (Non-Blocking Warnings)
8 older `SECURITY DEFINER` functions lock `search_path=public` rather than the stricter `public, pg_temp` used by Phases 8.5, 9, and 9.1:
- `20261227_phase33_world_hosting.sql`: `expire_stale_world_sessions`
- `20261227_phase34_parties_and_fks.sql`: `are_abyss_friends`, `is_abyss_blocked`, `is_party_member`
- `20261227_phase8_social_system.sql`: `is_conversation_member`, `can_view_presence`, `accept_friend_request_atomic`, `cleanup_stale_social_state`

Not modified in Phase 9.2.1 to preserve SQL bytes verbatim and keep scope strictly limited to ordering safety.
