-- Forward security hardening migration addressing Supabase linter 0029:
-- Moves SECURITY DEFINER RLS helper functions out of the PostgREST-exposed `public` schema
-- into `private`, eliminating direct /rest/v1/rpc/* probing by authenticated clients
-- while preserving RLS policies on presence, parties, and party_members.
-- Also adds strict auth.uid() checks inside the helpers as defense in depth.

create schema if not exists private;
revoke all on schema private from public, anon;
grant usage on schema private to authenticated, service_role;

create or replace function private.are_abyss_friends(u1 uuid, u2 uuid)
returns boolean
language sql
stable
security definer
set search_path = public
as $$
    select u1 is not null
       and u2 is not null
       and u1 <> u2
       and (
           (select auth.uid()) is null
           or (select auth.uid()) = u1
           or (select auth.uid()) = u2
       )
       and exists (
           select 1 from public.friendships f
            where f.user_low = least(u1, u2)
              and f.user_high = greatest(u1, u2)
       );
$$;

create or replace function private.is_abyss_blocked(u1 uuid, u2 uuid)
returns boolean
language sql
stable
security definer
set search_path = public
as $$
    select u1 is not null
       and u2 is not null
       and (
           (select auth.uid()) is null
           or (select auth.uid()) = u1
           or (select auth.uid()) = u2
       )
       and exists (
           select 1 from public.user_blocks b
            where (b.blocker_id = u1 and b.blocked_id = u2)
               or (b.blocker_id = u2 and b.blocked_id = u1)
       );
$$;

create or replace function private.is_party_member(p_party_id uuid, p_user_id uuid)
returns boolean
language sql
stable
security definer
set search_path = public
as $$
    select p_party_id is not null
       and p_user_id is not null
       and (
           (select auth.uid()) is null
           or (select auth.uid()) = p_user_id
       )
       and exists (
           select 1 from public.party_members pm
            where pm.party_id = p_party_id
              and pm.user_id = p_user_id
       );
$$;

revoke execute on function private.are_abyss_friends(uuid, uuid) from public, anon;
revoke execute on function private.is_abyss_blocked(uuid, uuid) from public, anon;
revoke execute on function private.is_party_member(uuid, uuid) from public, anon;
grant execute on function private.are_abyss_friends(uuid, uuid) to authenticated, service_role;
grant execute on function private.is_abyss_blocked(uuid, uuid) to authenticated, service_role;
grant execute on function private.is_party_member(uuid, uuid) to authenticated, service_role;

-- Repoint RLS policies to private.* helpers
drop policy if exists presence_select_self_or_friend on public.presence;
create policy presence_select_self_or_friend
    on public.presence for select to authenticated
    using (
        user_id = (select auth.uid())
        or (
            private.are_abyss_friends((select auth.uid()), user_id)
            and not private.is_abyss_blocked((select auth.uid()), user_id)
            and exists (
                select 1 from public.users u
                 where u.id = presence.user_id
                   and u.invisible = false
            )
        )
    );

drop policy if exists parties_select_member on public.parties;
create policy parties_select_member
    on public.parties for select to authenticated
    using (
        leader_uid = (select auth.uid())
        or private.is_party_member(parties.id, (select auth.uid()))
    );

drop policy if exists party_members_select_same_party on public.party_members;
create policy party_members_select_same_party
    on public.party_members for select to authenticated
    using (
        user_id = (select auth.uid())
        or private.is_party_member(party_members.party_id, (select auth.uid()))
    );

-- Revoke authenticated EXECUTE from public copies so PostgREST /rest/v1/rpc/* cannot expose them
revoke execute on function public.are_abyss_friends(uuid, uuid) from public, anon, authenticated;
revoke execute on function public.is_abyss_blocked(uuid, uuid) from public, anon, authenticated;
revoke execute on function public.is_party_member(uuid, uuid) from public, anon, authenticated;
grant execute on function public.are_abyss_friends(uuid, uuid) to service_role;
grant execute on function public.is_abyss_blocked(uuid, uuid) to service_role;
grant execute on function public.is_party_member(uuid, uuid) to service_role;
