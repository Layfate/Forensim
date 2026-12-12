-- 2026-12-12  Grade security before ForenSim is used for real grades.
--
-- 1. Active accounts only. An inactive account keeps a valid sign-in token until it expires, so
--    every permission helper, every own-row policy and every student RPC now checks that the
--    caller's account is active, and a PostgREST pre-request check refuses any other API call from
--    an inactive account (only my_role stays open, so the app can tell the person why).
-- 2. Class scope. A professor could read (and release) the results of any student they teach in
--    any class, including another professor's quiz or case. Professors now see a quiz attempt only
--    through a class of theirs that the quiz is assigned to (or unlocked in, for built-in quizzes)
--    and that the student is enrolled in, and a case attempt only when the case belongs to one of
--    their classes. Practice runs of the built-in catalogue are visible to the student and admins.
-- 3. Safe simulation summary. Students could read simulation_attempts.feedback straight from the
--    table before their professor released it. The feedback column is no longer readable through
--    the API. get_simulation_feedback() returns the summary to the student and the detail only
--    after a server-side check (released, or a practice run, or the caller reviews that class).
--    review_simulation_attempts() gives professors and admins the attempts they may review.

-- ---------------------------------------------------------------------------
-- 1. Active accounts
-- ---------------------------------------------------------------------------
create or replace function public.caller_is_active() returns boolean
language sql stable security definer set search_path = '' as $$
  select exists (select 1 from public.user_roles r where r.user_id = auth.uid() and r.status = 'active')
$$;

-- PostgREST runs this before every API request (pgrst.db_pre_request, set below).
create or replace function public.check_account_active() returns void
language plpgsql stable security definer set search_path = '' as $$
begin
  if auth.uid() is null or public.caller_is_active() then
    return;
  end if;
  -- The app asks my_role() at sign-in; it returns null for an inactive account, and the app
  -- explains why. Everything else is refused.
  if coalesce(current_setting('request.path', true), '') like '%/rpc/my_role' then
    return;
  end if;
  raise exception 'Account inactive' using errcode = '42501', hint = 'account_inactive';
end $$;

alter role authenticator set pgrst.db_pre_request = 'public.check_account_active';

create or replace function public.is_class_professor(p_class uuid) returns boolean
language sql stable security definer set search_path = '' as $$
  select public.caller_is_active()
     and exists (select 1 from public.classes k where k.id = p_class and k.professor_id = auth.uid())
$$;

create or replace function public.is_class_member(p_class uuid) returns boolean
language sql stable security definer set search_path = '' as $$
  select public.caller_is_active()
     and exists (select 1 from public.enrollments e
                 where e.class_id = p_class and e.student_id = auth.uid() and e.status = 'active')
$$;

create or replace function public.teaches_student(p_student uuid) returns boolean
language sql stable security definer set search_path = '' as $$
  select public.caller_is_active()
     and exists (select 1 from public.enrollments e
                 join public.classes k on k.id = e.class_id
                 where e.student_id = p_student and k.professor_id = auth.uid())
$$;

create or replace function private.shares_class_with(p_user uuid) returns boolean
language sql stable security definer set search_path = '' as $$
  select public.caller_is_active() and exists (
    select 1 from public.classes k
    where (k.professor_id = p_user
           or exists (select 1 from public.enrollments e where e.class_id = k.id and e.student_id = p_user and e.status = 'active'))
      and (k.professor_id = (select auth.uid())
           or exists (select 1 from public.enrollments e where e.class_id = k.id and e.student_id = (select auth.uid()) and e.status = 'active')))
$$;

create or replace function public.can_chat(p_class uuid) returns boolean
language sql stable security definer set search_path = '' as $$
  select public.is_admin() or public.is_class_professor(p_class) or public.is_class_member(p_class)
$$;

create or replace function public.can_view_lesson(p_lesson uuid) returns boolean
language sql stable security definer set search_path = '' as $$
  select public.caller_is_active() and exists (
    select 1 from public.lessons l
    where l.id = p_lesson and (
      public.can_manage_module(l.module_id)
      or (l.published and exists (
            select 1 from public.class_lesson_unlocks u
            join public.classes k on k.id = u.class_id
            join public.modules m on m.id = k.module_id
            join public.enrollments e on e.class_id = k.id
            where u.lesson_id = l.id and m.published and e.student_id = auth.uid() and e.status = 'active'))))
