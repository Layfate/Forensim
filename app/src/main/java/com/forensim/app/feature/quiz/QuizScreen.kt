package com.forensim.app.feature.quiz

import androidx.compose.material.icons.outlined.Schedule
import com.forensim.app.core.model.QuizWindow
import com.forensim.app.core.model.closesAt
import com.forensim.app.core.model.formatQuizTime
import com.forensim.app.core.model.opensAt
import com.forensim.app.core.model.parseTimestamp
import com.forensim.app.core.model.window
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.outlined.AssignmentTurnedIn
import androidx.compose.material.icons.outlined.CheckCircle
import com.forensim.app.core.designsystem.DashboardStats
import com.forensim.app.core.designsystem.FeaturePanel
import com.forensim.app.core.designsystem.PageIntro
import com.forensim.app.core.designsystem.ProgressRow
import com.forensim.app.core.designsystem.ResultHero
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.forensim.app.core.designsystem.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import com.forensim.app.core.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.forensim.app.AppContainer
import com.forensim.app.core.designsystem.Banner
import com.forensim.app.core.designsystem.ErrorState
import com.forensim.app.core.designsystem.ForensimCard
import com.forensim.app.core.designsystem.ForensimTheme
import com.forensim.app.core.designsystem.LoadingState
import com.forensim.app.core.designsystem.PrimaryButton
import com.forensim.app.core.designsystem.ReadableColumn
import com.forensim.app.core.designsystem.ScreenScaffold
import com.forensim.app.core.designsystem.SectionHeader
import com.forensim.app.core.designsystem.Spacing
import com.forensim.app.core.designsystem.Tone
import com.forensim.app.core.designsystem.pct
import com.forensim.app.core.designsystem.outOf
import com.forensim.app.core.model.PracticeFeedback
import com.forensim.app.core.model.Question
import com.forensim.app.core.model.Quiz
import com.forensim.app.core.model.QuizAttempt
import com.forensim.app.core.model.ReviewItem
import com.forensim.app.core.model.SubmitResult
import com.forensim.app.core.network.ApiException
import com.forensim.app.ui.appViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import java.time.Instant

sealed interface QuizStage {
    data object Loading : QuizStage
    data class Failed(val message: String) : QuizStage
    /**
     * Practice run. [mistakesOnly]: a re-run of the questions the student got wrong. [answerKey]:
     * set when re-running a graded quiz's mistakes, so answers are checked on the device against
     * the released review instead of on the server.
     */
    data class Practice(
        val quiz: Quiz, val questions: List<Question>,
        val mistakesOnly: Boolean = false, val answerKey: Map<String, ReviewItem>? = null,
    ) : QuizStage
    /** A practice quiz outside the professor's open/close window. */
    data class NotOpen(val quiz: Quiz) : QuizStage
    /** Graded quiz landing page. One attempt per student: [open] can be resumed, [taken] is final. */
    data class Intro(val quiz: Quiz, val open: QuizAttempt?, val taken: QuizAttempt?) : QuizStage
    data class Attempt(val quiz: Quiz, val attempt: QuizAttempt, val questions: List<Question>) : QuizStage
    data class Result(val quiz: Quiz, val result: SubmitResult, val review: List<ReviewItem>?, val questions: List<Question>) : QuizStage
}

