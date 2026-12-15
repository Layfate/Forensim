package com.forensim.app.feature.student

import com.forensim.app.core.model.QuizWindow
import com.forensim.app.core.model.scheduleLine
import com.forensim.app.core.model.window
import androidx.compose.ui.res.stringResource
import com.forensim.app.R
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.outlined.Fingerprint
import com.forensim.app.core.designsystem.IconButton
import com.forensim.app.core.designsystem.DashboardStats
import com.forensim.app.core.designsystem.FeaturePanel
import com.forensim.app.core.designsystem.PageIntro
import com.forensim.app.core.designsystem.ScreenScaffold
import com.forensim.app.core.designsystem.WorkspaceList
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.outlined.Notifications
import com.forensim.app.core.designsystem.colors
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.border
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material3.Icon
import com.forensim.app.core.designsystem.IconButton
import androidx.compose.material3.MaterialTheme
import com.forensim.app.core.designsystem.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.outlined.AssignmentTurnedIn
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material.icons.outlined._3dRotation
import com.forensim.app.core.designsystem.Avatar
import com.forensim.app.core.designsystem.IconTile
import com.forensim.app.core.designsystem.moduleIcon
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.forensim.app.AppContainer
import com.forensim.app.core.designsystem.Banner
import com.forensim.app.core.designsystem.ForensimCard
import com.forensim.app.core.designsystem.Load
import com.forensim.app.core.designsystem.LoadContent
import com.forensim.app.core.designsystem.OfflineBanner
import com.forensim.app.core.designsystem.PrimaryButton
import com.forensim.app.core.designsystem.ProgressRow
import com.forensim.app.core.designsystem.ScreenScaffold
import com.forensim.app.core.designsystem.SectionHeader
import com.forensim.app.core.designsystem.Spacing
import com.forensim.app.core.designsystem.StatusChip
import com.forensim.app.core.designsystem.Tone
import com.forensim.app.core.designsystem.pct
import com.forensim.app.core.designsystem.outOf
import com.forensim.app.core.model.CourseClass
import com.forensim.app.core.model.LearningModule
import com.forensim.app.core.model.Lesson
import com.forensim.app.core.model.Quiz
import com.forensim.app.core.model.QuizAttempt
import com.forensim.app.core.model.SimulationAttempt
import com.forensim.app.core.model.UserAccount
import com.forensim.app.core.model.closesAt
import com.forensim.app.core.model.formatQuizTime
import com.forensim.app.core.model.opensAt
import com.forensim.app.core.network.ApiException
import com.forensim.app.ui.appViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class StudentDashboard(
    val modules: List<LearningModule>,
    val lessons: List<Lesson>,
    val completed: Set<String>,
    val quizzes: List<Quiz>,
    val attempts: List<QuizAttempt>,
    val simAttempts: List<SimulationAttempt>,
    val classes: List<CourseClass>,
    val notice: String?,
    val fromCache: Boolean,
    val subjects: List<com.forensim.app.core.model.SubjectClass> = emptyList(),
) {
    fun moduleProgress(moduleId: String): Pair<Int, Int> {
        val ls = lessons.filter { it.moduleId == moduleId }
        return ls.count { it.id in completed } to ls.size
    }

    val nextLesson: Lesson?
        get() = modules.sortedBy { it.position }.firstNotNullOfOrNull { m ->
            lessons.filter { it.moduleId == m.id }.sortedBy { it.position }.firstOrNull { it.id !in completed }
        }

    val pendingGraded: List<Quiz>
        get() = quizzes.filter { q ->
            q.isGraded && attempts.none { it.quizId == q.id && it.status == "submitted" } &&
                // A closed quiz can't be started any more; it stays only if an attempt is still open.
                (q.window() != QuizWindow.CLOSED || attempts.any { it.quizId == q.id && it.status == "in_progress" })
        }

    val practiceQuizzes: List<Quiz> get() = quizzes.filter { !it.isGraded }

    /** The graded quiz to do first: one already started, else the nearest deadline, else the next to open. */
    fun upNext(now: java.time.Instant = java.time.Instant.now()): Quiz? {
            val pending = pendingGraded
            pending.filter { q -> attempts.any { it.quizId == q.id && it.status == "in_progress" } }
                .minByOrNull { it.closesAt ?: java.time.Instant.MAX }?.let { return it }
            return pending.filter { it.window(now) == QuizWindow.OPEN }.minByOrNull { it.closesAt ?: java.time.Instant.MAX }
                ?: pending.filter { it.window(now) == QuizWindow.NOT_YET_OPEN }.minByOrNull { it.opensAt ?: java.time.Instant.MAX }
        }

    /** The student's class a quiz belongs to, if known. */
    fun classOf(q: Quiz): com.forensim.app.core.model.SubjectClass? =
        subjects.firstOrNull { !it.pending && q.isInClass(it.classId) } ?: subjects.firstOrNull { !it.pending && it.moduleId == q.moduleId }

    /**
     * Key terms from the student's unlocked lessons (or the built-in set before any are unlocked).
     * With only one or two unlocked terms the built-in set is added, so the term and quiz still
     * change every day instead of repeating the same one.
     */
    private val dailyTerms: List<Pair<String, String>>
        get() {
            val unlocked = lessons.sortedBy { it.id }.flatMap { l -> l.keyTerms.map { it.term to it.definition } }
            return (if (unlocked.size < 3) unlocked + FALLBACK_TERMS else unlocked).distinctBy { it.first.trim().lowercase() }
        }

    /** A key term from the student's unlocked lessons, changing once a day. */
    fun termOfTheDay(today: java.time.LocalDate): Pair<String, String> {
        val terms = dailyTerms
        return terms[Math.floorMod(today.toEpochDay(), terms.size.toLong()).toInt()]
    }

    /**
     * Today's one-shot quiz: a definition and four terms to pick from. It asks about a different
     * term than the term of the day, so swiping over doesn't give the answer away.
     */
    fun dailyQuiz(today: java.time.LocalDate): DailyQuiz = DailyQuiz.build(today.toEpochDay(), dailyTerms, FALLBACK_TERMS.map { it.first })
}

