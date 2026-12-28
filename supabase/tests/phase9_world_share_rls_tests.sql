-- Abyss Essentials Phase 9 — World Share RLS Allow/Deny Verification Script
-- Run inside a staging PostgreSQL / Supabase instance AFTER applying:
--   1. 20261227_phase33_world_hosting.sql
--   2. 20261227_phase34_parties_and_fks.sql
--   3. 20261227_phase8_social_system.sql
--   4. 2026122801_phase9_world_share.sql
-- Wrapped in BEGIN ... ROLLBACK so no test records persist.

begin;

do $$
declare
    v_host     uuid := gen_random_uuid();
    v_friend   uuid := gen_random_uuid();
    v_stranger uuid := gen_random_uuid();
    v_blocked  uuid := gen_random_uuid();
    v_session  uuid;
    v_alloc    uuid;
    v_invite   uuid;
    v_auth     uuid;
    v_ticket   text := repeat('a', 64);
    v_secret   text := repeat('b', 64);
    v_count    integer;
    v_failed   boolean;
begin
    -- Seed auth.users, profiles, friendship, and block (as service_role/postgres)
    insert into auth.users (id, email) values
        (v_host,     'p9_host@test.local'),
        (v_friend,   'p9_friend@test.local'),
        (v_stranger, 'p9_stranger@test.local'),
        (v_blocked,  'p9_blocked@test.local');

    insert into public.profiles (id, username) values
        (v_host,     'p9_host'),
        (v_friend,   'p9_friend'),
        (v_stranger, 'p9_stranger'),
        (v_blocked,  'p9_blocked');

    insert into public.friendships (user_a, user_b)
    values (least(v_host, v_friend), greatest(v_host, v_friend));

    insert into public.user_blocks (blocker_id, blocked_id)
    values (v_host, v_blocked);

    -- Create world session, relay allocation, invitation, and one-time join authorization
    insert into public.world_sessions (host_uid, world_name, mc_version, max_players, status)
    values (v_host, 'Phase 9 Test World', '1.21.4', 4, 'active')
    returning id into v_session;

    insert into public.relay_allocations (session_id, host_uid, relay_host, host_port, guest_port, status)
    values (v_session, v_host, 'relay.test.local', 25569, 25570, 'allocated')
    returning id into v_alloc;

    update public.world_sessions set relay_allocation_id = v_alloc where id = v_session;

    insert into public.world_invitations (session_id, host_uid, recipient_uid, token_jti, invite_secret_hash, status)
    values (v_session, v_host, v_friend, 'jti-' || gen_random_uuid(), v_secret, 'pending')
    returning id into v_invite;

    insert into public.join_authorizations (session_id, invitation_id, host_uid, guest_uid, ticket_hash, status)
    values (v_session, v_invite, v_host, v_friend, v_ticket, 'issued')
    returning id into v_auth;

    -- ALLOW 1: Host can see own relay_allocation and join_authorization
    perform set_config('role', 'authenticated', true);
    perform set_config('request.jwt.claims', json_build_object('sub', v_host::text)::text, true);

    select count(*) into v_count from public.relay_allocations where id = v_alloc;
    assert v_count = 1, 'HOST should read own relay_allocation';

    select count(*) into v_count from public.join_authorizations where id = v_auth;
    assert v_count = 1, 'HOST should read join_authorization for own session';

    select count(*) into v_count from public.world_share_sessions where id = v_session;
    assert v_count = 1, 'HOST should read own world_share_sessions view row';

    -- DENY 1: Host CANNOT directly UPDATE/INSERT world_sessions or relay_allocations as authenticated
    v_failed := false;
    begin
        update public.world_sessions set max_players = 16 where id = v_session;
    exception when insufficient_privilege then
        v_failed := true;
    end;
    assert v_failed, 'authenticated must NOT directly update world_sessions';

    v_failed := false;
    begin
        insert into public.relay_allocations (session_id, host_uid, relay_host, host_port, guest_port)
        values (gen_random_uuid(), v_host, 'evil.example', 25569, 25570);
    exception when insufficient_privilege then
        v_failed := true;
    end;
    assert v_failed, 'authenticated must NOT directly insert relay_allocations';

    -- ALLOW 2: Invited friend can see own join_authorization and invitation
    perform set_config('request.jwt.claims', json_build_object('sub', v_friend::text)::text, true);
    select count(*) into v_count from public.join_authorizations where id = v_auth;
    assert v_count = 1, 'FRIEND should read own join_authorization';

    -- DENY 2: Uninvited stranger sees ZERO rows in sessions, invitations, allocations, join_auth
    perform set_config('request.jwt.claims', json_build_object('sub', v_stranger::text)::text, true);
    select count(*) into v_count from public.world_share_sessions where id = v_session;
    assert v_count = 0, 'STRANGER must not see private world session';

    select count(*) into v_count from public.world_share_invitations where id = v_invite;
    assert v_count = 0, 'STRANGER must not see private world invitation';

    select count(*) into v_count from public.relay_allocations where id = v_alloc;
    assert v_count = 0, 'STRANGER must not see private relay allocation';

    select count(*) into v_count from public.join_authorizations where id = v_auth;
    assert v_count = 0, 'STRANGER must not see another user join authorization';

    -- DENY 3: authenticated cannot call service_role-only atomic RPCs
    v_failed := false;
    begin
        perform public.revoke_all_world_invitations(v_session, v_host);
    exception when insufficient_privilege then
        v_failed := true;
    end;
    assert v_failed, 'authenticated must NOT execute revoke_all_world_invitations';

    v_failed := false;
    begin
        perform public.consume_join_authorization_atomic(v_ticket, v_friend, 1);
    exception when insufficient_privilege then
        v_failed := true;
    end;
    assert v_failed, 'authenticated must NOT execute consume_join_authorization_atomic';

    -- Switch back to service_role to test atomic consumption & replay rejection
    perform set_config('role', 'service_role', true);

    -- Wrong guest UID rejected
    v_failed := false;
    begin
        perform public.consume_join_authorization_atomic(v_ticket, v_stranger, 1);
    exception when others then
        v_failed := sqlerrm like '%JOIN_TICKET_FORBIDDEN%';
    end;
    assert v_failed, 'consume_join_authorization_atomic must reject wrong guest UID';

    -- First valid consumption succeeds
    select count(*) into v_count from public.consume_join_authorization_atomic(v_ticket, v_friend, 1);
    assert v_count = 1, 'First valid consume_join_authorization_atomic should succeed';

    -- Replay MUST be rejected
    v_failed := false;
    begin
        perform public.consume_join_authorization_atomic(v_ticket, v_friend, 1);
    exception when others then
        v_failed := sqlerrm like '%JOIN_TICKET_REPLAYED%';
    end;
    assert v_failed, 'Replayed join ticket MUST be rejected';

    -- Non-host revoke_all rejected
    v_failed := false;
    begin
        perform public.revoke_all_world_invitations(v_session, v_stranger);
    exception when others then
        v_failed := sqlerrm like '%FORBIDDEN_NOT_HOST%';
    end;
    assert v_failed, 'Non-host revoke_all_world_invitations MUST be rejected';

    raise notice 'Phase 9 World Share RLS & atomic RPC test suite PASSED (rolled back).';
end $$;

rollback;