$$;

create or replace function public.can_view_quiz(p_quiz uuid) returns boolean
language sql stable security definer set search_path = '' as $$
  select public.caller_is_active() and exists (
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

-- Student write paths: refuse an inactive account even if the pre-request check is ever removed.
create or replace function public.save_quiz_response(p_attempt_id uuid, p_question_id uuid, p_option_id uuid)
returns void
language plpgsql security definer set search_path = '' as $$
declare
  v_attempt public.quiz_attempts;
begin
  if not public.caller_is_active() then
    raise exception 'Account inactive' using errcode = '42501';
  end if;
  select * into v_attempt from public.quiz_attempts where id = p_attempt_id for update;
  if not found or v_attempt.student_id <> auth.uid() then
    raise exception 'Attempt not found' using errcode = 'P0002';
  end if;
  if v_attempt.status <> 'in_progress' then
    raise exception 'Attempt already submitted' using errcode = '22023';
  end if;
  if v_attempt.deadline_at is not null and now() > v_attempt.deadline_at + interval '15 seconds' then
    raise exception 'Time limit exceeded' using errcode = '22023';
  end if;
  if not exists (select 1 from public.questions q join public.question_options o on o.question_id = q.id
                 where q.id = p_question_id and q.quiz_id = v_attempt.quiz_id and q.kind in ('choice', 'true_false') and o.id = p_option_id) then
    raise exception 'Invalid question or option' using errcode = '22023';
  end if;
  insert into public.quiz_responses (attempt_id, question_id, option_id, text_answer)
  values (p_attempt_id, p_question_id, p_option_id, null)
  on conflict (attempt_id, question_id) do update set option_id = excluded.option_id, text_answer = null, saved_at = now();
end $$;

create or replace function public.save_quiz_text_response(p_attempt_id uuid, p_question_id uuid, p_text text)
returns void
language plpgsql security definer set search_path = '' as $$
declare
  v_attempt public.quiz_attempts;
  v_text    text := btrim(coalesce(p_text, ''));
begin
  if not public.caller_is_active() then
    raise exception 'Account inactive' using errcode = '42501';
  end if;
  select * into v_attempt from public.quiz_attempts where id = p_attempt_id for update;
  if not found or v_attempt.student_id <> auth.uid() then
    raise exception 'Attempt not found' using errcode = 'P0002';
  end if;
  if v_attempt.status <> 'in_progress' then
    raise exception 'Attempt already submitted' using errcode = '22023';
  end if;
  if v_attempt.deadline_at is not null and now() > v_attempt.deadline_at + interval '15 seconds' then
    raise exception 'Time limit exceeded' using errcode = '22023';
  end if;
  if not exists (select 1 from public.questions q
                 where q.id = p_question_id and q.quiz_id = v_attempt.quiz_id and q.kind = 'fill_blank') then
    raise exception 'Invalid question' using errcode = '22023';
  end if;
  if length(v_text) > 500 then
    raise exception 'Answer is too long' using errcode = '22023';
  end if;
  if v_text = '' then
    delete from public.quiz_responses where attempt_id = p_attempt_id and question_id = p_question_id;
    return;
  end if;
  insert into public.quiz_responses (attempt_id, question_id, option_id, text_answer)
  values (p_attempt_id, p_question_id, null, v_text)
  on conflict (attempt_id, question_id) do update set option_id = null, text_answer = excluded.text_answer, saved_at = now();
end $$;

create or replace function public.record_quiz_leave(p_attempt_id uuid)
returns integer
language sql security definer set search_path = '' as $$
  update public.quiz_attempts
     set left_app_count = left_app_count + 1
   where id = p_attempt_id and student_id = auth.uid() and status = 'in_progress' and public.caller_is_active()
  returning left_app_count
$$;

create or replace function public.save_case_progress(p_attempt_id uuid, p_progress integer, p_events jsonb)
returns void
language plpgsql security definer set search_path = '' as $$
begin
  if not public.caller_is_active() then
    raise exception 'Account inactive' using errcode = '42501';
  end if;
  if p_events is null or jsonb_typeof(p_events) <> 'array' then
    raise exception 'Invalid progress' using errcode = '22023';
  end if;
  if jsonb_array_length(p_events) > 4000 or pg_column_size(p_events) > 1048576 then
    raise exception 'Progress is too large to save' using errcode = '22023';
  end if;
  update public.simulation_attempts
     set progress = least(greatest(coalesce(p_progress, 0), 0), 99),
         checkpoint = p_events,
         checkpoint_at = now()
   where id = p_attempt_id and student_id = auth.uid() and status = 'in_progress';
  if not found then
    raise exception 'This case is already submitted or is not yours.' using errcode = '22023';
  end if;
end $$;

-- ---------------------------------------------------------------------------
-- 2. Class scope for results
-- ---------------------------------------------------------------------------
-- A quiz attempt is reviewable by an admin, or by the professor of a class that the quiz reaches
-- (assigned through quiz_classes, or a built-in quiz unlocked in that class) and that the student
-- is enrolled in (any enrollment status, so results stay visible after a student is dropped).
create or replace function public.can_review_quiz_attempt(p_quiz uuid, p_student uuid) returns boolean
language sql stable security definer set search_path = '' as $$
  select public.is_admin() or (public.caller_is_active() and exists (
    select 1 from public.quizzes q
    join public.classes k on k.professor_id = auth.uid()
    join public.enrollments e on e.class_id = k.id and e.student_id = p_student
    where q.id = p_quiz and (
      exists (select 1 from public.quiz_classes qc where qc.quiz_id = q.id and qc.class_id = k.id)
      or (q.class_id is null and k.module_id = q.module_id
          and exists (select 1 from public.class_quiz_unlocks u where u.class_id = k.id and u.quiz_id = q.id)))))
$$;

-- A case attempt is reviewable by an admin, or by the professor of the class the case belongs to.
create or replace function public.can_review_case_attempt(p_case_session uuid) returns boolean
language sql stable security definer set search_path = '' as $$
  select public.is_admin() or (p_case_session is not null and exists (
    select 1 from public.case_sessions s where s.id = p_case_session and public.is_class_professor(s.class_id)))
$$;

-- Lesson progress: a professor sees progress on lessons of their own classes' subjects only.
create or replace function public.can_review_lesson_progress(p_lesson uuid, p_student uuid) returns boolean
language sql stable security definer set search_path = '' as $$
  select public.is_admin() or (public.caller_is_active() and exists (
    select 1 from public.lessons l
    join public.classes k on k.module_id = l.module_id and k.professor_id = auth.uid()
    join public.enrollments e on e.class_id = k.id and e.student_id = p_student
    where l.id = p_lesson))
$$;

drop policy if exists quiz_attempts_select on public.quiz_attempts;
create policy quiz_attempts_select on public.quiz_attempts for select to authenticated
  using ((student_id = (select auth.uid()) and public.caller_is_active())
         or public.can_review_quiz_attempt(quiz_id, student_id));

drop policy if exists quiz_responses_select on public.quiz_responses;
create policy quiz_responses_select on public.quiz_responses for select to authenticated
  using (exists (select 1 from public.quiz_attempts a where a.id = attempt_id
                 and ((a.student_id = (select auth.uid()) and public.caller_is_active())
                      or public.can_review_quiz_attempt(a.quiz_id, a.student_id))));

drop policy if exists sim_attempts_select on public.simulation_attempts;
create policy sim_attempts_select on public.simulation_attempts for select to authenticated
  using ((student_id = (select auth.uid()) and public.caller_is_active())
         or public.can_review_case_attempt(case_session_id));

drop policy if exists sim_events_select on public.simulation_events;
create policy sim_events_select on public.simulation_events for select to authenticated
  using (exists (select 1 from public.simulation_attempts a where a.id = attempt_id
                 and ((a.student_id = (select auth.uid()) and public.caller_is_active())
                      or public.can_review_case_attempt(a.case_session_id))));

drop policy if exists lesson_progress_select on public.lesson_progress;
create policy lesson_progress_select on public.lesson_progress for select to authenticated
  using ((student_id = (select auth.uid()) and public.caller_is_active())
         or public.can_review_lesson_progress(lesson_id, student_id));

-- Own rows of other tables: active accounts only.
drop policy if exists training_progress_select on public.training_progress;
create policy training_progress_select on public.training_progress for select to authenticated
  using ((student_id = (select auth.uid()) and public.caller_is_active()) or public.is_admin() or public.teaches_student(student_id));

drop policy if exists notifications_own on public.notifications;
create policy notifications_own on public.notifications for select to authenticated
  using (user_id = (select auth.uid()) and public.caller_is_active());

drop policy if exists daily_activity_own on public.daily_activity;
create policy daily_activity_own on public.daily_activity for select to authenticated
  using (user_id = (select auth.uid()) and public.caller_is_active());

drop policy if exists ai_usage_select on public.ai_usage;
create policy ai_usage_select on public.ai_usage for select to authenticated
  using ((user_id = (select auth.uid()) and public.caller_is_active()) or public.is_admin());

drop policy if exists profiles_select on public.profiles;
create policy profiles_select on public.profiles for select to authenticated
  using ((id = (select auth.uid()) and public.caller_is_active()) or public.is_admin() or public.teaches_student(id));

drop policy if exists profiles_update_self on public.profiles;
create policy profiles_update_self on public.profiles for update to authenticated
  using (id = (select auth.uid()) and public.caller_is_active())
  with check (id = (select auth.uid()) and public.caller_is_active());

drop policy if exists content_reports_insert on public.content_reports;
create policy content_reports_insert on public.content_reports for insert to authenticated
  with check (reporter_id = (select auth.uid()) and public.caller_is_active() and status = 'open'
              and resolved_at is null and resolved_by is null
              and (class_id is null or public.is_class_member(class_id) or public.is_class_professor(class_id)));

drop policy if exists content_reports_select on public.content_reports;
create policy content_reports_select on public.content_reports for select to authenticated
  using ((reporter_id = (select auth.uid()) and public.caller_is_active()) or public.is_admin()
         or (class_id is not null and public.is_class_professor(class_id)));

-- Classes and enrollments: the own-row branches checked enrollment inline, without the account.
-- A pending student still sees the class they asked to join (to show "Pending approval").
drop policy if exists classes_select on public.classes;
create policy classes_select on public.classes for select to authenticated
  using (public.is_admin()
         or (public.caller_is_active() and (professor_id = (select auth.uid())
             or exists (select 1 from public.enrollments e where e.class_id = classes.id and e.student_id = (select auth.uid())))));

drop policy if exists classes_update on public.classes;
create policy classes_update on public.classes for update to authenticated
  using (public.is_admin() or public.is_class_professor(id))
  with check (public.is_admin() or public.is_class_professor(id));

drop policy if exists enrollments_select on public.enrollments;
create policy enrollments_select on public.enrollments for select to authenticated
  using ((student_id = (select auth.uid()) and public.caller_is_active()) or public.is_admin() or public.is_class_professor(class_id));

create or replace function public.can_manage_class_cover(p_class uuid) returns boolean
language sql stable security definer set search_path = '' as $$
  select p_class is not null and (public.is_admin() or public.is_class_professor(p_class))
$$;

create or replace function public.can_view_class_cover(p_class uuid) returns boolean
language sql stable security definer set search_path = '' as $$
  select p_class is not null and (
    public.is_admin()
    or public.is_class_professor(p_class)
    or (public.caller_is_active() and exists (select 1 from public.enrollments e
          where e.class_id = p_class and e.student_id = (select auth.uid()) and e.status in ('active', 'pending'))))
$$;

-- Profile photos: uploading or deleting your own needs an active account.
drop policy if exists avatars_insert on storage.objects;
create policy avatars_insert on storage.objects for insert to authenticated
  with check (bucket_id = 'avatars' and (storage.foldername(name))[1] = (select auth.uid())::text and public.caller_is_active());
drop policy if exists avatars_delete on storage.objects;
create policy avatars_delete on storage.objects for delete to authenticated
  using (bucket_id = 'avatars' and (storage.foldername(name))[1] = (select auth.uid())::text and public.caller_is_active());

drop policy if exists class_messages_delete on public.class_messages;
create policy class_messages_delete on public.class_messages for delete to authenticated
  using ((sender_id = (select auth.uid()) and public.can_chat(class_id)) or public.is_class_professor(class_id) or public.is_admin());

-- Quiz review (answers, explanations) for staff: same class scope.
create or replace function public.get_attempt_review(p_attempt_id uuid)
returns table (question_id uuid, prompt text, kind text, chosen_option_id uuid, correct_option_id uuid,
               chosen_text text, correct_text text, is_correct boolean, explanation text)
language plpgsql security definer set search_path = '' as $$
declare
  v_attempt public.quiz_attempts;
  v_quiz    public.quizzes;
  v_staff   boolean;
begin
  if not public.caller_is_active() then
    raise exception 'Account inactive' using errcode = '42501';
  end if;
  select * into v_attempt from public.quiz_attempts where id = p_attempt_id;
  if not found then raise exception 'Attempt not found' using errcode = 'P0002'; end if;
  v_staff := public.can_review_quiz_attempt(v_attempt.quiz_id, v_attempt.student_id);
  if v_attempt.student_id <> auth.uid() and not v_staff then
    raise exception 'Attempt not found' using errcode = 'P0002';
  end if;
  select * into v_quiz from public.quizzes where id = v_attempt.quiz_id;
  if not v_staff then
    if v_attempt.status <> 'submitted' then
      raise exception 'Review is available after submission' using errcode = '42501';
    end if;
    if v_quiz.review_policy = 'never'
       or (v_quiz.review_policy = 'after_close' and (v_quiz.available_until is null or now() <= v_quiz.available_until)) then
      raise exception 'Your professor has not released the review yet' using errcode = '42501';
    end if;
  end if;
  return query
    select q.id, q.prompt, q.kind, r.option_id, k.correct_option_id, r.text_answer,
           case when q.kind = 'fill_blank' then array_to_string(k.accepted_answers, ' / ') end,
           case when q.kind in ('choice', 'true_false') then coalesce(r.option_id = k.correct_option_id, false)
                else coalesce(r.text_answer is not null
                     and private.norm_answer(r.text_answer) in (select private.norm_answer(a) from unnest(k.accepted_answers) a), false) end,
           k.explanation
    from public.questions q
    join private.answer_keys k on k.question_id = q.id
    left join public.quiz_responses r on r.question_id = q.id and r.attempt_id = v_attempt.id
    where q.quiz_id = v_attempt.quiz_id
    order by q.position;
end $$;

-- Item analysis: only for a quiz the caller manages, and only over attempts they may review.
create or replace function public.professor_quiz_item_analysis(p_quiz_id uuid)
returns table (question_id uuid, "position" integer, prompt text, kind text, students integer, answered integer,
               correct integer, top_wrong text, top_wrong_count integer)
language plpgsql stable security definer set search_path = '' as $$
#variable_conflict use_column
begin
  if not (public.is_admin() or (public.my_role() = 'professor' and (
            public.can_manage_quiz(p_quiz_id)
            or exists (select 1 from public.class_quiz_unlocks u where u.quiz_id = p_quiz_id and public.is_class_professor(u.class_id))))) then
    raise exception 'Not permitted' using errcode = '42501';
  end if;
  return query
  with latest as (
    select distinct on (a.student_id) a.id, a.student_id
      from public.quiz_attempts a
     where a.quiz_id = p_quiz_id and a.status = 'submitted'
       and public.can_review_quiz_attempt(a.quiz_id, a.student_id)
     order by a.student_id, a.submitted_at desc nulls last
  ),
  graded as (
    select q.id as qid, l.id as attempt_id, r.option_id, r.text_answer,
           (r.option_id is not null or nullif(btrim(coalesce(r.text_answer, '')), '') is not null) as has_answer,
           case when q.kind in ('choice', 'true_false') then coalesce(r.option_id = k.correct_option_id, false)
                else coalesce(r.text_answer is not null
                     and private.norm_answer(r.text_answer) in (select private.norm_answer(x) from unnest(k.accepted_answers) x), false)
           end as is_correct,
           case when q.kind in ('choice', 'true_false') then o.body else private.norm_answer(r.text_answer) end as answer_label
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

-- Releasing case feedback: the professor of the case's class (or an admin), scored attempts only.
create or replace function public.release_simulation_feedback(p_attempt_id uuid, p_released boolean)
returns void
language plpgsql security definer set search_path = '' as $$
declare
  v public.simulation_attempts;
begin
  select * into v from public.simulation_attempts where id = p_attempt_id;
  if not found or not public.can_review_case_attempt(v.case_session_id) then
    raise exception 'Not permitted' using errcode = '42501';
  end if;
  if v.status <> 'scored' then
    raise exception 'Feedback can be released once the case is submitted' using errcode = '22023';
  end if;
  update public.simulation_attempts set feedback_released = p_released where id = p_attempt_id;
  perform private.audit('simulation.feedback_release', 'simulation_attempt', p_attempt_id::text,
                        jsonb_build_object('released', p_released, 'case_session_id', v.case_session_id));
end $$;

-- ---------------------------------------------------------------------------
-- 3. Safe simulation summary
-- ---------------------------------------------------------------------------
-- Every column except feedback stays readable (under the row policy above).
revoke select on public.simulation_attempts from authenticated, anon;
grant select (id, scenario_id, scenario_version, student_id, mode, seed, manifest, status, started_at, submitted_at,
              score, max_score, feedback_released, case_session_id, progress, checkpoint, checkpoint_at)
  on public.simulation_attempts to authenticated;

-- Summary for the student, detail only when allowed. Reviewers (the case's professor, admins)
-- always get the detail.
create or replace function public.get_simulation_feedback(p_attempt_id uuid)
returns jsonb
language plpgsql stable security definer set search_path = '' as $$
declare
  v        public.simulation_attempts;
  v_review boolean;
  v_detail boolean;
begin
  if not public.caller_is_active() then
    raise exception 'Account inactive' using errcode = '42501';
  end if;
  select * into v from public.simulation_attempts where id = p_attempt_id;
  if not found then raise exception 'Attempt not found' using errcode = 'P0002'; end if;
  v_review := public.can_review_case_attempt(v.case_session_id);
  if v.student_id <> auth.uid() and not v_review then
    raise exception 'Attempt not found' using errcode = 'P0002';
  end if;
  v_detail := v.status = 'scored' and (v_review or v.feedback_released or v.mode <> 'assessment');
  return jsonb_build_object(
    'attempt_id', v.id,
    'status', v.status,
    'mode', v.mode,
    'score', v.score,
    'max_score', v.max_score,
    'passed', v.feedback -> 'passed',
    'feedback_released', v.feedback_released or v.mode <> 'assessment',
    'feedback', case when v_detail then v.feedback end);
end $$;

-- Attempts the caller may review, with feedback (professor case pages, insights, exports).
create or replace function public.review_simulation_attempts(p_limit integer default 200)
returns setof public.simulation_attempts
language sql stable security definer set search_path = '' as $$
  select a.* from public.simulation_attempts a
   where public.caller_is_active() and public.can_review_case_attempt(a.case_session_id)
   order by a.started_at desc
   limit least(greatest(coalesce(p_limit, 200), 1), 500)
$$;

-- ---------------------------------------------------------------------------
-- Grants
-- ---------------------------------------------------------------------------
revoke execute on function public.caller_is_active() from public, anon;
grant execute on function public.caller_is_active() to authenticated;
revoke execute on function public.check_account_active() from public;
grant execute on function public.check_account_active() to anon, authenticated;
revoke execute on function public.can_review_quiz_attempt(uuid, uuid) from public, anon;
grant execute on function public.can_review_quiz_attempt(uuid, uuid) to authenticated;
revoke execute on function public.can_review_case_attempt(uuid) from public, anon;
grant execute on function public.can_review_case_attempt(uuid) to authenticated;
revoke execute on function public.can_review_lesson_progress(uuid, uuid) from public, anon;
grant execute on function public.can_review_lesson_progress(uuid, uuid) to authenticated;
revoke execute on function public.get_simulation_feedback(uuid) from public, anon;
grant execute on function public.get_simulation_feedback(uuid) to authenticated;
revoke execute on function public.review_simulation_attempts(integer) from public, anon;
grant execute on function public.review_simulation_attempts(integer) to authenticated;
revoke all on function private.shares_class_with(uuid) from public, anon;

notify pgrst, 'reload config';
notify pgrst, 'reload schema';