data class DailyQuiz(val day: Long, val definition: String, val answer: String, val options: List<String>) {
    companion object {
        /**
         * The quiz for epoch [day]: the definition of one of [terms], its term, and three other
         * terms (from [terms] and [extra]). The same day always gives the same quiz.
         *
         * Where the answer sits (A-D) is not left to a shuffle: java/kotlin Random seeded with
         * consecutive day numbers gives nearly the same first shuffle every day, which kept the
         * answer on the same letter. Instead every block of four days uses each letter once, in a
         * random order, so the letter changes from day to day and can't be guessed.
         */
        fun build(day: Long, terms: List<Pair<String, String>>, extra: List<String>): DailyQuiz {
            val (answer, definition) = terms[Math.floorMod(day + 1, terms.size.toLong()).toInt()]
            val distractors = (terms.map { it.first } + extra).distinctBy { it.trim().lowercase() }
                .filterNot { it.equals(answer, ignoreCase = true) }
                .shuffled(kotlin.random.Random(mix(day))).take(3)
            val slot = answerSlot(day, distractors.size + 1)
            return DailyQuiz(day, definition, answer, distractors.toMutableList().apply { add(slot, answer) })
        }

        /** Answer position for [day] among [count] options: each position once per block of [count] days. */
        internal fun answerSlot(day: Long, count: Int): Int {
            val block = Math.floorDiv(day, count.toLong())
            val order = (0 until count).shuffled(kotlin.random.Random(mix(block xor 0x5DEECE66DL)))
            return order[Math.floorMod(day, count.toLong()).toInt()]
        }

        /** SplitMix64 finalizer: nearby inputs (day numbers) give unrelated seeds. */
        private fun mix(x: Long): Long {
            var z = x + -0x61c8864680b583ebL
            z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
            z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
            return z xor (z ushr 31)
        }
    }
}

/** Shown before any lesson is unlocked. */
private val FALLBACK_TERMS = listOf(
    "Locard's exchange principle" to "Every contact leaves a trace: a person takes something from a scene and leaves something behind.",
    "Chain of custody" to "The documented, unbroken record of everyone who handled an item of evidence, from collection to court.",
    "Latent print" to "An invisible fingerprint left by sweat and oils that must be developed with powder or chemicals to be seen.",
    "Corpus delicti" to "The body of the crime: proof that a crime actually took place.",
    "Rifling" to "Spiral grooves cut inside a gun barrel that spin the bullet and leave marks on it.",
    "Questioned document" to "Any document whose authorship, genuineness or history is disputed.",
    "Presumptive test" to "A quick screening test that suggests, but does not prove, what a substance is.",
)

class StudentDashboardViewModel(private val c: AppContainer) : ViewModel() {
    var state by mutableStateOf<Load<StudentDashboard>>(Load.Loading); private set
    var joinBusy by mutableStateOf(false); private set
    var joinError by mutableStateOf<String?>(null); private set
    /** Latest notifications (new quizzes, join request results), newest first. */
    var notifications by mutableStateOf<List<com.forensim.app.core.model.AppNotification>>(emptyList()); private set
    val unread: List<com.forensim.app.core.model.AppNotification> get() = notifications.filter { it.unread }

    init {
        load()
        refreshNotifications()
        // A class joined on another tab (Classes, first-run setup) shows under My subjects at once.
        viewModelScope.launch { c.learning.classesChanged.collect { load() } }
        // Live: a professor publishing a quiz adds a notification row; the realtime socket tells us
        // at once, and the dashboard reloads so the quiz is listed too. A slow poll covers a
        // dropped socket.
        viewModelScope.launch {
            launch {
                while (isActive) {
                    runCatching {
                        c.learning.notificationChanges().collect {
                            val before = notifications.firstOrNull()?.id
                            refreshNotificationsNow()
                            if (notifications.firstOrNull()?.id != before) load()
                        }
                    }
                    kotlinx.coroutines.delay(5_000)
                }
            }
            while (isActive) {
                kotlinx.coroutines.delay(60_000)
                refreshNotificationsNow()
                // Pick up a new or removed admin notice without reopening Home.
                val ready = state as? Load.Ready
                if (ready != null) runCatching { c.learning.systemNotice() }.onSuccess { n ->
                    if (n != ready.data.notice) state = Load.Ready(ready.data.copy(notice = n))
                }
            }
        }
    }

    fun refreshNotifications() { viewModelScope.launch { refreshNotificationsNow() } }

    private suspend fun refreshNotificationsNow() {
        runCatching { c.learning.notifications() }.onSuccess { notifications = it }
    }

    /** Marks notifications read at once on screen; the server catches up behind. */
    fun markRead(ids: Collection<Long>? = null) {
        val now = java.time.OffsetDateTime.now().toString()
        notifications = notifications.map { if (it.unread && (ids == null || it.id in ids)) it.copy(readAt = now) else it }
        viewModelScope.launch { runCatching { c.learning.markNotificationsRead(ids) } }
    }

    fun load() {
        viewModelScope.launch {
            // Paint the last saved dashboard immediately, then refresh it from the server.
            if (state !is Load.Ready) state = peek()?.let { Load.Ready(it) } ?: Load.Loading
            state = try {
                coroutineScope {
                    val modules = async { c.learning.modules() }
                    val lessons = async { c.learning.lessons() }
                    val progress = async { c.learning.progress() }
                    // Started together with the core lists instead of one after another.
                    val quizzes = async { runCatching { c.learning.quizzes() }.getOrNull() }
                    val attempts = async { runCatching { c.learning.myAttempts() }.getOrNull() }
                    val simAttempts = async { runCatching { c.simulation.myAttempts() }.getOrNull() }
                    val classes = async { runCatching { c.learning.myClasses() }.getOrNull() }
                    val subjects = async { runCatching { c.learning.mySubjectClasses() }.getOrNull() }
                    val notice = async { c.learning.systemNotice() }
                    val m = modules.await()
                    val online = !m.fromCache
                    Load.Ready(
                        StudentDashboard(
                            modules = m.value,
                            lessons = lessons.await().value,
                            completed = progress.await().value.map { it.lessonId }.toSet(),
                            quizzes = if (online) quizzes.await().orEmpty() else emptyList(),
                            attempts = if (online) attempts.await().orEmpty() else emptyList(),
                            simAttempts = if (online) simAttempts.await().orEmpty() else emptyList(),
                            classes = if (online) classes.await().orEmpty() else emptyList(),
                            notice = if (online) notice.await() else null,
                            fromCache = m.fromCache,
                            subjects = subjects.await()?.value.orEmpty(),
                        ),
                        fromCache = m.fromCache,
                    )
                }
            } catch (e: ApiException) {
                // Keep what is already on screen rather than replacing it with an error page.
                (state as? Load.Ready) ?: Load.Error(e.message)
            }
        }
    }

