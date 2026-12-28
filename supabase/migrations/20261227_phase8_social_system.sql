-- Abyss Essentials Phase 8 — Complete Social System (Friends, Blocks, Privacy, Chat, Parties, Notifications, Presence)
-- Strictly additive / idempotent (IF NOT EXISTS, no DROP statements, preserves Phases 1–7).
-- Verified against existing migrations:
--   20261227_phase33_world_hosting.sql (world_sessions, world_invitations, world_session_guests, world_session_events)
--   20261227_phase34_parties_and_fks.sql (parties, party_members, party_invites, are_abyss_friends, is_abyss_blocked, is_party_member)
--   External AbyssBackend base: public.profiles(id), public.friendships(user_a, user_b), public.user_blocks(blocker_id, blocked_id)
-- DO NOT APPLY TO PRODUCTION WITHOUT EXPLICIT APPROVAL.

create extension if not exists pgcrypto;

-- ─── 1. Ensure Core Tables Exist & Extend Profiles Safely ────────────────────
create table if not exists public.profiles (
  id uuid primary key references auth.users(id) on delete cascade,
  username text not null unique check (char_length(username) between 3 and 32),
  mc_uuid text,
  created_at timestamptz not null default now()
);

alter table public.profiles add column if not exists display_name text check (display_name is null or char_length(display_name) between 1 and 48);
alter table public.profiles add column if not exists avatar_url text check (avatar_url is null or (char_length(avatar_url) <= 512 and avatar_url ~ '^https://'));
alter table public.profiles add column if not exists bio text not null default '' check (char_length(bio) <= 240);
alter table public.profiles add column if not exists status_text text not null default '' check (char_length(status_text) <= 80);
alter table public.profiles add column if not exists privacy_settings jsonb not null default '{"friendRequests":"all","privateMessages":"friends","partyInvites":"friends","showOnlineStatus":true,"showLastSeen":true,"profileVisibility":"public"}'::jsonb;
alter table public.profiles add column if not exists last_active_at timestamptz not null default now();
alter table public.profiles add column if not exists deleted_at timestamptz;

create index if not exists idx_profiles_username_lower on public.profiles (lower(username));
create index if not exists idx_profiles_display_name_lower on public.profiles (lower(display_name)) where display_name is not null;

create table if not exists public.friendships (
  user_a uuid not null references public.profiles(id) on delete cascade,
  user_b uuid not null references public.profiles(id) on delete cascade,
  created_at timestamptz not null default now(),
  primary key (user_a, user_b),
  constraint chk_friendships_order check (user_a < user_b)
);
create index if not exists idx_friendships_user_b on public.friendships (user_b);

create table if not exists public.user_blocks (
  blocker_id uuid not null references public.profiles(id) on delete cascade,
  blocked_id uuid not null references public.profiles(id) on delete cascade,
  reason text not null default '' check (char_length(reason) <= 120),
  created_at timestamptz not null default now(),
  primary key (blocker_id, blocked_id),
  constraint chk_user_blocks_not_self check (blocker_id <> blocked_id)
);
create index if not exists idx_user_blocks_blocked_id on public.user_blocks (blocked_id);

-- ─── 2. Friend Requests ──────────────────────────────────────────────────────
create table if not exists public.friend_requests (
  id uuid primary key default gen_random_uuid(),
  from_uid uuid not null references public.profiles(id) on delete cascade,
  to_uid uuid not null references public.profiles(id) on delete cascade,
  status text not null default 'pending' check (status in ('pending', 'accepted', 'rejected', 'canceled', 'expired')),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  expires_at timestamptz not null default (now() + interval '14 days'),
  responded_at timestamptz,
  constraint chk_friend_requests_not_self check (from_uid <> to_uid)
);

create unique index if not exists idx_friend_requests_unique_pending_pair
  on public.friend_requests (least(from_uid, to_uid), greatest(from_uid, to_uid))
  where status = 'pending';
create index if not exists idx_friend_requests_to_pending
  on public.friend_requests (to_uid, created_at desc)
  where status = 'pending';
create index if not exists idx_friend_requests_from_pending
  on public.friend_requests (from_uid, created_at desc)
  where status = 'pending';

