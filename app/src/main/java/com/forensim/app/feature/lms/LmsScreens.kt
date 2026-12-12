package com.forensim.app.feature.lms

import com.forensim.app.core.model.scheduleLine
import androidx.compose.ui.res.stringResource
import com.forensim.app.R
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.foundation.layout.heightIn
import com.forensim.app.core.designsystem.FeaturePanel
import com.forensim.app.core.designsystem.PageIntro
import com.forensim.app.core.designsystem.WorkspaceList
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.QuestionAnswer
import androidx.compose.material.icons.outlined.RateReview
import androidx.compose.material.icons.outlined.School
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.forensim.app.core.designsystem.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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
import com.forensim.app.core.designsystem.ReadableColumn
import com.forensim.app.core.designsystem.ScreenScaffold
import com.forensim.app.core.designsystem.SectionHeader
import com.forensim.app.core.designsystem.Spacing
import com.forensim.app.core.designsystem.StatusChip
import com.forensim.app.core.designsystem.Tone
import com.forensim.app.core.designsystem.pct
import com.forensim.app.core.designsystem.outOf
import com.forensim.app.core.model.LearningModule
import com.forensim.app.core.model.Lesson
import com.forensim.app.core.model.Quiz
import com.forensim.app.core.model.QuizAttempt
import com.forensim.app.core.network.ApiException
import com.forensim.app.ui.appViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

data class Catalog(
    val modules: List<LearningModule>,
    val lessons: List<Lesson>,
    val completed: Set<String>,
    val quizzes: List<Quiz>,
    val attempts: List<QuizAttempt>,
    val classes: List<com.forensim.app.core.model.CourseClass> = emptyList(),
    /** Joined subject classes with unlocked lesson counts (public.my_subject_classes). */
    val subjects: List<com.forensim.app.core.model.SubjectClass> = emptyList(),
)

class CatalogViewModel(private val c: AppContainer) : ViewModel() {
    var state by mutableStateOf<Load<Catalog>>(Load.Loading); private set
    var marking by mutableStateOf(false); private set
    var message by mutableStateOf<String?>(null)
    /** True when [message] reports a failure (shown as a warning, not a success). */
    var messageIsError by mutableStateOf(false); private set
    /** Lessons marked complete in this session; kept ticked even if a reload is slow or stale. */
    private var markedHere = emptySet<String>()

    init {
        load()
        // A class joined on another tab (Home, first-run setup) appears here at once.
        viewModelScope.launch { c.learning.classesChanged.collect { load() } }
        // A lesson marked complete on another screen (e.g. the lesson page) ticks here at once.
        viewModelScope.launch {
            c.learning.completedLessons.collect { done ->
                if (done.isEmpty()) return@collect
                markedHere = markedHere + done
                (state as? Load.Ready)?.let { if (!it.data.completed.containsAll(done)) setCompleted(it.data.completed + done) }
            }
        }
    }

    fun load() {
        viewModelScope.launch {
            if (state !is Load.Ready) state = peek()?.let { Load.Ready(it) } ?: Load.Loading
            state = try {
                coroutineScope {
                    val m = async { c.learning.modules() }
                    val l = async { c.learning.lessons() }
                    val p = async { c.learning.progress() }
                    val q = async { runCatching { c.learning.quizzes() }.getOrNull() }
                    val a = async { runCatching { c.learning.myAttempts() }.getOrNull() }
                    val cl = async { runCatching { c.learning.myClasses() }.getOrNull() }
                    val sc = async { runCatching { c.learning.mySubjectClasses() }.getOrNull() }
                    val modules = m.await()
                    val online = !modules.fromCache
                    Load.Ready(
                        Catalog(
                            modules.value.sortedBy { it.position },
                            l.await().value,
                            p.await().value.map { it.lessonId }.toSet() + markedHere,
                            if (online) q.await().orEmpty() else emptyList(),
                            if (online) a.await().orEmpty() else emptyList(),
                            if (online) cl.await().orEmpty() else emptyList(),
                            sc.await()?.value.orEmpty(),
                        ),
                        modules.fromCache,
                    )
                }
            } catch (e: ApiException) {
                (state as? Load.Ready) ?: Load.Error(e.message)
            }
        }
    }