    private suspend fun peek(): StudentDashboard? {
        val modules = c.learning.peekModules() ?: return null
        return StudentDashboard(
            modules = modules,
            lessons = c.learning.peekLessons().orEmpty(),
            completed = c.learning.peekProgress().orEmpty().map { it.lessonId }.toSet(),
            quizzes = c.learning.peekQuizzes().orEmpty(),
            attempts = c.learning.peekAttempts().orEmpty(),
            simAttempts = c.simulation.peekAttempts().orEmpty(),
            classes = c.learning.peekClasses().orEmpty(),
            notice = null,
            fromCache = false,
            subjects = c.learning.peekSubjectClasses().orEmpty(),
        )
    }

    /** Confirmation after joining from Home ("Request sent…" / "You joined…"); tap to dismiss. */
    var joinMessage by mutableStateOf<String?>(null)

    fun clearJoinError() { joinError = null }

    fun join(code: String, onJoined: () -> Unit = {}) {
        if (joinBusy) return
        joinError = null
        val clean = com.forensim.app.feature.classes.ClassCodes.clean(code)
        com.forensim.app.feature.classes.ClassCodes.problem(clean)?.let { joinError = it; return }
        val subjects = (state as? Load.Ready)?.data?.subjects
        com.forensim.app.feature.classes.ClassCodes.alreadyJoined(clean, subjects)?.let { joinError = it; return }
        joinBusy = true
        viewModelScope.launch {
            try {
                val enrollment = c.learning.joinClass(clean)
                val joined = runCatching { c.learning.mySubjectClasses().value }.getOrNull()?.firstOrNull { it.classId == enrollment.classId }
                joinMessage = com.forensim.app.feature.classes.ClassCodes.joinedMessage(enrollment.status, joined)
                onJoined()  // the dashboard reloads through c.learning.classesChanged
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                joinError = com.forensim.app.feature.classes.ClassCodes.joinError(e, clean)
            } finally {
                joinBusy = false
            }
        }
    }
}

