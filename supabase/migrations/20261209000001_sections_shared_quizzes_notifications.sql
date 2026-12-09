-- 2026-12-09
-- 1. Accounts: "suspended" becomes "archived" (inactive). Admins archive and restore accounts
--    instead of suspending or deleting them, and a student account can never get a staff role.
-- 2. Sections: a professor can open several classes for the same subject (Forensic Photography
--    4A, 3A, ...). The section tells them apart.
-- 3. Shared quizzes: a professor-made quiz can be assigned to several of the professor's classes
--    (public.quiz_classes). quizzes.class_id stays the quiz's home class (who manages it).
-- 4. Notifications: students get a notification row the moment a quiz reaches one of their
--    classes (new quiz, quiz assigned to another class, built-in quiz unlocked, hidden quiz
--    published). The table is in the realtime publication so the home screen updates instantly.

-- ---------------------------------------------------------------------------
-- 1. Accounts
-- ---------------------------------------------------------------------------
alter table public.user_roles drop constraint if exists user_roles_status_check;
update public.user_roles set status = 'archived' where status = 'suspended';
alter table public.user_roles add constraint user_roles_status_check check (status in ('active', 'archived'));

create or replace function public.admin_set_role(p_user_id uuid, p_role public.app_role, p_status text default 'active')
returns public.user_roles
language plpgsql security definer set search_path = '' as $$
declare
  v_old public.user_roles;
  v_row public.user_roles;
begin
  if not public.is_admin() then
    raise exception 'Administrator role required' using errcode = '42501';
  end if;
  if p_status not in ('active', 'archived') then
    raise exception 'Status must be active or archived' using errcode = '22023';
  end if;
  if p_user_id = auth.uid() and (p_role <> 'admin' or p_status <> 'active') then
    raise exception 'Administrators cannot change or archive their own account' using errcode = '22023';
  end if;
  select * into v_old from public.user_roles where user_id = p_user_id for update;
  if not found then raise exception 'User not found' using errcode = 'P0002'; end if;
  if v_old.role = 'student' and p_role <> 'student' then
    raise exception 'Student accounts cannot become professors or administrators. Create a separate staff account instead.' using errcode = '42501';
  end if;
  if v_old.role <> 'student' and p_role = 'student' then
    raise exception 'Staff accounts cannot be turned into student accounts' using errcode = '42501';
  end if;
  update public.user_roles set role = p_role, status = p_status, updated_at = now()
   where user_id = p_user_id returning * into v_row;
  perform private.audit(case when v_old.status <> p_status
                              then case when p_status = 'archived' then 'user.archive' else 'user.restore' end
                              else 'user.role_change' end,
    'user', p_user_id::text,
    jsonb_build_object('from_role', v_old.role, 'to_role', p_role, 'from_status', v_old.status, 'to_status', p_status));
  return v_row;
end $$;

-- ---------------------------------------------------------------------------
-- 2. Several classes (sections) per subject
-- ---------------------------------------------------------------------------
drop index if exists public.classes_professor_subject_uq;
create unique index if not exists classes_professor_name_uq on public.classes (professor_id, lower(name));

create or replace function public.professor_create_class(p_module_id uuid, p_section text default null, p_term text default null)
returns public.classes
language plpgsql security definer set search_path = '' as $$
declare
  v_module  public.modules;
  v_row     public.classes;
  v_alpha   text := 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';  -- no 0/O or 1/I/L
  v_code    text;
  v_name    text;
  v_section text := nullif(btrim(coalesce(p_section, '')), '');
begin
  if public.my_role() is distinct from 'professor' then
    raise exception 'Only professors can open subject classes' using errcode = '42501';
  end if;
  select * into v_module from public.modules where id = p_module_id and published and created_by is null;
  if not found then raise exception 'Choose one of the forensic subjects' using errcode = 'P0002'; end if;
  if v_section is null and exists (select 1 from public.classes where professor_id = auth.uid() and module_id = p_module_id) then
    raise exception 'You already have a % class. Add a section (for example 4A) to tell them apart.', v_module.title using errcode = '23505';
  end if;
  if length(coalesce(v_section, '')) > 40 then
    raise exception 'Keep the section under 40 characters' using errcode = '22023';
  end if;
  if (select count(*) from public.classes where professor_id = auth.uid()) >= 40 then
    raise exception 'You can open at most 40 classes' using errcode = '22023';
  end if;
  v_name := left(v_module.title || coalesce(' · ' || v_section, ''), 120);
  if exists (select 1 from public.classes where professor_id = auth.uid() and lower(name) = lower(v_name)) then
    raise exception 'You already have a class called %', v_name using errcode = '23505';
  end if;
  loop
    v_code := '';
    for i in 1 .. 6 loop
      v_code := v_code || substr(v_alpha, 1 + floor(random() * length(v_alpha))::int, 1);
    end loop;
    exit when not exists (select 1 from public.classes where upper(join_code) = v_code);
  end loop;
  insert into public.classes (course_id, module_id, professor_id, name, term, join_code, join_open)
  values (v_module.course_id, v_module.id, auth.uid(), v_name, nullif(btrim(coalesce(p_term, '')), ''), v_code, true)
  returning * into v_row;
  perform private.audit('class.create', 'class', v_row.id::text,
    jsonb_build_object('subject', v_module.title, 'section', v_section, 'code', v_code));
  return v_row;
