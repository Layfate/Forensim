package com.forensim.app.feature.professor

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.forensim.app.core.designsystem.Banner
import com.forensim.app.core.designsystem.DashboardStats
import com.forensim.app.core.designsystem.ForensimCard
import com.forensim.app.core.designsystem.Load
import com.forensim.app.core.designsystem.LoadContent
import com.forensim.app.core.designsystem.ScreenScaffold
import com.forensim.app.core.designsystem.SectionHeader
import com.forensim.app.core.designsystem.Spacing
import com.forensim.app.core.designsystem.StatusChip
import com.forensim.app.core.designsystem.Tone
import com.forensim.app.core.designsystem.WorkspaceList
import com.forensim.app.core.designsystem.outOf
import com.forensim.app.core.model.QuizAttempt
import com.forensim.app.core.model.QuizWindow
import com.forensim.app.core.model.closesAt
import com.forensim.app.core.model.formatQuizTime
import com.forensim.app.core.model.opensAt
import com.forensim.app.core.model.window
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** One answer-visibility choice: server key, icon, title and a plain explanation. */
private data class PolicyOption(val key: String, val icon: ImageVector, val title: String, val hint: String)

private val policyOptions = listOf(
    PolicyOption("after_submit", Icons.Outlined.Visibility, "Right after submitting",
        "Each student sees the correct answers as soon as they submit."),
    PolicyOption("after_close", Icons.Outlined.Schedule, "When the quiz closes",
        "Correct answers appear for everyone once the quiz's time window ends."),
    PolicyOption("never", Icons.Outlined.VisibilityOff, "Never",
        "Students only see their score, never the correct answers."),
)

