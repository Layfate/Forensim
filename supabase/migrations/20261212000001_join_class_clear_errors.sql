-- join_class: tell students exactly why a code didn't work.
-- Before, an unknown code and a class with enrollment closed both raised
-- "Join code not recognised or enrollment is closed", so a student couldn't tell a typo from a
-- closed class. Same behaviour otherwise (approval rule, never downgrading an active student).
-- The app reads both the message and the SQLSTATE (P0002 unknown code, 55000 closed, 42501 role).

create or replace function public.join_class(p_code text)
returns public.enrollments
language plpgsql security definer set search_path = '' as $$
declare
  v_code   text := upper(btrim(coalesce(p_code, '')));
  v_class  public.classes;
  v_row    public.enrollments;
  v_status text;
begin
  if public.my_role() is distinct from 'student' then
    raise exception 'Only active student accounts can join a class' using errcode = '42501';
  end if;
  if length(v_code) = 0 then
    raise exception 'Enter a class code' using errcode = '22023';
  end if;
  select * into v_class from public.classes where upper(join_code) = v_code;
  if not found then
    raise exception 'No class uses this code' using errcode = 'P0002';
  end if;
  if not v_class.join_open then
    raise exception 'This class is not accepting new students right now' using errcode = '55000';
  end if;
  v_status := case when v_class.require_approval then 'pending' else 'active' end;
  insert into public.enrollments (class_id, student_id, status)
  values (v_class.id, auth.uid(), v_status)
  on conflict (class_id, student_id) do update
    -- Never downgrade a student who is already in; otherwise apply the class rule again.
    set status = case when public.enrollments.status = 'active' then 'active' else excluded.status end
  returning * into v_row;
  return v_row;
end $$;

revoke execute on function public.join_class(text) from public, anon;
grant execute on function public.join_class(text) to authenticated;

notify pgrst, 'reload schema';
