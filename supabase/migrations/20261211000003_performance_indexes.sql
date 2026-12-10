-- Performance: indexes the Supabase advisor flagged on hot paths, and the notifications policy
-- rewritten so auth.uid() is evaluated once per query instead of once per row. No behaviour change:
-- the policy keeps the same rule (a user reads only their own notifications), command and role.

-- Professor class pages and Approve / Decline look up a class's pending requests.
create index if not exists enrollments_class_status_idx on public.enrollments (class_id, status);

-- Quiz grading, item analysis and question deletes join responses by question.
create index if not exists quiz_responses_question_idx on public.quiz_responses (question_id);
create index if not exists quiz_responses_option_idx on public.quiz_responses (option_id);
-- Lesson deletes and per-lesson progress.
create index if not exists lesson_progress_lesson_idx on public.lesson_progress (lesson_id);
-- Class and quiz deletes cascade into notifications.
create index if not exists notifications_class_idx on public.notifications (class_id);
create index if not exists notifications_quiz_idx on public.notifications (quiz_id);
-- Answer-key lookups by option (grading).
create index if not exists answer_keys_correct_option_idx on private.answer_keys (correct_option_id);

drop policy if exists notifications_own on public.notifications;
create policy notifications_own on public.notifications
  for select to authenticated
  using (user_id = (select auth.uid()));
