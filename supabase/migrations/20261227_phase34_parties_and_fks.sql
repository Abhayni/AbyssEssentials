-- Abyss Essentials Phase 2 & 3.3 — Parties + Schema-Aligned Helpers
-- Verified against Abhayni/AbyssBackend migration 20261225000001_abyss_schema.sql:
--   public.profiles(id)
--   public.friendships(user_a, user_b) with CHECK (user_a < user_b)
--   public.user_blocks(blocker_id, blocked_id)
-- Strictly additive / non-destructive (no DROP statements).

-- 1. Helper functions matching AbyssBackend canonical friendship/block schema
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
        where f.user_a = least(u1, u2)
          and f.user_b = greatest(u1, u2)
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

-- 2. Parties metadata tables
create table if not exists public.parties (
  id uuid primary key default gen_random_uuid(),
  leader_uid uuid not null references public.profiles(id) on delete cascade,
  created_at timestamptz not null default now(),
  expires_at timestamptz not null default (now() + interval '4 hours')
);
create index if not exists idx_parties_leader_uid on public.parties (leader_uid);

create table if not exists public.party_members (
  party_id uuid not null references public.parties(id) on delete cascade,
  user_id uuid not null references public.profiles(id) on delete cascade,
  joined_at timestamptz not null default now(),
  primary key (party_id, user_id)
);
create index if not exists idx_party_members_user_id on public.party_members (user_id);

create table if not exists public.party_invites (
  id uuid primary key default gen_random_uuid(),
  party_id uuid not null references public.parties(id) on delete cascade,
  from_uid uuid not null references public.profiles(id) on delete cascade,
  to_uid uuid not null references public.profiles(id) on delete cascade,
  status text not null default 'pending' check (status in ('pending', 'accepted', 'declined', 'canceled', 'expired')),
  created_at timestamptz not null default now(),
  expires_at timestamptz not null default (now() + interval '10 minutes'),
  constraint chk_party_inv_not_self check (from_uid <> to_uid)
);
create index if not exists idx_party_invites_to_pending on public.party_invites (to_uid, expires_at)
  where status = 'pending';

-- 3. RLS (read-only for participants; mutations via service_role backend only)
alter table public.parties enable row level security;
alter table public.party_members enable row level security;
alter table public.party_invites enable row level security;

create or replace function public.is_party_member(p_party_id uuid, p_uid uuid)
returns boolean
language sql
stable
security definer
set search_path = public
as $$
  select p_party_id is not null
     and p_uid is not null
     and exists (
       select 1 from public.party_members pm
        where pm.party_id = p_party_id
          and pm.user_id = p_uid
     );
$$;

revoke execute on function public.is_party_member(uuid, uuid) from public, anon;
grant execute on function public.is_party_member(uuid, uuid) to authenticated, service_role;

create policy parties_select_member
  on public.parties for select to authenticated
  using (
    leader_uid = (select auth.uid())
    or public.is_party_member(parties.id, (select auth.uid()))
  );

create policy party_members_select_same_party
  on public.party_members for select to authenticated
  using (
    user_id = (select auth.uid())
    or public.is_party_member(party_members.party_id, (select auth.uid()))
  );

create policy party_invites_select_participant
  on public.party_invites for select to authenticated
  using (
    from_uid = (select auth.uid())
    or to_uid = (select auth.uid())
  );

revoke insert, update, delete on public.parties from anon, authenticated;
revoke insert, update, delete on public.party_members from anon, authenticated;
revoke insert, update, delete on public.party_invites from anon, authenticated;

-- 4. Optional FK alignment on world_* tables (safe if world_* already created)
do $$
begin
  if exists (select 1 from information_schema.tables where table_schema = 'public' and table_name = 'world_sessions')
     and not exists (select 1 from pg_constraint where conname = 'fk_world_sessions_host_profile') then
    alter table public.world_sessions
      add constraint fk_world_sessions_host_profile
      foreign key (host_uid) references public.profiles(id) on delete cascade;
  end if;
  if exists (select 1 from information_schema.tables where table_schema = 'public' and table_name = 'world_invitations')
     and not exists (select 1 from pg_constraint where conname = 'fk_world_inv_host_profile') then
    alter table public.world_invitations
      add constraint fk_world_inv_host_profile
      foreign key (host_uid) references public.profiles(id) on delete cascade;
    alter table public.world_invitations
      add constraint fk_world_inv_recipient_profile
      foreign key (recipient_uid) references public.profiles(id) on delete cascade;
  end if;
  if exists (select 1 from information_schema.tables where table_schema = 'public' and table_name = 'world_session_guests')
     and not exists (select 1 from pg_constraint where conname = 'fk_world_guests_profile') then
    alter table public.world_session_guests
      add constraint fk_world_guests_profile
      foreign key (guest_uid) references public.profiles(id) on delete cascade;
  end if;
  if exists (select 1 from information_schema.tables where table_schema = 'public' and table_name = 'world_session_events')
     and not exists (select 1 from pg_constraint where conname = 'fk_world_events_actor_profile') then
    alter table public.world_session_events
      add constraint fk_world_events_actor_profile
      foreign key (actor_uid) references public.profiles(id) on delete cascade;
  end if;
end $$;
