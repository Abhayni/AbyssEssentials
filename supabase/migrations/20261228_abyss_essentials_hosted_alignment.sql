-- Abyss Essentials — Hosted Supabase Schema Alignment Migration (2026-12-28)
-- Target project: pxevwfkhrlesfsllsoqm (AbyssEssentials, ap-south-1, PostgreSQL 17.12)
-- Base migration already applied on target: 20261227083740_create_social_schema
--   public.users(id, email, abyss_id, username, username_key, created_at, mc_uuid, skin_url, invisible, share_server)
--   public.friend_requests(id, from_uid, to_uid, status, created_at)
--   public.friendships(user_low, user_high, created_at)
--   public.presence(user_id, status, source, heartbeat_at, server_ip, mc_version)
--   public.messages(id, from_uid, to_uid, body, created_at, read_at)
--   public.notifications(id, user_id, kind, title, body, created_at, read_at)
--
-- IMPORTANT:
--   - Strictly additive & idempotent (NO DROP statements, NO resets, preserves existing rows).
--   - Metadata ONLY: NEVER store Minecraft TCP gameplay packets in PostgreSQL/Supabase.
--   - All writes to world_* and party_* tables MUST flow through service_role backend only.
--   - Note: Phase 8 / 8.5 / 9 / 9.1 / 9.2.1 migration files do not exist in AbyssEssentials or AbyssBackend.

create extension if not exists pgcrypto;

-- ─────────────────────────────────────────────────────────────────────────────
-- 1. User Blocks table (missing from 20261227083740_create_social_schema)
-- ─────────────────────────────────────────────────────────────────────────────
create table if not exists public.user_blocks (
    blocker_id uuid not null references public.users(id) on delete cascade,
    blocked_id uuid not null references public.users(id) on delete cascade,
    created_at timestamptz not null default now(),
    primary key (blocker_id, blocked_id),
    constraint chk_user_blocks_not_self check (blocker_id <> blocked_id)
);

create index if not exists idx_user_blocks_blocked_id on public.user_blocks (blocked_id);

alter table public.user_blocks enable row level security;

drop policy if exists user_blocks_select_own on public.user_blocks;
create policy user_blocks_select_own
    on public.user_blocks for select to authenticated
    using (blocker_id = (select auth.uid()));

revoke insert, update, delete on public.user_blocks from anon, authenticated;
grant select on public.user_blocks to authenticated;

-- ─────────────────────────────────────────────────────────────────────────────
-- 2. RLS Policies for the 6 existing base social tables (fixes rls_enabled_no_policy)
--    All mutations remain restricted to trusted service_role backend.
-- ─────────────────────────────────────────────────────────────────────────────
alter table public.users enable row level security;
alter table public.friend_requests enable row level security;
alter table public.friendships enable row level security;
alter table public.presence enable row level security;
alter table public.messages enable row level security;
alter table public.notifications enable row level security;

-- Helper functions aligned to public.friendships(user_low, user_high) & public.user_blocks
create or replace function public.are_abyss_friends(u1 uuid, u2 uuid)
returns boolean
language sql
stable
security definer
set search_path = public
as $$
    select u1 is not null
       and u2 is not null
       and u1 <> u2
       and exists (
           select 1 from public.friendships f
            where f.user_low = least(u1, u2)
              and f.user_high = greatest(u1, u2)
       );
$$;

create or replace function public.is_abyss_blocked(u1 uuid, u2 uuid)
returns boolean
language sql
stable
security definer
set search_path = public
as $$
    select u1 is not null
       and u2 is not null
       and exists (
           select 1 from public.user_blocks b
            where (b.blocker_id = u1 and b.blocked_id = u2)
               or (b.blocker_id = u2 and b.blocked_id = u1)
       );
$$;

revoke execute on function public.are_abyss_friends(uuid, uuid) from public, anon;
revoke execute on function public.is_abyss_blocked(uuid, uuid) from public, anon;
grant execute on function public.are_abyss_friends(uuid, uuid) to authenticated, service_role;
grant execute on function public.is_abyss_blocked(uuid, uuid) to authenticated, service_role;

