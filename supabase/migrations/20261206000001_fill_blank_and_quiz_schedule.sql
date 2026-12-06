-- Quizzes: fill-in-the-blank questions, an open/close schedule set by the professor, and one
-- attempt per student for graded quizzes.
--
--  * questions.kind: 'choice' (multiple choice, as before) or 'fill_blank'. A fill-in-the-blank
--    question has no options; its accepted answers live in private.answer_keys.accepted_answers
--    and are compared case-insensitively with surrounding/inner whitespace collapsed.
--  * quiz_responses gets text_answer for typed answers (option_id becomes nullable).
--  * professor_create_quiz takes p_available_from / p_available_until; students can only start a
--    graded quiz (or read a practice quiz) inside that window. professor_set_quiz_schedule edits it.
--  * Graded quizzes allow exactly one attempt (max_attempts = 1, also for existing quizzes).

-- ---------------------------------------------------------------------------
-- Schema
-- ---------------------------------------------------------------------------
alter table public.questions
  add column if not exists kind text not null default 'choice';
alter table public.questions drop constraint if exists questions_kind_check;
alter table public.questions add constraint questions_kind_check check (kind in ('choice', 'fill_blank'));

alter table private.answer_keys alter column correct_option_id drop not null;
alter table private.answer_keys add column if not exists accepted_answers text[] not null default '{}';

alter table public.quiz_responses alter column option_id drop not null;
alter table public.quiz_responses add column if not exists text_answer text;
alter table public.quiz_responses drop constraint if exists quiz_responses_has_answer;
alter table public.quiz_responses add constraint quiz_responses_has_answer
  check (option_id is not null or text_answer is not null);

alter table public.quizzes drop constraint if exists quizzes_window_order;
alter table public.quizzes add constraint quizzes_window_order
  check (available_from is null or available_until is null or available_until > available_from);

-- One attempt per graded quiz, for every existing quiz too.
update public.quizzes set max_attempts = 1 where kind = 'graded' and max_attempts is distinct from 1;

-- Answer normaliser for fill-in-the-blank grading: trimmed, inner whitespace collapsed, lower case.
create or replace function private.norm_answer(p text) returns text
language sql immutable set search_path = '' as $$
  select lower(regexp_replace(btrim(coalesce(p, '')), '\s+', ' ', 'g'))
$$;
revoke execute on function private.norm_answer(text) from public, anon, authenticated;

-- True when the quiz's open/close window contains now() (an unset bound is open-ended).
create or replace function public.quiz_is_open(p_quiz uuid) returns boolean
language sql stable security definer set search_path = '' as $$
  select exists (select 1 from public.quizzes q where q.id = p_quiz
                 and (q.available_from is null or now() >= q.available_from)
                 and (q.available_until is null or now() <= q.available_until))
$$;

-- Students read a practice quiz's questions only while it is open; graded questions still need an
-- attempt, and attempts can only be started while the quiz is open.
create or replace function public.can_view_quiz_questions(p_quiz uuid) returns boolean
language sql stable security definer set search_path = '' as $$
  select public.can_manage_quiz(p_quiz)
      or exists (
        select 1 from public.quizzes q
        where q.id = p_quiz and public.can_view_quiz(q.id)
          and ((q.kind = 'practice' and public.quiz_is_open(q.id))
               or exists (select 1 from public.quiz_attempts a where a.quiz_id = q.id and a.student_id = auth.uid())))
$$;

-- ---------------------------------------------------------------------------
-- Attempts
-- ---------------------------------------------------------------------------
create or replace function public.create_quiz_attempt(p_quiz_id uuid)
returns public.quiz_attempts
language plpgsql security definer set search_path = '' as $$
declare
  v_quiz    public.quizzes;
  v_open    public.quiz_attempts;
  v_count   int;
  v_attempt public.quiz_attempts;