@Composable
fun HomeScreen(
    user: UserAccount,
    openModule: (String) -> Unit,
    openLesson: (String) -> Unit,
    openQuiz: (String) -> Unit,
    openSimulate: () -> Unit,
    openProfile: () -> Unit,
    openTutor: () -> Unit = {},
    openAr: () -> Unit = {},
    openClasses: () -> Unit = {},
) {
    val vm = appViewModel { StudentDashboardViewModel(it) }
    var showNotifications by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    if (showNotifications) NotificationsSheet(vm, onDismiss = { showNotifications = false }, openQuiz = { id ->
        showNotifications = false; openQuiz(id)
    })
    ScreenScaffold(title = "ForenSim", header = {
        val photo by com.forensim.app.ui.LocalAppContainer.current.profile.avatar.collectAsStateWithLifecycle()
        com.forensim.app.core.designsystem.HomeHeader(
            greeting = com.forensim.app.core.designsystem.headerGreeting(user.fullName),
            title = stringResource(R.string.welcome_back),
            profileName = user.fullName.ifBlank { user.email },
            onProfile = openProfile,
            photo = photo,
            actions = { NotificationBell(vm.unread.size) { showNotifications = true } },
        )
    }, floatingActionButton = {
        // AI assistant as a compact floating button, bottom-right just above the navigation bar.
        androidx.compose.material3.FloatingActionButton(
            onClick = openTutor,
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ) {
            Icon(com.forensim.app.core.designsystem.PhIcons.Sparkle, contentDescription = stringResource(R.string.ai_assistant), modifier = Modifier.size(26.dp))
        }
    }) { padding ->
        LoadContent(vm.state, onRetry = vm::load, modifier = Modifier.padding(padding)) { d, fromCache ->
            val totalLessons = d.lessons.size
            val doneLessons = d.lessons.count { it.id in d.completed }
            val graded = d.attempts.filter { it.status == "submitted" && it.score != null }
            val avg = if (graded.isEmpty()) "—" else graded.sumOf { it.score!! }.pct(graded.sumOf { it.maxScore ?: 0.0 })
            val scoredCases = d.simAttempts.filter { it.status == "scored" }
            WorkspaceList(Modifier.padding(padding)) {
                item("welcome") {
                    // The greeting lives in the HomeHeader above. Graded work comes first; progress follows it.
                    OfflineBanner(fromCache, vm::load)
                    // Admin announcement (system_settings.system_notice); hidden when blank.
                    d.notice?.let { Banner(it, Tone.NEUTRAL, com.forensim.app.core.designsystem.PhIcons.Megaphone) }
                }
                vm.joinMessage?.let { m ->
                    item("join-result") {
                        Banner(m, Tone.SUCCESS, modifier = Modifier.clickable(onClickLabel = "Dismiss") { vm.joinMessage = null })
                        Spacer(Modifier.height(Spacing.sm))
                    }
                }
                // Class membership news (approved, declined, removed): shown once on Home until tapped.
                vm.unread.filter { it.kind == "join_result" }.forEach { n ->
                    item("class-news-${n.id}") {
                        ForensimCard(onClick = { vm.markRead(listOf(n.id)) }) {
                            Text(n.title, style = MaterialTheme.typography.titleSmall)
                            Text(n.body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("Tap to dismiss", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp))
                        }
                        Spacer(Modifier.height(Spacing.sm))
                    }
                }
                val unreadQuizzes = vm.unread.filter { it.kind == "quiz" }
                if (unreadQuizzes.isNotEmpty()) item("new-quizzes") {
                    NewQuizzesCard(unreadQuizzes, onOpen = { n -> vm.markRead(listOf(n.id)); n.quizId?.let(openQuiz) },
                        onDismissAll = { vm.markRead() })
                    Spacer(Modifier.height(Spacing.sm))
                }
                if (d.subjects.isEmpty() && !fromCache) item("join") { JoinClassCard(vm, first = true) }
                // The graded quiz to do first (started, or the nearest deadline): class, due date, Start or Resume.
                val upNext = d.upNext()
                upNext?.let { q ->
                    item("up-next") {
                        val started = d.attempts.any { it.quizId == q.id && it.status == "in_progress" }
                        val notYet = q.window() == QuizWindow.NOT_YET_OPEN
                        val due = when {
                            notYet -> stringResource(R.string.opens_date, formatQuizTime(q.opensAt!!))
                            else -> q.closesAt?.let { stringResource(R.string.due_date, formatQuizTime(it)) } ?: stringResource(R.string.no_due_date)
                        }
                        Spacer(Modifier.height(Spacing.sm))
                        FeaturePanel(
                            title = q.title,
                            description = listOfNotNull(d.classOf(q)?.let { com.forensim.app.feature.classes.ClassCodes.label(it) }, due).joinToString("\n"),
                            icon = com.forensim.app.core.designsystem.PhIcons.Exam,
                            category = stringResource(R.string.up_next) + " · " + stringResource(R.string.graded_quiz),
                            actionLabel = stringResource(when { started -> R.string.resume_quiz; notYet -> R.string.view_quiz; else -> R.string.start_quiz }),
                            onClick = { openQuiz(q.id) },
                            compact = true,
                        )
                    }
                }
                val otherGraded = d.pendingGraded.filter { it.id != upNext?.id }
                if (otherGraded.isNotEmpty()) {
                    item("graded-header") { SectionHeader(stringResource(R.string.graded_work)) }
                    items(otherGraded, key = { "graded:${it.id}" }) { q ->
                        val open = d.attempts.any { it.quizId == q.id && it.status == "in_progress" }
                        val notYet = q.window() == QuizWindow.NOT_YET_OPEN
                        ForensimCard(onClick = { openQuiz(q.id) }, modifier = Modifier.padding(bottom = Spacing.xs)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                                com.forensim.app.core.designsystem.NeutralIconTile(com.forensim.app.core.designsystem.PhIcons.Exam, size = 40.dp)
                                Column(Modifier.weight(1f)) {
                                    Text(q.title, style = MaterialTheme.typography.titleMedium)
                                    d.classOf(q)?.let {
                                        Text(com.forensim.app.feature.classes.ClassCodes.label(it), style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    val minutes = q.timeLimitSeconds?.let { stringResource(R.string.min_short, it / 60) + " · " }.orEmpty()
                                    val schedule = q.scheduleLine() ?: stringResource(R.string.quiz_open_now)
                                    Text(minutes + schedule, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                StatusChip(
                                    when { open -> stringResource(R.string.in_progress); notYet -> stringResource(R.string.quiz_upcoming); else -> stringResource(R.string.due) },
                                    when { open -> Tone.ATTENTION; notYet -> Tone.NEUTRAL; else -> Tone.PRIMARY },
                                )
                            }
                        }
                    }
                }
                item("progress") {
                    Spacer(Modifier.height(Spacing.sm))
                    ProgressStrip(
                        lessons = "$doneLessons/$totalLessons",
                        lessonFraction = if (totalLessons == 0) 0f else doneLessons / totalLessons.toFloat(),
                        average = avg,
                        cases = scoredCases.size.toString(),
                    )
                }
                d.nextLesson?.let { lesson ->
                    item("continue") {
                        val module = d.modules.firstOrNull { it.id == lesson.moduleId }
                        FeaturePanel(
                            title = lesson.title,
                            description = listOfNotNull(module?.title, stringResource(R.string.min_read, lesson.readingMinutes)).joinToString(" · "),
                            icon = module?.let { moduleIcon(it.slug) } ?: Icons.Outlined.Fingerprint,
                            category = stringResource(R.string.continue_learning),
                            actionLabel = stringResource(R.string.resume_lesson),
                            onClick = { openLesson(lesson.id) },
                            compact = true,
                        )
                    }
                }
                item("quick") {
                    SectionHeader(stringResource(R.string.home_quick_actions))
                    QuickActions(openSimulate, openAr, openTutor)
                }
                val waiting = d.subjects.filter { it.pending }
                if (waiting.isNotEmpty()) item("waiting") {
                    Spacer(Modifier.height(Spacing.sm))
                    // Each request sent and not yet approved, with its status.
                    ForensimCard {
                        waiting.forEachIndexed { i, s ->
                            if (i > 0) Spacer(Modifier.height(Spacing.sm))
                            androidx.compose.foundation.layout.FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                                itemVerticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(com.forensim.app.feature.classes.ClassCodes.label(s), style = MaterialTheme.typography.titleSmall)
                                StatusChip(stringResource(R.string.pending_approval), Tone.ATTENTION)
                            }
                        }
                        Text(stringResource(R.string.pending_classes_note), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = Spacing.sm))
                    }
                }
                val joined = d.subjects.filterNot { it.pending }
                if (joined.isNotEmpty()) item("subjects") {
                    SectionHeader(stringResource(R.string.my_subjects), trailing = {
                        com.forensim.app.core.designsystem.TextButton(onClick = openClasses) { Text(stringResource(R.string.see_all)) }
                    })
                    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        items(joined, key = { "subject:" + it.classId }) { s ->
                            val (done, total) = d.moduleProgress(s.moduleId)
                            SubjectMiniCard(s, done, total) { openModule(s.moduleId) }
                        }
                    }
                }
                // Already in a class: joining another stays one tap away.
                if (d.subjects.isNotEmpty() && !fromCache) item("join-more") { JoinClassCard(vm, first = false) }
                item("term") {
                    // Re-picked when the date changes (midnight, or reopening the app the next day).
                    val today by rememberToday()
                    TermAndQuizOfTheDay(today, remember(d, today) { d.termOfTheDay(today) }, remember(d, today) { d.dailyQuiz(today) })
                }
                if (d.practiceQuizzes.isNotEmpty()) {
                    item("practice-header") { SectionHeader(stringResource(R.string.practice_quizzes)) }
                    items(d.practiceQuizzes.take(3), key = { "practice:${it.id}" }) { q ->
                        val module = d.modules.firstOrNull { it.id == q.moduleId }
                        ForensimCard(onClick = { openQuiz(q.id) }, modifier = Modifier.padding(bottom = Spacing.xs)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                                com.forensim.app.core.designsystem.AccentIconTile(module?.let { moduleIcon(it.slug) } ?: Icons.Outlined.Fingerprint,
                                    com.forensim.app.core.designsystem.Accent.of(module?.slug ?: q.moduleId), size = 40.dp)
                                Column(Modifier.weight(1f)) {
                                    Text(q.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(listOfNotNull(module?.title, stringResource(R.string.practice_sub)).joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
                if (graded.isNotEmpty() || scoredCases.isNotEmpty()) item("results") {
                    SectionHeader(stringResource(R.string.recent_results))
                    com.forensim.app.core.designsystem.ListGroup {
                        val quizLabel = stringResource(R.string.quiz)
                        val attemptLabel = stringResource(R.string.quiz_attempt, 0).substringBefore("0")
                        val caseLabel = stringResource(R.string.case_3d, "%s")
                        val rows = graded.take(3).map { a ->
                            Triple(d.quizzes.firstOrNull { it.id == a.quizId }?.title ?: quizLabel, attemptLabel + a.attemptNumber, a.score!!.outOf(a.maxScore))
                        } + scoredCases.take(3).map { case ->
                            Triple(case.scenarioId.replace('_', ' ').replaceFirstChar { it.uppercase() }, caseLabel.replace("%s", case.mode), case.score?.pct(case.maxScore) ?: "—")
                        }
                        rows.forEachIndexed { i, (title, sub, value) ->
                            if (i > 0) com.forensim.app.core.designsystem.ListDivider(inset = Spacing.md)
                            com.forensim.app.core.designsystem.ListRow(title, subtitle = sub,
                                trailing = { com.forensim.app.core.designsystem.RowValue(value, MaterialTheme.colorScheme.onSurface) })
                        }
                    }
                }
                // Room to scroll the last card clear of the floating assistant button.
                item("fab-space") { Spacer(Modifier.height(64.dp)) }
            }
        }
    }
}


/**
 * Join a class with its code. [first]: the student has no class yet ("Have a class code?");
 * otherwise "Join another class". The field and button share a row when there is room and stack
 * full width on a narrow screen or with large text.
 */
@Composable
private fun JoinClassCard(vm: StudentDashboardViewModel, first: Boolean) {
    var code by rememberSaveable { mutableStateOf("") }
    Spacer(Modifier.height(Spacing.sm))
    ForensimCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = Spacing.md, vertical = Spacing.sm)) {
        Text(stringResource(if (first) R.string.have_code else R.string.join_another_class), style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(bottom = Spacing.xs))
        val field: @Composable (Modifier) -> Unit = { m ->
            OutlinedTextField(
                value = code, onValueChange = { code = com.forensim.app.feature.classes.ClassCodes.clean(it); vm.clearJoinError() },
                label = { Text(stringResource(R.string.class_code_label)) },
                supportingText = { Text(vm.joinError ?: stringResource(R.string.class_code_help)) },
                singleLine = true,
                isError = vm.joinError != null,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters,
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Ascii, autoCorrectEnabled = false,
                    imeAction = androidx.compose.ui.text.input.ImeAction.Go),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onGo = { vm.join(code) { code = "" } }),
                modifier = m,
            )
        }
        val button: @Composable (Modifier) -> Unit = { m ->
            com.forensim.app.core.designsystem.Button(onClick = { vm.join(code) { code = "" } }, enabled = code.isNotBlank() && !vm.joinBusy,
                modifier = m.heightIn(min = 56.dp)) {
                Text(if (vm.joinBusy) "…" else stringResource(R.string.join))
            }
        }
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (com.forensim.app.core.designsystem.tight(maxWidth)) {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    field(Modifier.fillMaxWidth())
                    button(Modifier.fillMaxWidth())
                }
            } else {
                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    field(Modifier.weight(1f))
                    button(Modifier.padding(top = 8.dp))
                }
            }
        }
    }
}

