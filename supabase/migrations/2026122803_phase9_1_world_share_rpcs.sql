-- Abyss Essentials Phase 9.1 — Atomic PostgreSQL RPCs for Persistent World Share
-- Strictly additive / idempotent (no DROP statements; reuses Phase 3.3, 3.4, 8, 8.5, and 9 objects).
-- Reuses existing Phase 9 RPCs WITHOUT duplication:
--   - public.revoke_all_world_invitations(uuid, uuid)
--   - public.consume_join_authorization_atomic(text, uuid, integer)
--   - public.expire_stale_world_share_resources()
-- All SECURITY DEFINER functions lock search_path = public, pg_temp and are restricted to service_role ONLY.
-- DO NOT APPLY TO PRODUCTION WITHOUT EXPLICIT APPROVAL.

-- ─── 1. Create World Session Atomically (stops prior host sessions + creates alloc + event) ───
create or replace function public.create_world_session_atomic(
  p_host_uid uuid,
  p_world_name text,
  p_mc_version text default '1.21.4',
  p_game_mode text default 'survival',
  p_allow_cheats boolean default false,
  p_privacy text default 'invite-only',
  p_max_players integer default 8,
  p_protocol_version integer default 1,
  p_relay_host text default null,
  p_host_port integer default 25569,
  p_guest_port integer default 25570,
  p_region text default 'bom',
  p_use_tls boolean default true
)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  v_stopped_ids uuid[] := array[]::uuid[];
  v_safe_name text := left(coalesce(nullif(btrim(regexp_replace(p_world_name, '[\r\n\t]', ' ', 'g')), ''), 'Survival World'), 64);
  v_safe_mode text := case when lower(coalesce(p_game_mode, 'survival')) in ('survival', 'creative', 'adventure', 'spectator') then lower(p_game_mode) else 'survival' end;
  v_safe_priv text := case when lower(coalesce(p_privacy, 'invite-only')) in ('invite-only', 'friends-only', 'public-friends') then lower(p_privacy) else 'invite-only' end;
  v_safe_max integer := greatest(2, least(16, coalesce(p_max_players, 8)));
  v_safe_proto integer := greatest(1, least(16, coalesce(p_protocol_version, 1)));
  v_session public.world_sessions%rowtype;
  v_alloc_id uuid := null;
begin
  if p_host_uid is null or not exists (select 1 from public.profiles where id = p_host_uid and deleted_at is null) then
    raise exception 'USER_NOT_FOUND:Host account not found.' using errcode = 'P0002';
  end if;

  -- Stop any stale active sessions owned by this host atomically
  with stopped as (
    update public.world_sessions
       set status = 'stopped', stopped_at = now(), updated_at = now()
     where host_uid = p_host_uid
       and status in ('starting', 'active', 'paused')
    returning id
  )
  select coalesce(array_agg(id), array[]::uuid[]) into v_stopped_ids from stopped;

  if array_length(v_stopped_ids, 1) is not null then
    update public.world_invitations
       set status = 'revoked', responded_at = coalesce(responded_at, now())
     where session_id = any(v_stopped_ids) and status = 'pending';

    update public.join_authorizations
       set status = 'revoked'
     where session_id = any(v_stopped_ids) and status = 'issued';

    update public.relay_allocations
       set status = 'closed', closed_at = coalesce(closed_at, now()), updated_at = now()
     where session_id = any(v_stopped_ids) and status in ('allocated', 'host_connected');
  end if;

  insert into public.world_sessions (
    host_uid, world_name, mc_version, game_mode, allow_cheats, privacy,
    connection_mode, relay_host, relay_guest_port, relay_region, protocol_version,
    max_players, joins_paused, status, last_heartbeat_at, expires_at
  )
  values (
    p_host_uid, v_safe_name, left(coalesce(nullif(btrim(p_mc_version), ''), '1.21.4'), 32),
    v_safe_mode, coalesce(p_allow_cheats, false), v_safe_priv,
    'relay', nullif(btrim(coalesce(p_relay_host, '')), ''),
    case when p_guest_port between 1 and 65535 then p_guest_port else null end,
    left(coalesce(nullif(btrim(p_region), ''), 'bom'), 32), v_safe_proto,
    v_safe_max, false, 'active', now(), now() + interval '4 hours'
  )
  returning * into v_session;

  if p_relay_host is not null and btrim(p_relay_host) <> '' then
    insert into public.relay_allocations (
      session_id, host_uid, relay_host, host_port, guest_port, region,
      use_tls, protocol_version, status, max_connections, expires_at
    )
    values (
      v_session.id, p_host_uid, left(btrim(p_relay_host), 253),
      greatest(1, least(65535, coalesce(p_host_port, 25569))),
      greatest(1, least(65535, coalesce(p_guest_port, 25570))),
      left(coalesce(nullif(btrim(p_region), ''), 'bom'), 32),
      coalesce(p_use_tls, true), v_safe_proto, 'allocated',
      greatest(1, v_safe_max - 1), v_session.expires_at
    )
    returning id into v_alloc_id;

    update public.world_sessions
       set relay_allocation_id = v_alloc_id
     where id = v_session.id;
  end if;

  insert into public.world_session_events (session_id, actor_uid, event_type, detail)
  values (
    v_session.id, p_host_uid, 'created',
    jsonb_build_object('maxPlayers', v_safe_max, 'privacy', v_safe_priv, 'protocolVersion', v_safe_proto)
  );

  return jsonb_build_object(
    'stoppedSessionIds', to_jsonb(v_stopped_ids),
    'sessionId', v_session.id,
    'allocationId', v_alloc_id
  );