    private suspend fun peek(): Catalog? {
        val modules = c.learning.peekModules() ?: return null
        return Catalog(
            modules.sortedBy { it.position },
            c.learning.peekLessons().orEmpty(),
            c.learning.peekProgress().orEmpty().map { it.lessonId }.toSet(),
            c.learning.peekQuizzes().orEmpty(),
            c.learning.peekAttempts().orEmpty(),
            c.learning.peekClasses().orEmpty(),
            c.learning.peekSubjectClasses().orEmpty(),
        )
    }

    var joinBusy by mutableStateOf(false); private set
    var joinError by mutableStateOf<String?>(null); private set

    fun clearJoinError() { joinError = null }

    /** A neutral heads-up (e.g. a class still waiting for approval), shown as a warning banner. */
    fun showNotice(text: String) { message = text; messageIsError = true }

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
                messageIsError = false
                message = com.forensim.app.feature.classes.ClassCodes.joinedMessage(enrollment.status, joined)
                onJoined()  // the list reloads through c.learning.classesChanged
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                joinError = com.forensim.app.feature.classes.ClassCodes.joinError(e, clean)
            } finally {
                joinBusy = false
            }
        }
    }

    /**
     * Ticks the lesson at once (the button turns to "Completed" on tap), then saves it. If saving
     * fails the tick is taken back and the reason is shown. No full reload is needed afterwards.
     */
    fun markComplete(lessonId: String, onSaved: () -> Unit = {}) {
        val ready = state as? Load.Ready ?: return
        if (marking || lessonId in ready.data.completed) return
        marking = true
        message = null
        messageIsError = false
        markedHere = markedHere + lessonId
        setCompleted(ready.data.completed + lessonId)
        viewModelScope.launch {
            try {
                c.learning.markLessonComplete(lessonId)
                // Going back right away: the tick on the lesson list is the confirmation, and a
                // leftover "marked complete" banner would linger on the other screens.
                message = null
                onSaved()
            } catch (e: ApiException) {
                markedHere = markedHere - lessonId
                (state as? Load.Ready)?.let { setCompleted(it.data.completed - lessonId) }
                message = if (e.isNetwork) "You're offline, so this lesson couldn't be marked complete. Try again when you're connected." else e.message
                messageIsError = true
            } finally {
                marking = false
            }
        }
    }

    private fun setCompleted(completed: Set<String>) {
        val ready = state as? Load.Ready ?: return
        state = ready.copy(data = ready.data.copy(completed = completed))
    }
}