-- users: self can read own full row; friends can read non-email identity via backend/RPC.
drop policy if exists users_select_self on public.users;
create policy users_select_self
    on public.users for select to authenticated
    using (id = (select auth.uid()));

-- friend_requests: only sender or recipient
drop policy if exists friend_requests_select_participant on public.friend_requests;
create policy friend_requests_select_participant
    on public.friend_requests for select to authenticated
    using (from_uid = (select auth.uid()) or to_uid = (select auth.uid()));

-- friendships: only participants
drop policy if exists friendships_select_participant on public.friendships;
create policy friendships_select_participant
    on public.friendships for select to authenticated
    using (user_low = (select auth.uid()) or user_high = (select auth.uid()));

-- presence: self or verified unblocked friends (respecting users.invisible)
drop policy if exists presence_select_self_or_friend on public.presence;
create policy presence_select_self_or_friend
    on public.presence for select to authenticated
    using (
        user_id = (select auth.uid())
        or (
            public.are_abyss_friends((select auth.uid()), user_id)
            and not public.is_abyss_blocked((select auth.uid()), user_id)
            and exists (
                select 1 from public.users u
                 where u.id = presence.user_id
                   and u.invisible = false
            )
        )
    );

-- messages: STRICT private chat isolation — only sender or recipient
drop policy if exists messages_select_participant on public.messages;
create policy messages_select_participant
    on public.messages for select to authenticated
    using (from_uid = (select auth.uid()) or to_uid = (select auth.uid()));

-- notifications: strictly owner only
drop policy if exists notifications_select_own on public.notifications;
create policy notifications_select_own
    on public.notifications for select to authenticated
    using (user_id = (select auth.uid()));

-- Ensure direct client writes remain denied on all base social tables
revoke insert, update, delete on public.users from anon, authenticated;
revoke insert, update, delete on public.friend_requests from anon, authenticated;
revoke insert, update, delete on public.friendships from anon, authenticated;
revoke insert, update, delete on public.presence from anon, authenticated;
revoke insert, update, delete on public.messages from anon, authenticated;
revoke insert, update, delete on public.notifications from anon, authenticated;

-- ─────────────────────────────────────────────────────────────────────────────
-- 3. World Hosting Metadata Tables (FKs aligned to public.users(id))
-- ─────────────────────────────────────────────────────────────────────────────
create table if not exists public.world_sessions (
    id uuid primary key default gen_random_uuid(),
    host_uid uuid not null references public.users(id) on delete cascade,
    world_name text not null check (char_length(world_name) between 1 and 64),
    mc_version text not null check (char_length(mc_version) between 1 and 32),
    game_mode text not null default 'survival' check (game_mode in ('survival', 'creative', 'adventure', 'spectator')),
    allow_cheats boolean not null default false,
    privacy text not null default 'invite-only' check (privacy in ('invite-only', 'friends-only', 'public-friends')),
    connection_mode text not null default 'relay' check (connection_mode in ('direct', 'relay')),
    relay_host text,
    relay_guest_port integer check (relay_guest_port is null or relay_guest_port between 1 and 65535),
    max_players integer not null default 8 check (max_players between 2 and 16),
    joins_paused boolean not null default false,
    status text not null default 'starting' check (status in ('starting', 'active', 'paused', 'stopped', 'expired')),
    last_heartbeat_at timestamptz not null default now(),
    expires_at timestamptz not null default (now() + interval '4 hours'),
    created_at timestamptz not null default now(),
    stopped_at timestamptz
);

create index if not exists idx_world_sessions_host_uid on public.world_sessions (host_uid);
create index if not exists idx_world_sessions_active on public.world_sessions (status, expires_at)
    where status in ('starting', 'active', 'paused');

create table if not exists public.world_invitations (
    id uuid primary key default gen_random_uuid(),
    session_id uuid not null references public.world_sessions(id) on delete cascade,
    host_uid uuid not null references public.users(id) on delete cascade,
    recipient_uid uuid not null references public.users(id) on delete cascade,
    status text not null default 'pending' check (status in ('pending', 'accepted', 'declined', 'revoked', 'expired')),
    token_jti text not null unique,
    expires_at timestamptz not null default (now() + interval '30 minutes'),
    created_at timestamptz not null default now(),
    responded_at timestamptz,
    constraint chk_world_inv_not_self check (host_uid <> recipient_uid)
);