/** Home shortcuts: the 3D lab, AR evidence and the AI tutor. */
@Composable
internal fun QuickActions(openSimulate: () -> Unit, openAr: () -> Unit, openTutor: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        val lab = com.forensim.app.core.designsystem.Accent.INDIGO.colors()
        val ar = com.forensim.app.core.designsystem.Accent.TEAL.colors()
        val tutor = com.forensim.app.core.designsystem.Accent.VIOLET.colors()
        QuickAction(com.forensim.app.core.designsystem.LineIcons.Flask, stringResource(R.string.home_lab), stringResource(R.string.home_lab_sub), openSimulate, Modifier.weight(1f),
            lab.container, lab.content)
        QuickAction(com.forensim.app.core.designsystem.LineIcons.ArCube, stringResource(R.string.home_ar), stringResource(R.string.home_ar_sub), openAr, Modifier.weight(1f),
            ar.container, ar.content)
        QuickAction(com.forensim.app.core.designsystem.LineIcons.Bot, stringResource(R.string.home_tutor), stringResource(R.string.home_tutor_sub), openTutor, Modifier.weight(1f),
            tutor.container, tutor.content)
    }
}

@Composable
private fun QuickAction(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String, onClick: () -> Unit, modifier: Modifier,
                        container: androidx.compose.ui.graphics.Color, content: androidx.compose.ui.graphics.Color) {
    // Each card takes a soft wash of its accent colour; the icon sits on a surface tile so it pops.
    val cs = MaterialTheme.colorScheme
    val cardColor = androidx.compose.ui.graphics.lerp(cs.surfaceContainer, container, 0.6f)
    val edgeColor = androidx.compose.ui.graphics.lerp(cs.outlineVariant, content, 0.25f)
    ForensimCard(modifier = modifier, onClick = onClick, contentPadding = androidx.compose.foundation.layout.PaddingValues(Spacing.sm + Spacing.xs),
        containerColor = cardColor, borderColor = edgeColor) {
        IconTile(icon, size = 42.dp, container = cs.surface, content = content)
        Spacer(Modifier.height(Spacing.sm + Spacing.xs))
        Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.height(32.dp))
    }
}