begin
  if public.my_role() is distinct from 'student' then
    raise exception 'Only students can start graded attempts' using errcode = '42501';
  end if;
  select * into v_quiz from public.quizzes where id = p_quiz_id;
  if not found or not v_quiz.published or not public.can_view_quiz(p_quiz_id) then
    raise exception 'Quiz not available' using errcode = 'P0002';
  end if;
  if v_quiz.kind <> 'graded' then
    raise exception 'Practice quizzes do not use attempts' using errcode = '22023';
  end if;

  perform pg_advisory_xact_lock(hashtextextended(p_quiz_id::text || auth.uid()::text, 0));

  -- An unfinished attempt can be resumed until its deadline, even if the window closes meanwhile
  -- (the deadline never runs past the window).
  select * into v_open from public.quiz_attempts
  where quiz_id = p_quiz_id and student_id = auth.uid() and status = 'in_progress';
  if found then
    if v_open.deadline_at is null or now() <= v_open.deadline_at then
      return v_open;
    end if;
    perform public.submit_quiz_attempt(v_open.id);
  end if;

  if v_quiz.available_from is not null and now() < v_quiz.available_from then
    raise exception 'This quiz is not open yet' using errcode = '22023';
  end if;
  if v_quiz.available_until is not null and now() > v_quiz.available_until then
    raise exception 'This quiz is closed' using errcode = '22023';
  end if;

  select count(*) into v_count from public.quiz_attempts where quiz_id = p_quiz_id and student_id = auth.uid();
  if v_count >= 1 then
    raise exception 'You have already taken this quiz' using errcode = '22023';
  end if;

  insert into public.quiz_attempts (quiz_id, student_id, attempt_number, deadline_at)
  values (p_quiz_id, auth.uid(), 1,
          case when v_quiz.time_limit_seconds is null then v_quiz.available_until
               else least(now() + make_interval(secs => v_quiz.time_limit_seconds),
                          coalesce(v_quiz.available_until, 'infinity'::timestamptz)) end)
  returning * into v_attempt;
  return v_attempt;
end $$;

-- Multiple-choice answers: only for choice questions now.
create or replace function public.save_quiz_response(p_attempt_id uuid, p_question_id uuid, p_option_id uuid)
returns void
language plpgsql security definer set search_path = '' as $$
declare
  v_attempt public.quiz_attempts;
begin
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
                 where q.id = p_question_id and q.quiz_id = v_attempt.quiz_id and q.kind = 'choice' and o.id = p_option_id) then
    raise exception 'Invalid question or option' using errcode = '22023';
  end if;
  insert into public.quiz_responses (attempt_id, question_id, option_id, text_answer)
  values (p_attempt_id, p_question_id, p_option_id, null)
  on conflict (attempt_id, question_id) do update set option_id = excluded.option_id, text_answer = null, saved_at = now();
end $$;

-- Typed answers for fill-in-the-blank questions. An empty answer clears the response.
create or replace function public.save_quiz_text_response(p_attempt_id uuid, p_question_id uuid, p_text text)
returns void
language plpgsql security definer set search_path = '' as $$
declare
  v_attempt public.quiz_attempts;
  v_text    text := btrim(coalesce(p_text, ''));
begin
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

-- Grades both kinds from private.answer_keys. Replays return the already-computed result.
create or replace function public.submit_quiz_attempt(p_attempt_id uuid)
returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
  v_attempt public.quiz_attempts;
  v_quiz    public.quizzes;
  v_score   numeric;
  v_max     numeric;
begin
  select * into v_attempt from public.quiz_attempts where id = p_attempt_id for update;
  if not found or (v_attempt.student_id <> auth.uid() and not public.is_admin()) then
    raise exception 'Attempt not found' using errcode = 'P0002';
  end if;
  select * into v_quiz from public.quizzes where id = v_attempt.quiz_id;

  if v_attempt.status = 'in_progress' then
    select coalesce(sum(q.points), 0),
           coalesce(sum(q.points) filter (where
             (q.kind = 'choice' and r.option_id = k.correct_option_id)
             or (q.kind = 'fill_blank' and r.text_answer is not null
                 and private.norm_answer(r.text_answer) in (select private.norm_answer(a) from unnest(k.accepted_answers) a))), 0)
      into v_max, v_score
    from public.questions q
    join private.answer_keys k on k.question_id = q.id
    left join public.quiz_responses r on r.question_id = q.id and r.attempt_id = v_attempt.id
    where q.quiz_id = v_attempt.quiz_id;

    update public.quiz_attempts
       set status = 'submitted', submitted_at = now(), score = v_score, max_score = v_max,
           late = (deadline_at is not null and now() > deadline_at + interval '15 seconds')
     where id = v_attempt.id
     returning * into v_attempt;
  end if;

  return jsonb_build_object(
    'attempt_id', v_attempt.id,
    'status', v_attempt.status,
    'score', v_attempt.score,
    'max_score', v_attempt.max_score,
    'late', v_attempt.late,
    'review_available', (v_quiz.review_policy = 'after_submit'
                         or (v_quiz.review_policy = 'after_close' and v_quiz.available_until is not null
                             and now() > v_quiz.available_until)));