class QuizViewModel(private val c: AppContainer, private val quizId: String) : ViewModel() {
    var stage by mutableStateOf<QuizStage>(QuizStage.Loading); private set
    /** Chosen option per multiple-choice question. */
    val answers = mutableStateMapOf<String, String>()
    /** Typed answer per fill-in-the-blank question. */
    val textAnswers = mutableStateMapOf<String, String>()
    /** Typed answers not yet saved to the server (saved after a short pause, and before submitting). */
    private val unsavedText = mutableSetOf<String>()
    private val textSaves = mutableMapOf<String, kotlinx.coroutines.Job>()
    /**
     * Choice saves go to the server one at a time and always send the newest choice, so quick taps
     * can't arrive out of order and leave the server with an older answer than the one on screen.
     */
    private val choiceLock = kotlinx.coroutines.sync.Mutex()
    /** The option the server has for each question (its last successful save). */
    private val savedChoice = mutableMapOf<String, String>()
    var index by mutableIntStateOf(0)
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null)

    // practice
    val feedback = mutableStateMapOf<String, PracticeFeedback>()

    init { load() }

    fun load() {
        resetPractice()
        stage = QuizStage.Loading
        viewModelScope.launch {
            stage = try {
                val quiz = c.learning.quiz(quizId)
                if (!quiz.isGraded) {
                    if (quiz.window() != QuizWindow.OPEN) QuizStage.NotOpen(quiz)
                    else QuizStage.Practice(quiz, c.learning.questions(quizId))
                } else {
                    val mine = c.learning.myAttempts().filter { it.quizId == quizId }
                    QuizStage.Intro(quiz, mine.firstOrNull { it.status == "in_progress" },
                        mine.filter { it.status == "submitted" }.maxByOrNull { it.submittedAt ?: "" })
                }
            } catch (e: ApiException) {
                QuizStage.Failed(e.message)
            }
        }
    }

    fun checkPractice(q: Question) {
        (stage as? QuizStage.Practice)?.answerKey?.get(q.id)?.let { r ->
            val correct = if (q.isFillBlank) {
                val typed = normAnswer(textAnswers[q.id].orEmpty()).ifEmpty { return }
                r.correctText.orEmpty().split(" / ").any { normAnswer(it) == typed }
            } else {
                (answers[q.id] ?: return) == r.correctOptionId
            }
            feedback[q.id] = PracticeFeedback(correct, r.correctOptionId, r.correctText, r.explanation)
            return
        }
        busy = true
        viewModelScope.launch {
            try {
                feedback[q.id] = if (q.isFillBlank) {
                    c.learning.checkPracticeTextAnswer(q.id, textAnswers[q.id]?.trim().orEmpty().ifEmpty { return@launch })
                } else {
                    c.learning.checkPracticeAnswer(q.id, answers[q.id] ?: return@launch)
                }
            } catch (e: ApiException) {
                error = e.message
            } finally {
                busy = false
            }
        }
    }

    private fun resetPractice() {
        feedback.clear(); answers.clear(); textAnswers.clear(); index = 0
    }

    /** Practice quiz: run again with only the questions answered wrong. */
    fun retryPracticeMistakes(s: QuizStage.Practice) {
        val wrong = s.questions.filter { feedback[it.id]?.correct == false }
        if (wrong.isEmpty()) return
        resetPractice()
        stage = s.copy(questions = wrong, mistakesOnly = true)
    }

    /** Graded quiz with a released review: practise the questions answered wrong (not graded). */
    fun practiseGradedMistakes(s: QuizStage.Result) {
        val review = s.review ?: return
        val wrong = review.filter { !it.right }.associateBy { it.questionId }
        val questions = s.questions.filter { it.id in wrong }
        if (questions.isEmpty()) return
        resetPractice()
        stage = QuizStage.Practice(s.quiz, questions, mistakesOnly = true, answerKey = wrong)
    }

    /** Counts one time the student left the app during the open graded attempt. */
    fun recordLeave() {
        val s = stage as? QuizStage.Attempt ?: return
        c.appScope.launch { c.learning.recordQuizLeave(s.attempt.id) }
    }

    fun startOrResume(quiz: Quiz) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                // The questions don't depend on the attempt: fetch both at once.
                val (attempt, questions) = kotlinx.coroutines.coroutineScope {
                    val questions = async { c.learning.questions(quiz.id) }
                    c.learning.createAttempt(quiz.id) to questions.await()
                }
                answers.clear(); textAnswers.clear(); unsavedText.clear(); savedChoice.clear()
                c.learning.responses(attempt.id).forEach { r ->
                    r.optionId?.let { answers[r.questionId] = it; savedChoice[r.questionId] = it }
                    r.textAnswer?.let { textAnswers[r.questionId] = it }
                }
                index = 0
                stage = QuizStage.Attempt(quiz, attempt, questions)
            } catch (e: ApiException) {
                error = e.message
            } finally {
                busy = false
            }
        }
    }

    fun choose(attemptId: String, questionId: String, optionId: String) {
        if (answers[questionId] == optionId) return
        answers[questionId] = optionId // shown at once
        viewModelScope.launch {
            choiceLock.withLock {
                val wanted = answers[questionId] ?: return@withLock
                if (savedChoice[questionId] == wanted) return@withLock // a later tap already saved it
                try {
                    c.learning.saveResponse(attemptId, questionId, wanted)
                    savedChoice[questionId] = wanted
                } catch (e: ApiException) {
                    // Show what the server really has, unless the student has already picked again.
                    if (answers[questionId] == wanted) {
                        savedChoice[questionId]?.let { answers[questionId] = it } ?: answers.remove(questionId)
                    }
                    error = "Answer not saved: ${e.message}"
                }
            }
        }
    }

    /** Typing in a blank: kept on screen at once, saved to the server after a short pause. */
    fun typeAnswer(attemptId: String, questionId: String, text: String) {
        textAnswers[questionId] = text
        unsavedText += questionId
        textSaves.remove(questionId)?.cancel()
        textSaves[questionId] = viewModelScope.launch {
            delay(700)
            saveText(attemptId, questionId)
        }
    }

    private suspend fun saveText(attemptId: String, questionId: String) {
        try {
            c.learning.saveTextResponse(attemptId, questionId, textAnswers[questionId].orEmpty())
            unsavedText -= questionId
        } catch (e: ApiException) {
            error = "Answer not saved: ${e.message}"
        }
    }

    /** Saves any typed answers still waiting for their pause. */
    private suspend fun flushText(attemptId: String) {
        textSaves.values.forEach { it.cancel() }; textSaves.clear()
        unsavedText.toList().forEach { saveText(attemptId, it) }
    }

    /** Leaving mid-attempt: save what was typed even though this screen is going away. */
    fun saveBeforeLeaving() {
        val s = stage as? QuizStage.Attempt ?: return
        if (unsavedText.isEmpty()) return
        c.appScope.launch { flushText(s.attempt.id) }
    }

    /** Number of questions with an answer (chosen or typed). */
    fun answeredCount(questions: List<Question>) = questions.count { q ->
        if (q.isFillBlank) !textAnswers[q.id].isNullOrBlank() else answers[q.id] != null
    }

    /** Shows the final result of the one attempt already submitted. */
    fun openResult(quiz: Quiz, attempt: QuizAttempt) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                val result = SubmitResult(attempt.id, attempt.status, attempt.score, attempt.maxScore, attempt.late, reviewAvailable = true)
                val review = runCatching { c.learning.review(attempt.id) }.getOrNull()
                val questions = if (review != null) runCatching { c.learning.questions(quiz.id) }.getOrDefault(emptyList()) else emptyList()
                stage = QuizStage.Result(quiz, result.copy(reviewAvailable = review != null), review, questions)
            } finally {
                busy = false
            }
        }
    }

    fun submit() {
        val s = stage as? QuizStage.Attempt ?: return
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                choiceLock.withLock { } // wait for any choice still being saved
                flushText(s.attempt.id)
                val result = c.learning.submitAttempt(s.attempt.id)
                val review = if (result.reviewAvailable) runCatching { c.learning.review(s.attempt.id) }.getOrNull() else null
                stage = QuizStage.Result(s.quiz, result, review, s.questions)
            } catch (e: ApiException) {
                error = e.message
            } finally {
                busy = false
            }
        }
    }
}

