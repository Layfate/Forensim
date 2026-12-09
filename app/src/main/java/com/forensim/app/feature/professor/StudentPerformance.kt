package com.forensim.app.feature.professor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.selected
import com.forensim.app.core.designsystem.Accent
import com.forensim.app.core.designsystem.AccentChip
import com.forensim.app.core.designsystem.AccentIconTile
import com.forensim.app.core.designsystem.AccentStatTile
import com.forensim.app.core.designsystem.ListItemCard
import com.forensim.app.core.designsystem.NumberBadge
import com.forensim.app.core.designsystem.PhIcons
import com.forensim.app.core.designsystem.colors
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.forensim.app.core.designsystem.Banner
import com.forensim.app.core.designsystem.DashboardStats
import com.forensim.app.core.designsystem.ForensimCard
import com.forensim.app.core.designsystem.ForensimTheme
import com.forensim.app.core.designsystem.IconButton
import com.forensim.app.core.designsystem.Load
import com.forensim.app.core.designsystem.LoadContent
import com.forensim.app.core.designsystem.ScreenScaffold
import com.forensim.app.core.designsystem.SectionHeader
import com.forensim.app.core.designsystem.Spacing
import com.forensim.app.core.designsystem.StatusChip
import com.forensim.app.core.designsystem.Tone
import com.forensim.app.core.designsystem.WorkspaceList
import com.forensim.app.core.designsystem.outOf
import com.forensim.app.core.model.CourseClass
import com.forensim.app.core.model.Lesson
import com.forensim.app.core.model.Quiz
import com.forensim.app.core.model.QuizWindow
import com.forensim.app.core.model.SimulationAttempt
import com.forensim.app.core.model.window
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// ----------------------------------------------------------------------------- data

internal enum class QuizStatus(val label: String) {
    SUBMITTED("Submitted"), LATE("Submitted late"), IN_PROGRESS("In progress"), NOT_TAKEN("Not taken"), MISSED("Missed")
}

/** One quiz for one student. Graded: their single attempt. Practice: their best score of [attempts]. */
internal data class StudentQuizResult(
    val quiz: Quiz, val status: QuizStatus, val score: Double?, val maxScore: Double?, val attempts: Int, val submittedAt: String?,
)

/** Passing = at least this share of the points. */
internal const val PASS_MARK = 0.5

/** Where a quiz stands for the student; drives the colour and the filter chips. */
internal enum class Outcome { PASSED, FAILED, NOT_TAKEN, MISSED }

internal val StudentQuizResult.outcome: Outcome get() = when {
    score != null && maxScore != null && maxScore > 0 -> if (score / maxScore >= PASS_MARK) Outcome.PASSED else Outcome.FAILED
    status == QuizStatus.MISSED -> Outcome.MISSED
    else -> Outcome.NOT_TAKEN
}

internal data class StudentLessonResult(val lesson: Lesson, val completedAt: String?)

/** Everything the professor sees about one student in one class. */
internal data class StudentReportCard(
    val studentId: String,
    val name: String,
    val email: String?,
    val studentNumber: String?,
    val classLabel: String,
    val joinedAt: String?,
    val lessons: List<StudentLessonResult>,
    val graded: List<StudentQuizResult>,
    val practice: List<StudentQuizResult>,
    /** Scored 3D cases. Cases aren't tied to a class, so these are from all of the student's classes. */
    val cases: List<SimulationAttempt>,
) {
    val lessonsDone get() = lessons.count { it.completedAt != null }
    val gradedTaken get() = graded.filter { it.score != null }
    val gradedAverage: String get() = avgPct(gradedTaken.map { it.score to it.maxScore })
    val practiceAverage: String get() = avgPct(practice.filter { it.score != null }.map { it.score to it.maxScore })
    val caseAverage: String get() = avgPct(cases.map { it.score to it.maxScore })
}

/** Quizzes this class's students can see: the class's own, plus built-in ones the professor unlocked. */
internal fun TeachingData.quizzesFor(k: CourseClass): List<Quiz> =
    classQuizzes(k) + sharedQuizzes(k).filter { isQuizUnlocked(k, it) }