end;
$$;

-- ─── 2. Allocate / Refresh Relay Allocation (host only) ─────────────────────────
create or replace function public.allocate_world_relay_atomic(
  p_session_id uuid,
  p_host_uid uuid,
  p_relay_host text,
  p_host_port integer default 25569,
  p_guest_port integer default 25570,
  p_region text default 'bom',
  p_use_tls boolean default true,
  p_protocol_version integer default 1
)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  v_session public.world_sessions%rowtype;
  v_alloc public.relay_allocations%rowtype;
begin
  select * into v_session from public.world_sessions where id = p_session_id for update;
  if not found or v_session.status in ('stopped', 'expired') or v_session.expires_at <= now() then
    raise exception 'SESSION_NOT_FOUND:Session not found or expired.' using errcode = 'P0002';
  end if;
  if v_session.host_uid <> p_host_uid then
    raise exception 'FORBIDDEN_NOT_HOST:Only the host can allocate a relay for this session.' using errcode = '42501';
  end if;
  if p_relay_host is null or btrim(p_relay_host) = '' then
    raise exception 'INVALID_INPUT:Relay host is required.' using errcode = '22023';
  end if;

  insert into public.relay_allocations (
    session_id, host_uid, relay_host, host_port, guest_port, region,
    use_tls, protocol_version, status, max_connections, expires_at
  )
  values (
    p_session_id, p_host_uid, left(btrim(p_relay_host), 253),
    greatest(1, least(65535, coalesce(p_host_port, 25569))),
    greatest(1, least(65535, coalesce(p_guest_port, 25570))),
    left(coalesce(nullif(btrim(p_region), ''), 'bom'), 32),
    coalesce(p_use_tls, true), greatest(1, least(16, coalesce(p_protocol_version, 1))),
    'allocated', greatest(1, v_session.max_players - 1), v_session.expires_at
  )
  on conflict (session_id) do update
    set relay_host = excluded.relay_host,
        host_port = excluded.host_port,
        guest_port = excluded.guest_port,
        region = excluded.region,
        use_tls = excluded.use_tls,
        protocol_version = excluded.protocol_version,
        status = 'allocated',
        max_connections = excluded.max_connections,
        closed_at = null,
        updated_at = now()
  returning * into v_alloc;

  update public.world_sessions
     set relay_allocation_id = v_alloc.id,
         relay_host = v_alloc.relay_host,
         relay_guest_port = v_alloc.guest_port,
         relay_region = v_alloc.region,
         updated_at = now()
   where id = p_session_id;

  return jsonb_build_object(
    'id', v_alloc.id,
    'sessionId', v_alloc.session_id,
    'region', v_alloc.region,
    'status', v_alloc.status,
    'protocolVersion', v_alloc.protocol_version,
    'expiresAt', v_alloc.expires_at
  );
end;
$$;