end $$;

-- class_id = the professor's newest class of the subject; class_count = how many they have.
drop function if exists public.list_subjects();
create function public.list_subjects()
returns table (module_id uuid, "position" integer, slug text, title text, summary text, lesson_count integer,
               class_id uuid, class_count integer)
language plpgsql stable security definer set search_path = '' as $$
begin
  if public.my_role() not in ('professor', 'admin') then
    raise exception 'Only professors can open subject classes' using errcode = '42501';
  end if;
  return query
    select m.id, m.position, m.slug, m.title, m.summary,
           (select count(*)::int from public.lessons l where l.module_id = m.id and l.published),
           (select k.id from public.classes k where k.module_id = m.id and k.professor_id = auth.uid()
             order by k.created_at desc limit 1),
           (select count(*)::int from public.classes k where k.module_id = m.id and k.professor_id = auth.uid())
    from public.modules m
    where m.published and m.created_by is null
    order by m.position;
end $$;
revoke execute on function public.list_subjects() from public, anon;
grant execute on function public.list_subjects() to authenticated;

-- ---------------------------------------------------------------------------
-- 3. One quiz, several classes
-- ---------------------------------------------------------------------------
create table if not exists public.quiz_classes (
  quiz_id  uuid not null references public.quizzes (id) on delete cascade,
  class_id uuid not null references public.classes (id) on delete cascade,
  added_at timestamptz not null default now(),
  primary key (quiz_id, class_id)
);
create index if not exists quiz_classes_class_idx on public.quiz_classes (class_id);
alter table public.quiz_classes enable row level security;
drop policy if exists quiz_classes_read on public.quiz_classes;
create policy quiz_classes_read on public.quiz_classes for select to authenticated
  using (public.is_admin() or public.is_class_professor(class_id) or public.is_class_member(class_id));
grant select on public.quiz_classes to authenticated;
grant all on public.quiz_classes to service_role;

insert into public.quiz_classes (quiz_id, class_id, added_at)
select q.id, q.class_id, q.created_at from public.quizzes q where q.class_id is not null
on conflict do nothing;

-- Every professor-made quiz is always assigned to its home class.
create or replace function private.quiz_home_class()
returns trigger language plpgsql security definer set search_path = '' as $$
begin
  if new.class_id is not null then
    insert into public.quiz_classes (quiz_id, class_id) values (new.id, new.class_id) on conflict do nothing;
  end if;
  return new;
end $$;
drop trigger if exists quiz_home_class on public.quizzes;
create trigger quiz_home_class after insert or update of class_id on public.quizzes
  for each row execute function private.quiz_home_class();

-- Deleting a class keeps quizzes that are also assigned to another class: they move home first.
create or replace function private.class_rehome_quizzes()
returns trigger language plpgsql security definer set search_path = '' as $$
begin
  update public.quizzes q
     set class_id = (select qc.class_id from public.quiz_classes qc
                      where qc.quiz_id = q.id and qc.class_id <> old.id order by qc.added_at limit 1)
   where q.class_id = old.id
     and exists (select 1 from public.quiz_classes qc where qc.quiz_id = q.id and qc.class_id <> old.id);
  return old;
end $$;
drop trigger if exists class_rehome_quizzes on public.classes;
create trigger class_rehome_quizzes before delete on public.classes
  for each row execute function private.class_rehome_quizzes();

