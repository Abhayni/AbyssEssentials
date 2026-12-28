-- Abyss Essentials Phase 8.5 — Atomic PostgreSQL RPCs for Supabase Social Store
-- Strictly additive / idempotent (no DROP statements; preserves Phases 1–8 & 9).
-- Every SECURITY DEFINER function locks search_path = public, pg_temp and is restricted
-- exclusively to service_role (never executable by public, anon, or authenticated).
-- DO NOT APPLY TO PRODUCTION WITHOUT EXPLICIT APPROVAL.

-- ─── 1. Send Friend Request (atomic: blocks, duplicate, privacy, expiry, notif) ───
create or replace function public.send_friend_request_atomic(
  p_from_uid uuid,
  p_to_uid uuid,
  p_ttl_seconds integer default 1209600
)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  v_from public.profiles%rowtype;
  v_to public.profiles%rowtype;
  v_req public.friend_requests%rowtype;
begin
  if p_from_uid is null or p_to_uid is null then
    raise exception 'INVALID_INPUT:Missing recipient.' using errcode = '22023';
  end if;
  if p_from_uid = p_to_uid then
    raise exception 'SELF_REQUEST:You cannot send a friend request to yourself.' using errcode = '22023';
  end if;

  select * into v_from from public.profiles where id = p_from_uid and deleted_at is null;
  if not found then
    raise exception 'USER_NOT_FOUND:Sender account not found.' using errcode = 'P0002';
  end if;

  select * into v_to from public.profiles where id = p_to_uid and deleted_at is null for share;
  if not found then
    raise exception 'USER_NOT_FOUND:Player not found.' using errcode = 'P0002';
  end if;

  if public.is_abyss_blocked(p_from_uid, p_to_uid) then
    raise exception 'USER_BLOCKED:Cannot send request to this user.' using errcode = '42501';
  end if;

  if public.are_abyss_friends(p_from_uid, p_to_uid) then
    raise exception 'ALREADY_FRIENDS:You are already friends.' using errcode = '23505';
  end if;

  if coalesce(v_to.privacy_settings ->> 'friendRequests', 'all') = 'nobody' then
    raise exception 'PRIVACY_RESTRICTED:This player is not accepting friend requests.' using errcode = '42501';
  end if;

  -- Expire any stale pending request between this pair first
  update public.friend_requests
     set status = 'expired', updated_at = now()
   where status = 'pending'
     and expires_at <= now()
     and least(from_uid, to_uid) = least(p_from_uid, p_to_uid)
     and greatest(from_uid, to_uid) = greatest(p_from_uid, p_to_uid);

  -- Lock-free unique partial index catches concurrent duplicate requests
  begin
    insert into public.friend_requests (from_uid, to_uid, status, expires_at)
    values (p_from_uid, p_to_uid, 'pending', now() + make_interval(secs => greatest(60, p_ttl_seconds)))
    returning * into v_req;
  exception when unique_violation then
    raise exception 'DUPLICATE_REQUEST:A pending friend request already exists.' using errcode = '23505';
  end;

  insert into public.social_notifications (recipient_id, actor_id, kind, entity_id, title, body, dedupe_key)
  values (
    p_to_uid, p_from_uid, 'friend_request_received', v_req.id::text,
    'Friend request', left(v_from.username || ' sent you a friend request.', 240),
    'fr:' || v_req.id::text
  )
  on conflict (recipient_id, dedupe_key) where dedupe_key is not null do nothing;

  return jsonb_build_object(
    'id', v_req.id,
    'fromUid', v_req.from_uid,
    'toUid', v_req.to_uid,
    'fromUsername', v_from.username,
    'toUsername', v_to.username,
    'status', v_req.status,
    'createdAt', v_req.created_at,
    'expiresAt', v_req.expires_at
  );
end;
$$;

-- ─── 2. Accept Friend Request Enhanced Notification Wrapper ─────────────────────
create or replace function public.respond_friend_request_atomic(
  p_request_id uuid,
  p_actor_uid uuid,
  p_action text
)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  v_req public.friend_requests%rowtype;
  v_actor_name text;
