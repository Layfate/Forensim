-- Join requests: when a student asks to join a class that needs approval, the class professor gets a
-- notification. When the professor approves or declines, that notification goes away and the student
-- is told the result.

alter table public.notifications drop constraint if exists notifications_kind_check;
alter table public.notifications add constraint notifications_kind_check
  check (kind in ('quiz', 'submission', 'join_request', 'join_result'));

-- One live request notification per professor, class and student; one result per student and class.
create unique index if not exists notifications_join_request_once on public.notifications (user_id, class_id, actor_id)
  where kind = 'join_request';
create unique index if not exists notifications_join_result_once on public.notifications (user_id, class_id)
  where kind = 'join_result';

create or replace function private.notify_join()
returns trigger language plpgsql security definer set search_path = '' as $$
declare
  v_class   public.classes;
  v_student text;
  v_row     public.enrollments;
begin
  v_row := case when tg_op = 'DELETE' then old else new end;
  select * into v_class from public.classes where id = v_row.class_id;
  if not found then return v_row; end if;

  -- New request (or a request again after leaving): tell the professor.
  if tg_op <> 'DELETE' and new.status = 'pending' and (tg_op = 'INSERT' or old.status is distinct from 'pending') then
    if v_class.professor_id is not null then
      select coalesce(nullif(full_name, ''), 'A student') into v_student from public.profiles where id = new.student_id;
      insert into public.notifications (user_id, kind, title, body, class_id, actor_id)
      values (v_class.professor_id, 'join_request',
              coalesce(v_student, 'A student') || ' wants to join ' || v_class.name,
              'Tap to approve or decline the request.', v_class.id, new.student_id)
      on conflict (user_id, class_id, actor_id) where kind = 'join_request'
      do update set title = excluded.title, body = excluded.body, created_at = now(), read_at = null;
    end if;
    return new;
  end if;

  -- Request handled: approved (pending -> active) or declined (pending row deleted).
  if (tg_op = 'UPDATE' and old.status = 'pending' and new.status = 'active')
     or (tg_op = 'DELETE' and old.status = 'pending') then
    delete from public.notifications
     where kind = 'join_request' and class_id = v_class.id and actor_id = v_row.student_id;
    insert into public.notifications (user_id, kind, title, body, class_id)
    values (v_row.student_id, 'join_result',
            case when tg_op = 'UPDATE' then 'You''re in ' || v_class.name else 'Request not accepted' end,
            case when tg_op = 'UPDATE' then 'Your professor approved your request. The class is now on your Home screen.'
                 else 'Your request to join ' || v_class.name || ' was declined. Ask your professor if you think this is a mistake.' end,
            v_class.id)
    on conflict (user_id, class_id) where kind = 'join_result'
    do update set title = excluded.title, body = excluded.body, created_at = now(), read_at = null;
  end if;
  return v_row;
exception when others then
  -- A notification problem must never block joining or reviewing.
  raise warning 'notify_join failed: %', sqlerrm;
  return v_row;
end $$;

drop trigger if exists enrollment_notify_join on public.enrollments;
create trigger enrollment_notify_join
  after insert or update of status or delete on public.enrollments
  for each row execute function private.notify_join();

-- Requests already waiting before this migration.
insert into public.notifications (user_id, kind, title, body, class_id, actor_id, created_at)
select k.professor_id, 'join_request',
       coalesce(nullif(p.full_name, ''), 'A student') || ' wants to join ' || k.name,
       'Tap to approve or decline the request.', k.id, e.student_id, e.enrolled_at
  from public.enrollments e
  join public.classes k on k.id = e.class_id
  left join public.profiles p on p.id = e.student_id
 where e.status = 'pending' and k.professor_id is not null
on conflict do nothing;