/** Full-width, equal-height radio rows for "Show answers". */
@Composable
private fun AnswerVisibilityPicker(selected: String, onSelect: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        policyOptions.forEach { o ->
            val on = o.key == selected
            val shape = MaterialTheme.shapes.medium
            // Smooth hand-over between options instead of an instant jump.
            val spec = tween<Color>(220)
            val container by animateColorAsState(if (on) cs.primaryContainer.copy(alpha = 0.5f) else cs.surfaceContainer, spec, label = "policyBg")
            val outline by animateColorAsState(if (on) cs.primary else cs.outlineVariant, spec, label = "policyBorder")
            val iconBg by animateColorAsState(if (on) cs.primary else cs.surfaceContainerHighest, spec, label = "policyIconBg")
            val iconFg by animateColorAsState(if (on) cs.onPrimary else cs.onSurfaceVariant, spec, label = "policyIcon")
            val borderWidth by animateDpAsState(if (on) 2.dp else 1.dp, tween(220), label = "policyBorderWidth")
            Surface(
                shape = shape,
                color = container,
                border = BorderStroke(borderWidth, outline),
                // Clip before the click so the press highlight follows the rounded corners.
                modifier = Modifier.fillMaxWidth().heightIn(min = 76.dp).clip(shape)
                    .selectable(selected = on, role = Role.RadioButton, onClick = { if (!on) onSelect(o.key) }),
            ) {
                Row(
                    Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    Box(
                        Modifier.size(40.dp).background(iconBg, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(o.icon, contentDescription = null, tint = iconFg, modifier = Modifier.size(20.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(o.title, style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
                        Text(o.hint, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    }
                    RadioButton(selected = on, onClick = null)
                }
            }
        }
    }
}

/** One of the professor's class quizzes: who submitted, their scores, and answer visibility. */
@Composable
internal fun ProfessorQuizDetail(vm: ProfessorViewModel, quizId: String, onBack: () -> Unit) {
    LaunchedEffect(vm.message) {
        if (vm.message != null) { kotlinx.coroutines.delay(3000); vm.message = null }
    }
    val title = (vm.state as? Load.Ready)?.data?.quizzes?.firstOrNull { it.id == quizId }?.title ?: "Quiz"
    ScreenScaffold(title = "Quiz", onBack = onBack) { inner ->
        LoadContent(vm.state, vm::load, Modifier.padding(inner)) { d, _ ->
            val q = d.quizzes.firstOrNull { it.id == quizId }
            if (q == null) {
                Banner("This quiz was deleted.", Tone.ATTENTION, modifier = Modifier.padding(inner).padding(Spacing.md))
                return@LoadContent
            }
            // Every class the quiz is assigned to; results can be narrowed to one of them.
            val assigned = q.classIds.mapNotNull { d.classById(it) }.sortedBy { it.name.lowercase() }
            var classFilter by androidx.compose.runtime.saveable.rememberSaveable(q.id) { androidx.compose.runtime.mutableStateOf<String?>(null) }
            var editingClasses by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
            val shown = assigned.filter { classFilter == null || it.id == classFilter }
            val roster = shown.flatMap { d.activeRoster(it) }.distinctBy { it.studentId }
            val inScope = roster.map { it.studentId }.toSet()
            val submitted = d.quizAttempts.filter { it.quizId == q.id && it.status == "submitted" &&
                (classFilter == null || it.studentId in inScope) }
            // Latest submission per student, newest first.
            val byStudent = submitted.groupBy { it.studentId }
            val latest = byStudent.mapValues { (_, list) -> list.maxBy { it.attemptNumber } }
                .values.sortedByDescending { it.submittedAt ?: "" }
            val waiting = roster.filter { it.studentId !in byStudent }

            if (editingClasses) EditQuizClassesDialog(vm, d, q, onDismiss = { editingClasses = false })
            WorkspaceList(Modifier.padding(inner)) {
                item("header") {
                    ForensimCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                Text(if (q.isGraded) "Graded" else "Practice", style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(checked = q.published, onCheckedChange = { vm.setQuizPublished(q, it) },
                                modifier = Modifier.semantics { contentDescription = "Quiz open to students" })
                        }
                        Text(if (q.published) "Open to students" else "Hidden from students", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                vm.message?.let { msg -> item("feedback") { Spacer(Modifier.height(Spacing.sm)); Banner(msg, Tone.PRIMARY) } }
                item("schedule") { ScheduleCard(vm, q) }
                if (q.classId != null) item("classes") {
                    SectionHeader("Classes", trailing = {
                        com.forensim.app.core.designsystem.TextButton(onClick = { editingClasses = true }) { Text("Edit") }
                    })
                    Text(if (assigned.size > 1) "This quiz is shared by ${assigned.size} classes. Tap a class to see only its results."
                        else "Give this quiz to more of your classes without writing it again.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(Spacing.xs))
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(Spacing.xs)) {
                        if (assigned.size > 1) androidx.compose.material3.FilterChip(selected = classFilter == null, onClick = { classFilter = null },
                            label = { Text("All classes") })
                        assigned.forEach { k ->
                            androidx.compose.material3.FilterChip(selected = classFilter == k.id || assigned.size == 1,
                                onClick = { if (assigned.size > 1) classFilter = if (classFilter == k.id) null else k.id },
                                label = { Text(d.classLabel(k)) })
                        }
                    }
                }
                item("stats") {
                    Spacer(Modifier.height(Spacing.sm))
                    DashboardStats(
                        "Submitted" to if (roster.isEmpty()) latest.size.toString() else "${latest.size}/${roster.size}",
                        "Average" to avgPct(latest.map { it.score to it.maxScore }).replace("-", "—"),
                    )
                }

                if (q.isGraded) item("policy") {
                    SectionHeader("Show answers")
                    Text("When can students see the correct answers for this graded quiz?",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = Spacing.sm))
                    AnswerVisibilityPicker(q.reviewPolicy) { vm.setPolicy(q, it) }
                }

                if (latest.isNotEmpty()) item("analysis") { QuestionAnalysisSection(q.id, latest.size) }

                item("results-header") {
                    SectionHeader("Results (${latest.size})", trailing = if (latest.isEmpty() && roster.isEmpty()) null else {
                        { DownloadScoresButton(vm, title, latest, byStudent, waiting.map { it.studentId }, d::name) }
                    })
                }
                item("results") {
                    if (latest.isEmpty()) {
                        Text("No one has submitted this quiz yet.", style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else ForensimCard {
                        latest.forEachIndexed { i, a ->
                            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            ResultRow(d.name(a.studentId), a)
                        }
                    }
                }

                if (waiting.isNotEmpty()) {
                    item("waiting-header") { SectionHeader("Not submitted (${waiting.size})") }
                    item("waiting") {
                        ForensimCard {
                            waiting.forEachIndexed { i, e ->
                                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Text(d.name(e.studentId), style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.sm))
                            }
                        }
                    }
                }
                item("bottom-space") { Spacer(Modifier.height(Spacing.xl)) }
            }
        }
    }
}

/**
 * Saves the quiz's score list as a CSV file (opens in Excel / Google Sheets): every student in the
 * class, alphabetically, with score, percent, attempts and when they submitted. Students who
 * haven't submitted are included as "Not submitted" so the list is complete.
 */
@Composable
private fun DownloadScoresButton(
    vm: ProfessorViewModel, quizTitle: String, latest: List<QuizAttempt>, byStudent: Map<String, List<QuizAttempt>>,
    waiting: List<String>, name: (String) -> String,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val csv = androidx.compose.runtime.remember(latest, waiting) { scoresCsv(latest, byStudent, waiting, name) }
    val save = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        vm.message = runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                // Byte-order mark so Excel reads accented names correctly.
                out.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
                out.write(csv.toByteArray(Charsets.UTF_8))
            } ?: error("no stream")
            "Scores downloaded."
        }.getOrElse { "Couldn't save the file. Try again." }
    }
    com.forensim.app.core.designsystem.TextButton(onClick = {
        val safe = quizTitle.replace(Regex("[\\/:*?\"<>|]"), " ").trim().ifEmpty { "Quiz" }
        save.launch("$safe - scores.csv")
    }) {
        Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.padding(start = Spacing.xs))
        Text("Download")
    }
}

private fun scoresCsv(latest: List<QuizAttempt>, byStudent: Map<String, List<QuizAttempt>>, waiting: List<String>, name: (String) -> String): String {
    fun cell(v: Any?): String {
        val s = v?.toString() ?: ""
        return if (s.any { it == ',' || it == '"' || it == '\n' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
    }
    fun num(d: Double?) = d?.let { if (it % 1.0 == 0.0) it.toLong().toString() else "%.2f".format(java.util.Locale.US, it) } ?: ""
    val rows = latest.map { a ->
        val pct = if (a.score != null && (a.maxScore ?: 0.0) > 0) "%.1f%%".format(java.util.Locale.US, a.score / a.maxScore!! * 100) else ""
        listOf(name(a.studentId), if (a.late) "Late" else "Submitted", num(a.score), num(a.maxScore), pct,
            a.submittedAt?.let(::submittedLabel) ?: "", a.leftAppCount.toString())
    } + waiting.map { listOf(name(it), "Not submitted", "", "", "", "", "") }
    return buildString {
        appendLine("No.,Student,Status,Score,Max score,Percent,Submitted,Times left the app")
        rows.sortedBy { (it[0] as String).lowercase() }.forEachIndexed { i, r ->
            appendLine((listOf(i + 1) + r).joinToString(",") { cell(it) })
        }
    }
}

@Composable
private fun ResultRow(name: String, a: QuizAttempt) {
    Row(Modifier.fillMaxWidth().padding(vertical = Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            a.submittedAt?.let(::submittedLabel)?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (a.leftAppCount > 0) {
            StatusChip("Left app ${a.leftAppCount}×", Tone.ATTENTION)
            Spacer(Modifier.padding(start = Spacing.xs))
        }
        if (a.late) {
            StatusChip("Late", Tone.ATTENTION)
            Spacer(Modifier.padding(start = Spacing.xs))
        }
        Text(a.score?.outOf(a.maxScore) ?: "—", style = MaterialTheme.typography.titleSmall)
    }
}

/** When the quiz opens and closes, with its current state and an Edit button. */
@Composable
private fun ScheduleCard(vm: ProfessorViewModel, q: com.forensim.app.core.model.Quiz) {
    var editing by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    val window = q.window()
    SectionHeader("Schedule", trailing = {
        com.forensim.app.core.designsystem.TextButton(onClick = { editing = true }) { Text("Edit") }
    })
    ForensimCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Opens: " + (q.opensAt?.let(::formatQuizTime) ?: "Once published"), style = MaterialTheme.typography.bodyMedium)
                Text("Closes: " + (q.closesAt?.let(::formatQuizTime) ?: "No deadline"), style = MaterialTheme.typography.bodyMedium)
            }
            StatusChip(
                when (window) { QuizWindow.OPEN -> "Open"; QuizWindow.NOT_YET_OPEN -> "Scheduled"; QuizWindow.CLOSED -> "Closed" },
                when (window) { QuizWindow.OPEN -> Tone.SUCCESS; QuizWindow.NOT_YET_OPEN -> Tone.PRIMARY; QuizWindow.CLOSED -> Tone.NEUTRAL },
            )
        }
    }
    if (editing) EditScheduleDialog(q.opensAt, q.closesAt, onDismiss = { editing = false }) { from, until ->
        vm.setQuizSchedule(q, from, until) { editing = false }
    }
}

internal fun submittedLabel(iso: String): String? = runCatching {
    OffsetDateTime.parse(iso).atZoneSameInstant(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MMM d, h:mm a"))
}.getOrNull()


/** Picks which of the professor's classes take [q]. At least one stays ticked. */
@Composable
private fun EditQuizClassesDialog(vm: ProfessorViewModel, d: TeachingData, q: com.forensim.app.core.model.Quiz, onDismiss: () -> Unit) {
    val chosen = androidx.compose.runtime.remember(q.id) {
        androidx.compose.runtime.mutableStateListOf<String>().apply {
            q.classId?.let { add(it) }
            q.classIds.filter { it != q.classId && d.classById(it) != null }.forEach { add(it) }
        }
    }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Classes for this quiz") },
        text = {
            androidx.compose.foundation.layout.Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                ClassMultiPicker(d, chosen)
                if (chosen.isEmpty()) {
                    Spacer(Modifier.height(Spacing.xs))
                    Banner("Keep at least one class.", Tone.ATTENTION)
                }
                Spacer(Modifier.height(Spacing.xs))
                Text("Students of newly added classes are notified right away. Removing a class hides the quiz from its students; their submitted results are kept.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            com.forensim.app.core.designsystem.TextButton(enabled = chosen.isNotEmpty(),
                onClick = { vm.setQuizClasses(q, chosen.toCollection(LinkedHashSet()), onDone = onDismiss) }) { Text("Save") }
        },
        dismissButton = { com.forensim.app.core.designsystem.TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}


/**
 * Which questions students got wrong: share correct per question, the hardest one first marked,
 * and the most common wrong answer. Each student's latest submission, across all the professor's
 * students who took the quiz. Reloads when a new submission comes in ([submissions]).
 */
@Composable
private fun QuestionAnalysisSection(quizId: String, submissions: Int) {
    val container = com.forensim.app.ui.LocalAppContainer.current
    var rows by androidx.compose.runtime.remember(quizId) { androidx.compose.runtime.mutableStateOf<List<com.forensim.app.core.model.QuestionAnalysis>?>(null) }
    var failed by androidx.compose.runtime.remember(quizId) { androidx.compose.runtime.mutableStateOf(false) }
    LaunchedEffect(quizId, submissions) {
        runCatching { container.staff.quizItemAnalysis(quizId) }
            .onSuccess { rows = it; failed = false }.onFailure { failed = rows == null }
    }
    val cs = MaterialTheme.colorScheme
    SectionHeader("Question analysis")
    Text("How many students answered each question correctly, and the wrong answer they picked most. Use it to see which topics to go over again.",
        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, modifier = Modifier.padding(bottom = Spacing.sm))
    val list = rows
    when {
        failed -> Text("Couldn't load the question analysis.", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
        list == null -> androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
        list.isEmpty() -> Text("This quiz has no questions.", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
        else -> {
            val hardest = list.filter { it.students > 0 }.minByOrNull { it.correctShare ?: 1.0 }
                ?.takeIf { (it.correctShare ?: 1.0) < 1.0 }
            ForensimCard {
                list.forEachIndexed { i, r ->
                    if (i > 0) HorizontalDivider(Modifier.padding(vertical = Spacing.xs), color = cs.outlineVariant)
                    val share = r.correctShare ?: 0.0
                    val low = share < 0.5
                    Column(Modifier.fillMaxWidth().padding(vertical = Spacing.xs), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Q${i + 1}", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                            Spacer(Modifier.width(Spacing.sm))
                            if (r == hardest) StatusChip("Hardest", Tone.ATTENTION)
                            Spacer(Modifier.weight(1f))
                            Text("${(share * 100).toInt()}% correct", style = MaterialTheme.typography.titleSmall,
                                color = if (low) cs.error else cs.onSurface)
                        }
                        Text(r.prompt, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { share.toFloat() }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                            color = if (low) cs.error else cs.primary, trackColor = cs.surfaceContainerHighest, drawStopIndicator = {},
                        )
                        Text(buildString {
                            append("${r.correct} of ${r.students} correct")
                            if (r.answered < r.students) append(" · ${r.students - r.answered} left it blank")
                        }, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                        r.topWrong?.let { w ->
                            Text("Most common wrong answer: \"$w\" (${r.topWrongCount ?: 0})",
                                style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}