begin
  if p_action not in ('accept', 'reject') then
    raise exception 'INVALID_INPUT:Action must be accept or reject.' using errcode = '22023';
  end if;

  if p_action = 'accept' then
    -- Reuse Phase 8 atomic helper (FOR UPDATE lock, block check, atomic friendship insert)
    perform public.accept_friend_request_atomic(p_request_id, p_actor_uid);
    select * into v_req from public.friend_requests where id = p_request_id;
    select username into v_actor_name from public.profiles where id = p_actor_uid;
    insert into public.social_notifications (recipient_id, actor_id, kind, entity_id, title, body, dedupe_key)
    values (
      v_req.from_uid, p_actor_uid, 'friend_request_accepted', v_req.id::text,
      'Friend added', left(coalesce(v_actor_name, 'Player') || ' accepted your friend request.', 240),
      'fra:' || v_req.id::text
    )
    on conflict (recipient_id, dedupe_key) where dedupe_key is not null do nothing;
  else
    select * into v_req from public.friend_requests where id = p_request_id for update;
    if not found then
      raise exception 'REQUEST_NOT_FOUND:Friend request not found.' using errcode = 'P0002';
    end if;
    if v_req.to_uid <> p_actor_uid then
      raise exception 'FORBIDDEN:You cannot respond to this request.' using errcode = '42501';
    end if;
    if v_req.status <> 'pending' or v_req.expires_at <= now() then
      if v_req.status = 'pending' then
        update public.friend_requests set status = 'expired', updated_at = now() where id = p_request_id;
      end if;
      raise exception 'REQUEST_EXPIRED:Friend request is no longer pending.' using errcode = '22023';
    end if;
    update public.friend_requests
       set status = 'rejected', responded_at = now(), updated_at = now()
     where id = p_request_id
     returning * into v_req;
  end if;

  return jsonb_build_object(
    'id', v_req.id,
    'fromUid', v_req.from_uid,
    'toUid', v_req.to_uid,
    'status', v_req.status
  );
end;
$$;

-- ─── 3. Block User Atomically (block + unfriend + cancel pending reqs/invites) ──
create or replace function public.block_user_atomic(
  p_blocker_id uuid,
  p_blocked_id uuid,
  p_reason text default ''
)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
begin
  if p_blocker_id is null or p_blocked_id is null or p_blocker_id = p_blocked_id then
    raise exception 'INVALID_INPUT:Cannot block yourself.' using errcode = '22023';
  end if;
  if not exists (select 1 from public.profiles where id = p_blocked_id) then
    raise exception 'USER_NOT_FOUND:User not found.' using errcode = 'P0002';
  end if;

  insert into public.user_blocks (blocker_id, blocked_id, reason)
  values (p_blocker_id, p_blocked_id, left(coalesce(btrim(p_reason), ''), 120))
  on conflict (blocker_id, blocked_id)
  do update set reason = excluded.reason;

  delete from public.friendships
   where user_a = least(p_blocker_id, p_blocked_id)
     and user_b = greatest(p_blocker_id, p_blocked_id);

  update public.friend_requests
     set status = 'canceled', updated_at = now()
   where status = 'pending'
     and least(from_uid, to_uid) = least(p_blocker_id, p_blocked_id)
     and greatest(from_uid, to_uid) = greatest(p_blocker_id, p_blocked_id);

  update public.party_invites
     set status = 'canceled'
   where status = 'pending'
     and ((from_uid = p_blocker_id and to_uid = p_blocked_id)
       or (from_uid = p_blocked_id and to_uid = p_blocker_id));

  return jsonb_build_object('blocked', true, 'targetUid', p_blocked_id);
end;
$$;

-- ─── 4. Open / Reuse DM Conversation Atomically ─────────────────────────────────
create or replace function public.open_dm_conversation_atomic(
  p_user_a uuid,
  p_user_b uuid
)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  v_pair_key text;
  v_conv public.conversations%rowtype;
begin
  if p_user_a is null or p_user_b is null or p_user_a = p_user_b then
    raise exception 'INVALID_INPUT:Invalid conversation peer.' using errcode = '22023';
  end if;
  if not exists (select 1 from public.profiles where id = p_user_b and deleted_at is null) then
    raise exception 'USER_NOT_FOUND:Player not found.' using errcode = 'P0002';
  end if;
  if public.is_abyss_blocked(p_user_a, p_user_b) then
    raise exception 'USER_BLOCKED:Conversation blocked.' using errcode = '42501';
  end if;

  v_pair_key := least(p_user_a, p_user_b)::text || '|' || greatest(p_user_a, p_user_b)::text;

  insert into public.conversations (kind, pair_key)
  values ('dm', v_pair_key)
  on conflict (pair_key) do nothing;

  select * into v_conv from public.conversations where pair_key = v_pair_key for share;

  insert into public.conversation_members (conversation_id, user_id)
  values (v_conv.id, p_user_a), (v_conv.id, p_user_b)
  on conflict (conversation_id, user_id) do update set left_at = null;

  return jsonb_build_object(
    'id', v_conv.id,
    'peerUid', p_user_b,
    'members', jsonb_build_array(least(p_user_a, p_user_b), greatest(p_user_a, p_user_b)),
    'createdAt', v_conv.created_at
  );