internal fun studentReportCard(d: TeachingData, k: CourseClass, studentId: String, now: Instant = Instant.now()): StudentReportCard {
    val profile = d.profiles[studentId]
    val done = d.progress.filter { it.studentId == studentId }.associate { it.lessonId to it.completedAt }
    val lessons = d.lessonsOf(k).filter { d.isUnlocked(k, it) }.map { StudentLessonResult(it, done[it.id]) }
    val attempts = d.quizAttempts.filter { it.studentId == studentId }
    fun result(q: Quiz): StudentQuizResult {
        val mine = attempts.filter { it.quizId == q.id }
        val submitted = mine.filter { it.status == "submitted" }
        val pick = if (q.isGraded) submitted.maxByOrNull { it.submittedAt ?: "" }
                   else submitted.filter { it.score != null }.maxByOrNull { it.score!! / (it.maxScore?.takeIf { m -> m > 0 } ?: 1.0) }
                        ?: submitted.firstOrNull()
        val status = when {
            pick != null -> if (pick.late) QuizStatus.LATE else QuizStatus.SUBMITTED
            mine.any { it.status == "in_progress" } -> QuizStatus.IN_PROGRESS
            q.window(now) == QuizWindow.CLOSED -> QuizStatus.MISSED
            else -> QuizStatus.NOT_TAKEN
        }
        return StudentQuizResult(q, status, pick?.score, pick?.maxScore, submitted.size, pick?.submittedAt)
    }
    val quizzes = d.quizzesFor(k).map(::result)
    return StudentReportCard(
        studentId = studentId,
        name = d.name(studentId),
        email = profile?.email,
        studentNumber = profile?.studentId?.ifBlank { null },
        classLabel = listOfNotNull(d.moduleOf(k)?.title, k.name.substringAfter(" · ", "").ifBlank { null }, k.term).joinToString(" · "),
        joinedAt = d.roster[k.id].orEmpty().firstOrNull { it.studentId == studentId }?.enrolledAt,
        lessons = lessons,
        graded = quizzes.filter { it.quiz.isGraded },
        practice = quizzes.filter { !it.quiz.isGraded },
        cases = d.simAttempts.filter { it.studentId == studentId && it.status == "scored" }.sortedByDescending { it.submittedAt ?: "" },
    )
}

private fun when_(iso: String?, pattern: String): String? = iso?.let {
    runCatching { OffsetDateTime.parse(it).atZoneSameInstant(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern(pattern)) }.getOrNull()
}
private fun dateTime(iso: String?) = when_(iso, "MMM d, yyyy h:mm a")
private fun dateOnly(iso: String?) = when_(iso, "MMM d, yyyy")

private fun caseLabel(a: SimulationAttempt) = if (a.mode == "assessment") "Graded case" else "Practice case"

// ----------------------------------------------------------------------------- CSV