-- ─── 3. Register Host Connected (host only) ─────────────────────────────────────
create or replace function public.register_world_host_atomic(
  p_session_id uuid,
  p_host_uid uuid
)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  v_session public.world_sessions%rowtype;
begin
  select * into v_session from public.world_sessions where id = p_session_id for update;
  if not found or v_session.status in ('stopped', 'expired') or v_session.expires_at <= now() then
    raise exception 'SESSION_NOT_FOUND:Session not found or expired.' using errcode = 'P0002';
  end if;
  if v_session.host_uid <> p_host_uid then
    raise exception 'FORBIDDEN_NOT_HOST:Only the host can register the relay host.' using errcode = '42501';
  end if;

  update public.relay_allocations
     set status = 'host_connected', updated_at = now()
   where session_id = p_session_id;

  update public.world_sessions
     set status = case when joins_paused then 'paused' else 'active' end,
         last_heartbeat_at = now(),
         updated_at = now()
   where id = p_session_id;

  insert into public.world_session_events (session_id, actor_uid, event_type, detail)
  values (p_session_id, p_host_uid, 'started', jsonb_build_object('protocolVersion', v_session.protocol_version));

  return jsonb_build_object('ok', true, 'sessionId', p_session_id, 'status', case when v_session.joins_paused then 'paused' else 'active' end);
end;
$$;

-- ─── 4. Update Guest Member State (authorized guest only) ───────────────────────
create or replace function public.register_world_guest_atomic(
  p_session_id uuid,
  p_guest_uid uuid,
  p_state text default 'connected'
)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  v_session public.world_sessions%rowtype;
  v_safe_state text := case when p_state = 'left' then 'left' else 'connected' end;
  v_guest public.world_session_guests%rowtype;
begin
  select * into v_session from public.world_sessions where id = p_session_id for share;
  if not found or v_session.status in ('stopped', 'expired') or v_session.expires_at <= now() then
    raise exception 'SESSION_NOT_FOUND:Session not found or expired.' using errcode = 'P0002';
  end if;

  select * into v_guest
    from public.world_session_guests
   where session_id = p_session_id
     and guest_uid = p_guest_uid
     and state in ('joining', 'connected')
   order by joined_at desc
   limit 1
   for update;

  if not found then
    raise exception 'GUEST_NOT_AUTHORIZED:Guest must obtain join authorization first.' using errcode = '42501';
  end if;

  update public.world_session_guests
     set state = v_safe_state,
         left_at = case when v_safe_state = 'left' then now() else null end
   where id = v_guest.id;

  insert into public.world_session_events (session_id, actor_uid, event_type, detail)
  values (p_session_id, p_guest_uid, case when v_safe_state = 'left' then 'guest_left' else 'guest_joined' end, '{}'::jsonb);

  return jsonb_build_object('ok', true, 'sessionId', p_session_id, 'hostUid', v_session.host_uid, 'state', v_safe_state);
end;
$$;

-- ─── 5. Create World Invitation (host only, hashed secret only) ────────────────
create or replace function public.create_world_invitation_atomic(
  p_session_id uuid,
  p_host_uid uuid,
  p_recipient_uid uuid,
  p_invite_secret_hash text,
  p_party_id uuid default null,
  p_ttl_seconds integer default 1800
)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  v_session public.world_sessions%rowtype;
  v_inv public.world_invitations%rowtype;
begin
  if p_recipient_uid is null or p_recipient_uid = p_host_uid then
    raise exception 'INVALID_RECIPIENT:Invalid friend ID.' using errcode = '22023';
  end if;
  if p_invite_secret_hash is null or char_length(p_invite_secret_hash) <> 64 then
    raise exception 'INVALID_INPUT:Invite secret hash must be 64-char SHA-256 hex.' using errcode = '22023';
  end if;

  select * into v_session from public.world_sessions where id = p_session_id for share;
  if not found or v_session.status in ('stopped', 'expired') or v_session.expires_at <= now() then
    raise exception 'SESSION_NOT_FOUND:Active hosting session not found.' using errcode = 'P0002';
  end if;
  if v_session.host_uid <> p_host_uid then
    raise exception 'FORBIDDEN_NOT_HOST:Only the host can invite friends.' using errcode = '42501';
  end if;
  if public.is_abyss_blocked(p_host_uid, p_recipient_uid) then
    raise exception 'RECIPIENT_NOT_ALLOWED:You can only invite verified, unblocked friends.' using errcode = '42501';
  end if;
  if not public.are_abyss_friends(p_host_uid, p_recipient_uid)
     and not (p_party_id is not null and public.is_party_member(p_party_id, p_recipient_uid)) then
    raise exception 'RECIPIENT_NOT_ALLOWED:You can only invite verified, unblocked friends.' using errcode = '42501';
  end if;

  -- Expire stale pending invite between this session & recipient
  update public.world_invitations
     set status = 'expired'
   where session_id = p_session_id
     and recipient_uid = p_recipient_uid
     and status = 'pending'
     and expires_at <= now();

  begin
    insert into public.world_invitations (
      session_id, host_uid, recipient_uid, party_id, status,
      token_jti, invite_secret_hash, expires_at
    )
    values (
      p_session_id, p_host_uid, p_recipient_uid, p_party_id, 'pending',
      gen_random_uuid()::text, p_invite_secret_hash,
      now() + make_interval(secs => greatest(60, least(7200, coalesce(p_ttl_seconds, 1800))))
    )
    returning * into v_inv;
  exception when unique_violation then
    raise exception 'DUPLICATE_INVITE:A pending invite already exists for this friend.' using errcode = '23505';
  end;

  insert into public.world_session_events (session_id, actor_uid, event_type, detail)
  values (p_session_id, p_host_uid, 'invited', jsonb_build_object('recipientUid', p_recipient_uid, 'partyId', p_party_id));

  return jsonb_build_object(
    'id', v_inv.id,
    'sessionId', v_inv.session_id,
    'recipientUid', v_inv.recipient_uid,
    'partyId', v_inv.party_id,
    'status', v_inv.status,
    'expiresAt', v_inv.expires_at
  );
