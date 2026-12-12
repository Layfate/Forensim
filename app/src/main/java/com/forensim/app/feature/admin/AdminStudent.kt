package com.forensim.app.feature.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.forensim.app.core.designsystem.Banner
import com.forensim.app.core.designsystem.DashboardStats
import com.forensim.app.core.designsystem.ForensimCard
import com.forensim.app.core.designsystem.NeutralChip
import com.forensim.app.core.designsystem.ScreenScaffold
import com.forensim.app.core.designsystem.SectionHeader
import com.forensim.app.core.designsystem.Spacing
import com.forensim.app.core.designsystem.Tone
import com.forensim.app.core.designsystem.WorkspaceList
import com.forensim.app.core.designsystem.outOf
import com.forensim.app.core.model.AdminUser
import com.forensim.app.core.model.StudentCaseRow
import com.forensim.app.core.model.StudentQuizRow
import com.forensim.app.feature.professor.PASS_MARK
import com.forensim.app.feature.professor.ScorePill

private class StudentDetail(val quizzes: List<StudentQuizRow>, val cases: List<StudentCaseRow>, val lessonsDone: Int)

/**
 * Admin view of one student: who they are, the classes they joined (subject, course, professor),
 * their quiz results and crime scene cases, and activate / deactivate.
 */
@Composable
internal fun AdminStudentScreen(
    u: AdminUser,
    d: AdminData,
    onDeactivate: () -> Unit,
    onActivate: () -> Unit,
    onBack: () -> Unit,
    busy: Boolean = false,
) {
    val c = com.forensim.app.ui.LocalAppContainer.current
    var detail by remember(u.userId) { mutableStateOf<StudentDetail?>(null) }
    var failed by remember(u.userId) { mutableStateOf(false) }
    LaunchedEffect(u.userId) {
        runCatching {
            StudentDetail(c.staff.studentQuizResults(u.userId), c.staff.studentCaseResults(u.userId), c.staff.studentLessonCount(u.userId))
        }.onSuccess { detail = it }.onFailure { failed = true }
    }
    val inactive = !AccountStatus.isActive(u)
    val enrollments = d.enrollments.filter { it.studentId == u.userId }
    val classes = enrollments.mapNotNull { e -> d.classes.firstOrNull { it.id == e.classId }?.let { it to e } }
        .sortedBy { it.first.name.lowercase() }

    ScreenScaffold(title = "Student", onBack = onBack) { inner ->
        WorkspaceList(Modifier.padding(inner)) {
            item("profile") { ProfileHeaderCard(u, inactive, classes.size, d.locks[u.userId], busy, onDeactivate, onActivate) }
            item("stats") {
                Spacer(Modifier.height(Spacing.sm))
                val q = detail?.quizzes
                DashboardStats(
                    "Classes" to classes.size.toString(),
                    "Lessons done" to (detail?.lessonsDone?.toString() ?: "…"),
                    "Quizzes taken" to (q?.size?.toString() ?: "…"),
                    "Quizzes passed" to (q?.count { it.passed() }?.toString() ?: "…"),
                    colored = false,
                )
            }
            if (failed) item("failed") {
                Spacer(Modifier.height(Spacing.sm))
                Banner("Couldn't load this student's results. Check the connection and open the page again.", Tone.ERROR)
            }

            item("classes-header") { SectionHeader("Classes joined (${classes.size})") }
            if (classes.isEmpty()) item("no-classes") {
                Banner(if (inactive) "This account is inactive, so it isn't in any class right now." else "This student hasn't joined a class yet.", Tone.NEUTRAL)
            }
            items(classes, key = { "class-" + it.first.id }) { (k, e) ->
                val subject = d.modules.firstOrNull { it.id == k.moduleId }?.title
                val course = d.courses.firstOrNull { it.id == k.courseId }?.title
                val prof = d.users.firstOrNull { it.userId == k.professorId }
                DetailCard(
                    title = k.name,
                    lines = listOfNotNull(
                        listOfNotNull(subject, course).joinToString(" · ").ifBlank { null },
                        "Professor: " + (prof?.fullName?.ifBlank { prof.email } ?: "not assigned") + " · joined " + fmtDay(e.enrolledAt),
                    ),
                    trailing = { NeutralChip(k.joinCode) },
                )
            }

            val quizzes = detail?.quizzes.orEmpty()
            item("quiz-header") { SectionHeader("Quiz results (${quizzes.size})") }
            if (detail != null && quizzes.isEmpty()) item("no-quiz") { Banner("No quizzes submitted yet.", Tone.NEUTRAL) }
            items(quizzes, key = { "quiz-" + it.id }) { r ->
                DetailCard(
                    title = r.quiz?.title ?: "Quiz",
                    lines = listOf(listOfNotNull(
                        if (r.quiz?.kind == "graded") "Graded" else "Practice",
                        r.submittedAt?.let { fmtDay(it) },
                        if (r.late) "Late" else null,
                    ).joinToString(" · ")),
                    trailing = {
                        val max = r.maxScore
                        if (max != null && max > 0) ScorePill((r.score ?: 0.0).outOf(max), r.passed()) else NeutralChip("Submitted")
                    },
                )
            }

            val cases = detail?.cases.orEmpty()
            item("case-header") { SectionHeader("Crime scene cases (${cases.size})") }
            if (detail != null && cases.isEmpty()) item("no-case") { Banner("No crime scene cases started yet.", Tone.NEUTRAL) }
            items(cases, key = { "case-" + it.id }) { r ->
                val max = r.maxScore
                val scored = r.score != null && max != null && max > 0
                DetailCard(
                    title = r.scenario?.title ?: "Crime scene case",
                    lines = listOf(listOfNotNull(
                        when {
                            scored -> "Scored"
                            r.status == "submitted" -> "Submitted"
                            else -> "In progress"
                        },
                        (r.submittedAt ?: r.startedAt)?.let { fmtDay(it) },
                    ).joinToString(" · ")),
                    trailing = {
                        if (scored) ScorePill(r.score!!.outOf(max!!), r.score / max >= PASS_MARK)
                        else NeutralChip(if (r.status == "submitted") "Awaiting score" else "Not finished")
                    },
                )
            }
            item("bottom") { Spacer(Modifier.height(Spacing.xl)) }
        }
    }
}

