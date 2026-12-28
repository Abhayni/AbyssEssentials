# Abyss Essentials — Phase 8 Database & RLS Report

**Migration File:** [20261227_phase8_social_system.sql](supabase/migrations/20261227_phase8_social_system.sql)  
**RLS Test Script:** [phase8_rls_tests.sql](supabase/tests/phase8_rls_tests.sql)  
**Execution Status:** **NOT APPLIED TO PRODUCTION** *(and not executed locally — no `psql`/`supabase` CLI in this VM).*

---

## 1. Compatibility With Existing Migrations

- `20261227_phase33_world_hosting.sql` — untouched (`world_sessions`, `world_invitations`, `world_session_guests`, `world_session_events`).
- `20261227_phase34_parties_and_fks.sql` — preserved (`parties`, `party_members`, `party_invites`, `are_abyss_friends`, `is_abyss_blocked`, `is_party_member`).
- Phase 8 migration is **strictly additive / idempotent** (`CREATE TABLE IF NOT EXISTS`, `ALTER TABLE ... ADD COLUMN IF NOT EXISTS`, policy existence checks, **zero `DROP` statements**).
- **Zero table duplication:** Creates view `public.party_invitations` (`security_invoker = true`) aliasing the existing `public.party_invites` table rather than creating a second table.

---

## 2. Logical Entities & Schema Summary (`13` Entities)

| Entity | Backing Object | Key Constraints & Indexes |
| --- | --- | --- |
| `profiles` | Extended table | PK `id → auth.users(id)`; unique `username` (`3..32`); added `display_name`, `avatar_url` (`^https://`, `<=512`), `bio` (`<=240`), `status_text` (`<=80`), `privacy_settings` jsonb, `last_active_at`, `deleted_at`; lower-case search indexes. |
| `friend_requests` | New table | PK `id`; FK `from_uid`/`to_uid`; `status in (pending,accepted,rejected,canceled,expired)`; `from_uid <> to_uid`; **partial unique index** on `(least, greatest)` where `status='pending'`; `expires_at` default `+14d`. |
| `friendships` | Ensured table | PK `(user_a, user_b)`; `CHECK (user_a < user_b)` canonical ordering; index on `user_b`. |
| `user_blocks` | Ensured table | PK `(blocker_id, blocked_id)`; `blocker_id <> blocked_id`; index on `blocked_id`. |
| `conversations` | New table | PK `id`; `pair_key` UNIQUE (`<least>\|<greatest>`) for deterministic DM reuse; FK `last_message_id → messages(id)`; recency index. |
| `conversation_members` | New table | PK `(conversation_id, user_id)`; `last_read_message_id`, `last_read_at`, `muted`, `left_at`; user lookup index. |
| `messages` | New table | PK `id`; FK `conversation_id`/`sender_id`; unique `(sender_id, client_msg_id)` for idempotency; `body` `1..2000` trimmed; soft-delete `deleted_at`; cursor index `(conversation_id, created_at desc, id desc)`. |
| `message_receipts` | New table | PK `(message_id, user_id)`; `status in (sent,delivered,read)`; `delivered_at`, `read_at`; user status index. |
| `parties` | Extended table | Added `max_members` (`2..16`, default `8`), `status in (active,full,disbanded,expired,recovering)`, `server_ip`, `updated_at`. |
| `party_members` | Existing table | PK `(party_id, user_id)`; non-recursive lookup via `is_party_member(...)`. |
| `party_invitations` | View over `party_invites` | `security_invoker = true`; unique partial index `(party_id, to_uid)` where `status='pending'`. |
| `social_notifications` | New table | PK `id`; enum `kind` (9 social types); unique `(recipient_id, dedupe_key)`; unread partial index `(recipient_id, created_at desc) where read_at is null`. |
| `user_presence` | New table | PK `(user_id, device_id)` (multi-device); `status in (online,away,offline,in_minecraft,in_world,in_party)`; `expires_at` default `+2m`; active index. |

---

## 3. Safe `SECURITY DEFINER` Functions (`search_path = public`)

| Function | Execute Grants | Purpose |
| --- | --- | --- |
| `is_conversation_member(p_conv_id, p_uid)` | `authenticated`, `service_role` | Prevents recursive RLS lookups on `conversation_members` / `conversations` / `messages`. |
| `can_view_presence(p_target_uid, p_viewer_uid)` | `authenticated`, `service_role` | Enforces self / non-blocked / friend / `showOnlineStatus` privacy check inside RLS. |
| `accept_friend_request_atomic(p_request_id, p_actor_uid)` | **`service_role` ONLY** | Row-locks request (`FOR UPDATE`), checks recipient, expiry, and blocks, marks accepted, and inserts canonical friendship atomically. |
| `cleanup_stale_social_state()` | **`service_role` ONLY** | Expires stale friend requests, party invites, abandoned/expired parties, and stale online presence rows. |

---

## 4. Row-Level Security (RLS) Matrix

All social tables have `ENABLE ROW LEVEL SECURITY`.

- **`profiles`:** `SELECT` allowed for self or non-deleted, non-blocked users. `UPDATE` restricted to own row **and column-level grants only** (`display_name`, `avatar_url`, `bio`, `status_text`, `privacy_settings`, `last_active_at`) — prevents direct `id`, `username`, or `deleted_at` tampering.
- **`friendships`:** `SELECT` own rows only; direct client `INSERT`/`UPDATE`/`DELETE` revoked.
- **`user_blocks`:** `SELECT` own blocker rows only; direct client writes revoked.
- **`friend_requests`:** `SELECT` where `from_uid = auth.uid()` or `to_uid = auth.uid()`; direct client writes revoked.
- **`conversations` / `conversation_members`:** `SELECT` strictly via `is_conversation_member(...)` (non-recursive); direct client writes revoked.
- **`messages`:** `SELECT` strictly for conversation members; `INSERT` allowed only with `sender_id = auth.uid()` AND membership; `UPDATE`/`DELETE` revoked.
- **`message_receipts`:** `SELECT` only for recipient or members of the message's conversation; direct client writes revoked.
- **`social_notifications`:** `SELECT` recipient only; direct client writes revoked.
- **`user_presence`:** `SELECT` strictly via `can_view_presence(...)`; direct client writes revoked.

---

## 5. Verification Status

- **SQL Static Review:** Verified syntax structure, `IF NOT EXISTS` idempotency, locked `search_path = public`, zero `DROP` statements, and alignment with Phases 3.3–3.4 tables.
- **Live Postgres Execution (`phase8_rls_tests.sql`):** **`BLOCKED`** — neither `psql` nor `supabase` CLI is installed in this VM and no staging Postgres URL is configured. Run it in a staging Supabase database (`ROLLBACK`-wrapped) before applying the migration.