@Composable
fun ModulesScreen(openModule: (String) -> Unit) {
    val vm = appViewModel(key = "catalog") { CatalogViewModel(it) }
    ScreenScaffold(title = stringResource(R.string.title_classes)) { padding ->
        LoadContent(vm.state, vm::load, Modifier.padding(padding)) { cat, fromCache ->
            WorkspaceList(Modifier.padding(padding)) {
                item("offline") { OfflineBanner(fromCache, vm::load) }
                if (!fromCache) item("join") { JoinSubjectClassCard(vm, compact = cat.subjects.isNotEmpty()) }
                vm.message?.let { m -> item("message") { Spacer(Modifier.height(Spacing.sm)); Banner(m, if (vm.messageIsError) Tone.ATTENTION else Tone.SUCCESS) } }
                if (cat.subjects.isEmpty()) {
                    if (!fromCache) item("empty") {
                        Spacer(Modifier.height(Spacing.sm))
                        Banner("You have no subjects yet. Ask your professor for a class code and enter it above.", Tone.NEUTRAL)
                    }
                } else {
                    item("subjects-header") { SectionHeader("My subjects (${cat.subjects.size})") }
                    items(cat.subjects, key = { it.classId }) { s ->
                        val visible = cat.lessons.filter { it.moduleId == s.moduleId }
                        val done = visible.count { it.id in cat.completed }
                        com.forensim.app.feature.classes.SubjectClassCard(
                            slug = s.slug,
                            subjectNumber = s.position,
                            title = s.title,
                            subtitle = listOfNotNull(s.professorName, s.name.substringAfter(" · ", "").ifBlank { null }, s.term).joinToString(" · "),
                            stats = if (s.pending) emptyList()
                                    else listOf("${s.unlockedLessons}/${s.totalLessons} lessons unlocked", "${s.quizCount} quiz${if (s.quizCount == 1) "" else "zes"}"),
                            status = if (s.pending) stringResource(R.string.pending_approval) to Tone.ATTENTION else null,
                            progress = if (s.pending) null else (if (visible.isEmpty()) 0f else done / visible.size.toFloat()) to "$done/${visible.size} done",
                            onClick = { if (s.pending) vm.showNotice("Your professor hasn't approved your request to join ${s.title.ifBlank { s.name }} yet. You'll get a notification when they do.") else openModule(s.moduleId) },
                            // The professor's class color and cover photo.
                            color = com.forensim.app.feature.classes.ClassColor.from(s.color),
                            coverPath = s.coverPath,
                            code = s.joinCode, shareCode = false,
                        )
                        Spacer(Modifier.height(Spacing.sm))
                    }
                }
            }
        }
    }
}

