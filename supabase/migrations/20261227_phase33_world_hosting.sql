-- Abyss Essentials Phase 3.3 — World Hosting Metadata Schema
-- IMPORTANT: Stores identity, friendship authorization, session metadata, invitations,
-- permissions, and audit events ONLY. NEVER store Minecraft TCP gameplay packets here.

create extension if not exists pgcrypto;

-- 1. Active / historical world hosting sessions
create table if not exists public.world_sessions (
    id uuid primary key default gen_random_uuid(),
    host_uid uuid not null,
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

-- 2. World invitations (short-lived, revocable, deduplicated per session+recipient)
create table if not exists public.world_invitations (
    id uuid primary key default gen_random_uuid(),
    session_id uuid not null references public.world_sessions (id) on delete cascade,
    host_uid uuid not null,
    recipient_uid uuid not null,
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

-- 3. Connected guests tracking (metadata only)
create table if not exists public.world_session_guests (
    id uuid primary key default gen_random_uuid(),
    session_id uuid not null references public.world_sessions (id) on delete cascade,
    guest_uid uuid not null,
    mc_username text not null check (char_length(mc_username) between 1 and 32),
    state text not null default 'joining' check (state in ('joining', 'connected', 'left', 'kicked')),
    joined_at timestamptz not null default now(),
    left_at timestamptz
);

create index if not exists idx_world_session_guests_session_id on public.world_session_guests (session_id);
create index if not exists idx_world_session_guests_active on public.world_session_guests (session_id, guest_uid)
    where state in ('joining', 'connected');

-- 4. Security & abuse audit events (join/leave/kick/revoke/rate-limit)
create table if not exists public.world_session_events (
    id bigint generated always as identity primary key,
    session_id uuid not null references public.world_sessions (id) on delete cascade,
    actor_uid uuid not null,
    event_type text not null check (event_type in (
        'created', 'started', 'paused', 'resumed', 'invited', 'revoked',
        'guest_joined', 'guest_left', 'guest_kicked', 'stopped', 'expired', 'rate_limited'
    )),
    detail jsonb not null default '{}'::jsonb,
    created_at timestamptz not null default now()
);

create index if not exists idx_world_session_events_session_id on public.world_session_events (session_id, created_at desc);

-- 5. Row-Level Security (RLS)
-- Clients may ONLY read their own host sessions, invitations sent to/by them, and guest rows for those sessions.
-- ALL mutations MUST run through trusted backend API / Edge Functions (service_role), never direct client writes.
alter table public.world_sessions enable row level security;
alter table public.world_invitations enable row level security;
alter table public.world_session_guests enable row level security;
alter table public.world_session_events enable row level security;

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

create policy world_invitations_select_participant
    on public.world_invitations for select to authenticated
    using (
        host_uid = (select auth.uid())
        or recipient_uid = (select auth.uid())
    );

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

create policy world_session_events_select_host
    on public.world_session_events for select to authenticated
    using (
        exists (
            select 1 from public.world_sessions ws
            where ws.id = world_session_events.session_id
              and ws.host_uid = (select auth.uid())
        )
    );

-- Explicit deny-all client writes: revoke insert/update/delete from anon and authenticated
revoke insert, update, delete on public.world_sessions from anon, authenticated;
revoke insert, update, delete on public.world_invitations from anon, authenticated;
revoke insert, update, delete on public.world_session_guests from anon, authenticated;
revoke insert, update, delete on public.world_session_events from anon, authenticated;

-- 6. Periodic cleanup helper (schedule via pg_cron or backend sweeper)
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
    return affected;
end;
$$;

-- Restrict SECURITY DEFINER cleanup function to backend service_role only (BUG-6 fix).
revoke execute on function public.expire_stale_world_sessions() from public, anon, authenticated;
grant execute on function public.expire_stale_world_sessions() to service_role;

-- Note: Attach host_uid / recipient_uid / guest_uid foreign keys to your live auth.users(id) or
-- public.profiles(id) table during Phase 3 deployment review. Friends-only / public-friends
-- session discovery must run through the Portal backend so friendship checks remain server-side.