-- ─── 3. Private Chat: Conversations, Members, Messages, Receipts ─────────────
create table if not exists public.conversations (
  id uuid primary key default gen_random_uuid(),
  kind text not null default 'dm' check (kind in ('dm')),
  pair_key text unique, -- deterministic "<least_uuid>|<greatest_uuid>" for DM reuse
  last_message_id uuid,
  last_message_at timestamptz,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create index if not exists idx_conversations_last_msg on public.conversations (last_message_at desc nulls last);

create table if not exists public.conversation_members (
  conversation_id uuid not null references public.conversations(id) on delete cascade,
  user_id uuid not null references public.profiles(id) on delete cascade,
  last_read_message_id uuid,
  last_read_at timestamptz,
  muted boolean not null default false,
  joined_at timestamptz not null default now(),
  left_at timestamptz,
  primary key (conversation_id, user_id)
);
create index if not exists idx_conversation_members_user on public.conversation_members (user_id, conversation_id);

create table if not exists public.messages (
  id uuid primary key default gen_random_uuid(),
  conversation_id uuid not null references public.conversations(id) on delete cascade,
  sender_id uuid not null references public.profiles(id) on delete cascade,
  client_msg_id text check (client_msg_id is null or char_length(client_msg_id) between 1 and 64),
  body text not null check (char_length(btrim(body)) between 1 and 2000),
  deleted_at timestamptz,
  created_at timestamptz not null default now()
);
create unique index if not exists idx_messages_sender_client_id
  on public.messages (sender_id, client_msg_id)
  where client_msg_id is not null;
create index if not exists idx_messages_conv_cursor
  on public.messages (conversation_id, created_at desc, id desc);

create table if not exists public.message_receipts (
  message_id uuid not null references public.messages(id) on delete cascade,
  user_id uuid not null references public.profiles(id) on delete cascade,
  status text not null default 'sent' check (status in ('sent', 'delivered', 'read')),
  delivered_at timestamptz,
  read_at timestamptz,
  updated_at timestamptz not null default now(),
  primary key (message_id, user_id)
);
create index if not exists idx_message_receipts_user on public.message_receipts (user_id, status);

-- Attach deferred FK for conversations.last_message_id if absent
do $$
begin
  if not exists (select 1 from pg_constraint where conname = 'fk_conversations_last_message') then
    alter table public.conversations
      add constraint fk_conversations_last_message
      foreign key (last_message_id) references public.messages(id) on delete set null;
  end if;
end $$;

-- ─── 4. Parties Extensions (Zero Duplication of party_invites) ──────────────
alter table public.parties add column if not exists max_members integer not null default 8 check (max_members between 2 and 16);
alter table public.parties add column if not exists status text not null default 'active' check (status in ('active', 'full', 'disbanded', 'expired', 'recovering'));
alter table public.parties add column if not exists server_ip text;
alter table public.parties add column if not exists updated_at timestamptz not null default now();

create unique index if not exists idx_party_invites_unique_pending
  on public.party_invites (party_id, to_uid)
  where status = 'pending';

-- Logical alias matching spec naming without duplicating party_invites
create or replace view public.party_invitations
  with (security_invoker = true) as
  select id, party_id, from_uid, to_uid, status, created_at, expires_at
    from public.party_invites;

-- ─── 5. Social Notifications ─────────────────────────────────────────────────
create table if not exists public.social_notifications (
  id uuid primary key default gen_random_uuid(),
  recipient_id uuid not null references public.profiles(id) on delete cascade,
  actor_id uuid references public.profiles(id) on delete set null,
  kind text not null check (kind in (
    'friend_request_received', 'friend_request_accepted', 'message_created',
    'party_invitation_received', 'party_member_joined', 'party_member_left',
    'party_member_removed', 'party_leader_changed', 'party_disbanded'
  )),
  entity_id text not null default '',
  title text not null check (char_length(title) between 1 and 80),
  body text not null default '' check (char_length(body) <= 240),
  dedupe_key text,
  read_at timestamptz,
  created_at timestamptz not null default now()
);
create unique index if not exists idx_social_notifications_dedupe
  on public.social_notifications (recipient_id, dedupe_key)
  where dedupe_key is not null;
create index if not exists idx_social_notifications_recipient_unread
  on public.social_notifications (recipient_id, created_at desc)
  where read_at is null;

-- ─── 6. Multi-Device Presence ────────────────────────────────────────────────
create table if not exists public.user_presence (
  user_id uuid not null references public.profiles(id) on delete cascade,
  device_id text not null default 'default' check (char_length(device_id) between 1 and 64),
  status text not null default 'online' check (status in ('online', 'away', 'offline', 'in_minecraft', 'in_world', 'in_party')),
  mc_version text check (mc_version is null or char_length(mc_version) <= 32),
  activity text not null default '' check (char_length(activity) <= 64),
  last_heartbeat_at timestamptz not null default now(),
  expires_at timestamptz not null default (now() + interval '2 minutes'),
  primary key (user_id, device_id)
);
create index if not exists idx_user_presence_active on public.user_presence (expires_at) where status <> 'offline';

-- ─── 7. Safe SECURITY DEFINER Helpers (search_path locked) ───────────────────
create or replace function public.is_conversation_member(p_conv_id uuid, p_uid uuid)
returns boolean
language sql
stable
security definer
set search_path = public
as $$
  select p_conv_id is not null
     and p_uid is not null
     and exists (
       select 1 from public.conversation_members cm
        where cm.conversation_id = p_conv_id
          and cm.user_id = p_uid
          and cm.left_at is null
     );
$$;

create or replace function public.can_view_presence(p_target_uid uuid, p_viewer_uid uuid)
returns boolean
language sql
stable
security definer
set search_path = public
as $$
  select p_target_uid = p_viewer_uid
     or (
       not public.is_abyss_blocked(p_target_uid, p_viewer_uid)
       and public.are_abyss_friends(p_target_uid, p_viewer_uid)
       and coalesce((
         select (p.privacy_settings ->> 'showOnlineStatus')::boolean
           from public.profiles p where p.id = p_target_uid and p.deleted_at is null
       ), true)
     );
$$;

-- Atomic friend request acceptance (locks row, verifies recipient, blocks, creates friendship).
create or replace function public.accept_friend_request_atomic(p_request_id uuid, p_actor_uid uuid)
returns uuid
language plpgsql
security definer
set search_path = public
as $$
declare
  v_req public.friend_requests%rowtype;
begin
  select * into v_req
    from public.friend_requests
   where id = p_request_id
   for update;

  if not found then
    raise exception 'FRIEND_REQUEST_NOT_FOUND';
  end if;
  if v_req.to_uid <> p_actor_uid then
    raise exception 'FORBIDDEN';
  end if;
  if v_req.status <> 'pending' or v_req.expires_at <= now() then
    update public.friend_requests set status = 'expired', updated_at = now()
     where id = p_request_id and status = 'pending' and expires_at <= now();
    raise exception 'FRIEND_REQUEST_EXPIRED';
  end if;
  if public.is_abyss_blocked(v_req.from_uid, v_req.to_uid) then
    raise exception 'USER_BLOCKED';
  end if;

  update public.friend_requests
     set status = 'accepted', responded_at = now(), updated_at = now()
   where id = p_request_id;

  insert into public.friendships (user_a, user_b)
  values (least(v_req.from_uid, v_req.to_uid), greatest(v_req.from_uid, v_req.to_uid))
  on conflict (user_a, user_b) do nothing;

  return v_req.from_uid;
end;
$$;

-- Periodic cleanup (schedule via pg_cron or backend sweeper; service_role ONLY)
create or replace function public.cleanup_stale_social_state()
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
  v_req integer := 0;
  v_pinv integer := 0;
  v_parties integer := 0;
  v_pres integer := 0;
begin
  update public.friend_requests
     set status = 'expired', updated_at = now()
   where status = 'pending' and expires_at <= now();
  get diagnostics v_req = row_count;

  update public.party_invites
     set status = 'expired'
   where status = 'pending' and expires_at <= now();
  get diagnostics v_pinv = row_count;

  update public.parties
     set status = 'expired', updated_at = now()
   where status in ('active', 'full', 'recovering')
     and (expires_at <= now() or not exists (
       select 1 from public.party_members pm where pm.party_id = parties.id
     ));
  get diagnostics v_parties = row_count;

  update public.user_presence
     set status = 'offline'
   where status <> 'offline' and expires_at <= now();
  get diagnostics v_pres = row_count;

  return jsonb_build_object(
    'expiredFriendRequests', v_req,
    'expiredPartyInvites', v_pinv,
    'expiredParties', v_parties,
    'offlinedPresence', v_pres
  );
end;
$$;

revoke execute on function public.is_conversation_member(uuid, uuid) from public, anon;
revoke execute on function public.can_view_presence(uuid, uuid) from public, anon;
revoke execute on function public.accept_friend_request_atomic(uuid, uuid) from public, anon, authenticated;
revoke execute on function public.cleanup_stale_social_state() from public, anon, authenticated;
grant execute on function public.is_conversation_member(uuid, uuid) to authenticated, service_role;
grant execute on function public.can_view_presence(uuid, uuid) to authenticated, service_role;
grant execute on function public.accept_friend_request_atomic(uuid, uuid) to service_role;
grant execute on function public.cleanup_stale_social_state() to service_role;

-- ─── 8. Row-Level Security (RLS) on Every Social Table ───────────────────────
alter table public.profiles enable row level security;
alter table public.friendships enable row level security;
alter table public.user_blocks enable row level security;
alter table public.friend_requests enable row level security;
alter table public.conversations enable row level security;
alter table public.conversation_members enable row level security;
alter table public.messages enable row level security;
alter table public.message_receipts enable row level security;
alter table public.social_notifications enable row level security;
alter table public.user_presence enable row level security;

-- Helper drop-free idempotent policy creation
do $$
begin
  if not exists (select 1 from pg_policies where tablename = 'profiles' and policyname = 'profiles_select_safe') then
    create policy profiles_select_safe on public.profiles for select to authenticated
      using (
        id = (select auth.uid())
        or (deleted_at is null and not public.is_abyss_blocked(id, (select auth.uid())))
      );
  end if;
  if not exists (select 1 from pg_policies where tablename = 'profiles' and policyname = 'profiles_update_own') then
    create policy profiles_update_own on public.profiles for update to authenticated
      using (id = (select auth.uid()))
      with check (id = (select auth.uid()));
  end if;
  if not exists (select 1 from pg_policies where tablename = 'friendships' and policyname = 'friendships_select_own') then
    create policy friendships_select_own on public.friendships for select to authenticated
      using (user_a = (select auth.uid()) or user_b = (select auth.uid()));
  end if;
  if not exists (select 1 from pg_policies where tablename = 'user_blocks' and policyname = 'user_blocks_select_own') then
    create policy user_blocks_select_own on public.user_blocks for select to authenticated
      using (blocker_id = (select auth.uid()));
  end if;
  if not exists (select 1 from pg_policies where tablename = 'friend_requests' and policyname = 'friend_requests_select_participant') then
    create policy friend_requests_select_participant on public.friend_requests for select to authenticated
      using (from_uid = (select auth.uid()) or to_uid = (select auth.uid()));
  end if;
  if not exists (select 1 from pg_policies where tablename = 'conversations' and policyname = 'conversations_select_member') then
    create policy conversations_select_member on public.conversations for select to authenticated
      using (public.is_conversation_member(conversations.id, (select auth.uid())));
  end if;
  if not exists (select 1 from pg_policies where tablename = 'conversation_members' and policyname = 'conversation_members_select_member') then
    create policy conversation_members_select_member on public.conversation_members for select to authenticated
      using (user_id = (select auth.uid()) or public.is_conversation_member(conversation_members.conversation_id, (select auth.uid())));
  end if;
  if not exists (select 1 from pg_policies where tablename = 'messages' and policyname = 'messages_select_member') then
    create policy messages_select_member on public.messages for select to authenticated
      using (public.is_conversation_member(messages.conversation_id, (select auth.uid())));
  end if;
  if not exists (select 1 from pg_policies where tablename = 'messages' and policyname = 'messages_insert_member') then
    create policy messages_insert_member on public.messages for insert to authenticated
      with check (
        sender_id = (select auth.uid())
        and public.is_conversation_member(messages.conversation_id, (select auth.uid()))
      );
  end if;
  if not exists (select 1 from pg_policies where tablename = 'message_receipts' and policyname = 'message_receipts_select_member') then
    create policy message_receipts_select_member on public.message_receipts for select to authenticated
      using (
        user_id = (select auth.uid())
        or exists (
          select 1 from public.messages m
           where m.id = message_receipts.message_id
             and public.is_conversation_member(m.conversation_id, (select auth.uid()))
        )
      );
  end if;
  if not exists (select 1 from pg_policies where tablename = 'social_notifications' and policyname = 'social_notifications_select_own') then
    create policy social_notifications_select_own on public.social_notifications for select to authenticated
      using (recipient_id = (select auth.uid()));
  end if;
  if not exists (select 1 from pg_policies where tablename = 'user_presence' and policyname = 'user_presence_select_allowed') then
    create policy user_presence_select_allowed on public.user_presence for select to authenticated
      using (public.can_view_presence(user_presence.user_id, (select auth.uid())));
  end if;
end $$;

-- Lock down direct client mutations: all sensitive social writes go through authenticated backend (service_role)
revoke insert, update, delete on public.friendships from anon, authenticated;
revoke insert, update, delete on public.user_blocks from anon, authenticated;
revoke insert, update, delete on public.friend_requests from anon, authenticated;
revoke insert, update, delete on public.conversations from anon, authenticated;
revoke insert, update, delete on public.conversation_members from anon, authenticated;
revoke update, delete on public.messages from anon, authenticated;
revoke insert, update, delete on public.message_receipts from anon, authenticated;
revoke insert, update, delete on public.social_notifications from anon, authenticated;
revoke insert, update, delete on public.user_presence from anon, authenticated;
-- Restrict direct profile updates to safe columns only (prevent id / username / deleted_at spoofing)
revoke update on public.profiles from anon, authenticated;
grant update (display_name, avatar_url, bio, status_text, privacy_settings, last_active_at) on public.profiles to authenticated;