private fun cell(v: Any?): String {
    val s = v?.toString() ?: ""
    return if (s.any { it == ',' || it == '"' || it == '\n' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
}
private fun num(d: Double?) = d?.let { if (it % 1.0 == 0.0) it.toLong().toString() else "%.2f".format(java.util.Locale.US, it) } ?: ""
private fun percent(score: Double?, max: Double?) =
    if (score != null && max != null && max > 0) "%.1f%%".format(java.util.Locale.US, score / max * 100) else ""

/**
 * One student's record as a CSV (opens in Excel / Google Sheets): a short summary at the top, then
 * one row per graded quiz, practice quiz, lesson and 3D case.
 */
internal fun studentCsv(r: StudentReportCard, exportedAt: Instant = Instant.now()): String = buildString {
    fun row(vararg v: Any?) = appendLine(v.joinToString(",") { cell(it) })
    row("Student", r.name)
    r.studentNumber?.let { row("Student ID", it) }
    r.email?.let { row("Email", it) }
    row("Class", r.classLabel)
    dateOnly(r.joinedAt)?.let { row("Joined", it) }
    row("Lessons completed", "${r.lessonsDone}/${r.lessons.size}")
    row("Graded quizzes taken", "${r.gradedTaken.size}/${r.graded.size}")
    row("Graded quiz average", r.gradedAverage.replace("-", ""))
    row("Practice quiz average", r.practiceAverage.replace("-", ""))
    row("3D case average (all classes)", r.caseAverage.replace("-", ""))
    row("Exported", exportedAt.atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MMM d, yyyy h:mm a")))
    appendLine()
    row("Category", "Item", "Status", "Score", "Max score", "Percent", "Attempts", "Date")
    r.graded.forEach { q ->
        row("Graded quiz", q.quiz.title, q.status.label, num(q.score), num(q.maxScore), percent(q.score, q.maxScore), q.attempts, dateTime(q.submittedAt) ?: "")
    }
    r.practice.forEach { q ->
        row("Practice quiz", q.quiz.title, if (q.attempts > 1) "Best of ${q.attempts}" else q.status.label,
            num(q.score), num(q.maxScore), percent(q.score, q.maxScore), q.attempts, dateTime(q.submittedAt) ?: "")
    }
    r.lessons.forEach { l ->
        row("Lesson", "${l.lesson.position}. ${l.lesson.title}", if (l.completedAt != null) "Completed" else "Not completed", "", "", "", "", dateTime(l.completedAt) ?: "")
    }
    r.cases.forEach { a ->
        row("3D case", caseLabel(a), "Scored", num(a.score), num(a.maxScore), percent(a.score, a.maxScore), "", dateTime(a.submittedAt) ?: "")
    }
}

// ----------------------------------------------------------------------------- screen

/** A student's performance in one class, opened from the class roster. Download saves it as CSV. */
@Composable
internal fun StudentPerformanceScreen(
    vm: ProfessorViewModel,
    classId: String,
    studentId: String,
    onBack: () -> Unit,
    openQuiz: (String) -> Unit,
) {
    val data = (vm.state as? Load.Ready)?.data
    val k = data?.classById(classId)
    var filter by androidx.compose.runtime.saveable.rememberSaveable(studentId) { androidx.compose.runtime.mutableStateOf(ResultFilter.ALL) }
    val card = remember(data, classId, studentId) { if (data != null && k != null) studentReportCard(data, k, studentId) else null }
    val context = LocalContext.current
    LaunchedEffect(vm.message) { if (vm.message != null) { kotlinx.coroutines.delay(3000); vm.message = null } }
    val save = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        if (uri == null || card == null) return@rememberLauncherForActivityResult
        vm.message = runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                // Byte-order mark so Excel reads accented names correctly.
                out.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
                out.write(studentCsv(card).toByteArray(Charsets.UTF_8))
            } ?: error("no stream")
            "Performance downloaded."
        }.getOrElse { "Couldn't save the file. Try again." }
    }
    ScreenScaffold(
        title = card?.name ?: "Student",
        onBack = onBack,
        actions = {
            if (card != null) IconButton(onClick = {
                val safe = "${card.name} - ${card.classLabel}".replace(Regex("[\\\\/:*?\"<>|]"), " ").trim()
                save.launch("$safe - performance.csv")
            }) { Icon(Icons.Outlined.Download, contentDescription = "Download performance as CSV") }
        },
    ) { inner ->
        LoadContent(vm.state, vm::load, Modifier.padding(inner)) { _, _ ->
            if (card == null) {
                Banner("This student is no longer in this class.", Tone.ATTENTION, modifier = Modifier.padding(Spacing.md))
                return@LoadContent
            }
            WorkspaceList(Modifier.padding(inner)) {
                item("profile") { Spacer(Modifier.height(Spacing.sm)); ProfileCard(card) }
                vm.message?.let { msg -> item("message") { Banner(msg, Tone.PRIMARY) } }
                val all = card.graded + card.practice
                item("stats") {
                    Spacer(Modifier.height(Spacing.sm))
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        PlainStat("Lessons done", "${card.lessonsDone}/${card.lessons.size}", Modifier.weight(1f))
                        PlainStat("Passed", all.count { it.outcome == Outcome.PASSED }.toString(), Modifier.weight(1f))
                        PlainStat("Failed", all.count { it.outcome == Outcome.FAILED }.toString(), Modifier.weight(1f))
                    }
                }
                item("filter") {
                    Spacer(Modifier.height(Spacing.md))
                    // 2x2: All and Passed on top, Failed and Not taken below.
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        ResultFilter.entries.chunked(2).forEach { pair ->
                            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                                pair.forEach { f ->
                                    FilterTile(f.label, all.count(f::matches), filter == f, Modifier.weight(1f)) { filter = f }
                                }
                            }
                        }
                    }
                }

                val graded = card.graded.filter(filter::matches)
                item("graded-h") { SectionHeader("Graded quizzes", trailing = { CountText("${card.gradedTaken.size} of ${card.graded.size} taken") }) }
                if (graded.isEmpty()) item("graded-empty") { EmptyLine(if (card.graded.isEmpty()) "No graded quizzes in this class yet." else "None in this category.") }
                items(graded, key = { "g-" + it.quiz.id }) { q -> QuizResultCard(q, practice = false, onClick = { openQuiz(q.quiz.id) }) }

                val practice = card.practice.filter(filter::matches)
                item("practice-h") { SectionHeader("Practice quizzes", trailing = { CountText("${card.practice.count { it.score != null }} of ${card.practice.size} taken") }) }
                if (practice.isEmpty()) item("practice-empty") { EmptyLine(if (card.practice.isEmpty()) "No practice quizzes open in this class." else "None in this category.") }
                items(practice, key = { "p-" + it.quiz.id }) { q -> QuizResultCard(q, practice = true, onClick = { openQuiz(q.quiz.id) }) }

                item("lessons-h") { SectionHeader("Lessons", trailing = { CountText("${card.lessonsDone} of ${card.lessons.size} done") }) }
                if (card.lessons.isEmpty()) item("lessons-empty") { EmptyLine("No lessons unlocked yet.") }
                items(card.lessons, key = { "l-" + it.lesson.id }) { l -> LessonResultCard(l) }

                item("cases-h") {
                    SectionHeader("3D cases", trailing = { CountText("${card.cases.size} scored") })
                    Text("Scored cases from all of this student's classes.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = Spacing.xs))
                }
                if (card.cases.isEmpty()) item("cases-empty") { EmptyLine("No scored 3D cases yet.") }
                items(card.cases, key = { "c-" + it.id }) { a -> CaseResultCard(a) }
            }
        }
    }
}

