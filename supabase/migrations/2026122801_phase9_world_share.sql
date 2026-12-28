-- Abyss Essentials Phase 9 — World Sharing, Relay Allocations & One-Time Join Authorizations
-- Strictly additive / non-destructive (no DROP statements; reuses Phase 3.3 world_* tables).
-- IMPORTANT: Supabase stores identity, permissions, session metadata, invitations,
-- relay allocation metadata, and audit events ONLY.
-- NEVER store or transport Minecraft gameplay TCP packets through Supabase tables.

create extension if not exists pgcrypto;

-- 1. Extend existing public.world_sessions (zero duplication)
alter table public.world_sessions
    add column if not exists updated_at timestamptz not null default now(),
    add column if not exists protocol_version integer not null default 1 check (protocol_version between 1 and 16),
    add column if not exists relay_allocation_id uuid,
    add column if not exists relay_region text check (relay_region is null or char_length(relay_region) between 1 and 32);

-- 2. Extend existing public.world_invitations with hashed invite secrets & party binding
-- NOTE: Plaintext invite secrets are NEVER stored in the database; store SHA-256 hex digest only.
alter table public.world_invitations
    add column if not exists invite_secret_hash text check (invite_secret_hash is null or char_length(invite_secret_hash) = 64),
    add column if not exists party_id uuid references public.parties (id) on delete set null,
    add column if not exists consumed_at timestamptz;

create unique index if not exists idx_world_invitations_secret_hash
    on public.world_invitations (invite_secret_hash)
    where invite_secret_hash is not null;

-- 3. Relay allocations metadata (never stores secrets or host home IP)
create table if not exists public.relay_allocations (
    id uuid primary key default gen_random_uuid(),
    session_id uuid not null unique references public.world_sessions (id) on delete cascade,
    host_uid uuid not null,
    relay_host text not null check (char_length(relay_host) between 1 and 253),
    host_port integer not null check (host_port between 1 and 65535),
    guest_port integer not null check (guest_port between 1 and 65535),
    region text not null default 'bom' check (char_length(region) between 1 and 32),
    use_tls boolean not null default true,
    protocol_version integer not null default 1 check (protocol_version between 1 and 16),
    status text not null default 'allocated' check (status in ('allocated', 'host_connected', 'draining', 'closed', 'expired')),
    max_connections integer not null default 7 check (max_connections between 1 and 15),
    max_bytes_per_min bigint not null default 62914560 check (max_bytes_per_min between 1024 and 1073741824),
    allocated_at timestamptz not null default now(),
    expires_at timestamptz not null default (now() + interval '4 hours'),
    closed_at timestamptz,
    updated_at timestamptz not null default now()
);

create index if not exists idx_relay_allocations_host_uid on public.relay_allocations (host_uid);
create index if not exists idx_relay_allocations_active on public.relay_allocations (status, expires_at)
    where status in ('allocated', 'host_connected');

do $$
begin
    if not exists (
        select 1 from pg_constraint where conname = 'fk_world_sessions_relay_allocation'
    ) then
        alter table public.world_sessions
            add constraint fk_world_sessions_relay_allocation
            foreign key (relay_allocation_id)
            references public.relay_allocations (id)
            on delete set null;
    end if;
end $$;

-- 4. One-time join authorizations (single-use ticket hash; replay protected)
create table if not exists public.join_authorizations (
    id uuid primary key default gen_random_uuid(),
    session_id uuid not null references public.world_sessions (id) on delete cascade,
    invitation_id uuid not null references public.world_invitations (id) on delete cascade,
    host_uid uuid not null,
    guest_uid uuid not null,
    ticket_hash text not null unique check (char_length(ticket_hash) = 64),
    protocol_version integer not null default 1 check (protocol_version between 1 and 16),
    status text not null default 'issued' check (status in ('issued', 'consumed', 'revoked', 'expired')),
    expires_at timestamptz not null default (now() + interval '2 minutes'),
    created_at timestamptz not null default now(),
    consumed_at timestamptz,
    constraint chk_join_auth_not_self check (host_uid <> guest_uid)
);

create index if not exists idx_join_authorizations_session_id on public.join_authorizations (session_id);
create index if not exists idx_join_authorizations_guest_uid on public.join_authorizations (guest_uid);
create index if not exists idx_join_authorizations_active on public.join_authorizations (status, expires_at)
    where status = 'issued';

-- 5. Security-invoker logical alias views (align naming with Phase 9 spec without duplicating tables)
create or replace view public.world_share_sessions
    with (security_invoker = true) as
    select id, host_uid, world_name, mc_version, game_mode, allow_cheats, privacy,
           connection_mode, relay_host, relay_guest_port, relay_allocation_id, relay_region,
           protocol_version, max_players, joins_paused, status,
           last_heartbeat_at, expires_at, created_at, updated_at, stopped_at
      from public.world_sessions;

