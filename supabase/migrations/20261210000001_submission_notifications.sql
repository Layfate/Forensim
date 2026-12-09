-- Professors get a notification when a student submits a quiz in one of their classes, with the
-- score. One row per (professor, quiz, student): a practice retake updates it instead of adding more.

alter table public.notifications drop constraint if exists notifications_kind_check;
alter table public.notifications add constraint notifications_kind_check check (kind in ('quiz', 'submission'));

alter table public.notifications
  add column if not exists actor_id uuid references auth.users (id) on delete cascade,
  add column if not exists score numeric,
  add column if not exists max_score numeric;

-- "New quiz" rows stay one per student per quiz; submissions are one per professor, quiz and student.
drop index if exists public.notifications_quiz_once;
create unique index notifications_quiz_once on public.notifications (user_id, kind, quiz_id)
  where quiz_id is not null and kind = 'quiz';
create unique index notifications_submission_once on public.notifications (user_id, quiz_id, actor_id)
  where kind = 'submission';

create or replace function private.notify_submission()
returns trigger language plpgsql security definer set search_path = '' as $$
declare
  v_quiz    public.quizzes;
  v_student text;
  v_score   text;
begin
  if new.status <> 'submitted' or (tg_op = 'UPDATE' and old.status = 'submitted') then return new; end if;
  select * into v_quiz from public.quizzes where id = new.quiz_id;
  if not found then return new; end if;
  select coalesce(nullif(full_name, ''), 'A student') into v_student from public.profiles where id = new.student_id;
  v_score := case when new.max_score is null or new.max_score <= 0 then 'Submitted'
                  else 'Score ' || trim_scale(coalesce(new.score, 0))::text || '/' || trim_scale(new.max_score)::text end;

  -- The student's classes that have this quiz: shared to the class, or a built-in quiz (no class) of the class's subject.
  insert into public.notifications (user_id, kind, title, body, quiz_id, class_id, actor_id, score, max_score)
  select distinct on (k.professor_id)
         k.professor_id, 'submission',
         coalesce(v_student, 'A student') || ' submitted ' || v_quiz.title,
         v_score || case when new.late then ' · late' else '' end || ' · ' || k.name ||
           case when v_quiz.kind = 'graded' then '' else ' · practice' end,
         v_quiz.id, k.id, new.student_id, new.score, new.max_score
    from public.enrollments e
    join public.classes k on k.id = e.class_id
   where e.student_id = new.student_id and e.status = 'active' and k.professor_id is not null
     and (exists (select 1 from public.quiz_classes qc where qc.quiz_id = v_quiz.id and qc.class_id = k.id)
          or (v_quiz.class_id is null and k.module_id = v_quiz.module_id))
   order by k.professor_id, k.created_at
  on conflict (user_id, quiz_id, actor_id) where kind = 'submission'
  do update set title = excluded.title, body = excluded.body, class_id = excluded.class_id,
                score = excluded.score, max_score = excluded.max_score, created_at = now(), read_at = null;
  return new;
exception when others then
  -- A notification problem must never block a student's submission.
  raise warning 'notify_submission failed: %', sqlerrm;
  return new;
end $$;

drop trigger if exists quiz_attempt_notify on public.quiz_attempts;
create trigger quiz_attempt_notify
  after insert or update of status on public.quiz_attempts
  for each row execute function private.notify_submission();
