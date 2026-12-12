-- Grade security checks: deactivation, class scope, feedback release and simulation submission.
--
-- Builds two professors, one student enrolled in both professors' classes, a quiz and a graded case
-- in each class, then signs in as each account (role authenticated + JWT claims) and checks what it
-- can read and do. The block ALWAYS ends by raising an exception, so nothing it creates is kept:
-- the message is the test report. Run it with psql, the SQL editor or the Supabase MCP
-- execute_sql tool, after the migration (or appended to it in the same transaction to try the
-- migration before applying it).
do $test$
declare
  v_report text := '';
  v_fails  int  := 0;
  v_mod    public.modules;
  prof_a   uuid := gen_random_uuid();
  prof_b   uuid := gen_random_uuid();
  stu      uuid := gen_random_uuid();
  class_a  uuid;
  class_b  uuid;
  quiz_a   uuid;
  quiz_b   uuid;
  quiz_builtin uuid;
  quiz_question uuid;
  quiz_correct_option uuid;
  quiz_attempt uuid;
  qatt_a   uuid;
  qatt_b   uuid;
  case_a   uuid;
  case_b   uuid;
  case_b_code text;
  sim_a    uuid;
  sim_b    uuid;
  sim_duplicate uuid;
  avatar_name text := stu::text || '/grade-test.jpg';
  submitted_events constant jsonb := '[{"seq":1,"action":"sign_log"},{"seq":2,"action":"submit_report"}]';
  submitted_feedback constant jsonb := '{"score":8,"max_score":10,"passed":true}';
  v_n      int;
  v_j      jsonb;
  v_ok     boolean;
  u        uuid;