/** Selectable filter tile: label over count, outlined when selected. */
@Composable
private fun FilterTile(label: String, count: Int, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    androidx.compose.material3.Surface(
        onClick = onClick,
        modifier = modifier.semantics { this.selected = selected },
        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
        color = if (selected) cs.surfaceContainerHigh else cs.surfaceContainer,
        border = androidx.compose.foundation.BorderStroke(if (selected) 2.dp else 1.dp, if (selected) cs.onSurface else cs.outlineVariant),
    ) {
        Column(Modifier.padding(horizontal = Spacing.md, vertical = 12.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Text(count.toString(), style = MaterialTheme.typography.headlineSmall)
        }
    }
}

/** Filter tiles above the quiz lists. */
private enum class ResultFilter(val label: String) {
    ALL("All"), PASSED("Passed"), FAILED("Failed"), NOT_TAKEN("Not taken");

    fun matches(q: StudentQuizResult) = when (this) {
        ALL -> true
        PASSED -> q.outcome == Outcome.PASSED
        FAILED -> q.outcome == Outcome.FAILED
        NOT_TAKEN -> q.outcome == Outcome.NOT_TAKEN || q.outcome == Outcome.MISSED
    }
}

@Composable
private fun ProfileCard(c: StudentReportCard) {
    val cs = MaterialTheme.colorScheme
    ForensimCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).background(cs.surfaceContainerHighest, CircleShape), contentAlignment = Alignment.Center) {
                Text(c.name.split(" ").filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() },
                    style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
            }
            Spacer(Modifier.width(Spacing.md))
            Column(Modifier.weight(1f)) {
                Text(c.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() },
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                listOfNotNull(c.studentNumber?.let { "ID $it" }, c.email).joinToString(" · ").ifBlank { null }?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Spacer(Modifier.height(Spacing.sm))
        HorizontalDivider(color = cs.outlineVariant)
        Spacer(Modifier.height(Spacing.sm))
        // Label/value lines, so the class and join date never wrap mid-date.
        InfoLine("Class", c.classLabel.ifBlank { "—" })
        dateOnly(c.joinedAt)?.let { InfoLine("Joined", it) }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.padding(vertical = 2.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(72.dp))
        Text(value, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Neutral number tile. */
@Composable
private fun PlainStat(label: String, value: String, modifier: Modifier = Modifier) {
    ForensimCard(modifier = modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
        Text(value, style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = com.forensim.app.core.designsystem.TabularNumbers))
    }
}

@Composable
private fun CountText(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun EmptyLine(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = Spacing.sm))
}