private fun StudentQuizRow.passed(): Boolean {
    val max = maxScore ?: return false
    return max > 0 && (score ?: 0.0) / max >= PASS_MARK
}

@Composable
private fun ProfileHeaderCard(
    u: AdminUser, inactive: Boolean, classCount: Int, lock: com.forensim.app.core.model.StatusLock?, busy: Boolean,
    onDeactivate: () -> Unit, onActivate: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    ForensimCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Box(Modifier.size(56.dp).background(cs.surfaceContainerHighest, CircleShape), contentAlignment = Alignment.Center) {
                Text(initialsOf(u), style = MaterialTheme.typography.titleMedium)
            }
            Column(Modifier.weight(1f)) {
                Text(u.fullName.ifBlank { "(no name)" }, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(u.email.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                RoleLabel(if (inactive) UserCategory.INACTIVE else UserCategory.STUDENTS, if (inactive) "Inactive" else "Student")
            }
        }
        Spacer(Modifier.height(Spacing.md))
        HorizontalDivider(color = cs.outlineVariant)
        Spacer(Modifier.height(Spacing.sm))
        InfoRow("Status", if (inactive) "Inactive: can't sign in" else "Active")
        val left = AccountStatus.remaining(lock)
        InfoRow("Status changes", AccountStatus.lockedUntil(lock)?.let { "Locked until ${AccountStatus.whenText(it)}" }
            ?: "$left of ${AccountStatus.MAX_CHANGES} left in 24 hours")
        InfoRow("Account created", fmtDay(u.createdAt))
        InfoRow("Classes", if (classCount == 0) "None" else classCount.toString())
        Spacer(Modifier.height(Spacing.sm))
        StatusActionButton(u, lock, busy, long = true, onDeactivate = onDeactivate, onActivate = onActivate)
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(130.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

/** Same frame for every row on this page: title, up to two detail lines, something on the right. */
@Composable
private fun DetailCard(title: String, lines: List<String>, trailing: @Composable () -> Unit) {
    ForensimCard(modifier = Modifier.padding(bottom = Spacing.xs)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                lines.forEach {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            trailing()
        }
    }
}

internal fun initialsOf(u: AdminUser): String =
    u.fullName.ifBlank { u.email.orEmpty() }.split(' ', '.', '@').filter { it.isNotBlank() && it.first().isLetter() }
        .take(2).joinToString("") { it.first().uppercase() }.ifEmpty { "?" }