create index if not exists idx_world_invitations_session_id on public.world_invitations (session_id);
create index if not exists idx_world_invitations_recipient_pending on public.world_invitations (recipient_uid, expires_at)
    where status = 'pending';
create unique index if not exists idx_world_invitations_unique_pending on public.world_invitations (session_id, recipient_uid)
    where status = 'pending';

create table if not exists public.world_session_guests (
    id uuid primary key default gen_random_uuid(),
    session_id uuid not null references public.world_sessions(id) on delete cascade,
    guest_uid uuid not null references public.users(id) on delete cascade,
    mc_username text not null check (char_length(mc_username) between 1 and 32),
    state text not null default 'joining' check (state in ('joining', 'connected', 'left', 'kicked')),
    joined_at timestamptz not null default now(),
    left_at timestamptz,
    constraint uq_world_session_guest unique (session_id, guest_uid)
);

create index if not exists idx_world_session_guests_session_id on public.world_session_guests (session_id);
create index if not exists idx_world_session_guests_active on public.world_session_guests (session_id, guest_uid)
    where state in ('joining', 'connected');

create table if not exists public.world_session_events (
    id bigint generated always as identity primary key,
    session_id uuid not null references public.world_sessions(id) on delete cascade,
    actor_uid uuid not null references public.users(id) on delete cascade,
    event_type text not null check (event_type in (
        'created', 'started', 'paused', 'resumed', 'invited', 'revoked',
        'guest_joined', 'guest_left', 'guest_kicked', 'stopped', 'expired', 'rate_limited'
    )),
    detail jsonb not null default '{}'::jsonb,
    created_at timestamptz not null default now()
);

create index if not exists idx_world_session_events_session_id on public.world_session_events (session_id, created_at desc);

alter table public.world_sessions enable row level security;
alter table public.world_invitations enable row level security;
alter table public.world_session_guests enable row level security;
alter table public.world_session_events enable row level security;

drop policy if exists world_sessions_select_own on public.world_sessions;
create policy world_sessions_select_own
    on public.world_sessions for select to authenticated
    using (
        host_uid = (select auth.uid())
        or exists (
            select 1 from public.world_invitations wi
             where wi.session_id = world_sessions.id
               and wi.recipient_uid = (select auth.uid())
               and wi.status in ('pending', 'accepted')
               and wi.expires_at > now()
        )
    );

drop policy if exists world_invitations_select_participant on public.world_invitations;
create policy world_invitations_select_participant
    on public.world_invitations for select to authenticated
    using (host_uid = (select auth.uid()) or recipient_uid = (select auth.uid()));

drop policy if exists world_session_guests_select_participant on public.world_session_guests;
create policy world_session_guests_select_participant
    on public.world_session_guests for select to authenticated
    using (
        guest_uid = (select auth.uid())
        or exists (
            select 1 from public.world_sessions ws
             where ws.id = world_session_guests.session_id
               and ws.host_uid = (select auth.uid())
        )
    );

drop policy if exists world_session_events_select_host on public.world_session_events;
create policy world_session_events_select_host
    on public.world_session_events for select to authenticated
    using (
        exists (
            select 1 from public.world_sessions ws
             where ws.id = world_session_events.session_id
               and ws.host_uid = (select auth.uid())
        )
    );

revoke insert, update, delete on public.world_sessions from anon, authenticated;
revoke insert, update, delete on public.world_invitations from anon, authenticated;
revoke insert, update, delete on public.world_session_guests from anon, authenticated;
revoke insert, update, delete on public.world_session_events from anon, authenticated;

-- ─────────────────────────────────────────────────────────────────────────────
-- 4. Parties Metadata Tables (FKs aligned to public.users(id))
-- ─────────────────────────────────────────────────────────────────────────────
create table if not exists public.parties (
    id uuid primary key default gen_random_uuid(),
    leader_uid uuid not null references public.users(id) on delete cascade,
    created_at timestamptz not null default now(),
    expires_at timestamptz not null default (now() + interval '4 hours')
);
create index if not exists idx_parties_leader_uid on public.parties (leader_uid);