end $$;

-- Review now also carries the question kind, the typed answer, the expected answer and whether
-- the answer was right (so the app doesn't have to re-implement fill-in-the-blank matching).
drop function if exists public.get_attempt_review(uuid);
create function public.get_attempt_review(p_attempt_id uuid)
returns table (question_id uuid, prompt text, kind text, chosen_option_id uuid, correct_option_id uuid,
               chosen_text text, correct_text text, is_correct boolean, explanation text)
language plpgsql security definer set search_path = '' as $$
declare
  v_attempt public.quiz_attempts;
  v_quiz    public.quizzes;
  v_staff   boolean;
begin
  select * into v_attempt from public.quiz_attempts where id = p_attempt_id;
  if not found then raise exception 'Attempt not found' using errcode = 'P0002'; end if;
  v_staff := public.is_admin() or public.teaches_student(v_attempt.student_id);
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
           case when q.kind = 'choice' then coalesce(r.option_id = k.correct_option_id, false)
                else coalesce(r.text_answer is not null
                     and private.norm_answer(r.text_answer) in (select private.norm_answer(a) from unnest(k.accepted_answers) a), false) end,
           k.explanation
    from public.questions q
    join private.answer_keys k on k.question_id = q.id
    left join public.quiz_responses r on r.question_id = q.id and r.attempt_id = v_attempt.id
    where q.quiz_id = v_attempt.quiz_id
    order by q.position;
end $$;

-- ---------------------------------------------------------------------------
-- Practice feedback
-- ---------------------------------------------------------------------------
create or replace function public.check_practice_answer(p_question_id uuid, p_option_id uuid)
returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
  v_quiz public.quizzes;
  v_key  private.answer_keys;
begin
  select z.* into v_quiz from public.quizzes z join public.questions q on q.quiz_id = z.id where q.id = p_question_id;
  if not found or v_quiz.kind <> 'practice' or not v_quiz.published or not public.can_view_quiz(v_quiz.id) then
    raise exception 'Practice question not available' using errcode = 'P0002';
  end if;
  if not public.can_manage_quiz(v_quiz.id) and not public.quiz_is_open(v_quiz.id) then
    raise exception 'This quiz is closed' using errcode = '22023';
  end if;
  select * into v_key from private.answer_keys where question_id = p_question_id;
  return jsonb_build_object(
    'correct', v_key.correct_option_id = p_option_id,
    'correct_option_id', v_key.correct_option_id,
    'explanation', v_key.explanation);
end $$;

create or replace function public.check_practice_text_answer(p_question_id uuid, p_text text)
returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
  v_quiz public.quizzes;
  v_kind text;
  v_key  private.answer_keys;
begin
  select z.* into v_quiz from public.quizzes z join public.questions q on q.quiz_id = z.id where q.id = p_question_id;
  select q.kind into v_kind from public.questions q where q.id = p_question_id;
  if v_quiz.id is null or v_quiz.kind <> 'practice' or not v_quiz.published or not public.can_view_quiz(v_quiz.id) then
    raise exception 'Practice question not available' using errcode = 'P0002';
  end if;
  if v_kind <> 'fill_blank' then
    raise exception 'Not a fill-in-the-blank question' using errcode = '22023';
  end if;
  if not public.can_manage_quiz(v_quiz.id) and not public.quiz_is_open(v_quiz.id) then
    raise exception 'This quiz is closed' using errcode = '22023';
  end if;
  select * into v_key from private.answer_keys where question_id = p_question_id;
  return jsonb_build_object(
    'correct', private.norm_answer(p_text) <> ''
               and private.norm_answer(p_text) in (select private.norm_answer(a) from unnest(v_key.accepted_answers) a),
    'correct_answer', array_to_string(v_key.accepted_answers, ' / '),
    'explanation', v_key.explanation);
end $$;

-- ---------------------------------------------------------------------------
-- Professor: create with schedule and fill-in-the-blank, edit schedule
-- ---------------------------------------------------------------------------
drop function if exists public.professor_create_quiz(uuid, text, text, int, int, jsonb, uuid);
create function public.professor_create_quiz(
  p_module_id uuid, p_title text, p_kind text, p_time_limit_seconds int, p_questions jsonb,
  p_class_id uuid default null, p_available_from timestamptz default null, p_available_until timestamptz default null)
returns public.quizzes
language plpgsql security definer set search_path = '' as $$
declare
  v_quiz public.quizzes;
  v_module uuid := p_module_id;
  v_title text := btrim(coalesce(p_title, ''));
  v_q jsonb;
  v_qpos int := 0;
  v_kind text;
  v_question_id uuid;
  v_option_id uuid;
  v_correct_id uuid;
  v_correct int;
  v_opts jsonb;
  v_opos int;
  v_answers text[];
begin
  if p_class_id is not null then
    if not (public.is_admin() or public.is_class_professor(p_class_id)) then
      raise exception 'You can only add quizzes to your own classes' using errcode = '42501';
    end if;
    select module_id into v_module from public.classes where id = p_class_id;
  elsif not public.can_manage_module(p_module_id) then
    raise exception 'You can only add quizzes to subjects you teach' using errcode = '42501';
  end if;
  if length(v_title) < 3 then raise exception 'Enter a quiz title' using errcode = '22023'; end if;
  if p_kind not in ('practice', 'graded') then raise exception 'Quiz type must be practice or graded' using errcode = '22023'; end if;
  if p_available_from is not null and p_available_until is not null and p_available_until <= p_available_from then
    raise exception 'The closing time must be after the opening time' using errcode = '22023';
  end if;
  if p_available_until is not null and p_available_until <= now() then
    raise exception 'The closing time is already in the past' using errcode = '22023';
  end if;
  if jsonb_typeof(p_questions) <> 'array' or jsonb_array_length(p_questions) = 0 then
    raise exception 'Add at least one question' using errcode = '22023';
  end if;
  if jsonb_array_length(p_questions) > 100 then raise exception 'A quiz can have at most 100 questions' using errcode = '22023'; end if;

  insert into public.quizzes (module_id, class_id, title, kind, time_limit_seconds, max_attempts,
                              available_from, available_until, published)
  values (v_module, p_class_id, v_title, p_kind,
          case when coalesce(p_time_limit_seconds, 0) > 0 then least(p_time_limit_seconds, 6 * 3600) end,
          case when p_kind = 'graded' then 1 end,
          p_available_from, p_available_until,
          true)
  returning * into v_quiz;

  for v_q in select * from jsonb_array_elements(p_questions) loop
    v_qpos := v_qpos + 1;
    v_kind := coalesce(v_q ->> 'kind', 'choice');
    if v_kind not in ('choice', 'fill_blank') then
      raise exception 'Question % has an unknown type', v_qpos using errcode = '22023';
    end if;
    if length(btrim(coalesce(v_q ->> 'prompt', ''))) = 0 then
      raise exception 'Question % has no text', v_qpos using errcode = '22023';
    end if;

    insert into public.questions (quiz_id, position, prompt, points, kind)
    values (v_quiz.id, v_qpos, btrim(v_q ->> 'prompt'), greatest(1, least(coalesce((v_q ->> 'points')::int, 1), 100)), v_kind)
    returning id into v_question_id;

    if v_kind = 'fill_blank' then
      if jsonb_typeof(v_q -> 'answers') <> 'array' then
        raise exception 'Question % needs at least one accepted answer', v_qpos using errcode = '22023';
      end if;
      select coalesce(array_agg(distinct btrim(a)) filter (where btrim(a) <> ''), '{}')
        into v_answers from jsonb_array_elements_text(v_q -> 'answers') a;
      if cardinality(v_answers) = 0 then
        raise exception 'Question % needs at least one accepted answer', v_qpos using errcode = '22023';
      end if;
      if cardinality(v_answers) > 10 then
        raise exception 'Question % can have at most 10 accepted answers', v_qpos using errcode = '22023';
      end if;
      insert into private.answer_keys (question_id, correct_option_id, accepted_answers, explanation)
      values (v_question_id, null, v_answers, btrim(coalesce(v_q ->> 'explanation', '')));
    else
      v_opts := v_q -> 'options';
      v_correct := (v_q ->> 'correct')::int;
      if jsonb_typeof(v_opts) <> 'array' or jsonb_array_length(v_opts) < 2 or jsonb_array_length(v_opts) > 8 then
        raise exception 'Question % needs 2 to 8 choices', v_qpos using errcode = '22023';
      end if;
      if v_correct is null or v_correct < 0 or v_correct >= jsonb_array_length(v_opts) then
        raise exception 'Mark the correct answer for question %', v_qpos using errcode = '22023';
      end if;
      v_correct_id := null;
      for v_opos in 0 .. jsonb_array_length(v_opts) - 1 loop
        if length(btrim(coalesce(v_opts ->> v_opos, ''))) = 0 then
          raise exception 'Question % has an empty choice', v_qpos using errcode = '22023';
        end if;
        insert into public.question_options (question_id, position, body)
        values (v_question_id, v_opos + 1, btrim(v_opts ->> v_opos))
        returning id into v_option_id;
        if v_opos = v_correct then v_correct_id := v_option_id; end if;
      end loop;
      insert into private.answer_keys (question_id, correct_option_id, explanation)
      values (v_question_id, v_correct_id, btrim(coalesce(v_q ->> 'explanation', '')));
    end if;
  end loop;

  perform private.audit('quiz.create', 'quiz', v_quiz.id::text,
    jsonb_build_object('title', v_title, 'kind', p_kind, 'questions', v_qpos, 'class_id', p_class_id,
                       'available_from', p_available_from, 'available_until', p_available_until));
  return v_quiz;
end $$;

create or replace function public.professor_set_quiz_schedule(p_quiz_id uuid, p_available_from timestamptz, p_available_until timestamptz)
returns public.quizzes
language plpgsql security definer set search_path = '' as $$
declare v_row public.quizzes;
begin
  if not public.can_manage_quiz(p_quiz_id) then
    raise exception 'Not permitted' using errcode = '42501';
  end if;
  if p_available_from is not null and p_available_until is not null and p_available_until <= p_available_from then
    raise exception 'The closing time must be after the opening time' using errcode = '22023';
  end if;
  update public.quizzes set available_from = p_available_from, available_until = p_available_until
   where id = p_quiz_id returning * into v_row;
  perform private.audit('quiz.schedule', 'quiz', p_quiz_id::text,
    jsonb_build_object('available_from', p_available_from, 'available_until', p_available_until));
  return v_row;
end $$;

-- ---------------------------------------------------------------------------
-- Privileges: signed-in users only
-- ---------------------------------------------------------------------------
do $$
declare f record;
begin
  for f in
    select p.oid::regprocedure as sig
    from pg_proc p join pg_namespace n on n.oid = p.pronamespace
    where n.nspname = 'public' and p.prokind = 'f'
      and p.proname in ('quiz_is_open', 'can_view_quiz_questions', 'create_quiz_attempt', 'save_quiz_response',
                        'save_quiz_text_response', 'submit_quiz_attempt', 'get_attempt_review',
                        'check_practice_answer', 'check_practice_text_answer', 'professor_create_quiz',
                        'professor_set_quiz_schedule')
  loop
    execute format('revoke execute on function %s from public, anon', f.sig);
    execute format('grant execute on function %s to authenticated, service_role', f.sig);
  end loop;
end $$;