end;
$$;

-- ─── 5. Send DM Message Atomically (idempotent, strict 'sent' receipt) ─────────
create or replace function public.send_dm_message_atomic(
  p_from_uid uuid,
  p_to_uid uuid,
  p_body text,
  p_client_msg_id text default null
)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  v_clean_body text;
  v_clean_client_id text;
  v_sender public.profiles%rowtype;
  v_target public.profiles%rowtype;
  v_existing public.messages%rowtype;
  v_conv_info jsonb;
  v_conv_id uuid;
  v_msg public.messages%rowtype;
  v_privacy text;
begin
  if p_from_uid is null or p_to_uid is null or p_from_uid = p_to_uid then
    raise exception 'INVALID_INPUT:Invalid recipient.' using errcode = '22023';
  end if;

  v_clean_body := left(btrim(coalesce(p_body, '')), 2000);
  if v_clean_body = '' then
    raise exception 'EMPTY_MESSAGE:Message cannot be empty.' using errcode = '22023';
  end if;

  v_clean_client_id := nullif(left(btrim(coalesce(p_client_msg_id, '')), 64), '');

  select * into v_sender from public.profiles where id = p_from_uid and deleted_at is null;
  if not found then
    raise exception 'USER_NOT_FOUND:Sender account not found.' using errcode = 'P0002';
  end if;

  select * into v_target from public.profiles where id = p_to_uid and deleted_at is null;
  if not found then
    raise exception 'USER_NOT_FOUND:Recipient not found.' using errcode = 'P0002';
  end if;

  if public.is_abyss_blocked(p_from_uid, p_to_uid) then
    raise exception 'USER_BLOCKED:You cannot message this user.' using errcode = '42501';
  end if;

  v_privacy := coalesce(v_target.privacy_settings ->> 'privateMessages', 'friends');
  if v_privacy = 'nobody' then
    raise exception 'PRIVACY_RESTRICTED:This player does not accept private messages.' using errcode = '42501';
  end if;
  if v_privacy = 'friends' and not public.are_abyss_friends(p_from_uid, p_to_uid) then
    raise exception 'NOT_FRIENDS:You must be friends to message this player.' using errcode = '42501';
  end if;

  -- Idempotency check on (sender_id, client_msg_id)
  if v_clean_client_id is not null then
    select * into v_existing
      from public.messages
     where sender_id = p_from_uid and client_msg_id = v_clean_client_id;
    if found then
      return jsonb_build_object(
        'duplicate', true,
        'conversationId', v_existing.conversation_id,
        'message', jsonb_build_object(
          'id', v_existing.id,
          'conversationId', v_existing.conversation_id,
          'fromId', v_existing.sender_id,
          'fromUid', v_existing.sender_id,
          'fromUsername', v_sender.username,
          'clientMsgId', v_existing.client_msg_id,
          'body', case when v_existing.deleted_at is null then v_existing.body else '' end,
          'deleted', (v_existing.deleted_at is not null),
          'status', coalesce((
            select r.status from public.message_receipts r
             where r.message_id = v_existing.id and r.user_id = p_to_uid
          ), 'sent'),
          'createdAt', v_existing.created_at,
          'createdAtMs', floor(extract(epoch from v_existing.created_at) * 1000)::bigint
        )
      );
    end if;
  end if;

  v_conv_info := public.open_dm_conversation_atomic(p_from_uid, p_to_uid);
  v_conv_id := (v_conv_info ->> 'id')::uuid;

  begin
    insert into public.messages (conversation_id, sender_id, client_msg_id, body)
    values (v_conv_id, p_from_uid, v_clean_client_id, v_clean_body)
    returning * into v_msg;
  exception when unique_violation then
    select * into v_existing
      from public.messages
     where sender_id = p_from_uid and client_msg_id = v_clean_client_id;
    return jsonb_build_object(
      'duplicate', true,
      'conversationId', v_existing.conversation_id,
      'message', jsonb_build_object(
        'id', v_existing.id,
        'conversationId', v_existing.conversation_id,
        'fromId', v_existing.sender_id,
        'fromUid', v_existing.sender_id,
        'fromUsername', v_sender.username,
        'clientMsgId', v_existing.client_msg_id,
        'body', case when v_existing.deleted_at is null then v_existing.body else '' end,
        'deleted', (v_existing.deleted_at is not null),
        'status', 'sent',
        'createdAt', v_existing.created_at,
        'createdAtMs', floor(extract(epoch from v_existing.created_at) * 1000)::bigint
      )
    );
  end;

  update public.conversations
     set last_message_id = v_msg.id,
         last_message_at = v_msg.created_at,
         updated_at = now()
   where id = v_conv_id;

  -- Strictly start receipt at 'sent' — NEVER claim 'delivered' on DB insert alone.
  insert into public.message_receipts (message_id, user_id, status)
  values (v_msg.id, p_to_uid, 'sent')
  on conflict (message_id, user_id) do nothing;

  insert into public.social_notifications (recipient_id, actor_id, kind, entity_id, title, body, dedupe_key)
  values (
    p_to_uid, p_from_uid, 'message_created', v_conv_id::text,
    left('Message from ' || v_sender.username, 80), left(v_clean_body, 120),
    'msg:' || v_msg.id::text
  )
  on conflict (recipient_id, dedupe_key) where dedupe_key is not null do nothing;

  return jsonb_build_object(
    'duplicate', false,
    'conversationId', v_conv_id,
    'message', jsonb_build_object(
      'id', v_msg.id,
      'conversationId', v_msg.conversation_id,
      'fromId', v_msg.sender_id,
      'fromUid', v_msg.sender_id,
      'fromUsername', v_sender.username,
      'clientMsgId', v_msg.client_msg_id,
      'body', v_msg.body,
      'deleted', false,
      'status', 'sent',
      'deliveredAt', null,
      'readAt', null,
      'createdAt', v_msg.created_at,
      'createdAtMs', floor(extract(epoch from v_msg.created_at) * 1000)::bigint
    )
  );