create or replace view public.world_share_invitations
    with (security_invoker = true) as
    select id, session_id, host_uid, recipient_uid, party_id, status,
           token_jti, invite_secret_hash, expires_at, created_at, responded_at, consumed_at
      from public.world_invitations;

create or replace view public.world_share_members
    with (security_invoker = true) as
    select id, session_id, guest_uid, mc_username, state, joined_at, left_at
      from public.world_session_guests;

create or replace view public.world_share_events
    with (security_invoker = true) as
    select id, session_id, actor_uid, event_type, detail, created_at
      from public.world_session_events;

grant select on public.world_share_sessions to authenticated;
grant select on public.world_share_invitations to authenticated;
grant select on public.world_share_members to authenticated;
grant select on public.world_share_events to authenticated;

-- 6. Non-recursive SECURITY DEFINER helper to avoid RLS cycles
create or replace function public.is_world_session_host(p_session_id uuid, p_uid uuid)
returns boolean
language sql
stable
security definer
set search_path = public, pg_temp
as $$
    select p_session_id is not null
       and p_uid is not null
       and exists (
           select 1 from public.world_sessions ws
            where ws.id = p_session_id
              and ws.host_uid = p_uid
       );
$$;

revoke execute on function public.is_world_session_host(uuid, uuid) from public, anon;
grant execute on function public.is_world_session_host(uuid, uuid) to authenticated, service_role;

-- 7. Row-Level Security (deny-by-default; ALL writes restricted to service_role backend)
alter table public.relay_allocations enable row level security;
alter table public.join_authorizations enable row level security;

revoke all on public.relay_allocations from anon, authenticated;
revoke all on public.join_authorizations from anon, authenticated;
grant select on public.relay_allocations to authenticated;
grant select on public.join_authorizations to authenticated;

drop policy if exists relay_allocations_select_participant on public.relay_allocations;
create policy relay_allocations_select_participant
    on public.relay_allocations for select to authenticated
    using (
        host_uid = (select auth.uid())
        or exists (
            select 1 from public.world_session_guests g
             where g.session_id = relay_allocations.session_id
               and g.guest_uid = (select auth.uid())
               and g.state in ('joining', 'connected')
        )
    );

drop policy if exists join_authorizations_select_participant on public.join_authorizations;
create policy join_authorizations_select_participant
    on public.join_authorizations for select to authenticated
    using (
        host_uid = (select auth.uid())
        or guest_uid = (select auth.uid())
    );

-- Explicitly prevent direct writes from anon/authenticated even if future grants drift
revoke insert, update, delete on public.relay_allocations from anon, authenticated;
revoke insert, update, delete on public.join_authorizations from anon, authenticated;

-- 8. Atomic service_role RPCs (locked search_path = public, pg_temp)

create or replace function public.revoke_all_world_invitations(
    p_session_id uuid,
    p_host_uid uuid
)
returns integer
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
    revoked_count integer;
begin
    if not public.is_world_session_host(p_session_id, p_host_uid) then
        raise exception 'FORBIDDEN_NOT_HOST' using errcode = '42501';
    end if;

    update public.world_invitations
       set status = 'revoked',
           responded_at = coalesce(responded_at, now())
     where session_id = p_session_id
       and status = 'pending';
    get diagnostics revoked_count = row_count;

    update public.join_authorizations
       set status = 'revoked'
     where session_id = p_session_id
       and status = 'issued';

    insert into public.world_session_events (session_id, actor_uid, event_type, detail)
    values (p_session_id, p_host_uid, 'revoked', jsonb_build_object('revokedCount', revoked_count, 'scope', 'all'));

    return revoked_count;
end;
$$;

create or replace function public.consume_join_authorization_atomic(
    p_ticket_hash text,
    p_guest_uid uuid,
    p_expected_protocol integer default 1
)
returns table (
    authorization_id uuid,
    session_id uuid,
    invitation_id uuid,
    host_uid uuid
)
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
    v_auth public.join_authorizations%rowtype;
    v_session public.world_sessions%rowtype;
    v_active_guests integer;
