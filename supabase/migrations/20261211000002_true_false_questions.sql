-- True or false questions. Stored like multiple choice with exactly two options, "True" and
-- "False" (in that order), so options, answer keys, grading, review and practice checks all work
-- the same way; only the kind tells the app to label and lay it out as true or false.

alter table public.questions drop constraint if exists questions_kind_check;
alter table public.questions add constraint questions_kind_check
  check (kind = any (array['choice'::text, 'true_false'::text, 'fill_blank'::text]));

-- Everywhere an option-based question is recognised by kind = 'choice', accept 'true_false' too.
-- The functions are patched from their current definitions so nothing else in them changes.
do $$
declare
  v_fn text;
  v_def text;
  v_new text;
begin
  foreach v_fn in array array['public.save_quiz_response(uuid,uuid,uuid)', 'public.get_attempt_review(uuid)',
                              'public.submit_quiz_attempt(uuid)', 'public.professor_quiz_item_analysis(uuid)'] loop
    v_def := pg_get_functiondef(v_fn::regprocedure);
    v_new := replace(v_def, 'q.kind = ''choice''', 'q.kind in (''choice'', ''true_false'')');
    if v_new = v_def then raise exception 'No choice check found in %', v_fn; end if;
    execute v_new;
  end loop;

  -- professor_create_quiz: accept the new kind and always store True / False as its two options.
  v_def := pg_get_functiondef('public.professor_create_quiz(uuid,text,text,integer,jsonb,uuid,timestamptz,timestamptz)'::regprocedure);
  v_new := replace(v_def, 'if v_kind not in (''choice'', ''fill_blank'') then',
                          'if v_kind not in (''choice'', ''true_false'', ''fill_blank'') then');
  v_new := replace(v_new, 'v_opts := v_q -> ''options'';',
                          'v_opts := case when v_kind = ''true_false'' then ''["True", "False"]''::jsonb else v_q -> ''options'' end;');
  if v_new = v_def or position('true_false' in v_new) = 0 or position('["True", "False"]' in v_new) = 0 then
    raise exception 'professor_create_quiz did not match the expected text';
  end if;
  execute v_new;
end $$;