end;
$$;

-- ─── 6. Mark Delivered & Mark Read Atomically (never downgrades read → delivered) ─
create or replace function public.mark_messages_delivered_atomic(
  p_actor_uid uuid,
  p_message_ids uuid[]
)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  v_mid uuid;
  v_msg public.messages%rowtype;
  v_out jsonb := '[]'::jsonb;
  v_row_status text;
begin
  if p_message_ids is null or array_length(p_message_ids, 1) is null then
    return v_out;
  end if;

  foreach v_mid in array p_message_ids[1:100] loop
    select * into v_msg from public.messages where id = v_mid;
    if not found or v_msg.sender_id = p_actor_uid then
      continue;
    end if;
    if not public.is_conversation_member(v_msg.conversation_id, p_actor_uid) then
      continue;
    end if;

    insert into public.message_receipts (message_id, user_id, status, delivered_at, updated_at)
    values (v_mid, p_actor_uid, 'delivered', now(), now())
    on conflict (message_id, user_id) do update
      set status = case when public.message_receipts.status = 'sent' then 'delivered' else public.message_receipts.status end,
          delivered_at = coalesce(public.message_receipts.delivered_at, now()),
          updated_at = now()
      returning status into v_row_status;

    if v_row_status = 'delivered' then
      v_out := v_out || jsonb_build_object(
        'messageId', v_mid,
        'senderId', v_msg.sender_id,
        'conversationId', v_msg.conversation_id
      );
    end if;
  end loop;

  return v_out;
end;
$$;

create or replace function public.mark_conversation_read_atomic(
  p_actor_uid uuid,
  p_conv_id uuid default null,
  p_peer_uid uuid default null
)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  v_cid uuid := p_conv_id;
  v_other uuid := p_peer_uid;
  v_now timestamptz := now();
  v_updated uuid[] := array[]::uuid[];
  v_latest_id uuid;