create table if not exists public.party_members (
    party_id uuid not null references public.parties(id) on delete cascade,
    user_id uuid not null references public.users(id) on delete cascade,
    joined_at timestamptz not null default now(),
    primary key (party_id, user_id)
);
create index if not exists idx_party_members_user_id on public.party_members (user_id);

create table if not exists public.party_invites (
    id uuid primary key default gen_random_uuid(),
    party_id uuid not null references public.parties(id) on delete cascade,
    from_uid uuid not null references public.users(id) on delete cascade,
    to_uid uuid not null references public.users(id) on delete cascade,
    status text not null default 'pending' check (status in ('pending', 'accepted', 'declined', 'canceled', 'expired')),
    created_at timestamptz not null default now(),
    expires_at timestamptz not null default (now() + interval '10 minutes'),
    constraint chk_party_inv_not_self check (from_uid <> to_uid)
);
create index if not exists idx_party_invites_to_pending on public.party_invites (to_uid, expires_at)
    where status = 'pending';

alter table public.parties enable row level security;
alter table public.party_members enable row level security;
alter table public.party_invites enable row level security;

-- Helper avoids recursive RLS policy evaluation on party_members
create or replace function public.is_party_member(p_party_id uuid, p_user_id uuid)
returns boolean
language sql
stable
security definer
set search_path = public
as $$
    select p_party_id is not null
       and p_user_id is not null
       and exists (
           select 1 from public.party_members pm
            where pm.party_id = p_party_id
              and pm.user_id = p_user_id
       );
$$;

revoke execute on function public.is_party_member(uuid, uuid) from public, anon;
grant execute on function public.is_party_member(uuid, uuid) to authenticated, service_role;

drop policy if exists parties_select_member on public.parties;
create policy parties_select_member
    on public.parties for select to authenticated
    using (
        leader_uid = (select auth.uid())
        or public.is_party_member(parties.id, (select auth.uid()))
    );

drop policy if exists party_members_select_same_party on public.party_members;
create policy party_members_select_same_party
    on public.party_members for select to authenticated
    using (
        user_id = (select auth.uid())
        or public.is_party_member(party_members.party_id, (select auth.uid()))
    );

drop policy if exists party_invites_select_participant on public.party_invites;
create policy party_invites_select_participant
    on public.party_invites for select to authenticated
    using (from_uid = (select auth.uid()) or to_uid = (select auth.uid()));

revoke insert, update, delete on public.parties from anon, authenticated;
revoke insert, update, delete on public.party_members from anon, authenticated;
revoke insert, update, delete on public.party_invites from anon, authenticated;

-- ─────────────────────────────────────────────────────────────────────────────
-- 5. Periodic Session Cleanup RPC (service_role only, locked search_path)
-- ─────────────────────────────────────────────────────────────────────────────
create or replace function public.expire_stale_world_sessions()
returns integer
language plpgsql
security definer
set search_path = public
as $$
declare
    affected integer;
begin
    update public.world_sessions
       set status = 'expired', stopped_at = now()
     where status in ('starting', 'active', 'paused')
       and (expires_at <= now() or last_heartbeat_at < now() - interval '3 minutes');
    get diagnostics affected = row_count;

    update public.world_invitations
       set status = 'expired'
     where status = 'pending'
       and (expires_at <= now() or exists (
           select 1 from public.world_sessions ws
            where ws.id = world_invitations.session_id
              and ws.status in ('stopped', 'expired')
       ));

    update public.party_invites
       set status = 'expired'
     where status = 'pending'
       and expires_at <= now();

    return affected;
end;
$$;

revoke execute on function public.expire_stale_world_sessions() from public, anon, authenticated;
grant execute on function public.expire_stale_world_sessions() to service_role;

-- Explicit read grants for authenticated role (subject to RLS above)
grant select on public.world_sessions, public.world_invitations, public.world_session_guests,
                public.world_session_events, public.parties, public.party_members, public.party_invites
    to authenticated;