begin
    if p_ticket_hash is null or char_length(p_ticket_hash) <> 64 then
        raise exception 'INVALID_JOIN_TICKET' using errcode = '22023';
    end if;

    select * into v_auth
      from public.join_authorizations ja
     where ja.ticket_hash = p_ticket_hash
       for update;

    if not found then
        raise exception 'JOIN_TICKET_NOT_FOUND' using errcode = 'P0002';
    end if;
    if v_auth.guest_uid <> p_guest_uid then
        raise exception 'JOIN_TICKET_FORBIDDEN' using errcode = '42501';
    end if;
    if v_auth.status = 'consumed' then
        raise exception 'JOIN_TICKET_REPLAYED' using errcode = '22023';
    end if;
    if v_auth.status <> 'issued' then
        raise exception 'JOIN_TICKET_REVOKED' using errcode = '42501';
    end if;
    if v_auth.expires_at <= now() then
        update public.join_authorizations set status = 'expired' where id = v_auth.id;
        raise exception 'JOIN_TICKET_EXPIRED' using errcode = '22023';
    end if;
    if v_auth.protocol_version <> p_expected_protocol then
        raise exception 'PROTOCOL_VERSION_MISMATCH' using errcode = '22023';
    end if;

    select * into v_session
      from public.world_sessions ws
     where ws.id = v_auth.session_id
       for update;

    if not found or v_session.status not in ('starting', 'active') or v_session.expires_at <= now() then
        raise exception 'SESSION_UNAVAILABLE' using errcode = 'P0002';
    end if;
    if v_session.joins_paused then
        raise exception 'SESSION_PAUSED' using errcode = '55000';
    end if;
    if public.is_abyss_blocked(v_session.host_uid, p_guest_uid) then
        raise exception 'USER_BLOCKED' using errcode = '42501';
    end if;
    if not public.are_abyss_friends(v_session.host_uid, p_guest_uid)
       and not exists (
           select 1 from public.world_invitations wi
            where wi.id = v_auth.invitation_id
              and wi.party_id is not null
              and public.is_party_member(wi.party_id, p_guest_uid)
       ) then
        raise exception 'NOT_AUTHORIZED_FOR_WORLD' using errcode = '42501';
    end if;

    select count(*)::integer into v_active_guests
      from public.world_session_guests g
     where g.session_id = v_session.id
       and g.state in ('joining', 'connected')
       and g.guest_uid <> p_guest_uid;

    if v_active_guests >= greatest(1, v_session.max_players - 1) then
        raise exception 'SESSION_FULL' using errcode = '54000';
    end if;

    update public.join_authorizations
       set status = 'consumed',
           consumed_at = now()
     where id = v_auth.id;

    update public.world_invitations
       set status = 'accepted',
           responded_at = coalesce(responded_at, now()),
           consumed_at = coalesce(consumed_at, now())
     where id = v_auth.invitation_id;

    return query select v_auth.id, v_auth.session_id, v_auth.invitation_id, v_auth.host_uid;
end;
$$;

create or replace function public.expire_stale_world_share_resources()
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
    v_sessions integer;
    v_allocs integer;
    v_auths integer;
begin
    v_sessions := public.expire_stale_world_sessions();

    update public.relay_allocations
       set status = 'expired',
           closed_at = coalesce(closed_at, now()),
           updated_at = now()
     where status in ('allocated', 'host_connected')
       and (expires_at <= now() or exists (
           select 1 from public.world_sessions ws
            where ws.id = relay_allocations.session_id
              and ws.status in ('stopped', 'expired')
       ));
    get diagnostics v_allocs = row_count;

    update public.join_authorizations
       set status = 'expired'
     where status = 'issued'
       and (expires_at <= now() or exists (
           select 1 from public.world_sessions ws
            where ws.id = join_authorizations.session_id
              and ws.status in ('stopped', 'expired')
       ));
    get diagnostics v_auths = row_count;

    return jsonb_build_object(
        'expiredSessions', v_sessions,
        'expiredAllocations', v_allocs,
        'expiredJoinAuthorizations', v_auths
    );
end;
$$;

revoke execute on function public.revoke_all_world_invitations(uuid, uuid) from public, anon, authenticated;
grant execute on function public.revoke_all_world_invitations(uuid, uuid) to service_role;

revoke execute on function public.consume_join_authorization_atomic(text, uuid, integer) from public, anon, authenticated;
grant execute on function public.consume_join_authorization_atomic(text, uuid, integer) to service_role;

revoke execute on function public.expire_stale_world_share_resources() from public, anon, authenticated;
grant execute on function public.expire_stale_world_share_resources() to service_role;

-- Note: updated_at trigger on world_sessions and relay_allocations
create or replace function public.touch_world_share_updated_at()
returns trigger
language plpgsql
set search_path = public, pg_temp
as $$
begin
    new.updated_at := now();
    return new;
end;
$$;

drop trigger if exists trg_world_sessions_updated_at on public.world_sessions;
create trigger trg_world_sessions_updated_at
    before update on public.world_sessions
    for each row execute function public.touch_world_share_updated_at();

drop trigger if exists trg_relay_allocations_updated_at on public.relay_allocations;
create trigger trg_relay_allocations_updated_at
    before update on public.relay_allocations
    for each row execute function public.touch_world_share_updated_at();
