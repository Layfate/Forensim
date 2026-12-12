package com.forensim.app.feature.admin

import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.forensim.app.core.designsystem.Accent
import com.forensim.app.core.designsystem.AccentCard
import com.forensim.app.core.designsystem.AccentChip
import com.forensim.app.core.designsystem.AccentIconTile
import com.forensim.app.core.designsystem.Banner
import com.forensim.app.core.designsystem.NeutralChip
import com.forensim.app.core.designsystem.DashboardStats
import com.forensim.app.core.designsystem.ForensimCard
import com.forensim.app.core.designsystem.PhIcons
import com.forensim.app.core.designsystem.SectionHeader
import com.forensim.app.core.designsystem.Spacing
import com.forensim.app.core.designsystem.Tone
import com.forensim.app.core.designsystem.colors
import com.forensim.app.core.designsystem.moduleIcon
import com.forensim.app.core.model.CourseClass
import com.forensim.app.core.model.LearningModule

/**
 * Courses tab: course → subjects → class sections, with what each level is for, who teaches it
 * and how many students, lessons and quizzes it has.
 */
internal fun LazyListScope.courseItems(d: AdminData, onOpenStudent: (String) -> Unit) {
    val studentsIn = d.enrollments.groupBy { it.classId }.mapValues { (_, e) -> e.map { it.studentId }.toSet() }
    val quizzesIn = d.quizLinks.groupingBy { it.classId }.eachCount()
    val lessonsIn = d.lessonSubjects.groupingBy { it.moduleId }.eachCount()

    if (d.courses.isEmpty()) item("courses-empty") { Banner("No courses yet.", Tone.NEUTRAL) }

    d.courses.forEach { course ->
        val classes = d.classes.filter { it.courseId == course.id }
        val modules = d.modules.filter { it.courseId == course.id }.sortedBy { it.position }
        val professors = classes.mapNotNull { it.professorId }.toSet()
        val students = classes.flatMap { studentsIn[it.id].orEmpty() }.toSet()
        item("course-" + course.id) {
            // Only the course name as a heading (needed when there is more than one course).
            if (d.courses.size > 1) SectionHeader(course.title)
            DashboardStats(
                "Subjects" to (if (modules.isNotEmpty()) modules.size else classes.mapNotNull { it.moduleId }.distinct().size).toString(),
                "Classes" to classes.size.toString(),
                "Professors" to professors.size.toString(),
                "Students" to students.size.toString(),
                colored = false,
            )
            SectionHeader("Subjects in this course")
        }
        if (modules.isEmpty()) item("course-nomods-" + course.id) {
            Banner("No subjects found for this course.", Tone.NEUTRAL)
        }
        items(modules, key = { "subject-" + it.id }) { m ->
            SubjectCard(
                m, lessonsIn[m.id] ?: 0,
                classes.filter { it.moduleId == m.id }.sortedBy { it.name.lowercase() },
                d, studentsIn, quizzesIn,
            )
            Spacer(Modifier.height(Spacing.sm))
        }
        val loose = classes.filter { k -> modules.none { it.id == k.moduleId } }
        if (loose.isNotEmpty() && modules.isNotEmpty()) item("course-loose-" + course.id) {
            SectionHeader("Classes without a subject")
            ForensimCard { loose.forEach { k -> ClassRow(k, d, studentsIn[k.id]?.size ?: 0, quizzesIn[k.id] ?: 0) } }
        }
        // Everyone enrolled in this course, with the class sections they are in.
        val people = d.users.filter { it.userId in students }.sortedBy { it.fullName.ifBlank { it.email.orEmpty() }.lowercase() }
        val classesOf = classes.flatMap { k -> studentsIn[k.id].orEmpty().map { it to k.name } }
            .groupBy({ it.first }, { it.second })
        item("course-students-" + course.id) {
            Spacer(Modifier.height(Spacing.xs))
            SectionHeader("Students in this course (${people.size})")
            if (people.isEmpty()) Banner("No students have joined a class in this course yet.", Tone.NEUTRAL)
            else Text("Tap a student to see their classes, quiz results and cases.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = Spacing.sm))
        }
        items(people, key = { "course-${course.id}-student-" + it.userId }) { u ->
            CourseStudentCard(u, classesOf[u.userId].orEmpty().sorted()) { onOpenStudent(u.userId) }
        }
    }
}


@Composable
private fun SubjectCard(
    m: LearningModule,
    lessons: Int,
    classes: List<CourseClass>,
    d: AdminData,
    studentsIn: Map<String, Set<String>>,
    quizzesIn: Map<String, Int>,
) {
    var open by rememberSaveable(m.id) { mutableStateOf(false) }
    val students = classes.flatMap { studentsIn[it.id].orEmpty() }.toSet().size
    ForensimCard(modifier = Modifier.animateContentSize(), onClick = { open = !open }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Column(Modifier.weight(1f)) {
                Text(m.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOf(
                        "$lessons lesson${if (lessons == 1) "" else "s"}",
                        "${classes.size} class${if (classes.size == 1) "" else "es"}",
                        "$students student${if (students == 1) "" else "s"}",
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            NeutralChip(if (m.published) "Published" else "Hidden")
            Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = if (open) "Hide classes" else "Show classes",
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (open) {
            if (m.summary.isNotBlank()) {
                Spacer(Modifier.height(Spacing.sm))
                Text(m.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(Spacing.sm))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            if (classes.isEmpty()) {
                Text("No professor has opened a class for this subject yet.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = Spacing.sm))
            } else {
                classes.forEach { k -> ClassRow(k, d, studentsIn[k.id]?.size ?: 0, quizzesIn[k.id] ?: 0) }
            }
        }
    }
}

/** One class section: name, professor, join code and how students get in. */
@Composable
private fun ClassRow(k: CourseClass, d: AdminData, students: Int, quizzes: Int) {
    val prof = d.users.firstOrNull { it.userId == k.professorId }
    val section = k.name.substringAfter(" · ", k.name)
    Column(Modifier.fillMaxWidth().padding(top = Spacing.sm)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(section, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    (prof?.fullName?.ifBlank { prof.email } ?: "No professor assigned") +
                        (if (prof != null && prof.status != "active") " (inactive)" else "") +
                        (k.term?.let { " · $it" } ?: ""),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            NeutralChip("Code ${k.joinCode}")
            NeutralChip("$students student${if (students == 1) "" else "s"}")
            NeutralChip("$quizzes quiz${if (quizzes == 1) "" else "zes"}")
            NeutralChip(
                when {
                    !k.joinOpen -> "Joining closed"
                    k.requireApproval -> "Needs approval"
                    else -> "Anyone can join"
                },
            )
        }
    }
}

/** A student in the course: initials, name, email, their class sections; opens the student page. */
@Composable
private fun CourseStudentCard(u: com.forensim.app.core.model.AdminUser, classes: List<String>, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    ForensimCard(onClick = onClick, modifier = Modifier.padding(bottom = Spacing.sm)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Box(Modifier.size(48.dp).clip(androidx.compose.foundation.shape.CircleShape).background(cs.surfaceContainerHighest),
                contentAlignment = Alignment.Center) { Text(initialsOf(u), style = MaterialTheme.typography.titleSmall) }
            Column(Modifier.weight(1f)) {
                Text(u.fullName.ifBlank { "(no name)" }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(u.email.orEmpty(), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                Text(classes.joinToString(" · ").ifBlank { "No class" }, style = MaterialTheme.typography.labelMedium,
                    color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(androidx.compose.material.icons.Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = "Open student page",
                tint = cs.onSurfaceVariant)
        }
    }
}