begin
  if v_cid is null and p_peer_uid is not null then
    select id into v_cid
      from public.conversations
     where pair_key = least(p_actor_uid, p_peer_uid)::text || '|' || greatest(p_actor_uid, p_peer_uid)::text;
  end if;
  if v_cid is null then
    return jsonb_build_object('conversationId', null, 'updatedMessageIds', '[]'::jsonb, 'peerUid', coalesce(p_peer_uid::text, ''));
  end if;
  if not public.is_conversation_member(v_cid, p_actor_uid) then
    raise exception 'FORBIDDEN:Not a conversation member.' using errcode = '42501';
  end if;

  -- Upsert 'read' receipts for all unread non-self messages
  with target_msgs as (
    select m.id, m.created_at
      from public.messages m
     where m.conversation_id = v_cid
       and m.sender_id <> p_actor_uid
       and not exists (
         select 1 from public.message_receipts r
          where r.message_id = m.id and r.user_id = p_actor_uid and r.status = 'read'
       )
  ),
  upserted as (
    insert into public.message_receipts (message_id, user_id, status, delivered_at, read_at, updated_at)
    select id, p_actor_uid, 'read', v_now, v_now, v_now from target_msgs
    on conflict (message_id, user_id) do update
      set status = 'read',
          delivered_at = coalesce(public.message_receipts.delivered_at, v_now),
          read_at = coalesce(public.message_receipts.read_at, v_now),
          updated_at = v_now
    returning message_id
  )
  select coalesce(array_agg(message_id), array[]::uuid[]) into v_updated from upserted;

  select id into v_latest_id
    from public.messages
   where conversation_id = v_cid and sender_id <> p_actor_uid
   order by created_at desc, id desc
   limit 1;

  update public.conversation_members
     set last_read_message_id = coalesce(v_latest_id, last_read_message_id),
         last_read_at = greatest(coalesce(last_read_at, v_now), v_now)
   where conversation_id = v_cid and user_id = p_actor_uid;

  if v_other is null then
    select user_id into v_other
      from public.conversation_members
     where conversation_id = v_cid and user_id <> p_actor_uid
     limit 1;
  end if;

  return jsonb_build_object(
    'conversationId', v_cid,
    'updatedMessageIds', coalesce(to_jsonb(v_updated), '[]'::jsonb),
    'peerUid', coalesce(v_other::text, ''),
    'readAt', v_now
  );
end;
$$;

-- ─── 7. Delete Message Atomically (sender only) ─────────────────────────────────
create or replace function public.delete_message_atomic(
  p_actor_uid uuid,
  p_message_id uuid
)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  v_msg public.messages%rowtype;
begin
  select * into v_msg from public.messages where id = p_message_id for update;
  if not found then
    raise exception 'MESSAGE_NOT_FOUND:Message not found.' using errcode = 'P0002';
  end if;
  if v_msg.sender_id <> p_actor_uid then
    raise exception 'FORBIDDEN:Only the sender can delete a message.' using errcode = '42501';
  end if;
  update public.messages set deleted_at = coalesce(deleted_at, now()) where id = p_message_id;
  return jsonb_build_object('deleted', true, 'messageId', v_msg.id, 'conversationId', v_msg.conversation_id);
end;
$$;

-- ─── 8. Party Operations (all row-locked & transactional) ───────────────────────
create or replace function public.create_party_atomic(
  p_leader_uid uuid,
  p_max_members integer default 8
)
returns uuid
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  v_existing_id uuid;
  v_party_id uuid;
  v_safe_max integer := greatest(2, least(16, coalesce(p_max_members, 8)));
begin
  select p.id into v_existing_id
    from public.parties p
    join public.party_members pm on pm.party_id = p.id
   where pm.user_id = p_leader_uid
     and p.status in ('active', 'full', 'recovering')
     and p.expires_at > now()
   limit 1;

  if v_existing_id is not null then
    return v_existing_id;
  end if;

  insert into public.parties (leader_uid, max_members, status, expires_at)
  values (p_leader_uid, v_safe_max, 'active', now() + interval '4 hours')
  returning id into v_party_id;

  insert into public.party_members (party_id, user_id)
  values (v_party_id, p_leader_uid);

  return v_party_id;
end;
$$;

create or replace function public.invite_to_party_atomic(
  p_from_uid uuid,
  p_to_uid uuid
)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  v_from public.profiles%rowtype;
  v_to public.profiles%rowtype;
  v_party public.parties%rowtype;
  v_created boolean := false;
  v_member_count integer;
  v_inv public.party_invites%rowtype;
  v_party_id uuid;