end;
$$;

-- ─── 6. Revoke Single Invitation (host only) ────────────────────────────────────
create or replace function public.revoke_world_invitation_atomic(
  p_session_id uuid,
  p_host_uid uuid,
  p_invite_id uuid
)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  v_inv public.world_invitations%rowtype;
begin
  if not public.is_world_session_host(p_session_id, p_host_uid) then
    raise exception 'FORBIDDEN_REVOKE:Not authorized to revoke this invitation.' using errcode = '42501';
  end if;
  select * into v_inv
    from public.world_invitations
   where id = p_invite_id and session_id = p_session_id
   for update;
  if not found then
    raise exception 'FORBIDDEN_REVOKE:Not authorized to revoke this invitation.' using errcode = '42501';
  end if;

  update public.world_invitations
     set status = 'revoked', responded_at = coalesce(responded_at, now())
   where id = p_invite_id;

  update public.join_authorizations
     set status = 'revoked'
   where invitation_id = p_invite_id and status = 'issued';

  insert into public.world_session_events (session_id, actor_uid, event_type, detail)
  values (p_session_id, p_host_uid, 'revoked', jsonb_build_object('inviteId', p_invite_id));

  return jsonb_build_object('ok', true, 'inviteId', p_invite_id, 'recipientUid', v_inv.recipient_uid);
end;
$$;

-- ─── 7. Update Session Settings (host only) ─────────────────────────────────────
create or replace function public.update_world_session_settings_atomic(
  p_session_id uuid,
  p_host_uid uuid,
  p_world_name text default null,
  p_privacy text default null,
  p_max_players integer default null,
  p_joins_paused boolean default null
)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  v_session public.world_sessions%rowtype;
  v_new_paused boolean;
begin
  select * into v_session from public.world_sessions where id = p_session_id for update;
  if not found or v_session.status in ('stopped', 'expired') or v_session.expires_at <= now() then
    raise exception 'SESSION_NOT_FOUND:Session not found or expired.' using errcode = 'P0002';
  end if;
  if v_session.host_uid <> p_host_uid then
    raise exception 'FORBIDDEN_NOT_HOST:Only the host can update session settings.' using errcode = '42501';
  end if;

  v_new_paused := coalesce(p_joins_paused, v_session.joins_paused);

  update public.world_sessions
     set world_name = case when p_world_name is not null and btrim(p_world_name) <> ''
                           then left(btrim(regexp_replace(p_world_name, '[\r\n\t]', ' ', 'g')), 64)
                           else world_name end,
         privacy = case when p_privacy is not null and lower(p_privacy) in ('invite-only', 'friends-only', 'public-friends')
                        then lower(p_privacy)
                        else privacy end,
         max_players = case when p_max_players is not null
                            then greatest(2, least(16, p_max_players))
                            else max_players end,
         joins_paused = v_new_paused,
         status = case when v_new_paused then 'paused' else 'active' end,
         updated_at = now()
   where id = p_session_id
   returning * into v_session;

  if p_max_players is not null then
    update public.relay_allocations
       set max_connections = greatest(1, v_session.max_players - 1), updated_at = now()
     where session_id = p_session_id;
  end if;

  if p_joins_paused is not null then
    insert into public.world_session_events (session_id, actor_uid, event_type, detail)
    values (p_session_id, p_host_uid, case when v_new_paused then 'paused' else 'resumed' end, '{}'::jsonb);
  end if;

  return jsonb_build_object(
    'sessionId', v_session.id,
    'worldName', v_session.world_name,
    'privacy', v_session.privacy,
    'maxPlayers', v_session.max_players,
    'joinsPaused', v_session.joins_paused,
    'status', v_session.status
  );