create or replace function public.can_view_quiz(p_quiz uuid)
returns boolean
language sql stable security definer set search_path = '' as $$
  select exists (
    select 1 from public.quizzes q
    where q.id = p_quiz and (
      public.can_manage_quiz(q.id)
      or (q.published and q.class_id is not null and exists (
            select 1 from public.quiz_classes qc
            join public.enrollments e on e.class_id = qc.class_id
            join public.classes k on k.id = qc.class_id
            join public.modules m on m.id = k.module_id
            where qc.quiz_id = q.id and e.student_id = auth.uid() and e.status = 'active' and m.published))
      or (q.published and q.class_id is null and exists (
            select 1 from public.enrollments e
            join public.classes k on k.id = e.class_id
            join public.modules m on m.id = k.module_id
            where e.student_id = auth.uid() and e.status = 'active' and m.published and k.module_id = q.module_id
              and exists (select 1 from public.class_quiz_unlocks u where u.class_id = k.id and u.quiz_id = q.id)))))
$$;

/** Replaces the set of classes a professor-made quiz is assigned to (at least one, all the caller's own). */
create or replace function public.professor_set_quiz_classes(p_quiz_id uuid, p_class_ids uuid[])
returns void
language plpgsql security definer set search_path = '' as $$
declare
  v_quiz public.quizzes;
  v_ids  uuid[];
  v_bad  uuid;
begin
  select * into v_quiz from public.quizzes where id = p_quiz_id;
  if not found then raise exception 'That quiz no longer exists' using errcode = 'P0002'; end if;
  if v_quiz.class_id is null then
    raise exception 'Built-in quizzes are unlocked per class instead' using errcode = '22023';
  end if;
  if not public.can_manage_quiz(p_quiz_id) then raise exception 'Not permitted' using errcode = '42501'; end if;
  select coalesce(array_agg(distinct x), '{}') into v_ids from unnest(coalesce(p_class_ids, '{}')) x where x is not null;
  if cardinality(v_ids) = 0 then
    raise exception 'Keep the quiz in at least one class' using errcode = '22023';
  end if;
  select x into v_bad from unnest(v_ids) x
   where not (public.is_admin() or public.is_class_professor(x)) limit 1;
  if v_bad is not null then
    raise exception 'You can only assign quizzes to your own classes' using errcode = '42501';
  end if;
  -- Add the new ones first, so the home class can move before the old rows go.
  insert into public.quiz_classes (quiz_id, class_id) select p_quiz_id, x from unnest(v_ids) x on conflict do nothing;
  if not (v_quiz.class_id = any (v_ids)) then
    update public.quizzes set class_id = v_ids[1] where id = p_quiz_id;
  end if;
  delete from public.quiz_classes where quiz_id = p_quiz_id and not (class_id = any (v_ids));
  perform private.audit('quiz.assign_classes', 'quiz', p_quiz_id::text, jsonb_build_object('classes', to_jsonb(v_ids)));
end $$;
revoke execute on function public.professor_set_quiz_classes(uuid, uuid[]) from public, anon;
grant execute on function public.professor_set_quiz_classes(uuid, uuid[]) to authenticated;

drop function if exists public.my_subject_classes();
create function public.my_subject_classes()
returns table (class_id uuid, module_id uuid, name text, term text, professor_name text, "position" integer,
               slug text, title text, total_lessons integer, unlocked_lessons integer, quiz_count integer, status text,
               color text, cover_path text, join_code text)
language sql stable security definer set search_path = '' as $$
  select k.id, m.id, k.name, k.term,
         coalesce(nullif(p.full_name, ''), 'Your professor'),
         m.position, m.slug, m.title,
         (select count(*)::int from public.lessons l where l.module_id = m.id and l.published),
         case when e.status = 'active' then
           (select count(*)::int from public.class_lesson_unlocks u join public.lessons l on l.id = u.lesson_id
             where u.class_id = k.id and l.published) else 0 end,
         case when e.status = 'active' then
           (select count(*)::int from public.quizzes q where q.published
             and ((q.class_id is not null and exists (select 1 from public.quiz_classes qc where qc.quiz_id = q.id and qc.class_id = k.id))
                  or (q.class_id is null and q.module_id = m.id
                      and exists (select 1 from public.class_quiz_unlocks u where u.class_id = k.id and u.quiz_id = q.id)))) else 0 end,
         e.status,
         k.color, k.cover_path,
         k.join_code
  from public.enrollments e
  join public.classes k on k.id = e.class_id
  join public.modules m on m.id = k.module_id
  left join public.profiles p on p.id = k.professor_id
  where e.student_id = auth.uid() and e.status in ('active', 'pending') and m.published
  order by (e.status = 'pending'), m.position, k.name
$$;
revoke execute on function public.my_subject_classes() from public, anon;
grant execute on function public.my_subject_classes() to authenticated;