@Composable
fun QuizScreen(quizId: String, onBack: () -> Unit) {
    val vm = appViewModel(key = "quiz_$quizId") { QuizViewModel(it, quizId) }
    var confirmExit by remember { mutableStateOf(false) }
    val inAttempt = vm.stage is QuizStage.Attempt
    BackHandler(inAttempt) { confirmExit = true }
    val title = when (val s = vm.stage) {
        is QuizStage.Practice -> s.quiz.title
        is QuizStage.NotOpen -> s.quiz.title
        is QuizStage.Intro -> s.quiz.title
        is QuizStage.Attempt -> s.quiz.title
        is QuizStage.Result -> s.quiz.title
        else -> "Quiz"
    }
    ScreenScaffold(title = title, onBack = { if (inAttempt) confirmExit = true else onBack() }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            vm.error?.let {
                Banner(it, Tone.ERROR, modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.xs))
                LaunchedEffect(it) { delay(5000); vm.error = null }
            }
            when (val s = vm.stage) {
                QuizStage.Loading -> LoadingState()
                is QuizStage.Failed -> ErrorState(s.message, vm::load)
                is QuizStage.Practice -> PracticeContent(vm, s, onBack)
                is QuizStage.NotOpen -> NotOpenContent(s.quiz, onBack, onReload = vm::load)
                is QuizStage.Intro -> IntroContent(vm, s)
                is QuizStage.Attempt -> AttemptContent(vm, s)
                is QuizStage.Result -> ResultContent(s, onBack, onPractiseMistakes = { vm.practiseGradedMistakes(s) })
            }
        }
    }
    if (confirmExit) {
        AlertDialog(
            onDismissRequest = { confirmExit = false },
            title = { Text("Leave this quiz?") },
            text = { Text("Your answers are saved and the timer keeps running. You can come back and finish before time runs out, but you can only submit this quiz once.") },
            confirmButton = { TextButton(onClick = { confirmExit = false; vm.saveBeforeLeaving(); onBack() }) { Text("Leave") } },
            dismissButton = { TextButton(onClick = { confirmExit = false }) { Text("Stay") } },
        )
    }
}