/**
 * Swipeable pair: page 1 is the forensic term of the day, page 2 a one-shot quiz of the day
 * (a definition and four terms). The answer is saved per day, so it can only be answered once.
 */
@Composable
private fun TermAndQuizOfTheDay(today: java.time.LocalDate, term: Pair<String, String>, quiz: DailyQuiz) {
    val pager = androidx.compose.foundation.pager.rememberPagerState(pageCount = { 3 })
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // Daily answers and the streak live on the account; load them (cached first, then server),
    // and again when a new day starts.
    val container = com.forensim.app.ui.LocalAppContainer.current
    androidx.compose.runtime.LaunchedEffect(today) { container.daily.refresh() }
    val density = androidx.compose.ui.platform.LocalDensity.current
    // Both pages share the taller page's height so the card doesn't jump while swiping.
    var tallest by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val pageModifier = Modifier.fillMaxWidth()
        .heightIn(min = with(density) { tallest.toDp() })
        .onSizeChanged { if (it.height > tallest) tallest = it.height }

    SectionHeader(
        stringResource(when (pager.currentPage) { 0 -> R.string.term_of_day; 1 -> R.string.quiz_of_day; else -> R.string.evidence_of_day }),
        trailing = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                repeat(3) { i ->
                    val active = pager.currentPage == i
                    val width by androidx.compose.animation.core.animateDpAsState(if (active) 20.dp else 8.dp, label = "dot")
                    Box(Modifier.height(8.dp).width(width).clip(androidx.compose.foundation.shape.CircleShape)
                        .background(if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)
                        .clickable { scope.launch { pager.animateScrollToPage(i) } })
                }
            }
        },
    )
    androidx.compose.foundation.pager.HorizontalPager(
        state = pager, pageSpacing = Spacing.sm, beyondViewportPageCount = 2,
        verticalAlignment = Alignment.Top,
    ) { page ->
        if (page == 0) TermOfTheDayCard(term, pageModifier) { scope.launch { pager.animateScrollToPage(1) } }
        else if (page == 1) QuizOfTheDayCard(quiz, pageModifier)
        else EvidenceOfTheDayCard(today, pageModifier)
    }
}

@Composable
private fun TermOfTheDayCard(term: Pair<String, String>, modifier: Modifier, onNext: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.large
    Box(
        modifier.clip(shape)
            .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(cs.tertiaryContainer, cs.surfaceContainer)))
            .border(1.dp, cs.outlineVariant, shape),
    ) {
        // Faint fingerprint watermark in the corner.
        Icon(Icons.Outlined.Fingerprint, contentDescription = null, tint = cs.onTertiaryContainer.copy(alpha = 0.07f),
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = Spacing.sm, bottom = Spacing.sm).size(120.dp))
        Column(
            Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.lg),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            IconTile(com.forensim.app.core.designsystem.PhIcons.Lightbulb, size = 48.dp, container = cs.surface, content = cs.onTertiaryContainer)
            Spacer(Modifier.height(Spacing.md))
            Text(term.first, style = MaterialTheme.typography.headlineSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center, color = cs.onSurface)
            Spacer(Modifier.height(Spacing.sm))
            Box(Modifier.width(32.dp).height(3.dp).clip(androidx.compose.foundation.shape.CircleShape).background(cs.primary))
            Spacer(Modifier.height(Spacing.sm + Spacing.xs))
            Text(term.second, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(Spacing.md))
            Row(
                Modifier.clip(androidx.compose.foundation.shape.CircleShape).clickable(onClick = onNext)
                    .background(cs.surface.copy(alpha = 0.7f)).padding(horizontal = Spacing.md, vertical = Spacing.sm),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(stringResource(R.string.swipe_for_quiz), style = MaterialTheme.typography.labelLarge, color = cs.primary)
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null, tint = cs.primary, modifier = Modifier.size(16.dp))
            }
        }
    }
}

private const val DAILY_QUIZ_PREFS = "daily_quiz"

