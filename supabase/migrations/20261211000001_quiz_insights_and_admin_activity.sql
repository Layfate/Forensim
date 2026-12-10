-- Quiz insights for professors, leave-the-app tracking for graded quizzes, and weekly activity
-- for the admin Stats tab.

-- ---------------------------------------------------------------- leave-the-app counter
-- How many times the student left the app (home, recent apps, another app) while a graded
-- attempt was in progress. Shown to the professor next to the score; it never changes the score.
alter table public.quiz_attempts add column if not exists left_app_count integer not null default 0;

create or replace function public.record_quiz_leave(p_attempt_id uuid)
returns integer
language sql
security definer
set search_path to ''
as $$
  update public.quiz_attempts
     set left_app_count = left_app_count + 1
   where id = p_attempt_id and student_id = auth.uid() and status = 'in_progress'
  returning left_app_count
$$;

revoke all on function public.record_quiz_leave(uuid) from public, anon;
grant execute on function public.record_quiz_leave(uuid) to authenticated;

-- ---------------------------------------------------------------- question analysis
-- Per question of a quiz: how many students answered, how many got it right, and the most
-- common wrong answer. Uses each student's latest submitted attempt, and only students the
-- caller teaches (admins see everyone).
create or replace function public.professor_quiz_item_analysis(p_quiz_id uuid)
returns table(question_id uuid, "position" integer, prompt text, kind text,
              students integer, answered integer, correct integer,
              top_wrong text, top_wrong_count integer)
language plpgsql
stable
security definer
set search_path to ''
as $$
#variable_conflict use_column
begin
  if not (public.is_admin() or public.my_role() = 'professor') then
    raise exception 'Professor role required' using errcode = '42501';
  end if;
  return query
  with latest as (
    select distinct on (a.student_id) a.id, a.student_id
      from public.quiz_attempts a
     where a.quiz_id = p_quiz_id and a.status = 'submitted'
       and (public.is_admin() or public.teaches_student(a.student_id))
     order by a.student_id, a.submitted_at desc nulls last
  ),
  graded as (
    select q.id as qid, l.id as attempt_id, r.option_id, r.text_answer,
           (r.option_id is not null or nullif(btrim(coalesce(r.text_answer, '')), '') is not null) as has_answer,
           case when q.kind = 'choice' then coalesce(r.option_id = k.correct_option_id, false)
                else coalesce(r.text_answer is not null
                     and private.norm_answer(r.text_answer) in (select private.norm_answer(x) from unnest(k.accepted_answers) x), false)
           end as is_correct,
           case when q.kind = 'choice' then o.body else private.norm_answer(r.text_answer) end as answer_label
      from public.questions q
      join private.answer_keys k on k.question_id = q.id
      cross join latest l
      left join public.quiz_responses r on r.question_id = q.id and r.attempt_id = l.id
      left join public.question_options o on o.id = r.option_id
     where q.quiz_id = p_quiz_id
  ),
  wrong as (
    select g.qid, g.answer_label, count(*)::integer as n,
           row_number() over (partition by g.qid order by count(*) desc, g.answer_label) as rk
      from graded g
     where g.has_answer and not g.is_correct and g.answer_label is not null and g.answer_label <> ''
     group by g.qid, g.answer_label
  )
  select q.id, q.position, q.prompt, q.kind,
         (select count(*)::integer from latest),
         coalesce((select count(*)::integer from graded g where g.qid = q.id and g.has_answer), 0),
         coalesce((select count(*)::integer from graded g where g.qid = q.id and g.is_correct), 0),
         w.answer_label, w.n
    from public.questions q
    left join wrong w on w.qid = q.id and w.rk = 1
   where q.quiz_id = p_quiz_id
   order by q.position;
end $$;

revoke all on function public.professor_quiz_item_analysis(uuid) from public, anon;
grant execute on function public.professor_quiz_item_analysis(uuid) to authenticated;

-- ---------------------------------------------------------------- weekly activity (admin)
-- One row per week (Monday start), oldest first, for the last p_weeks weeks including this one.
create or replace function public.admin_weekly_activity(p_weeks integer default 8)
returns table(week_start date, active_students integer, new_accounts integer,
              quiz_attempts integer, simulation_runs integer, lessons_completed integer, ai_requests integer)
language plpgsql
stable
security definer
set search_path to ''
as $$
#variable_conflict use_column
declare
  v_weeks integer := least(greatest(coalesce(p_weeks, 8), 1), 52);
begin
  if not public.is_admin() then
    raise exception 'Administrator role required' using errcode = '42501';
  end if;
  return query
  with weeks as (
    select (date_trunc('week', now()) - make_interval(weeks => g))::date as ws
      from generate_series(v_weeks - 1, 0, -1) g
  ),
  activity as (
    select student_id as uid, started_at as at from public.quiz_attempts
    union all select student_id, started_at from public.simulation_attempts
    union all select student_id, completed_at from public.lesson_progress
  )
  select w.ws,
         (select count(distinct a.uid)::integer from activity a
            join public.user_roles ur on ur.user_id = a.uid and ur.role = 'student'
           where a.at >= w.ws and a.at < w.ws + 7),
         (select count(*)::integer from public.profiles p where p.created_at >= w.ws and p.created_at < w.ws + 7),
         (select count(*)::integer from public.quiz_attempts x where x.started_at >= w.ws and x.started_at < w.ws + 7),
         (select count(*)::integer from public.simulation_attempts x where x.started_at >= w.ws and x.started_at < w.ws + 7),
         (select count(*)::integer from public.lesson_progress x where x.completed_at >= w.ws and x.completed_at < w.ws + 7),
         (select count(*)::integer from public.ai_usage x where x.created_at >= w.ws and x.created_at < w.ws + 7)
    from weeks w
   order by w.ws;
end $$;

revoke all on function public.admin_weekly_activity(integer) from public, anon;
grant execute on function public.admin_weekly_activity(integer) to authenticated;