@Composable
private fun OptionList(question: Question, selected: String?, enabled: Boolean, correctId: String? = null, onSelect: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val fx = ForensimTheme.colors
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Spacing.sm + 2.dp)) {
        question.options.sortedBy { it.position }.forEachIndexed { index, o ->
            val isSel = selected == o.id
            val isCorrect = correctId != null && o.id == correctId
            val isWrong = correctId != null && isSel && !isCorrect
            val accent = when {
                isCorrect -> fx.success
                isWrong -> cs.error
                isSel -> cs.primary
                else -> null
            }
            val container = when {
                isCorrect -> fx.successContainer
                isWrong -> cs.errorContainer
                isSel -> cs.primaryContainer
                else -> cs.surfaceContainer
            }
            Surface(
                shape = MaterialTheme.shapes.large,
                color = container,
                border = BorderStroke(if (accent != null) 2.dp else 1.dp, accent ?: cs.outlineVariant),
                modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp)
                    .selectable(selected = isSel, enabled = enabled, role = Role.RadioButton, onClick = { onSelect(o.id) }),
            ) {
                Row(Modifier.padding(horizontal = Spacing.md, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    // Letter badge: filled when chosen, tinted green/red once the answer is checked.
                    Box(
                        Modifier.size(34.dp).clip(androidx.compose.foundation.shape.CircleShape)
                            .background(accent ?: cs.surfaceContainerHighest),
                        contentAlignment = Alignment.Center,
                    ) {
                        when {
                            isCorrect -> Icon(Icons.Outlined.Check, contentDescription = null, tint = cs.surface, modifier = Modifier.size(20.dp))
                            isWrong -> Icon(Icons.Outlined.Close, contentDescription = null, tint = cs.surface, modifier = Modifier.size(20.dp))
                            else -> Text(('A' + index).toString(), style = MaterialTheme.typography.titleSmall,
                                color = if (isSel) cs.onPrimary else cs.onSurfaceVariant)
                        }
                    }
                    Spacer(Modifier.width(Spacing.md))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(o.body, style = MaterialTheme.typography.bodyLarge)
                        if (isCorrect || isWrong) Text(if (isCorrect) "Correct answer" else "Your answer",
                            style = MaterialTheme.typography.labelMedium, color = if (isCorrect) fx.onSuccessContainer else cs.onErrorContainer)
                    }
                }
            }
        }
    }
}

