-- 2026-12-12  Accounts are "active" or "inactive" (was "archived"), and status changes are limited.
--
-- 1. The inactive status is now called "inactive". "archived" is still accepted from older app
--    versions and stored as "inactive".
-- 2. An account's status can change at most 5 times in 24 hours. After the 5th change it is locked
--    for 24 hours from that change, so an account can't be switched on and off repeatedly. The
--    count comes from the audit log, which can't be edited, so the limit can't be reset by hand.
-- 3. admin_status_locks() tells the admin app which accounts are close to or at the limit.

-- ---------------------------------------------------------------------------
-- 1. archived -> inactive
-- ---------------------------------------------------------------------------
alter table public.user_roles drop constraint if exists user_roles_status_check;
update public.user_roles set status = 'inactive' where status in ('archived', 'suspended');
alter table public.user_roles add constraint user_roles_status_check check (status in ('active', 'inactive'));

-- Status changes per account are looked up by account and time.
create index if not exists audit_logs_object_time_idx on public.audit_logs (object_type, object_id, created_at desc);

-- ---------------------------------------------------------------------------
-- 2. The limit
-- ---------------------------------------------------------------------------
create or replace function private.status_change_limit() returns int language sql immutable set search_path = '' as $$ select 5 $$;

-- Status changes of one account in the last 24 hours (old and new audit action names).
create or replace function private.status_changes_24h(p_user_id uuid)
returns table (changes int, last_change timestamptz)
language sql stable security definer set search_path = '' as $$
  select count(*)::int, max(a.created_at)
    from public.audit_logs a
   where a.object_type = 'user' and a.object_id = p_user_id::text
     and a.action in ('user.activate', 'user.deactivate', 'user.archive', 'user.restore')
     and a.created_at > now() - interval '24 hours'
$$;

create or replace function public.admin_set_role(p_user_id uuid, p_role public.app_role, p_status text default 'active')
returns public.user_roles
language plpgsql security definer set search_path = '' as $$
declare
  v_old     public.user_roles;
  v_row     public.user_roles;
  v_status  text := case when p_status = 'archived' then 'inactive' else p_status end;
  v_changes int;
  v_last    timestamptz;
begin
  if not public.is_admin() then
    raise exception 'Administrator role required' using errcode = '42501';
  end if;
  if v_status not in ('active', 'inactive') then
    raise exception 'Status must be active or inactive' using errcode = '22023';
  end if;
  if p_user_id = auth.uid() and (p_role <> 'admin' or v_status <> 'active') then
    raise exception 'Administrators cannot change the role of their own account or make it inactive' using errcode = '22023';
  end if;
  select * into v_old from public.user_roles where user_id = p_user_id for update;
  if not found then raise exception 'User not found' using errcode = 'P0002'; end if;
  if v_old.role = 'student' and p_role <> 'student' then
    raise exception 'Student accounts cannot become professors or administrators. Create a separate staff account instead.' using errcode = '42501';
  end if;
  if v_old.role <> 'student' and p_role = 'student' then
    raise exception 'Staff accounts cannot be turned into student accounts' using errcode = '42501';
  end if;
  if v_old.status <> v_status then
    select c.changes, c.last_change into v_changes, v_last from private.status_changes_24h(p_user_id) c;
    if v_changes >= private.status_change_limit() then
      raise exception 'This account''s status was changed 5 times in 24 hours. It can be changed again after %', to_char((v_last + interval '24 hours') at time zone 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"')
        using errcode = '22023',
              hint = 'status_change_limit';
    end if;
  end if;
  update public.user_roles set role = p_role, status = v_status, updated_at = now()
   where user_id = p_user_id returning * into v_row;
  perform private.audit(case when v_old.status <> v_status
                              then case when v_status = 'inactive' then 'user.deactivate' else 'user.activate' end
                              else 'user.role_change' end,
    'user', p_user_id::text,
    jsonb_build_object('from_role', v_old.role, 'to_role', p_role, 'from_status', v_old.status, 'to_status', v_status));
  return v_row;
end $$;

-- ---------------------------------------------------------------------------
-- 3. Locks for the admin app
-- ---------------------------------------------------------------------------
-- Every account whose status changed in the last 24 hours: how many times, and until when it is
-- locked (null while it can still be changed).
create or replace function public.admin_status_locks()
returns table (user_id uuid, changes int, locked_until timestamptz)
language plpgsql stable security definer set search_path = '' as $$
begin
  if not public.is_admin() then
    raise exception 'Administrator role required' using errcode = '42501';
  end if;
  return query
    select a.object_id::uuid,
           count(*)::int,
           case when count(*) >= private.status_change_limit() then max(a.created_at) + interval '24 hours' end
      from public.audit_logs a
     where a.object_type = 'user'
       and a.action in ('user.activate', 'user.deactivate', 'user.archive', 'user.restore')
       and a.created_at > now() - interval '24 hours'
       and a.object_id ~ '^[0-9a-f-]{36}$'
     group by a.object_id;
end $$;

revoke execute on function public.admin_set_role(uuid, public.app_role, text) from public, anon;
grant execute on function public.admin_set_role(uuid, public.app_role, text) to authenticated;
revoke execute on function public.admin_status_locks() from public, anon;
grant execute on function public.admin_status_locks() to authenticated;
revoke all on function private.status_changes_24h(uuid) from public, anon, authenticated;

notify pgrst, 'reload schema';