@Composable
private fun QuizOfTheDayCard(quiz: DailyQuiz, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val fx = com.forensim.app.core.designsystem.ForensimTheme.colors
    // Today's answer and the streak come from the student's account (DailyRepository).
    val daily = com.forensim.app.ui.LocalAppContainer.current.daily
    val entries by daily.entries.collectAsStateWithLifecycle()
    val today = java.time.LocalDate.ofEpochDay(quiz.day)
    val todayEntry = entries[today.toString()]
    val choice = todayEntry?.quizChoice
    val answered = choice != null
    val streak = com.forensim.app.core.data.DailyRepository.streak(entries, today)
    val best = com.forensim.app.core.data.DailyRepository.best(entries)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val shape = MaterialTheme.shapes.large
    Column(
        modifier.clip(shape)
            .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(cs.primaryContainer, cs.surfaceContainer)))
            .border(1.dp, cs.outlineVariant, shape)
            .padding(Spacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        StreakBadge(streak, best, answeredToday = answered, correctToday = todayEntry?.quizCorrect ?: (choice == quiz.answer))
        Spacer(Modifier.height(Spacing.md))
        Text(stringResource(R.string.quiz_of_day_question), style = MaterialTheme.typography.titleMedium,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(Modifier.height(Spacing.sm))
        Text("“" + quiz.definition + "”", style = MaterialTheme.typography.bodyMedium,
            fontStyle = androidx.compose.ui.text.font.FontStyle.Italic, color = cs.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(cs.surface.copy(alpha = 0.7f))
                .padding(horizontal = Spacing.md, vertical = Spacing.sm + Spacing.xs))
        Spacer(Modifier.height(Spacing.md))
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            quiz.options.forEachIndexed { i, option ->
                val isAnswer = option == quiz.answer
                val isChoice = option == choice
                val (bg, edge) = when {
                    answered && isAnswer -> fx.successContainer to fx.success
                    answered && isChoice -> cs.errorContainer to cs.error
                    else -> cs.surface to cs.outlineVariant
                }
                val optionShape = MaterialTheme.shapes.medium
                Row(
                    Modifier.fillMaxWidth().heightIn(min = Spacing.touchTarget)
                        .alpha(if (answered && !isAnswer && !isChoice) 0.5f else 1f)
                        .clip(optionShape).background(bg).border(1.dp, edge, optionShape)
                        .clickable(enabled = !answered) {
                            scope.launch { daily.answerQuiz(today, option, option == quiz.answer) }
                        }
                        .padding(horizontal = Spacing.sm + Spacing.xs, vertical = Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm + Spacing.xs),
                ) {
                    Box(Modifier.size(28.dp).clip(androidx.compose.foundation.shape.CircleShape)
                        .background(if (answered && (isAnswer || isChoice)) edge else cs.surfaceContainerHighest),
                        contentAlignment = Alignment.Center) {
                        when {
                            answered && isAnswer -> Icon(Icons.Outlined.Check, null, tint = cs.surface, modifier = Modifier.size(16.dp))
                            answered && isChoice -> Icon(Icons.Outlined.Close, null, tint = cs.surface, modifier = Modifier.size(16.dp))
                            else -> Text(('A' + i).toString(), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                        }
                    }
                    Text(option, style = MaterialTheme.typography.bodyLarge, color = cs.onSurface, modifier = Modifier.weight(1f))
                }
            }
        }
        Spacer(Modifier.height(Spacing.sm + Spacing.xs))
        val correct = choice == quiz.answer
        Text(
            when {
                !answered -> stringResource(R.string.quiz_of_day_one_try)
                correct -> stringResource(R.string.quiz_of_day_correct)
                else -> stringResource(R.string.quiz_of_day_wrong, quiz.answer)
            },
            style = if (answered) MaterialTheme.typography.titleSmall else MaterialTheme.typography.labelMedium,
            color = when { !answered -> cs.onSurfaceVariant; correct -> fx.success; else -> cs.error },
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

@Composable
private fun SubjectMiniCard(s: com.forensim.app.core.model.SubjectClass, done: Int, total: Int, onClick: () -> Unit) {
    // Same look as the class cards: the class's banner (its colour or cover photo), then progress.
    val color = com.forensim.app.feature.classes.ClassColor.from(s.color)
    val banner = com.forensim.app.feature.classes.bannerColors(color)
    val cs = MaterialTheme.colorScheme
    val dark = cs.surface.luminance() < 0.5f
    ForensimCard(modifier = Modifier.width(240.dp), onClick = onClick, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
        com.forensim.app.feature.classes.ClassBanner(color, patternKey = s.joinCode ?: s.slug, coverPath = s.coverPath, height = 104.dp) {
            com.forensim.app.feature.classes.BannerTag(stringResource(R.string.subject_n, s.position),
                Modifier.align(Alignment.TopStart).padding(10.dp))
            Icon(moduleIcon(s.slug), contentDescription = null, tint = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.22f),
                modifier = Modifier.align(Alignment.TopEnd).padding(10.dp).size(28.dp))
            Text(s.title, style = MaterialTheme.typography.titleSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                color = androidx.compose.ui.graphics.Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = Spacing.md, end = Spacing.md, bottom = 10.dp))
        }
        androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().padding(Spacing.md)) {
            // Same row in both cases (label, detail, bar), so a subject with no lessons yet is exactly
            // as tall as the others: an empty bar and "None unlocked yet" instead of a shorter line.
            ProgressRow(
                stringResource(R.string.lessons),
                if (total == 0) 0f else done / total.toFloat(),
                if (total == 0) stringResource(R.string.none_unlocked_yet) else stringResource(R.string.done_of, done, total),
                detailColor = cs.onSurfaceVariant, barColor = if (dark) banner.light else banner.deep, trackColor = cs.surfaceContainerHighest,
            )
        }
    }
}

/** Three headline numbers on one card: lessons (with a ring), quiz average, cases scored. */
@Composable
private fun ProgressStrip(lessons: String, lessonFraction: Float, average: String, cases: String) {
    val cs = MaterialTheme.colorScheme
    ForensimCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = Spacing.md, vertical = 14.dp)) {
        Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1.2f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    com.forensim.app.core.designsystem.ScoreRing(lessonFraction, cs.primary, 40.dp, stroke = 5.dp)
                    Icon(Icons.Outlined.Fingerprint, contentDescription = null, tint = cs.onSurfaceVariant, modifier = Modifier.size(18.dp))
                }
                StripValue(lessons, stringResource(R.string.lessons))
            }
            androidx.compose.material3.VerticalDivider(Modifier.fillMaxHeight().padding(vertical = 4.dp), color = cs.outlineVariant)
            StripValue(average, stringResource(R.string.quiz_average), Modifier.weight(1f).padding(start = Spacing.md))
            androidx.compose.material3.VerticalDivider(Modifier.fillMaxHeight().padding(vertical = 4.dp), color = cs.outlineVariant)
            StripValue(cases, stringResource(R.string.cases), Modifier.weight(1f).padding(start = Spacing.md))
        }
    }
}

