-- Abyss Essentials Phase 9.1 — Extended World Share RLS & RPC Security Tests
-- Run AFTER all 6 migrations (phase33, phase34, phase8, phase9, phase8_5, phase9_1).
-- Wrapped in BEGIN ... ROLLBACK so no test records persist.

begin;

do $$
declare
    v_host     uuid := gen_random_uuid();
    v_friend   uuid := gen_random_uuid();
    v_blocked  uuid := gen_random_uuid();
    v_stranger uuid := gen_random_uuid();
    v_res      jsonb;
    v_sid      uuid;
    v_inv_id   uuid;
    v_hash     text := repeat('c', 64);
    v_count    integer;
    v_failed   boolean;
begin
    insert into auth.users (id, email) values
        (v_host,     'p91_host@test.local'),
        (v_friend,   'p91_friend@test.local'),
        (v_blocked,  'p91_blocked@test.local'),
        (v_stranger, 'p91_stranger@test.local');

    insert into public.profiles (id, username) values
        (v_host,     'p91_host'),
        (v_friend,   'p91_friend'),
        (v_blocked,  'p91_blocked'),
        (v_stranger, 'p91_stranger');

    insert into public.friendships (user_a, user_b)
    values (least(v_host, v_friend), greatest(v_host, v_friend));

    insert into public.user_blocks (blocker_id, blocked_id)
    values (v_host, v_blocked);

    -- Create persistent session via service_role RPC
    perform set_config('role', 'service_role', true);
    v_res := public.create_world_session_atomic(v_host, 'RLS 9.1 World', '1.21.4', 'survival', false, 'invite-only', 4, 1, 'relay.test', 25569, 25570, 'bom', true);
    v_sid := (v_res ->> 'sessionId')::uuid;

    -- Blocked user invitation MUST fail
    v_failed := false;
    begin
        perform public.create_world_invitation_atomic(v_sid, v_host, v_blocked, repeat('d', 64), null, 1800);
    exception when others then
        v_failed := sqlerrm like '%RECIPIENT_NOT_ALLOWED%';
    end;
    assert v_failed, 'Inviting blocked user must fail';

    -- Non-host terminate MUST fail
    v_failed := false;
    begin
        perform public.terminate_world_session_atomic(v_sid, v_stranger);
    exception when others then
        v_failed := sqlerrm like '%FORBIDDEN_NOT_HOST%';
    end;
    assert v_failed, 'Non-host terminate_world_session_atomic must fail';

    -- Valid invite for friend
    v_res := public.create_world_invitation_atomic(v_sid, v_host, v_friend, v_hash, null, 1800);
    v_inv_id := (v_res ->> 'id')::uuid;

    -- Switch to authenticated stranger -> MUST NOT see session, invitation, allocation, or call any RPC
    perform set_config('role', 'authenticated', true);
    perform set_config('request.jwt.claims', json_build_object('sub', v_stranger::text)::text, true);

    select count(*) into v_count from public.world_sessions where id = v_sid;
    assert v_count = 0, 'Stranger must not read host world session';

    select count(*) into v_count from public.world_invitations where id = v_inv_id;
    assert v_count = 0, 'Stranger must not read friend world invitation';

    v_failed := false;
    begin
        perform public.create_world_session_atomic(v_stranger, 'Evil', '1.21.4', 'survival', false, 'invite-only', 4, 1, 'relay.evil', 25569, 25570, 'bom', true);
    exception when insufficient_privilege then
        v_failed := true;
    end;
    assert v_failed, 'authenticated must NOT execute create_world_session_atomic';

    v_failed := false;
    begin
        perform public.terminate_world_session_atomic(v_sid, v_host);
    exception when insufficient_privilege then
        v_failed := true;
    end;
    assert v_failed, 'authenticated must NOT execute terminate_world_session_atomic';

    v_failed := false;
    begin
        perform public.allocate_world_relay_atomic(v_sid, v_host, 'evil.host', 25569, 25570, 'bom', true, 1);
    exception when insufficient_privilege then
        v_failed := true;
    end;
    assert v_failed, 'authenticated must NOT execute allocate_world_relay_atomic';

    -- Expired session visibility/authorization check
    perform set_config('role', 'service_role', true);
    perform public.terminate_world_session_atomic(v_sid, v_host);

    v_failed := false;
    begin
        perform public.register_world_host_atomic(v_sid, v_host);
    exception when others then
        v_failed := sqlerrm like '%SESSION_NOT_FOUND%';
    end;
    assert v_failed, 'Terminated session must reject register_world_host_atomic';

    raise notice 'ALL PHASE 9.1 WORLD SHARE RLS & RPC SECURITY ASSERTIONS PASSED (rolled back).';
end $$;

rollback;