begin
  -- ------------------------------------------------------------- fixtures (as the owner)
  select * into v_mod from public.modules where published and created_by is null order by position limit 1;
  foreach u in array array[prof_a, prof_b, stu] loop
    insert into auth.users (instance_id, id, aud, role, email, raw_user_meta_data, raw_app_meta_data, created_at, updated_at)
    values ('00000000-0000-0000-0000-000000000000', u, 'authenticated', 'authenticated',
            'grade-test-' || u || '@example.invalid', '{"full_name":"Grade Test"}', '{}', now(), now());
  end loop;
  update public.user_roles set role = 'professor' where user_id in (prof_a, prof_b);

  insert into public.classes (course_id, module_id, professor_id, name, join_code)
  values (v_mod.course_id, v_mod.id, prof_a, 'Grade test A', 'GTA' || substr(md5(random()::text), 1, 5)) returning id into class_a;
  insert into public.classes (course_id, module_id, professor_id, name, join_code)
  values (v_mod.course_id, v_mod.id, prof_b, 'Grade test B', 'GTB' || substr(md5(random()::text), 1, 5)) returning id into class_b;
  insert into public.enrollments (class_id, student_id, status) values (class_a, stu, 'active'), (class_b, stu, 'active');

  insert into public.quizzes (module_id, title, kind, published, class_id)
  values (v_mod.id, 'Grade test quiz A', 'graded', true, class_a) returning id into quiz_a;
  insert into public.quizzes (module_id, title, kind, published, class_id)
  values (v_mod.id, 'Grade test quiz B', 'graded', true, class_b) returning id into quiz_b;
  insert into public.quiz_attempts (quiz_id, student_id, attempt_number, status, submitted_at, score, max_score)
  values (quiz_a, stu, 1, 'submitted', now(), 3, 5) returning id into qatt_a;
  insert into public.quiz_attempts (quiz_id, student_id, attempt_number, status, submitted_at, score, max_score)
  values (quiz_b, stu, 1, 'submitted', now(), 4, 5) returning id into qatt_b;

  insert into public.case_sessions (code, class_id, created_by, title, case_type, location, briefing, seed, manifest, graded)
  values ((select string_agg(substr('ABCDEFGHJKLMNPQRSTUVWXYZ23456789', 1 + floor(random() * 32)::int, 1), '') from generate_series(1, 6)), class_a, prof_a, 'Grade test case A', 'burglary', 'office', 'Grade test briefing', 1, '[]', true)
  returning id into case_a;
  perform set_config('request.jwt.claims', json_build_object('sub', prof_b, 'role', 'authenticated')::text, true);
  execute 'set local role authenticated';
  select id, code into case_b, case_b_code from public.professor_create_case(
    class_b, 'Grade test case B', 'burglary', 'office', 1, 'Grade test briefing', 1,
    '[{"id":"ev_1","type":"tool_mark"},{"id":"ev_2","type":"broken_glass"}]', true
  );
  execute 'reset role';
  insert into public.simulation_attempts (scenario_id, scenario_version, student_id, mode, seed, manifest, case_session_id,
                                          status, submitted_at, score, max_score, feedback, feedback_released)
  values ('professor_case', 1, stu, 'assessment', 1, '[]', case_a, 'scored', now(), 7, 10,
          '{"passed":true,"evidence":[],"global_issues":["SECRET-DETAIL"]}', false)
  returning id into sim_a;

  -- ------------------------------------------------------------- student, before release
  perform set_config('request.jwt.claims', json_build_object('sub', stu, 'role', 'authenticated')::text, true);
  execute 'set local role authenticated';
  v_j := public.start_case(case_b_code);
  sim_b := (v_j #>> '{attempt,id}')::uuid;
  assert sim_b is not null and v_j #>> '{attempt,mode}' = 'assessment' and not ((v_j -> 'case') ? 'case_type');
  perform public.save_case_progress(sim_b, 25, '[{"seq":1,"action":"sign_log"}]');
  v_j := public.start_case(case_b_code);
  assert (v_j #>> '{attempt,id}')::uuid = sim_b and (v_j #>> '{attempt,progress}')::int = 25;
  v_report := v_report || E'PASS a professor creates a case, a student starts it and resumes saved progress\n';

  begin
    execute 'select feedback from public.simulation_attempts limit 1';
    v_ok := false;
  exception when insufficient_privilege then v_ok := true;
  end;
  v_report := v_report || case when v_ok then 'PASS' else 'FAIL' end || ' student cannot read the feedback column' || E'\n';
  if not v_ok then v_fails := v_fails + 1; end if;

  select count(*) into v_n from public.simulation_attempts where id = sim_a and score = 7;
  v_ok := v_n = 1;
  v_report := v_report || case when v_ok then 'PASS' else 'FAIL' end || ' student reads the summary of their own attempt' || E'\n';
  if not v_ok then v_fails := v_fails + 1; end if;

  v_j := public.get_simulation_feedback(sim_a);
  v_ok := v_j -> 'feedback' = 'null'::jsonb and (v_j ->> 'score')::numeric = 7 and (v_j ->> 'feedback_released')::boolean = false;
  v_report := v_report || case when v_ok then 'PASS' else 'FAIL' end || ' get_simulation_feedback withholds detail before release' || E'\n';
  if not v_ok then v_fails := v_fails + 1; end if;

  begin
    perform public.release_simulation_feedback(sim_a, true);
    v_ok := false;
  exception when insufficient_privilege then v_ok := true;
  end;
  v_report := v_report || case when v_ok then 'PASS' else 'FAIL' end || ' student cannot release their own feedback' || E'\n';
  if not v_ok then v_fails := v_fails + 1; end if;

  -- ------------------------------------------------------------- professor B: other class
  execute 'reset role';
  perform set_config('request.jwt.claims', json_build_object('sub', prof_b, 'role', 'authenticated')::text, true);
  execute 'set local role authenticated';

  select count(*) into v_n from public.quiz_attempts where id = qatt_a;
  v_ok := v_n = 0;
  v_report := v_report || case when v_ok then 'PASS' else 'FAIL' end || ' professor B cannot read the quiz attempt from class A' || E'\n';
  if not v_ok then v_fails := v_fails + 1; end if;

  select count(*) into v_n from public.quiz_attempts where id = qatt_b;
  v_ok := v_n = 1;
  v_report := v_report || case when v_ok then 'PASS' else 'FAIL' end || ' professor B reads the quiz attempt from class B' || E'\n';
  if not v_ok then v_fails := v_fails + 1; end if;

  select count(*) into v_n from public.simulation_attempts where id = sim_a;
  v_ok := v_n = 0;
  v_report := v_report || case when v_ok then 'PASS' else 'FAIL' end || ' professor B cannot read the case attempt from class A' || E'\n';
  if not v_ok then v_fails := v_fails + 1; end if;

  select count(*) into v_n from public.review_simulation_attempts(500) a where a.id = sim_a;
  v_ok := v_n = 0;
  v_report := v_report || case when v_ok then 'PASS' else 'FAIL' end || ' professor B review list excludes class A' || E'\n';
  if not v_ok then v_fails := v_fails + 1; end if;

  begin
    perform public.release_simulation_feedback(sim_a, true);
    v_ok := false;
  exception when insufficient_privilege then v_ok := true;
  end;
  v_report := v_report || case when v_ok then 'PASS' else 'FAIL' end || ' professor B cannot release class A feedback' || E'\n';
  if not v_ok then v_fails := v_fails + 1; end if;

  begin
    perform public.get_simulation_feedback(sim_a);
    v_ok := false;
  exception when no_data_found then v_ok := true;
  end;
  v_report := v_report || case when v_ok then 'PASS' else 'FAIL' end || ' professor B cannot read class A feedback' || E'\n';
  if not v_ok then v_fails := v_fails + 1; end if;

  begin
    perform * from public.get_attempt_review(qatt_a);
    v_ok := false;
  exception when no_data_found then v_ok := true;
  end;
  v_report := v_report || case when v_ok then 'PASS' else 'FAIL' end || ' professor B cannot open the class A quiz review' || E'\n';
  if not v_ok then v_fails := v_fails + 1; end if;

  begin
    perform * from public.professor_quiz_item_analysis(quiz_a);
    v_ok := false;
  exception when insufficient_privilege then v_ok := true;
  end;
  v_report := v_report || case when v_ok then 'PASS' else 'FAIL' end || ' professor B cannot run item analysis on quiz A' || E'\n';
  if not v_ok then v_fails := v_fails + 1; end if;

  -- ------------------------------------------------------------- professor A: own class
  execute 'reset role';
  perform set_config('request.jwt.claims', json_build_object('sub', prof_a, 'role', 'authenticated')::text, true);
  execute 'set local role authenticated';

  select count(*) into v_n from public.quiz_attempts where id in (qatt_a, qatt_b);
  v_ok := v_n = 1;
  v_report := v_report || case when v_ok then 'PASS' else 'FAIL' end || ' professor A reads only the class A quiz attempt' || E'\n';
  if not v_ok then v_fails := v_fails + 1; end if;

  select count(*) into v_n from public.review_simulation_attempts(500) a where a.id in (sim_a, sim_b);
  v_ok := v_n = 1;
  v_report := v_report || case when v_ok then 'PASS' else 'FAIL' end || ' professor A review list has class A only' || E'\n';
  if not v_ok then v_fails := v_fails + 1; end if;

  v_j := public.get_simulation_feedback(sim_a);
  v_ok := v_j #>> '{feedback,global_issues,0}' = 'SECRET-DETAIL';
  v_report := v_report || case when v_ok then 'PASS' else 'FAIL' end || ' professor A reads the detail before release' || E'\n';
  if not v_ok then v_fails := v_fails + 1; end if;

  begin
    perform public.release_simulation_feedback(sim_b, true);
    v_ok := false;
  exception when insufficient_privilege then v_ok := true;
  end;
  v_report := v_report || case when v_ok then 'PASS' else 'FAIL' end || ' professor A cannot release class B feedback' || E'\n';
  if not v_ok then v_fails := v_fails + 1; end if;

  perform public.release_simulation_feedback(sim_a, true);

  -- ------------------------------------------------------------- student, after release
  execute 'reset role';
  perform set_config('request.jwt.claims', json_build_object('sub', stu, 'role', 'authenticated')::text, true);
  execute 'set local role authenticated';
  v_j := public.get_simulation_feedback(sim_a);
  v_ok := v_j #>> '{feedback,global_issues,0}' = 'SECRET-DETAIL';
  v_report := v_report || case when v_ok then 'PASS' else 'FAIL' end || ' student reads the detail after release' || E'\n';
  if not v_ok then v_fails := v_fails + 1; end if;

  -- ------------------------------------------------------------- deactivation
  execute 'reset role';
  update public.user_roles set status = 'inactive' where user_id in (prof_a, stu);

  perform set_config('request.jwt.claims', json_build_object('sub', prof_a, 'role', 'authenticated')::text, true);
  execute 'set local role authenticated';
  select count(*) into v_n from public.quiz_attempts where id = qatt_a;
  v_ok := v_n = 0;
  v_report := v_report || case when v_ok then 'PASS' else 'FAIL' end || ' inactive professor reads no attempts' || E'\n';
  if not v_ok then v_fails := v_fails + 1; end if;

  select count(*) into v_n from public.enrollments where class_id = class_a;
  v_ok := v_n = 0;
  v_report := v_report || case when v_ok then 'PASS' else 'FAIL' end || ' inactive professor reads no roster' || E'\n';
  if not v_ok then v_fails := v_fails + 1; end if;

  begin
    perform public.release_simulation_feedback(sim_a, false);
    v_ok := false;
  exception when insufficient_privilege then v_ok := true;
  end;
  v_report := v_report || case when v_ok then 'PASS' else 'FAIL' end || ' inactive professor cannot change feedback release' || E'\n';
  if not v_ok then v_fails := v_fails + 1; end if;

  execute 'reset role';
  perform set_config('request.jwt.claims', json_build_object('sub', stu, 'role', 'authenticated')::text, true);
  execute 'set local role authenticated';

  begin
    perform public.check_account_active();
    v_ok := false;
  exception when insufficient_privilege then v_ok := true;
  end;
  v_report := v_report || case when v_ok then 'PASS' else 'FAIL' end || ' API pre-request check refuses an inactive account' || E'\n';
  if not v_ok then v_fails := v_fails + 1; end if;

  select count(*) into v_n from public.simulation_attempts where student_id = stu;
  v_ok := v_n = 0;
  v_report := v_report || case when v_ok then 'PASS' else 'FAIL' end || ' inactive student reads none of their attempts' || E'\n';
  if not v_ok then v_fails := v_fails + 1; end if;

  select count(*) into v_n from public.classes where id in (class_a, class_b);
  v_ok := v_n = 0;
  v_report := v_report || case when v_ok then 'PASS' else 'FAIL' end || ' inactive student sees none of their classes' || E'\n';
  if not v_ok then v_fails := v_fails + 1; end if;

  begin
    perform public.save_case_progress(sim_b, 10, '[]'::jsonb);
    v_ok := false;
  exception when insufficient_privilege then v_ok := true;
  end;
  v_report := v_report || case when v_ok then 'PASS' else 'FAIL' end || ' inactive student cannot save case progress' || E'\n';
  if not v_ok then v_fails := v_fails + 1; end if;

  begin
    perform public.get_simulation_feedback(sim_a);
    v_ok := false;
  exception when insufficient_privilege then v_ok := true;
  end;
  v_report := v_report || case when v_ok then 'PASS' else 'FAIL' end || ' inactive student cannot read feedback' || E'\n';
  if not v_ok then v_fails := v_fails + 1; end if;

  v_ok := public.my_role() is null;
  v_report := v_report || case when v_ok then 'PASS' else 'FAIL' end || ' my_role() is null for an inactive account' || E'\n';
  if not v_ok then v_fails := v_fails + 1; end if;

  -- A storage read also checks account status, without PostgREST.
  execute 'reset role';
  insert into storage.objects (bucket_id, name) values ('avatars', avatar_name);
  execute 'set local role authenticated';
  assert not exists (select 1 from storage.objects where name = avatar_name), 'Inactive student can read their avatar';
  execute 'reset role';
  update public.user_roles set status = 'active' where user_id = stu;
  execute 'set local role authenticated';
  assert exists (select 1 from storage.objects where name = avatar_name), 'Active student cannot read their avatar';
  assert not has_function_privilege('authenticated', 'public.service_finish_simulation(uuid, uuid, jsonb, jsonb)', 'EXECUTE'),
    'Students can execute the privileged simulation commit';
  v_report := v_report || E'PASS avatar reads require an active account and scoring writes are service-only\n';

  -- Only the class that unlocked a built-in quiz receives its submission. Hide older, mis-scoped rows too.
  execute 'reset role';
  update public.user_roles set status = 'active' where user_id = prof_a;
  insert into public.quizzes (module_id, title, kind, published, time_limit_seconds)
  values (v_mod.id, 'Grade test built-in quiz', 'graded', true, 300) returning id into quiz_builtin;
  insert into public.class_quiz_unlocks (class_id, quiz_id) values (class_a, quiz_builtin);
  insert into public.questions (quiz_id, position, prompt, points, kind)
  values (quiz_builtin, 1, 'Is this a timed quiz?', 4, 'true_false') returning id into quiz_question;
  insert into public.question_options (question_id, position, body)
  values (quiz_question, 1, 'True') returning id into quiz_correct_option;
  insert into public.question_options (question_id, position, body) values (quiz_question, 2, 'False');
  insert into private.answer_keys (question_id, correct_option_id) values (quiz_question, quiz_correct_option);
  execute 'set local role authenticated';
  select id into quiz_attempt from public.create_quiz_attempt(quiz_builtin);
  assert (select deadline_at from public.quiz_attempts where id = quiz_attempt) > now();
  perform public.save_quiz_response(quiz_attempt, quiz_question, quiz_correct_option);
  assert public.submit_quiz_attempt(quiz_attempt) @> '{"status":"submitted","score":4,"max_score":4}';
  execute 'reset role';
  v_report := v_report || E'PASS a student starts, answers and submits a timed quiz for a server grade\n';
  assert exists (select 1 from public.notifications where quiz_id = quiz_builtin and kind = 'submission' and user_id = prof_a),
    'The professor of the class that unlocked the quiz receives no notification';
  assert not exists (select 1 from public.notifications where quiz_id = quiz_builtin and kind = 'submission' and user_id = prof_b),
    'A professor of a class that did not unlock the quiz receives a notification';
  insert into public.notifications (user_id, kind, title, body, quiz_id, class_id, actor_id, score, max_score)
  values (prof_b, 'submission', 'Legacy notice', 'Legacy grade', quiz_builtin, class_b, stu, 4, 4);
  perform set_config('request.jwt.claims', json_build_object('sub', prof_b, 'role', 'authenticated')::text, true);
  execute 'set local role authenticated';
  assert not exists (select 1 from public.notifications where quiz_id = quiz_builtin and kind = 'submission'),
    'An older submission notification discloses a grade from another class';
  v_report := v_report || E'PASS quiz submission notifications follow grade access\n';

  -- A failed save rolls back its event changes. A retry returns the first committed grade and log.
  execute 'reset role';
  insert into public.simulation_events (attempt_id, seq, action) values (sim_b, 1, 'legacy_partial_write');
  insert into public.simulation_attempts (scenario_id, scenario_version, student_id, mode, seed, manifest, case_session_id)
  values ('professor_case', 1, stu, 'assessment', 1, '[]', case_b) returning id into sim_duplicate;
  perform set_config('request.jwt.claims', '{"role":"service_role"}', true);
  execute 'set local role service_role';
  perform public.check_account_active();
  begin
    perform public.service_finish_simulation(sim_b, stu, submitted_events, '{"score":"invalid"}');
    raise exception 'Invalid score accepted';
  exception when invalid_text_representation then
    null;
  end;
  assert exists (select 1 from public.simulation_events where attempt_id = sim_b and action = 'legacy_partial_write')
    and exists (select 1 from public.simulation_attempts where id = sim_b and status = 'in_progress'),
    'A failed submission changed the event log or status';
  v_j := public.service_finish_simulation(sim_b, stu, submitted_events, submitted_feedback);
  assert v_j @> '{"status":"scored","score":8,"max_score":10,"feedback_released":false}';
  assert (select jsonb_agg(action order by seq) from public.simulation_events where attempt_id = sim_b)
    = '["sign_log","submit_report"]'::jsonb, 'The saved events do not match the scored log';
  assert public.service_finish_simulation(sim_b, stu, '[]', '{"score":0,"max_score":10}') = v_j,
    'A retry changed the winning result';
  assert (select count(*) from public.simulation_events where attempt_id = sim_b) = 2,
    'A retry changed the winning event log';
  begin
    perform public.service_finish_simulation(sim_duplicate, stu, submitted_events, submitted_feedback);
    raise exception 'A second assessment attempt was scored';
  exception when unique_violation then
    null;
  end;
  assert not exists (select 1 from public.simulation_events where attempt_id = sim_duplicate);
  v_report := v_report || E'PASS simulation submission rolls back, commits and retries consistently\n';

  execute 'reset role';
  raise exception E'GRADE SECURITY TEST: % failed (rolled back)\n%', v_fails, v_report;
end
$test$;