-- ---------------------------------------------------------------------------
-- 4. Notifications
-- ---------------------------------------------------------------------------
create table if not exists public.notifications (
  id         bigint generated always as identity primary key,
  user_id    uuid not null references auth.users (id) on delete cascade,
  kind       text not null check (kind in ('quiz')),
  title      text not null,
  body       text not null default '',
  quiz_id    uuid references public.quizzes (id) on delete cascade,
  class_id   uuid references public.classes (id) on delete set null,
  created_at timestamptz not null default now(),
  read_at    timestamptz
);
create index if not exists notifications_user_idx on public.notifications (user_id, created_at desc);
create unique index if not exists notifications_quiz_once on public.notifications (user_id, kind, quiz_id) where quiz_id is not null;
alter table public.notifications enable row level security;
drop policy if exists notifications_own on public.notifications;
create policy notifications_own on public.notifications for select to authenticated using (user_id = auth.uid());
grant select on public.notifications to authenticated;
grant all on public.notifications to service_role;

do $$
begin
  if not exists (select 1 from pg_publication_tables where pubname = 'supabase_realtime' and schemaname = 'public' and tablename = 'notifications') then
    alter publication supabase_realtime add table public.notifications;
  end if;
end $$;

/** Tells every approved student of [p_class] that [p_quiz] is there (once per student and quiz). */
create or replace function private.notify_quiz(p_quiz uuid, p_class uuid)
returns void language plpgsql security definer set search_path = '' as $$
declare
  v_quiz  public.quizzes;
  v_class public.classes;
  v_prof  text;
  v_body  text;
begin
  select * into v_quiz from public.quizzes where id = p_quiz;
  if not found or not v_quiz.published then return; end if;
  select * into v_class from public.classes where id = p_class;
  if not found then return; end if;
  select coalesce(nullif(full_name, ''), 'Your professor') into v_prof from public.profiles where id = v_class.professor_id;
  v_body := coalesce(v_prof, 'Your professor') || ' posted a ' ||
            case when v_quiz.kind = 'graded' then 'graded quiz' else 'practice quiz' end ||
            ' in ' || v_class.name ||
            case when v_quiz.available_from is not null and v_quiz.available_from > now()
                 then '. It opens ' || to_char(v_quiz.available_from at time zone 'Asia/Manila', 'Mon FMDD, FMHH12:MI AM') || '.'
                 when v_quiz.available_until is not null
                 then '. Due ' || to_char(v_quiz.available_until at time zone 'Asia/Manila', 'Mon FMDD, FMHH12:MI AM') || '.'
                 else '.' end;
  insert into public.notifications (user_id, kind, title, body, quiz_id, class_id)
  select e.student_id, 'quiz', v_quiz.title, v_body, v_quiz.id, v_class.id
    from public.enrollments e
   where e.class_id = p_class and e.status = 'active'
  on conflict do nothing;
end $$;

create or replace function private.on_quiz_class_added()
returns trigger language plpgsql security definer set search_path = '' as $$
begin
  perform private.notify_quiz(new.quiz_id, new.class_id);
  return new;
end $$;
drop trigger if exists quiz_classes_notify on public.quiz_classes;
create trigger quiz_classes_notify after insert on public.quiz_classes
  for each row execute function private.on_quiz_class_added();
drop trigger if exists quiz_unlock_notify on public.class_quiz_unlocks;
create trigger quiz_unlock_notify after insert on public.class_quiz_unlocks
  for each row execute function private.on_quiz_class_added();

create or replace function private.on_quiz_published()
returns trigger language plpgsql security definer set search_path = '' as $$
declare r record;
begin
  if new.published and not coalesce(old.published, false) then
    for r in select class_id from public.quiz_classes where quiz_id = new.id
             union select class_id from public.class_quiz_unlocks where quiz_id = new.id loop
      perform private.notify_quiz(new.id, r.class_id);
    end loop;
  end if;
  return new;
end $$;
drop trigger if exists quiz_published_notify on public.quizzes;
create trigger quiz_published_notify after update of published on public.quizzes
  for each row execute function private.on_quiz_published();

/** Marks the caller's notifications read: the given ids, or all of them when p_ids is null. */
create or replace function public.mark_notifications_read(p_ids bigint[] default null)
returns void language sql security definer set search_path = '' as $$
  update public.notifications set read_at = now()
   where user_id = auth.uid() and read_at is null and (p_ids is null or id = any (p_ids))
$$;
revoke execute on function public.mark_notifications_read(bigint[]) from public, anon;
grant execute on function public.mark_notifications_read(bigint[]) to authenticated;

notify pgrst, 'reload schema';