end;
$$;

-- ─── 8. Kick Guest Atomically (host only) ───────────────────────────────────────
create or replace function public.kick_world_guest_atomic(
  p_session_id uuid,
  p_host_uid uuid,
  p_guest_uid uuid
)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
begin
  if not public.is_world_session_host(p_session_id, p_host_uid) then
    raise exception 'FORBIDDEN_NOT_HOST:Only the host can kick guests.' using errcode = '42501';
  end if;
  if p_guest_uid is null or p_guest_uid = p_host_uid then
    raise exception 'INVALID_GUEST:Invalid guest ID.' using errcode = '22023';
  end if;

  update public.world_session_guests
     set state = 'kicked', left_at = now()
   where session_id = p_session_id
     and guest_uid = p_guest_uid
     and state in ('joining', 'connected');

  update public.join_authorizations
     set status = 'revoked'
   where session_id = p_session_id
     and guest_uid = p_guest_uid
     and status = 'issued';

  insert into public.world_session_events (session_id, actor_uid, event_type, detail)
  values (p_session_id, p_host_uid, 'guest_kicked', jsonb_build_object('guestUid', p_guest_uid));

  return jsonb_build_object('ok', true, 'sessionId', p_session_id, 'guestUid', p_guest_uid);
end;
$$;

-- ─── 9. Terminate Session Atomically (host only; revokes invites & auths, closes alloc) ───
create or replace function public.terminate_world_session_atomic(
  p_session_id uuid,
  p_host_uid uuid
)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  v_revoked integer;
  v_session public.world_sessions%rowtype;
begin
  select * into v_session from public.world_sessions where id = p_session_id for update;
  if not found or v_session.host_uid <> p_host_uid then
    raise exception 'FORBIDDEN_NOT_HOST:Only the host can stop this session.' using errcode = '42501';
  end if;

  update public.world_sessions
     set status = 'stopped', stopped_at = coalesce(stopped_at, now()), updated_at = now()
   where id = p_session_id;

  update public.world_invitations
     set status = 'revoked', responded_at = coalesce(responded_at, now())
   where session_id = p_session_id and status = 'pending';
  get diagnostics v_revoked = row_count;

  update public.join_authorizations
     set status = 'revoked'
   where session_id = p_session_id and status = 'issued';

  update public.relay_allocations
     set status = 'closed', closed_at = coalesce(closed_at, now()), updated_at = now()
   where session_id = p_session_id and status in ('allocated', 'host_connected');

  update public.world_session_guests
     set state = 'left', left_at = coalesce(left_at, now())
   where session_id = p_session_id and state in ('joining', 'connected');

  insert into public.world_session_events (session_id, actor_uid, event_type, detail)
  values (p_session_id, p_host_uid, 'stopped', jsonb_build_object('revokedCount', v_revoked));

  return jsonb_build_object('ok', true, 'sessionId', p_session_id, 'revokedCount', v_revoked);
end;
$$;

-- ─── 10. Lock Down All Phase 9.1 RPCs to service_role ONLY ──────────────────────
do $$
declare
  fn text;
begin
  foreach fn in array array[
    'public.create_world_session_atomic(uuid, text, text, text, boolean, text, integer, integer, text, integer, integer, text, boolean)',
    'public.allocate_world_relay_atomic(uuid, uuid, text, integer, integer, text, boolean, integer)',
    'public.register_world_host_atomic(uuid, uuid)',
    'public.register_world_guest_atomic(uuid, uuid, text)',
    'public.create_world_invitation_atomic(uuid, uuid, uuid, text, uuid, integer)',
    'public.revoke_world_invitation_atomic(uuid, uuid, uuid)',
    'public.update_world_session_settings_atomic(uuid, uuid, text, text, integer, boolean)',
    'public.kick_world_guest_atomic(uuid, uuid, uuid)',
    'public.terminate_world_session_atomic(uuid, uuid)'
  ] loop
    execute 'revoke execute on function ' || fn || ' from public, anon, authenticated';
    execute 'grant execute on function ' || fn || ' to service_role';
  end loop;
end $$;