@Composable
private fun JoinSubjectClassCard(vm: CatalogViewModel, compact: Boolean) {
    var code by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var expanded by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(!compact) }
    // No card padding: the header is a full-width tap strip, so its pressed highlight runs edge to
    // edge and is clipped by the card's own rounded corners instead of floating inside them.
    ForensimCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
                .then(if (compact) Modifier.clickable(
                    onClickLabel = if (expanded) "Hide" else "Show",
                    role = androidx.compose.ui.semantics.Role.Button,
                ) { expanded = !expanded } else Modifier)
                .padding(Spacing.md),
        ) {
            com.forensim.app.core.designsystem.IconTile(Icons.Outlined.School, size = 40.dp)
            Spacer(Modifier.width(Spacing.md))
            Column(Modifier.weight(1f)) {
                Text("Join a class", style = MaterialTheme.typography.titleMedium)
                Text("Enter the code your professor gave you", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (compact) Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
        }
        if (expanded) Column(Modifier.padding(start = Spacing.md, end = Spacing.md, bottom = Spacing.md)) {
            com.forensim.app.core.designsystem.OutlinedTextField(
                value = code, onValueChange = { code = com.forensim.app.feature.classes.ClassCodes.clean(it); vm.clearJoinError() },
                label = { Text(stringResource(R.string.class_code_label)) }, singleLine = true,
                placeholder = { Text("e.g. K7QM2X") },
                isError = vm.joinError != null,
                supportingText = vm.joinError?.let { { Text(it) } },
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Characters,
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Ascii,
                    autoCorrectEnabled = false,
                    imeAction = androidx.compose.ui.text.input.ImeAction.Go,
                ),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onGo = { vm.join(code) { code = "" } }),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(Spacing.sm))
            PrimaryButton("Join class", onClick = { vm.join(code) { code = "" } }, enabled = code.isNotBlank() && !vm.joinBusy, loading = vm.joinBusy,
                modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
fun ModuleDetailScreen(
    moduleId: String,
    onBack: () -> Unit,
    openLesson: (String) -> Unit,
    openQuiz: (String) -> Unit,
    openTutor: (String) -> Unit,
    openChat: (classId: String, title: String) -> Unit = { _, _ -> },
) {
    val vm = appViewModel(key = "catalog") { CatalogViewModel(it) }
    val module = (vm.state as? Load.Ready)?.data?.modules?.firstOrNull { it.id == moduleId }
    var showQuizzes by androidx.compose.runtime.saveable.rememberSaveable(moduleId) { mutableStateOf(false) }
    // Inside Quizzes: Graded or Practice. Null until the student picks, so it can default sensibly.
    var gradedPick by androidx.compose.runtime.saveable.rememberSaveable(moduleId) { mutableStateOf<Boolean?>(null) }
    ScreenScaffold(title = module?.let { "Module ${it.position}" } ?: "Module", onBack = onBack) { padding ->
        LoadContent(vm.state, vm::load, Modifier.padding(padding)) { cat, fromCache ->
            val m = cat.modules.firstOrNull { it.id == moduleId }
            if (m == null) {
                Banner("This module is not available.", Tone.ATTENTION, modifier = Modifier.padding(padding).padding(Spacing.md))
                return@LoadContent
            }
            WorkspaceList(Modifier.padding(padding)) {
                item {
                    ReadableColumn {
                        OfflineBanner(fromCache, vm::load)
                        FeaturePanel(m.title, m.summary, com.forensim.app.core.designsystem.moduleIcon(m.slug),
                            category = "Module ${m.position}")

                        // Professor-made quizzes show in the subject of the class they were given to (one quiz
                        // can be shared by several classes); built-in quizzes stay with their own subject.
                        val subjectClassIds = cat.subjects.filter { it.moduleId == m.id && it.status == "active" }.map { it.classId }.toSet()
                        val quizzes = cat.quizzes.filter { q -> q.belongsTo(m.id, subjectClassIds) }
                        Spacer(Modifier.height(Spacing.md))
                        // Chats needs an approved place in the subject's class.
                        val myClass = cat.subjects.firstOrNull { it.moduleId == m.id && it.status == "active" }
                        // Load the chat in the background so it opens instantly.
                        val chatRepo = com.forensim.app.ui.LocalAppContainer.current.chat
                        androidx.compose.runtime.LaunchedEffect(myClass?.classId) { myClass?.classId?.let { chatRepo.prefetch(it) } }
                        com.forensim.app.core.designsystem.ClassSectionTabs(
                            section = if (showQuizzes) com.forensim.app.core.designsystem.ClassSection.QUIZZES else com.forensim.app.core.designsystem.ClassSection.LESSONS,
                            lessons = cat.lessons.count { it.moduleId == m.id }, quizzes = quizzes.size,
                            onSelect = { showQuizzes = it == com.forensim.app.core.designsystem.ClassSection.QUIZZES },
                            onOpenChat = myClass?.let { k -> { openChat(k.classId, m.title) } },
                        )
                        Spacer(Modifier.height(Spacing.md))
                        if (!showQuizzes) {
                        val sub = cat.subjects.firstOrNull { it.moduleId == m.id }
                        val visibleCount = cat.lessons.count { it.moduleId == m.id }
                        if (visibleCount == 0) {
                            Banner("Your professor has not unlocked any lessons yet. They will appear here once unlocked.", Tone.NEUTRAL, Icons.Outlined.Lock)
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            cat.lessons.filter { it.moduleId == m.id }.sortedBy { it.position }.forEach { l ->
                                val done = l.id in cat.completed
                                com.forensim.app.core.designsystem.ListItemCard(
                                    title = l.title,
                                    details = listOfNotNull(if (l.isPdf) "PDF" else null, "${l.readingMinutes} min read",
                                        if (done) "Completed" else null).joinToString(" · "),
                                    onClick = { openLesson(l.id) },
                                    leading = {
                                        Icon(if (done) Icons.Outlined.CheckCircle else Icons.Outlined.Circle, contentDescription = if (done) "Completed" else "Not completed",
                                            tint = if (done) com.forensim.app.core.designsystem.ForensimTheme.colors.success else MaterialTheme.colorScheme.onSurfaceVariant)
                                    },
                                    trailing = {
                                        Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                                    },
                                )
                            }
                        }

                        // Certificate once every lesson is unlocked and done and every graded quiz is
                        // submitted. Needs fresh data: offline, quizzes and attempts aren't loaded.
                        val authState by com.forensim.app.ui.LocalAppContainer.current.auth.state.collectAsState()
                        val gradedQuizzes = quizzes.filter { it.isGraded }
                        val gradedLatest = gradedQuizzes.mapNotNull { q ->
                            cat.attempts.filter { it.quizId == q.id && it.status == "submitted" }.maxByOrNull { it.submittedAt.orEmpty() }
                        }
                        val subjectLessons = cat.lessons.filter { it.moduleId == m.id }
                        if (!fromCache && myClass != null && myClass.totalLessons > 0 && visibleCount >= myClass.totalLessons &&
                            subjectLessons.all { it.id in cat.completed } && gradedLatest.size == gradedQuizzes.size) {
                            val scored = gradedLatest.filter { it.score != null && (it.maxScore ?: 0.0) > 0 }
                            val average = if (scored.isEmpty()) null
                                else "${(scored.sumOf { it.score!! } / scored.sumOf { it.maxScore!! } * 100).toInt()}%"
                            Spacer(Modifier.height(Spacing.md))
                            CertificateCard(CertificateInfo(
                                student = (authState as? com.forensim.app.core.data.AuthState.SignedIn)?.user?.fullName.orEmpty().ifBlank { "Student" },
                                subject = m.title, moduleNumber = m.position,
                                className = myClass.name.substringAfter(" · ", myClass.name),
                                professor = myClass.professorName,
                                lessons = subjectLessons.size, gradedQuizzes = gradedQuizzes.size, quizAverage = average,
                            ))
                        }

                        val locked = (sub?.totalLessons ?: 0) - visibleCount
                        if (visibleCount > 0 && locked > 0) {
                            Spacer(Modifier.height(Spacing.sm))
                            ForensimCard {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Outlined.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Spacer(Modifier.width(Spacing.md))
                                    Text("$locked more lesson${if (locked == 1) " is" else "s are"} locked by your professor.",
                                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }

                        } else {
                        if (quizzes.isEmpty()) {
                            // Plain centred text, no card, in the empty space under the tabs.
                            Box(Modifier.fillMaxWidth().padding(vertical = 96.dp), contentAlignment = Alignment.Center) {
                                Text("No quiz yet.", style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                            }
                        } else {
                            // Graded | Practice switch. Starts on Graded (they count) unless the class only has practice.
                            val (gradedQuizzes, practiceQuizzes) = quizzes.partition { it.isGraded }
                            val graded = gradedPick ?: gradedQuizzes.isNotEmpty()
                            // Newest first, so a quiz the professor just posted is at the top.
                            val group = (if (graded) gradedQuizzes else practiceQuizzes).sortedByDescending { it.createdAt.orEmpty() }
                            com.forensim.app.core.designsystem.QuizKindTabs(
                                graded = graded, gradedCount = gradedQuizzes.size, practiceCount = practiceQuizzes.size,
                                onSelect = { gradedPick = it }, modifier = Modifier.padding(top = Spacing.md, bottom = Spacing.sm),
                            )
                            if (group.isEmpty()) {
                                Box(Modifier.fillMaxWidth().padding(vertical = 64.dp), contentAlignment = Alignment.Center) {
                                    Text(if (graded) "No graded quizzes yet." else "No practice quizzes yet.", style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                                }
                            }
                            run {
                            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                                group.forEach { q ->
                                    val mine = cat.attempts.filter { it.quizId == q.id }
                                    val taken = mine.filter { it.status == "submitted" && it.score != null }.maxByOrNull { it.score!! }
                                    val inProgress = mine.any { it.status == "in_progress" }
                                    com.forensim.app.core.designsystem.ListItemCard(
                                        title = q.title,
                                        details = if (q.isGraded) when {
                                            taken != null -> "Taken · score ${taken.score!!.outOf(taken.maxScore)}"
                                            inProgress -> "In progress"
                                            else -> q.scheduleLine() ?: "Open now"
                                        } else listOfNotNull("Instant feedback", q.scheduleLine()).joinToString(" · "),
                                        onClick = { openQuiz(q.id) },
                                        leading = { com.forensim.app.core.designsystem.NeutralIconTile(
                                            if (q.isGraded) com.forensim.app.core.designsystem.PhIcons.Exam else com.forensim.app.core.designsystem.PhIcons.ClipboardText) },
                                        tags = {
                                            com.forensim.app.core.designsystem.NeutralChip(if (q.isGraded) "Graded" else "Practice")
                                            q.timeLimitSeconds?.let { com.forensim.app.core.designsystem.NeutralChip("${it / 60} min") }
                                            if (taken != null) com.forensim.app.core.designsystem.NeutralChip("Done")
                                            else if (inProgress) com.forensim.app.core.designsystem.NeutralChip("In progress")
                                        },
                                        trailing = { Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp)) },
                                    )
                                }
                            }
                            }
                        }

                        }

                        Spacer(Modifier.height(Spacing.md))
                        OutlinedButton(onClick = { openTutor(m.title) }, modifier = Modifier.fillMaxWidth().heightIn(min = Spacing.touchTarget)) {
                            Icon(Icons.Outlined.QuestionAnswer, contentDescription = null)
                            Spacer(Modifier.width(Spacing.sm))
                            Text("Ask the tutor about this module")
                        }
                        Spacer(Modifier.height(Spacing.xl))
                    }
                }
            }
        }
    }
}

@Composable
fun LessonScreen(lessonId: String, onBack: () -> Unit, openTutor: (String) -> Unit) {
    val vm = appViewModel(key = "catalog") { CatalogViewModel(it) }
    // After "Mark complete" saves, return to the lesson list, but only if the student is still on
    // this lesson (pressing Back during the save must not pop a second screen).
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val backAfterSave = {
        if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) onBack()
    }
    ScreenScaffold(title = "Lesson", onBack = onBack) { padding ->
        LoadContent(vm.state, vm::load, Modifier.padding(padding)) { cat, fromCache ->
            val lesson = cat.lessons.firstOrNull { it.id == lessonId }
            if (lesson == null) {
                Banner("This lesson is not available.", Tone.ATTENTION, modifier = Modifier.padding(padding).padding(Spacing.md))
                return@LoadContent
            }
            val module = cat.modules.firstOrNull { it.id == lesson.moduleId }
            val done = lesson.id in cat.completed
            if (lesson.pdfPath != null) {
                PdfLesson(lesson, module, done, fromCache, vm, Modifier.padding(padding), openTutor, backAfterSave)
                return@LoadContent
            }
            Box(Modifier.fillMaxSize().padding(padding)) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.md)) {
                    ReadableColumn {
                        OfflineBanner(fromCache, vm::load)
                        PageIntro(
                            title = lesson.title,
                            category = module?.let { "Module ${it.position} · ${it.title}" },
                            description = "${lesson.readingMinutes} min read · Version ${lesson.version}",
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        if (lesson.pendingReview) {
                            Spacer(Modifier.height(Spacing.md))
                            Banner("Draft content pending instructor review. Confirm procedures with your professor.", Tone.ATTENTION, Icons.Outlined.RateReview)
                        }
                        lesson.sections.forEach { s ->
                            Spacer(Modifier.height(Spacing.lg))
                            Text(s.heading, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                            Spacer(Modifier.height(Spacing.sm))
                            Text(s.body, style = MaterialTheme.typography.bodyLarge)
                            s.image?.let { LessonImage(it, s.caption, s.credit) }
                            s.video?.let { LessonVideo(it, s.videoTitle) }
                        }
                        if (lesson.keyTerms.isNotEmpty()) {
                            SectionHeader("Key terms")
                            ForensimCard {
                                lesson.keyTerms.forEachIndexed { i, t ->
                                    if (i > 0) HorizontalDivider(Modifier.padding(vertical = Spacing.sm), color = MaterialTheme.colorScheme.outlineVariant)
                                    Text(t.term, style = MaterialTheme.typography.titleSmall)
                                    Text(t.definition, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        if (lesson.citations.isNotEmpty()) {
                            SectionHeader("References")
                            lesson.citations.forEach {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(bottom = Spacing.sm))
                            }
                        }
                        vm.message?.let { Spacer(Modifier.height(Spacing.sm)); Banner(it, if (vm.messageIsError) Tone.ATTENTION else Tone.SUCCESS) }
                        Spacer(Modifier.height(Spacing.lg))
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            OutlinedButton(onClick = { openTutor(module?.title ?: "") }, modifier = Modifier.weight(1f).heightIn(min = Spacing.touchTarget)) {
                                Icon(Icons.Outlined.QuestionAnswer, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(Spacing.xs))
                                Text("Ask tutor")
                            }
                            PrimaryButton(
                                text = if (done) "Completed" else "Mark complete",
                                onClick = { vm.markComplete(lesson.id, onSaved = backAfterSave) },
                                loading = vm.marking,
                                enabled = !done && !fromCache,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Spacer(Modifier.height(Spacing.xl))
                    }
                }
            }
        }
    }
}

/** A professor-uploaded PDF lesson: pages render inline, with the usual tutor / complete actions. */
@Composable
private fun PdfLesson(
    lesson: com.forensim.app.core.model.Lesson,
    module: com.forensim.app.core.model.LearningModule?,
    done: Boolean,
    fromCache: Boolean,
    vm: CatalogViewModel,
    modifier: Modifier,
    openTutor: (String) -> Unit,
    backAfterSave: () -> Unit,
) {
    val container = com.forensim.app.ui.LocalAppContainer.current
    val context = androidx.compose.ui.platform.LocalContext.current
    var attempt by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val file by androidx.compose.runtime.produceState<Result<java.io.File>?>(null, lesson.pdfPath, attempt) {
        value = runCatching { container.learning.lessonPdf(lesson.pdfPath!!, context.cacheDir) }
    }
    Box(modifier.fillMaxSize()) {
        when (val f = file) {
            null -> com.forensim.app.core.designsystem.LoadingState(label = "Opening PDF")
            else -> f.fold(
                onSuccess = { pdf ->
                    PdfPages(
                        pdf,
                        header = {
                            item("intro") {
                                OfflineBanner(fromCache, vm::load)
                                PageIntro(
                                    title = lesson.title,
                                    category = module?.let { "Module ${it.position} · ${it.title}" },
                                    description = "PDF lesson · ${lesson.readingMinutes} min read",
                                )
                            }
                        },
                        footer = {
                            item("actions") {
                                vm.message?.let { Banner(it, if (vm.messageIsError) Tone.ATTENTION else Tone.SUCCESS); Spacer(Modifier.height(Spacing.sm)) }
                                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), modifier = Modifier.padding(bottom = Spacing.xl)) {
                                    OutlinedButton(onClick = { openTutor(module?.title ?: "") }, modifier = Modifier.weight(1f).heightIn(min = Spacing.touchTarget)) {
                                        Icon(Icons.Outlined.QuestionAnswer, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(Spacing.xs))
                                        Text("Ask tutor")
                                    }
                                    PrimaryButton(
                                        text = if (done) "Completed" else "Mark complete",
                                        onClick = { vm.markComplete(lesson.id, onSaved = backAfterSave) },
                                        loading = vm.marking,
                                        enabled = !done && !fromCache,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        },
                    )
                },
                onFailure = { e ->
                    com.forensim.app.core.designsystem.ErrorState(
                        (e as? com.forensim.app.core.network.ApiException)?.message ?: "Couldn't open this PDF.",
                        onRetry = { attempt++ },
                    )
                },
            )
        }
    }
}