@Composable
private fun StripValue(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(value, style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = com.forensim.app.core.designsystem.TabularNumbers), maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
    }
}


// ----------------------------------------------------------------------------- notifications

/** Bell in the home header, with the number of unread notifications. */
@Composable
internal fun NotificationBell(unread: Int, onClick: () -> Unit) {
    com.forensim.app.core.designsystem.IconButton(onClick = onClick,
        modifier = Modifier.semantics { contentDescription = if (unread > 0) "Notifications, $unread new" else "Notifications" }) {
        androidx.compose.material3.BadgedBox(badge = {
            if (unread > 0) androidx.compose.material3.Badge(containerColor = com.forensim.app.core.designsystem.Accent.ROSE.colors().content,
                contentColor = MaterialTheme.colorScheme.surface) { Text(if (unread > 9) "9+" else "$unread") }
        }) {
            Icon(if (unread > 0) com.forensim.app.core.designsystem.PhIcons.BellRinging else com.forensim.app.core.designsystem.PhIcons.Bell,
                contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
        }
    }
}

/** Shown at the top of Home while there are unread "new quiz" notifications. */
@Composable
private fun NewQuizzesCard(
    unread: List<com.forensim.app.core.model.AppNotification>,
    onOpen: (com.forensim.app.core.model.AppNotification) -> Unit,
    onDismissAll: () -> Unit,
) {
    val accent = com.forensim.app.core.designsystem.Accent.EMERALD
    val c = accent.colors()
    com.forensim.app.core.designsystem.AccentCard(accent, contentPadding = androidx.compose.foundation.layout.PaddingValues(Spacing.md)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            com.forensim.app.core.designsystem.AccentIconTile(com.forensim.app.core.designsystem.SolarIcons.BellBing, accent, size = 40.dp)
            Spacer(Modifier.width(Spacing.sm))
            Column(Modifier.weight(1f)) {
                Text(if (unread.size == 1) "New quiz from your professor" else "${unread.size} new quizzes",
                    style = MaterialTheme.typography.titleMedium)
                Text("Tap one to open it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            com.forensim.app.core.designsystem.TextButton(onClick = onDismissAll) { Text("Dismiss") }
        }
        unread.take(3).forEach { n ->
            Spacer(Modifier.height(Spacing.xs))
            androidx.compose.material3.Surface(onClick = { onOpen(n) }, shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainer, border = androidx.compose.foundation.BorderStroke(1.dp, c.border),
                modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = Spacing.sm, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.foundation.layout.Box(Modifier.size(8.dp).clip(androidx.compose.foundation.shape.CircleShape).background(c.content))
                    Spacer(Modifier.width(Spacing.sm))
                    Column(Modifier.weight(1f)) {
                        Text(n.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(n.body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null, tint = c.content, modifier = Modifier.size(18.dp))
                }
            }
        }
        if (unread.size > 3) {
            Spacer(Modifier.height(Spacing.xs))
            Text("+${unread.size - 3} more in notifications", style = MaterialTheme.typography.labelMedium, color = c.content)
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun NotificationsSheet(vm: StudentDashboardViewModel, onDismiss: () -> Unit, openQuiz: (String) -> Unit) {
    androidx.compose.runtime.LaunchedEffect(Unit) { vm.refreshNotifications() }
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.md).padding(bottom = Spacing.lg)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Notifications", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                if (vm.unread.isNotEmpty()) com.forensim.app.core.designsystem.TextButton(onClick = { vm.markRead() }) { Text("Mark all read") }
            }
            Spacer(Modifier.height(Spacing.sm))
            if (vm.notifications.isEmpty()) {
                Text("Nothing yet. You'll be told here the moment your professor posts a quiz.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = Spacing.lg))
            }
            androidx.compose.foundation.lazy.LazyColumn(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                items(vm.notifications, key = { it.id }) { n ->
                    NotificationRow(n) { vm.markRead(listOf(n.id)); n.quizId?.let(openQuiz) }
                }
            }
        }
    }
}

@Composable
internal fun NotificationRow(n: com.forensim.app.core.model.AppNotification, onClick: () -> Unit) {
    // Unread stands out in green; read ones fall back to a quiet blue tile on a plain card.
    val accent = if (n.unread) com.forensim.app.core.designsystem.Accent.EMERALD else com.forensim.app.core.designsystem.Accent.SKY
    ForensimCard(onClick = onClick,
        containerColor = if (n.unread) accent.colors().card else MaterialTheme.colorScheme.surfaceContainer,
        borderColor = if (n.unread) accent.colors().border else MaterialTheme.colorScheme.outlineVariant) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            com.forensim.app.core.designsystem.AccentIconTile(
                notificationIcon(n), accent, size = 40.dp)
            Column(Modifier.weight(1f)) {
                Text(n.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(n.body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(timeAgo(n.createdAt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (n.unread) androidx.compose.foundation.layout.Box(Modifier.size(8.dp)
                .clip(androidx.compose.foundation.shape.CircleShape).background(accent.colors().content))
        }
    }
}

/** Quiz: a checked clipboard. Class news: a ticked person when approved, the class group otherwise. */
private fun notificationIcon(n: com.forensim.app.core.model.AppNotification): androidx.compose.ui.graphics.vector.ImageVector {
    val icons = com.forensim.app.core.designsystem.SolarIcons
    return when {
        n.kind != "join_result" -> icons.ClipboardCheck
        n.title.startsWith("You're in") -> icons.UserCheck // title set by the server on approval
        else -> icons.UsersGroup
    }
}

internal fun timeAgo(iso: String): String = runCatching {
    val then = java.time.OffsetDateTime.parse(iso).toInstant()
    val mins = java.time.Duration.between(then, java.time.Instant.now()).toMinutes()
    when {
        mins < 1 -> "Just now"
        mins < 60 -> "$mins min ago"
        mins < 24 * 60 -> "${mins / 60} h ago"
        mins < 7 * 24 * 60 -> "${mins / (24 * 60)} d ago"
        else -> then.atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy"))
    }
}.getOrDefault("")