/** The only colour on this page: green when passed, red when failed. */
@Composable
internal fun ScorePill(text: String, passed: Boolean) {
    val c = (if (passed) Accent.EMERALD else Accent.ROSE).colors()
    androidx.compose.material3.Surface(shape = CircleShape, color = c.container, contentColor = c.content) {
        Text(text, style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = com.forensim.app.core.designsystem.TabularNumbers),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp))
    }
}

@Composable
private fun NeutralTag(text: String) {
    androidx.compose.material3.Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant) {
        Text(text, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
    }
}

@Composable
private fun QuizResultCard(q: StudentQuizResult, practice: Boolean, onClick: () -> Unit) {
    val o = q.outcome
    val details = when (o) {
        Outcome.PASSED, Outcome.FAILED -> listOfNotNull(
            if (o == Outcome.PASSED) "Passed" else "Failed",
            if (q.status == QuizStatus.LATE) "late" else null,
            if (practice && q.attempts > 1) "best of ${q.attempts}" else null,
            dateTime(q.submittedAt),
        ).joinToString(" · ")
        Outcome.MISSED -> "Closed before they took it"
        Outcome.NOT_TAKEN -> if (q.status == QuizStatus.IN_PROGRESS) "Started, not submitted" else "Not taken yet"
    }
    ListItemCard(
        title = q.quiz.title, details = details,
        modifier = Modifier.padding(bottom = Spacing.xs),
        onClick = onClick,
        trailing = {
            when {
                q.score != null -> ScorePill(q.score.outOf(q.maxScore), o == Outcome.PASSED)
                o == Outcome.MISSED -> NeutralTag("Missed")
                q.status == QuizStatus.IN_PROGRESS -> NeutralTag("In progress")
                else -> NeutralTag("Not taken")
            }
        },
    )
}

@Composable
private fun LessonResultCard(l: StudentLessonResult) {
    val done = l.completedAt != null
    ListItemCard(
        title = l.lesson.title,
        details = dateTime(l.completedAt)?.let { "Completed $it" } ?: "Not completed yet",
        modifier = Modifier.padding(bottom = Spacing.xs),
        trailing = { NeutralTag(if (done) "Done" else "Not done") },
    )
}

@Composable
private fun CaseResultCard(a: SimulationAttempt) {
    val passed = a.score != null && a.maxScore != null && a.maxScore > 0 && a.score / a.maxScore >= PASS_MARK
    ListItemCard(
        title = caseLabel(a),
        details = dateTime(a.submittedAt) ?: "",
        modifier = Modifier.padding(bottom = Spacing.xs),
        trailing = { a.score?.let { ScorePill(it.outOf(a.maxScore), passed) } },
    )
}