begin
  if p_from_uid is null or p_to_uid is null or p_from_uid = p_to_uid then
    raise exception 'INVALID_INPUT:Invalid invite target.' using errcode = '22023';
  end if;
  select * into v_from from public.profiles where id = p_from_uid and deleted_at is null;
  select * into v_to from public.profiles where id = p_to_uid and deleted_at is null;
  if not found then
    raise exception 'USER_NOT_FOUND:Player not found.' using errcode = 'P0002';
  end if;
  if public.is_abyss_blocked(p_from_uid, p_to_uid) then
    raise exception 'USER_BLOCKED:Cannot invite blocked user.' using errcode = '42501';
  end if;
  if not public.are_abyss_friends(p_from_uid, p_to_uid) then
    raise exception 'NOT_FRIENDS:You can only invite friends to a party.' using errcode = '42501';
  end if;
  if coalesce(v_to.privacy_settings ->> 'partyInvites', 'friends') = 'nobody' then
    raise exception 'PRIVACY_RESTRICTED:This player has party invites disabled.' using errcode = '42501';
  end if;

  select p.* into v_party
    from public.parties p
    join public.party_members pm on pm.party_id = p.id
   where pm.user_id = p_from_uid
     and p.status in ('active', 'full', 'recovering')
     and p.expires_at > now()
   for update of p;

  if not found then
    v_party_id := public.create_party_atomic(p_from_uid, 8);
    select * into v_party from public.parties where id = v_party_id for update;
    v_created := true;
  end if;

  if v_party.leader_uid <> p_from_uid then
    raise exception 'FORBIDDEN:Only the party leader can invite players.' using errcode = '42501';
  end if;
  if exists (select 1 from public.party_members where party_id = v_party.id and user_id = p_to_uid) then
    raise exception 'ALREADY_MEMBER:Player is already in your party.' using errcode = '23505';
  end if;
  select count(*)::integer into v_member_count from public.party_members where party_id = v_party.id;
  if v_member_count >= v_party.max_members then
    raise exception 'PARTY_FULL:Party is full.' using errcode = '54000';
  end if;

  update public.party_invites
     set status = 'expired'
   where party_id = v_party.id and to_uid = p_to_uid and status = 'pending' and expires_at <= now();

  begin
    insert into public.party_invites (party_id, from_uid, to_uid, status, expires_at)
    values (v_party.id, p_from_uid, p_to_uid, 'pending', now() + interval '10 minutes')
    returning * into v_inv;
  exception when unique_violation then
    raise exception 'DUPLICATE_REQUEST:Invitation already pending.' using errcode = '23505';
  end;

  insert into public.social_notifications (recipient_id, actor_id, kind, entity_id, title, body, dedupe_key)
  values (
    p_to_uid, p_from_uid, 'party_invitation_received', v_inv.id::text,
    'Party invite', left(v_from.username || ' invited you to a party.', 240),
    'pi:' || v_inv.id::text
  )
  on conflict (recipient_id, dedupe_key) where dedupe_key is not null do nothing;

  return jsonb_build_object(
    'created', v_created,
    'partyId', v_party.id,
    'leaderUid', v_party.leader_uid,
    'invite', jsonb_build_object(
      'id', v_inv.id,
      'partyId', v_inv.party_id,
      'fromUid', v_inv.from_uid,
      'toUid', v_inv.to_uid,
      'expiresAt', v_inv.expires_at
    )
  );
end;
$$;

create or replace function public.respond_party_invite_atomic(
  p_actor_uid uuid,
  p_invite_id uuid,
  p_action text
)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  v_inv public.party_invites%rowtype;
  v_party public.parties%rowtype;
  v_prev_party public.parties%rowtype;
  v_next_leader uuid;
  v_count integer;
  v_members uuid[];
begin
  if p_action not in ('accept', 'decline') then
    raise exception 'INVALID_INPUT:Invalid action.' using errcode = '22023';
  end if;

  select * into v_inv from public.party_invites where id = p_invite_id for update;
  if not found or v_inv.to_uid <> p_actor_uid then
    raise exception 'INVITE_NOT_FOUND:Party invitation not found.' using errcode = 'P0002';
  end if;
  if v_inv.status <> 'pending' or v_inv.expires_at <= now() then
    if v_inv.status = 'pending' then
      update public.party_invites set status = 'expired' where id = p_invite_id;
    end if;
    raise exception 'INVITE_EXPIRED:Party invitation expired.' using errcode = '22023';
  end if;

  if p_action = 'decline' then
    update public.party_invites set status = 'declined' where id = p_invite_id;
    return jsonb_build_object('action', 'decline', 'partyId', v_inv.party_id, 'members', '[]'::jsonb);
  end if;

  select * into v_party from public.parties where id = v_inv.party_id for update;
  if not found or v_party.status in ('disbanded', 'expired') or v_party.expires_at <= now() then
    raise exception 'PARTY_GONE:Party no longer exists.' using errcode = 'P0002';
  end if;
  if public.is_abyss_blocked(p_actor_uid, v_party.leader_uid) or public.is_abyss_blocked(p_actor_uid, v_inv.from_uid) then
    raise exception 'USER_BLOCKED:Cannot join this party.' using errcode = '42501';
  end if;

  select count(*)::integer into v_count from public.party_members where party_id = v_party.id;
  if v_count >= v_party.max_members
     and not exists (select 1 from public.party_members where party_id = v_party.id and user_id = p_actor_uid) then
    raise exception 'PARTY_FULL:Party is full.' using errcode = '54000';
  end if;

  -- Deterministically leave any previous active party
  select p.* into v_prev_party
    from public.parties p
    join public.party_members pm on pm.party_id = p.id
   where pm.user_id = p_actor_uid
     and p.id <> v_party.id
     and p.status in ('active', 'full', 'recovering')
   for update of p;
  if found then
    delete from public.party_members where party_id = v_prev_party.id and user_id = p_actor_uid;
    select user_id into v_next_leader
      from public.party_members
     where party_id = v_prev_party.id
     order by joined_at asc, user_id asc
     limit 1;
    if v_next_leader is null then
      update public.parties set status = 'disbanded', updated_at = now() where id = v_prev_party.id;
    elsif v_prev_party.leader_uid = p_actor_uid then
      update public.parties set leader_uid = v_next_leader, status = 'active', updated_at = now() where id = v_prev_party.id;
    end if;
  end if;

  insert into public.party_members (party_id, user_id)
  values (v_party.id, p_actor_uid)
  on conflict (party_id, user_id) do nothing;

  select count(*)::integer, coalesce(array_agg(user_id), array[]::uuid[])
    into v_count, v_members
    from public.party_members where party_id = v_party.id;

  update public.parties
     set status = case when v_count >= max_members then 'full' else 'active' end,
         updated_at = now()
   where id = v_party.id;

  update public.party_invites set status = 'accepted' where id = p_invite_id;

  return jsonb_build_object('action', 'accept', 'partyId', v_party.id, 'members', to_jsonb(v_members));
