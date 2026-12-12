-- Keep server-side requests working when PostgREST runs the account hook as service_role.
grant execute on function public.check_account_active() to service_role;

-- Storage applies its own RLS policies, outside the PostgREST account hook.
drop policy if exists avatars_read on storage.objects;
create policy avatars_read on storage.objects for select to authenticated
  using (bucket_id = 'avatars' and public.caller_is_active() and public.can_read_avatar(name));

-- Realtime and the inbox must enforce the same class scope as the quiz grades.
drop policy if exists notifications_own on public.notifications;
create policy notifications_own on public.notifications for select to authenticated
  using (
    user_id = (select auth.uid()) and public.caller_is_active()
    and (kind <> 'submission' or public.can_review_quiz_attempt(quiz_id, actor_id))
  );

create or replace function private.notify_submission()
returns trigger language plpgsql security definer set search_path = '' as $$
declare
  v_quiz public.quizzes;
  v_student text;
  v_score text;
begin
  if new.status <> 'submitted' or (tg_op = 'UPDATE' and old.status = 'submitted') then return new; end if;
  select * into v_quiz from public.quizzes where id = new.quiz_id;
  if not found then return new; end if;
  select coalesce(nullif(full_name, ''), 'A student') into v_student from public.profiles where id = new.student_id;
  v_score := case when new.max_score is null or new.max_score <= 0 then 'Submitted'
                  else 'Score ' || trim_scale(coalesce(new.score, 0))::text || '/' || trim_scale(new.max_score)::text end;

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
          or (v_quiz.class_id is null and k.module_id = v_quiz.module_id
              and exists (select 1 from public.class_quiz_unlocks u where u.class_id = k.id and u.quiz_id = v_quiz.id)))
   order by k.professor_id, k.created_at
  on conflict (user_id, quiz_id, actor_id) where kind = 'submission'
  do update set title = excluded.title, body = excluded.body, class_id = excluded.class_id,
                score = excluded.score, max_score = excluded.max_score, created_at = now(), read_at = null;
  return new;
exception when others then
  raise warning 'notify_submission failed: %', sqlerrm;
  return new;
end $$;

-- Serialize start and submit per student and case so two sessions cannot open or score
-- duplicate assessment attempts.
create or replace function public.start_case(p_code text)
returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
  v_case public.case_sessions;
  v_role text := public.my_role();
  v_row  public.simulation_attempts;
  v_mode text;
begin
  if v_role is null then raise exception 'Account inactive' using errcode = '42501'; end if;
  select * into v_case from public.case_sessions where code = upper(regexp_replace(coalesce(p_code, ''), '[^A-Za-z0-9]', '', 'g'));
  if not found then raise exception 'No case found with that code. Check it and try again.' using errcode = 'P0002'; end if;
  if not v_case.active then raise exception 'This case has been closed by your professor.' using errcode = '22023'; end if;

  if v_role = 'student' then
    if not exists (select 1 from public.enrollments e where e.class_id = v_case.class_id and e.student_id = auth.uid() and e.status = 'active') then
      raise exception 'This case belongs to a class you have not joined. Join the class first.' using errcode = '42501';
    end if;
  elsif not (public.is_admin() or public.is_class_professor(v_case.class_id)) then
    raise exception 'Not permitted' using errcode = '42501';
  end if;

  perform pg_advisory_xact_lock(hashtextextended('simulation:' || v_case.id || ':' || auth.uid(), 0));
  v_mode := case when v_case.graded and v_role = 'student' then 'assessment' else 'practice' end;
  if v_mode = 'assessment' and exists (
    select 1 from public.simulation_attempts
    where case_session_id = v_case.id and student_id = auth.uid() and mode = 'assessment' and status = 'scored'
  ) then
    raise exception 'You have already submitted this graded case.' using errcode = '22023';
  end if;
  select * into v_row from public.simulation_attempts
    where case_session_id = v_case.id and student_id = auth.uid() and status = 'in_progress' and mode = v_mode
    order by started_at desc limit 1;
  if v_row.id is null then
    insert into public.simulation_attempts (scenario_id, scenario_version, student_id, mode, seed, manifest, case_session_id)
    values ('professor_case', 1, auth.uid(), v_mode, v_case.seed, v_case.manifest, v_case.id)
    returning * into v_row;
  end if;

  return jsonb_build_object(
    'attempt', to_jsonb(v_row),
    'case', jsonb_build_object('id', v_case.id, 'code', v_case.code, 'title', v_case.title, 'location', v_case.location,
                               'location_version', v_case.location_version, 'briefing', v_case.briefing, 'graded', v_mode = 'assessment',
                               'victim_sex', v_case.victim_sex, 'victim_pose', v_case.victim_pose)
  );
end $$;

-- The Edge Function validates and scores the log. Commit the exact log used to compute the
-- score in one transaction. A retry returns the winning submission without changing it.
create or replace function public.service_finish_simulation(
  p_attempt_id uuid, p_student_id uuid, p_events jsonb, p_feedback jsonb
) returns jsonb
language plpgsql set search_path = '' as $$
declare
  v_attempt public.simulation_attempts;
begin
  perform 1 from public.user_roles
   where user_id = p_student_id and status = 'active'
   for share;
  if not found then
    raise exception 'Account inactive' using errcode = '42501';
  end if;

  select * into v_attempt from public.simulation_attempts
   where id = p_attempt_id and student_id = p_student_id
   for update;
  if not found then
    raise exception 'Attempt not found' using errcode = 'P0002';
  end if;

  if v_attempt.status = 'in_progress' then
    if v_attempt.case_session_id is not null and v_attempt.mode = 'assessment' then
      perform pg_advisory_xact_lock(hashtextextended('simulation:' || v_attempt.case_session_id || ':' || p_student_id, 0));
      if exists (
        select 1 from public.simulation_attempts
        where case_session_id = v_attempt.case_session_id and student_id = p_student_id
          and mode = 'assessment' and status = 'scored'
      ) then
        raise exception 'You have already submitted this graded case.' using errcode = '23505';
      end if;
    end if;

    -- An older function could have left a partial event log before saving the score.
    delete from public.simulation_events where attempt_id = v_attempt.id;
    insert into public.simulation_events (attempt_id, seq, action, evidence_id, tool, payload, client_ts)
    select v_attempt.id, e.seq, e.action, e.evidence_id, e.tool, coalesce(e.payload, '{}'::jsonb), e.client_ts
      from jsonb_to_recordset(p_events) as e(
        seq integer, action text, evidence_id text, tool text, payload jsonb, client_ts timestamptz
      );

    update public.simulation_attempts
       set status = 'scored',
           submitted_at = now(),
           score = (p_feedback ->> 'score')::numeric,
           max_score = (p_feedback ->> 'max_score')::numeric,
           feedback = p_feedback,
           feedback_released = mode <> 'assessment'
     where id = v_attempt.id returning * into v_attempt;
  end if;

  return jsonb_build_object(
    'id', v_attempt.id,
    'status', v_attempt.status,
    'score', v_attempt.score,
    'max_score', v_attempt.max_score,
    'feedback', v_attempt.feedback,
    'feedback_released', v_attempt.feedback_released
  );
end $$;

revoke execute on function public.service_finish_simulation(uuid, uuid, jsonb, jsonb) from public, anon, authenticated;
grant execute on function public.service_finish_simulation(uuid, uuid, jsonb, jsonb) to service_role;

notify pgrst, 'reload schema';
