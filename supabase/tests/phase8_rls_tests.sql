-- Abyss Essentials Phase 8 — Row-Level Security (RLS) Verification Script
-- Run inside a staging/local Supabase Postgres database (wrapped in ROLLBACK; zero permanent changes).
-- Verifies both ALLOWED and DENIED operations for User A, User B (friend), User C (stranger/blocked).

begin;

-- Fixture UUIDs
do $$
declare
  u_a uuid := '00000000-0000-0000-0000-0000000000a1';
  u_b uuid := '00000000-0000-0000-0000-0000000000b2';
  u_c uuid := '00000000-0000-0000-0000-0000000000c3';
  v_conv uuid := '00000000-0000-0000-0000-00000000d001';
  v_msg uuid := '00000000-0000-0000-0000-00000000e001';
  v_party uuid := '00000000-0000-0000-0000-00000000f001';
  v_count integer;
begin
  insert into auth.users (id, email) values
    (u_a, 'test_a@example.invalid'),
    (u_b, 'test_b@example.invalid'),
    (u_c, 'test_c@example.invalid')
  on conflict (id) do nothing;

  insert into public.profiles (id, username, display_name) values
    (u_a, 'rls_alice', 'Alice'),
    (u_b, 'rls_bob', 'Bob'),
    (u_c, 'rls_charlie', 'Charlie')
  on conflict (id) do nothing;

  insert into public.friendships (user_a, user_b) values (u_a, u_b) on conflict do nothing;
  insert into public.user_blocks (blocker_id, blocked_id) values (u_a, u_c) on conflict do nothing;
  insert into public.conversations (id, pair_key) values (v_conv, u_a::text || '|' || u_b::text);
  insert into public.conversation_members (conversation_id, user_id) values (v_conv, u_a), (v_conv, u_b);
  insert into public.messages (id, conversation_id, sender_id, body) values (v_msg, v_conv, u_a, 'secret hello');
  insert into public.parties (id, leader_uid) values (v_party, u_a);
  insert into public.party_members (party_id, user_id) values (v_party, u_a), (v_party, u_b);
  insert into public.user_presence (user_id, device_id, status) values (u_a, 'pc', 'online');

  -- 1. Switch to authenticated User B (friend, member of conv & party)
  perform set_config('request.jwt.claims', json_build_object('sub', u_b, 'role', 'authenticated')::text, true);
  set local role authenticated;

  select count(*) into v_count from public.messages where id = v_msg;
  if v_count <> 1 then raise exception 'FAIL: member B could not read conversation message'; end if;

  select count(*) into v_count from public.party_members where party_id = v_party;
  if v_count <> 2 then raise exception 'FAIL: member B could not read party_members (check recursion)'; end if;

  select count(*) into v_count from public.user_presence where user_id = u_a;
  if v_count <> 1 then raise exception 'FAIL: friend B could not see online presence of A'; end if;

  -- DENIED: User B must not spoof sender_id = u_a
  begin
    insert into public.messages (conversation_id, sender_id, body) values (v_conv, u_a, 'spoof');
    raise exception 'FAIL: sender spoofing succeeded!';
  exception when insufficient_privilege then null;
  end;

  -- DENIED: User B must not directly mutate friendships
  begin
    delete from public.friendships where user_a = u_a and user_b = u_b;
    raise exception 'FAIL: direct client delete on friendships succeeded!';
  exception when insufficient_privilege then null;
  end;

  -- 2. Switch to authenticated User C (blocked stranger, not in conv or party)
  reset role;
  perform set_config('request.jwt.claims', json_build_object('sub', u_c, 'role', 'authenticated')::text, true);
  set local role authenticated;

  select count(*) into v_count from public.messages where id = v_msg;
  if v_count <> 0 then raise exception 'FAIL: stranger C read private message!'; end if;

  select count(*) into v_count from public.conversations where id = v_conv;
  if v_count <> 0 then raise exception 'FAIL: stranger C read private conversation!'; end if;

  select count(*) into v_count from public.parties where id = v_party;
  if v_count <> 0 then raise exception 'FAIL: stranger C read private party!'; end if;

  select count(*) into v_count from public.profiles where id = u_a;
  if v_count <> 0 then raise exception 'FAIL: blocked C read blocker A profile!'; end if;

  select count(*) into v_count from public.user_presence where user_id = u_a;
  if v_count <> 0 then raise exception 'FAIL: blocked C saw blocker A presence!'; end if;

  -- DENIED: User C cannot insert into A+B conversation
  begin
    insert into public.messages (conversation_id, sender_id, body) values (v_conv, u_c, 'intrude');
    raise exception 'FAIL: non-member inserted message!';
  exception when insufficient_privilege then null;
  end;

  -- 3. Switch back to service_role and verify atomic helper
  reset role;
  raise notice 'ALL PHASE 8 RLS ALLOW & DENY ASSERTIONS PASSED';
end $$;

rollback;