end;
$$;

create or replace function public.leave_party_atomic(p_uid uuid)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  v_party public.parties%rowtype;
  v_former uuid[];
  v_remaining uuid[];
  v_new_leader uuid;
  v_count integer;
begin
  select p.* into v_party
    from public.parties p
    join public.party_members pm on pm.party_id = p.id
   where pm.user_id = p_uid
     and p.status in ('active', 'full', 'recovering')
   for update of p;
  if not found then
    return jsonb_build_object('partyId', null, 'disbanded', false, 'oldLeader', null, 'newLeader', null, 'formerMembers', '[]'::jsonb, 'members', '[]'::jsonb);
  end if;

  select coalesce(array_agg(user_id), array[]::uuid[]) into v_former
    from public.party_members where party_id = v_party.id;

  delete from public.party_members where party_id = v_party.id and user_id = p_uid;

  select user_id into v_new_leader
    from public.party_members
   where party_id = v_party.id
   order by joined_at asc, user_id asc
   limit 1;

  if v_new_leader is null then
    update public.parties set status = 'disbanded', updated_at = now() where id = v_party.id;
    update public.party_invites set status = 'canceled' where party_id = v_party.id and status = 'pending';
    return jsonb_build_object('partyId', v_party.id, 'disbanded', true, 'oldLeader', v_party.leader_uid, 'newLeader', null, 'formerMembers', to_jsonb(v_former), 'members', '[]'::jsonb);
  end if;

  select count(*)::integer, coalesce(array_agg(user_id), array[]::uuid[])
    into v_count, v_remaining
    from public.party_members where party_id = v_party.id;

  if v_party.leader_uid = p_uid then
    update public.parties
       set leader_uid = v_new_leader,
           status = case when v_count >= max_members then 'full' else 'active' end,
           updated_at = now()
     where id = v_party.id;
    return jsonb_build_object('partyId', v_party.id, 'disbanded', false, 'oldLeader', v_party.leader_uid, 'newLeader', v_new_leader, 'formerMembers', to_jsonb(v_former), 'members', to_jsonb(v_remaining));
  end if;

  update public.parties
     set status = case when v_count >= max_members then 'full' else 'active' end,
         updated_at = now()
   where id = v_party.id;
  return jsonb_build_object('partyId', v_party.id, 'disbanded', false, 'oldLeader', v_party.leader_uid, 'newLeader', null, 'formerMembers', to_jsonb(v_former), 'members', to_jsonb(v_remaining));
end;
$$;

create or replace function public.kick_party_member_atomic(p_leader_uid uuid, p_target_uid uuid)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  v_party public.parties%rowtype;
  v_former uuid[];
  v_count integer;
begin
  select p.* into v_party
    from public.parties p
    join public.party_members pm on pm.party_id = p.id
   where pm.user_id = p_leader_uid
     and p.status in ('active', 'full', 'recovering')
   for update of p;
  if not found or v_party.leader_uid <> p_leader_uid then
    raise exception 'FORBIDDEN:Only the party leader can kick members.' using errcode = '42501';
  end if;
  if p_target_uid is null or p_target_uid = p_leader_uid
     or not exists (select 1 from public.party_members where party_id = v_party.id and user_id = p_target_uid) then
    raise exception 'INVALID_MEMBER:Invalid party member.' using errcode = '22023';
  end if;

  select coalesce(array_agg(user_id), array[]::uuid[]) into v_former
    from public.party_members where party_id = v_party.id;

  delete from public.party_members where party_id = v_party.id and user_id = p_target_uid;
  select count(*)::integer into v_count from public.party_members where party_id = v_party.id;
  update public.parties
     set status = case when v_count >= max_members then 'full' else 'active' end,
         updated_at = now()
   where id = v_party.id;

  return jsonb_build_object('partyId', v_party.id, 'kickedUid', p_target_uid, 'formerMembers', to_jsonb(v_former));