@Composable
private fun PracticeContent(vm: QuizViewModel, s: QuizStage.Practice, onDone: () -> Unit) {
    if (s.questions.isEmpty()) { ErrorState("This quiz has no questions yet.", null); return }
    val i = vm.index.coerceIn(0, s.questions.lastIndex)
    val q = s.questions[i]
    val fb = vm.feedback[q.id]
    val finished = vm.feedback.size == s.questions.size
    var showSummary by rememberSaveable(s.quiz.id) { mutableStateOf(false) }
    if (finished && showSummary) {
        val wrong = vm.feedback.values.count { !it.correct }
        PracticeSummary(s, vm.feedback.values.count { it.correct },
            onRetry = {
                // A mistakes run from a graded quiz has nothing else to retry; from a practice quiz, start the full set.
                if (s.mistakesOnly && s.answerKey == null) vm.load()
                else { vm.feedback.clear(); vm.answers.clear(); vm.textAnswers.clear(); vm.index = 0; showSummary = false }
            },
            onRetryMistakes = if (wrong > 0 && s.answerKey == null) ({ showSummary = false; vm.retryPracticeMistakes(s) }) else null,
            wrong = wrong, onDone = onDone)
        return
    }
    val scroll = rememberScrollState()
    LaunchedEffect(q.id) { scroll.scrollTo(0) }
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(Spacing.md)) {
        ReadableColumn {
            // Fills up to this question once it is answered, so choosing an answer slides the bar right.
            val hasAnswer = if (q.isFillBlank) !vm.textAnswers[q.id].isNullOrBlank() else vm.answers[q.id] != null
            ProgressRow(if (s.mistakesOnly) "Your mistakes" else "Practice quiz", (i + if (hasAnswer) 1f else 0f) / s.questions.size, "${i + 1} of ${s.questions.size}")
            Spacer(Modifier.height(Spacing.md))
            PageIntro(q.prompt, category = questionTypeLabel(q, s.questions))
            if (q.isFillBlank) {
                FillBlankInput(vm.textAnswers[q.id].orEmpty(), enabled = fb == null, result = fb?.correct,
                    onChange = { vm.textAnswers[q.id] = it }, onDone = { if (fb == null && hasAnswer) vm.checkPractice(q) })
            } else {
                OptionList(q, vm.answers[q.id], enabled = fb == null, correctId = fb?.correctOptionId) { vm.answers[q.id] = it }
            }
            if (fb != null) {
                Spacer(Modifier.height(Spacing.md))
                Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                    val answer = if (q.isFillBlank && !fb.correct && !fb.correctAnswer.isNullOrBlank()) "Correct answer: ${fb.correctAnswer}. " else ""
                    Banner((if (fb.correct) "Correct. " else "Not quite. ") + answer + fb.explanation, if (fb.correct) Tone.SUCCESS else Tone.ATTENTION)
                }
            }
            Spacer(Modifier.height(Spacing.lg))
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                OutlinedButton(onClick = { vm.index = i - 1 }, enabled = i > 0, modifier = Modifier.weight(1f).heightIn(min = Spacing.touchTarget)) { Text("Previous") }
                if (fb == null) {
                    PrimaryButton("Check answer", onClick = { vm.checkPractice(q) }, enabled = hasAnswer, loading = vm.busy, modifier = Modifier.weight(1f))
                } else {
                    val hasNext = i < s.questions.lastIndex
                    PrimaryButton(
                        if (hasNext) "Next" else if (finished) "See results" else "Next unanswered",
                        onClick = {
                            when {
                                hasNext -> vm.index = i + 1
                                finished -> showSummary = true
                                else -> vm.index = s.questions.indexOfFirst { it.id !in vm.feedback }
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

        }
    }
}

/** Re-reads the clock every [periodMs] so open/close states flip on time while the page is open. */
@Composable
private fun rememberNow(periodMs: Long = 15_000): Instant {
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) { while (true) { delay(periodMs); now = Instant.now() } }
    return now
}

@Composable
private fun IntroContent(vm: QuizViewModel, s: QuizStage.Intro) {
    val now = rememberNow()
    val window = s.quiz.window(now)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.md)) {
        ReadableColumn {
            FeaturePanel(s.quiz.title, "You can take this quiz once. Check the time limit and schedule before you begin.",
                Icons.Outlined.AssignmentTurnedIn, category = "Graded quiz")
            Spacer(Modifier.height(Spacing.md))
            DashboardStats(
                "Time limit" to (s.quiz.timeLimitSeconds?.let { "${it / 60} min" } ?: "None"),
                "Closes" to (s.quiz.closesAt?.let(::formatQuizTime) ?: "No deadline"),
            )
            s.quiz.opensAt?.takeIf { window == QuizWindow.NOT_YET_OPEN }?.let {
                Spacer(Modifier.height(Spacing.sm))
                Banner("Opens ${formatQuizTime(it)}. You can start it then.", Tone.NEUTRAL, Icons.Outlined.Schedule)
            }
            Spacer(Modifier.height(Spacing.md))
            if (s.taken == null) {
                Banner("The AI tutor and hints are locked while the quiz is open. Answers save automatically and are graded on the server when you submit. You can only submit once. Leaving the app during the quiz is recorded and your professor can see it.",
                    Tone.ATTENTION, Icons.Outlined.Lock)
                Spacer(Modifier.height(Spacing.lg))
            }
            when {
                s.taken != null -> {
                    ForensimCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("You've taken this quiz", style = MaterialTheme.typography.titleMedium)
                                Text(listOfNotNull(
                                    parseTimestamp(s.taken.submittedAt)?.let { "Submitted ${formatQuizTime(it)}" },
                                    if (s.taken.late) "late" else null,
                                ).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(s.taken.score?.outOf(s.taken.maxScore) ?: "-", style = MaterialTheme.typography.titleLarge)
                        }
                    }
                    Spacer(Modifier.height(Spacing.md))
                    OutlinedButton(onClick = { vm.openResult(s.quiz, s.taken) }, enabled = !vm.busy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = Spacing.touchTarget)) { Text("See result") }
                }
                s.open != null -> PrimaryButton("Continue quiz", onClick = { vm.startOrResume(s.quiz) }, loading = vm.busy, modifier = Modifier.fillMaxWidth())
                window == QuizWindow.CLOSED -> Banner("This quiz closed ${formatQuizTime(s.quiz.closesAt!!)}.", Tone.NEUTRAL)
                window == QuizWindow.NOT_YET_OPEN -> PrimaryButton("Not open yet", onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth())
                else -> PrimaryButton("Start quiz", onClick = { vm.startOrResume(s.quiz) }, loading = vm.busy, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

/** A practice quiz outside its window: when it opens, or that it has closed. */
@Composable
private fun NotOpenContent(quiz: Quiz, onBack: () -> Unit, onReload: () -> Unit) {
    val now = rememberNow()
    val window = quiz.window(now)
    // The moment it opens, load the questions.
    LaunchedEffect(window) { if (window == QuizWindow.OPEN) onReload() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.md)) {
        ReadableColumn {
            FeaturePanel(quiz.title,
                if (window == QuizWindow.NOT_YET_OPEN) "This practice quiz opens ${formatQuizTime(quiz.opensAt!!)}."
                else "This practice quiz closed ${quiz.closesAt?.let(::formatQuizTime).orEmpty()}.",
                Icons.Outlined.Schedule, category = "Practice quiz")
            Spacer(Modifier.height(Spacing.lg))
            PrimaryButton("Back", onClick = onBack, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** Typed answer for a fill-in-the-blank question; tinted green/red once checked ([result]). */
@Composable
private fun FillBlankInput(value: String, enabled: Boolean, result: Boolean? = null, onChange: (String) -> Unit, onDone: () -> Unit) {
    val fx = ForensimTheme.colors
    val cs = MaterialTheme.colorScheme
    com.forensim.app.core.designsystem.OutlinedTextField(
        value = value, onValueChange = { onChange(it.take(500)) }, enabled = enabled, singleLine = true,
        label = { Text("Your answer") }, placeholder = { Text("Type the missing word or phrase") },
        isError = result == false,
        trailingIcon = when (result) {
            true -> ({ Icon(Icons.Outlined.CheckCircle, contentDescription = "Correct", tint = fx.success) })
            false -> ({ Icon(Icons.Outlined.Close, contentDescription = "Incorrect", tint = cs.error) })
            null -> null
        },
        textStyle = MaterialTheme.typography.bodyLarge,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
            capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            imeAction = androidx.compose.ui.text.input.ImeAction.Done,
        ),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { onDone() }),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun AttemptContent(vm: QuizViewModel, s: QuizStage.Attempt) {
    var confirm by remember { mutableStateOf(false) }
    // Leaving the app (home, recents, another app) while the quiz is open is counted for the
    // professor. Turning the screen off is not counted.
    val context = androidx.compose.ui.platform.LocalContext.current
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(owner, s.attempt.id) {
        val power = context.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP && power.isInteractive) vm.recordLeave()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val deadline = remember(s.attempt.id) { s.attempt.deadlineAt?.let { runCatching { Instant.parse(it) }.getOrNull() ?: runCatching { java.time.OffsetDateTime.parse(it).toInstant() }.getOrNull() } }
    var remaining by remember { mutableLongStateOf(deadline?.let { it.epochSecond - Instant.now().epochSecond } ?: -1) }
    LaunchedEffect(deadline) {
        if (deadline == null) return@LaunchedEffect
        while (true) {
            remaining = deadline.epochSecond - Instant.now().epochSecond
            if (remaining <= 0) { vm.submit(); break }
            delay(1000)
        }
    }
    val q = s.questions.getOrNull(vm.index.coerceIn(0, (s.questions.size - 1).coerceAtLeast(0)))
    val scroll = rememberScrollState()
    LaunchedEffect(q?.id) { scroll.scrollTo(0) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.md, vertical = Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            Text("${vm.answeredCount(s.questions)} of ${s.questions.size} answered", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            if (remaining >= 0) {
                val urgent = remaining < 60
                Surface(
                    shape = androidx.compose.foundation.shape.CircleShape,
                    color = if (urgent) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = if (urgent) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface,
                ) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Timer, contentDescription = null, modifier = Modifier.size(18.dp).padding(end = 2.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (remaining >= 3600) "%d:%02d:%02d".format(remaining / 3600, remaining % 3600 / 60, remaining % 60)
                            else "%d:%02d".format(remaining / 60, remaining % 60),
                            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = com.forensim.app.core.designsystem.TabularNumbers),
                            modifier = Modifier.semantics {
                                contentDescription = (if (remaining >= 3600) "${remaining / 3600} hours " else "") +
                                    "${remaining % 3600 / 60} minutes ${remaining % 60} seconds left"
                            })
                    }
                }
            }
        }
        if (q == null) { ErrorState("No questions available.", null); return }
        Column(Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = Spacing.md)) {
            ReadableColumn {
                Spacer(Modifier.height(Spacing.sm))
                // Fills up to this question once it is answered, so choosing an answer slides the bar right.
                val hasAnswer = if (q.isFillBlank) !vm.textAnswers[q.id].isNullOrBlank() else vm.answers[q.id] != null
                ProgressRow("Question", (vm.index + if (hasAnswer) 1f else 0f) / s.questions.size, "${vm.index + 1} of ${s.questions.size}")
                Spacer(Modifier.height(Spacing.md))
                PageIntro(q.prompt, category = questionTypeLabel(q, s.questions))
                if (q.isFillBlank) {
                    FillBlankInput(vm.textAnswers[q.id].orEmpty(), enabled = !vm.busy,
                        onChange = { vm.typeAnswer(s.attempt.id, q.id, it) },
                        onDone = { if (vm.index < s.questions.lastIndex) vm.index++ })
                } else {
                    OptionList(q, vm.answers[q.id], enabled = !vm.busy) { vm.choose(s.attempt.id, q.id, it) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(Spacing.md), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            OutlinedButton(onClick = { vm.index-- }, enabled = vm.index > 0, modifier = Modifier.weight(1f).heightIn(min = Spacing.touchTarget)) { Text("Previous") }
            if (vm.index < s.questions.lastIndex) {
                PrimaryButton("Next", onClick = { vm.index++ }, modifier = Modifier.weight(1f))
            } else {
                PrimaryButton("Submit", onClick = { confirm = true }, loading = vm.busy, modifier = Modifier.weight(1f))
            }
        }
    }
    if (confirm) {
        val unanswered = s.questions.size - vm.answeredCount(s.questions)
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Submit for grading?") },
            text = { Text((if (unanswered > 0) "$unanswered question(s) are unanswered and will score zero. " else "") +
                "You can only take this quiz once, so you can't change your answers after submitting.") },
            confirmButton = { TextButton(onClick = { confirm = false; vm.submit() }) { Text("Submit") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Keep working") } },
        )
    }
}

@Composable
private fun ResultContent(s: QuizStage.Result, onBack: () -> Unit, onPractiseMistakes: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.md)) {
        ReadableColumn {
            val fraction = s.result.score?.let { sc -> s.result.maxScore?.takeIf { it > 0 }?.let { sc / it } } ?: 0.0
            val celebrate = fraction >= CELEBRATE_AT
            val correct = s.review?.count { it.right }
            ResultHero(
                celebrate = celebrate,
                eyebrow = if (celebrate) "Case closed" else "Quiz submitted",
                headline = when {
                    fraction >= 0.9 -> "Outstanding work, Detective"
                    celebrate -> "Nice work, Detective"
                    else -> "Keep investigating"
                },
                message = if (celebrate) "Your answers held up to scrutiny. Your score is recorded for ${s.quiz.title}."
                    else "Every case teaches something. Go through the review below, then revisit the lesson.",
                score = s.result.score,
                maxScore = s.result.maxScore,
                stats = listOfNotNull(
                    correct?.let { "Correct answers" to "$it of ${s.review.size}" },
                    "Status" to if (s.result.late) "Submitted late" else "On time",
                ),
            )
            if (s.result.late) { Spacer(Modifier.height(Spacing.sm)); Banner("Submitted after the time limit; your professor can see this.", Tone.ATTENTION) }
            val review = s.review
            if (review == null) {
                Spacer(Modifier.height(Spacing.md))
                Banner("Detailed review will be available when your professor releases it.", Tone.NEUTRAL)
            } else {
                SectionHeader("Review")
                review.forEachIndexed { i, r ->
                    val q = s.questions.firstOrNull { it.id == r.questionId }
                    val right = r.right
                    ForensimCard(Modifier.padding(bottom = Spacing.sm)) {
                        Text("${i + 1}. ${r.prompt}", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(Spacing.xs))
                        val chosen = if (r.isFillBlank) r.chosenText?.takeIf { it.isNotBlank() } ?: "No answer"
                            else q?.options?.firstOrNull { it.id == r.chosenOptionId }?.body ?: "No answer"
                        val correct = if (r.isFillBlank) r.correctText.orEmpty()
                            else q?.options?.firstOrNull { it.id == r.correctOptionId }?.body ?: ""
                        Text((if (right) "Correct: " else "Your answer: ") + chosen, style = MaterialTheme.typography.bodyMedium,
                            color = if (right) ForensimTheme.colors.success else MaterialTheme.colorScheme.error)
                        if (!right) Text("Correct answer: $correct", style = MaterialTheme.typography.bodyMedium)
                        if (r.explanation.isNotBlank()) Text(r.explanation, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Spacer(Modifier.height(Spacing.lg))
            val mistakes = s.review?.count { r -> !r.right && s.questions.any { it.id == r.questionId } } ?: 0
            if (mistakes > 0) {
                OutlinedButton(onClick = onPractiseMistakes, shape = androidx.compose.foundation.shape.CircleShape,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Practise my mistakes ($mistakes)") }
                Text("Not graded. Your score above stays the same.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = Spacing.xs, bottom = Spacing.sm))
            }
            PrimaryButton("Back to module", onClick = onBack, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(Spacing.md))
        }
    }
}

/** Same matching as the server's norm_answer: trimmed, spaces collapsed, lower case. */
private fun normAnswer(text: String) = text.trim().replace(Regex("\\s+"), " ").lowercase()

/** Results at or above this fraction get the success animation. Not a pass mark; quizzes have none. */
private const val CELEBRATE_AT = 0.75

/** Shown when a practice quiz is finished: same celebration as graded results, but marked ungraded. */
@Composable
private fun PracticeSummary(s: QuizStage.Practice, correct: Int, onRetry: () -> Unit, onDone: () -> Unit,
                            onRetryMistakes: (() -> Unit)? = null, wrong: Int = 0) {
    val total = s.questions.size
    val celebrate = total > 0 && correct.toDouble() / total >= CELEBRATE_AT
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.md)) {
        ReadableColumn {
            ResultHero(
                celebrate = celebrate,
                eyebrow = if (celebrate) "Practice complete" else "Practice finished",
                headline = if (celebrate) "Sharp eye, Detective" else "Good practice run",
                message = if (celebrate) "You're ready for the graded work on this topic. Practice results are not graded."
                    else "Try the set again or review the lesson first. Practice results are not graded.",
                score = correct.toDouble(),
                maxScore = total.toDouble(),
                stats = listOf("Correct answers" to "$correct of $total"),
            )
            Spacer(Modifier.height(Spacing.lg))
            PrimaryButton("Done", onClick = onDone, modifier = Modifier.fillMaxWidth())
            if (onRetryMistakes != null) {
                Spacer(Modifier.height(Spacing.sm))
                OutlinedButton(onClick = onRetryMistakes, shape = androidx.compose.foundation.shape.CircleShape,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Practise my mistakes ($wrong)") }
            }
            if (!(s.mistakesOnly && s.answerKey != null)) {
                Spacer(Modifier.height(Spacing.sm))
                OutlinedButton(onClick = onRetry, shape = androidx.compose.foundation.shape.CircleShape,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(if (s.mistakesOnly) "Practise all questions" else "Practice again") }
            }
            Spacer(Modifier.height(Spacing.md))
        }
    }
}


/**
 * Small label above a question. In a quiz with more than one kind of question, every question
 * says its type, and when the kinds are grouped (multiple choice, then true or false, then fill
 * in the blank) also its part, so students see when the quiz moves on.
 */
internal fun questionTypeLabel(q: com.forensim.app.core.model.Question, all: List<com.forensim.app.core.model.Question>): String? {
    fun order(k: com.forensim.app.core.model.Question) = when { k.isTrueFalse -> 1; k.isFillBlank -> 2; else -> 0 }
    fun name(k: Int) = when (k) { 1 -> "True or false"; 2 -> "Fill in the blank"; else -> "Multiple choice" }
    val kinds = all.map(::order).distinct()
    val mine = order(q)
    if (kinds.size < 2) return if (mine == 0) null else name(mine)
    val grouped = all.map(::order).zipWithNext().all { (a, b) -> a <= b }
    if (!grouped) return name(mine)
    val part = listOf("I", "II", "III")[kinds.sorted().indexOf(mine)]
    return "Part $part · ${name(mine)}"
}