end;
$$;

create or replace function public.promote_party_member_atomic(p_leader_uid uuid, p_target_uid uuid)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  v_party public.parties%rowtype;
  v_members uuid[];
begin
  select p.* into v_party
    from public.parties p
    join public.party_members pm on pm.party_id = p.id
   where pm.user_id = p_leader_uid
     and p.status in ('active', 'full', 'recovering')
   for update of p;
  if not found or v_party.leader_uid <> p_leader_uid then
    raise exception 'FORBIDDEN:Only the party leader can transfer leadership.' using errcode = '42501';
  end if;
  if p_target_uid is null
     or not exists (select 1 from public.party_members where party_id = v_party.id and user_id = p_target_uid) then
    raise exception 'INVALID_MEMBER:Target is not in your party.' using errcode = '22023';
  end if;

  update public.parties set leader_uid = p_target_uid, updated_at = now() where id = v_party.id;
  select coalesce(array_agg(user_id), array[]::uuid[]) into v_members from public.party_members where party_id = v_party.id;
  return jsonb_build_object('partyId', v_party.id, 'oldLeader', v_party.leader_uid, 'newLeader', p_target_uid, 'members', to_jsonb(v_members));
end;
$$;

create or replace function public.disband_party_atomic(p_leader_uid uuid)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  v_party public.parties%rowtype;
  v_former uuid[];
begin
  select p.* into v_party
    from public.parties p
    join public.party_members pm on pm.party_id = p.id
   where pm.user_id = p_leader_uid
     and p.status in ('active', 'full', 'recovering')
   for update of p;
  if not found or v_party.leader_uid <> p_leader_uid then
    raise exception 'FORBIDDEN:Only the party leader can disband.' using errcode = '42501';
  end if;

  select coalesce(array_agg(user_id), array[]::uuid[]) into v_former from public.party_members where party_id = v_party.id;
  update public.parties set status = 'disbanded', updated_at = now() where id = v_party.id;
  update public.party_invites set status = 'canceled' where party_id = v_party.id and status = 'pending';
  delete from public.party_members where party_id = v_party.id;

  return jsonb_build_object('partyId', v_party.id, 'formerMembers', to_jsonb(v_former));
end;
$$;

-- ─── 9. Lock Down All Phase 8.5 RPCs to service_role ONLY ───────────────────────
do $$
declare
  fn text;
begin
  foreach fn in array array[
    'public.send_friend_request_atomic(uuid, uuid, integer)',
    'public.respond_friend_request_atomic(uuid, uuid, text)',
    'public.block_user_atomic(uuid, uuid, text)',
    'public.open_dm_conversation_atomic(uuid, uuid)',
    'public.send_dm_message_atomic(uuid, uuid, text, text)',
    'public.mark_messages_delivered_atomic(uuid, uuid[])',
    'public.mark_conversation_read_atomic(uuid, uuid, uuid)',
    'public.delete_message_atomic(uuid, uuid)',
    'public.create_party_atomic(uuid, integer)',
    'public.invite_to_party_atomic(uuid, uuid)',
    'public.respond_party_invite_atomic(uuid, uuid, text)',
    'public.leave_party_atomic(uuid)',
    'public.kick_party_member_atomic(uuid, uuid)',
    'public.promote_party_member_atomic(uuid, uuid)',
    'public.disband_party_atomic(uuid)'
  ] loop
    execute 'revoke execute on function ' || fn || ' from public, anon, authenticated';
    execute 'grant execute on function ' || fn || ' to service_role';
  end loop;
end $$;

-- ─── 10. Explicit Least-Privilege Table Grants (Hardened Postgres Safe) ─────────
grant select on
  public.profiles,
  public.friendships,
  public.user_blocks,
  public.friend_requests,
  public.conversations,
  public.conversation_members,
  public.messages,
  public.message_receipts,
  public.parties,
  public.party_members,
  public.party_invites,
  public.social_notifications,
  public.user_presence,
  public.world_sessions,
  public.world_invitations,
  public.world_session_guests,
  public.world_session_events,
  public.relay_allocations,
  public.join_authorizations
to authenticated;
