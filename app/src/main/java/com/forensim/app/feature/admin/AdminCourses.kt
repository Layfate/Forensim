package com.forensim.app.feature.admin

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
internal fun LazyListScope.courseItems(d: AdminData) {
    val studentsIn = d.enrollments.groupBy { it.classId }.mapValues { (_, e) -> e.map { it.studentId }.toSet() }
    val quizzesIn = d.quizLinks.groupingBy { it.classId }.eachCount()
    val lessonsIn = d.lessonSubjects.groupingBy { it.moduleId }.eachCount()

    item("courses-how") {
        HowItFits()
        Spacer(Modifier.height(Spacing.md))
    }
    if (d.courses.isEmpty()) item("courses-empty") { Banner("No courses yet.", Tone.NEUTRAL) }

    d.courses.forEach { course ->
        val classes = d.classes.filter { it.courseId == course.id }
        val modules = d.modules.filter { it.courseId == course.id }.sortedBy { it.position }
        val professors = classes.mapNotNull { it.professorId }.toSet()
        val students = classes.flatMap { studentsIn[it.id].orEmpty() }.toSet()
        item("course-" + course.id) {
            AccentCard(Accent.MAROON, contentPadding = androidx.compose.foundation.layout.PaddingValues(Spacing.md)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    AccentIconTile(PhIcons.GraduationCap, Accent.MAROON, size = 48.dp)
                    Column(Modifier.weight(1f)) {
                        Text("COURSE", style = MaterialTheme.typography.labelSmall, color = Accent.MAROON.colors().content)
                        Text(course.title, style = MaterialTheme.typography.titleMedium)
                        course.institution?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    AccentChip(if (course.state == "active") "Active" else course.state.replaceFirstChar { it.uppercase() },
                        if (course.state == "active") Accent.EMERALD else Accent.ROSE)
                }
                if (course.description.isNotBlank()) {
                    Spacer(Modifier.height(Spacing.sm))
                    Text(course.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(Spacing.sm))
            DashboardStats(
                "Subjects" to (if (modules.isNotEmpty()) modules.size else classes.mapNotNull { it.moduleId }.distinct().size).toString(),
                "Classes" to classes.size.toString(),
                "Professors" to professors.size.toString(),
                "Students" to students.size.toString(),
            )
            SectionHeader("Subjects in this course")
        }
        if (modules.isEmpty()) item("course-nomods-" + course.id) {
            Banner("No subjects found for this course.", Tone.NEUTRAL)
        }
        items(modules, key = { "subject-" + it.id }) { m ->
            SubjectCard(
                m, Accent.at(m.position), lessonsIn[m.id] ?: 0,
                classes.filter { it.moduleId == m.id }.sortedBy { it.name.lowercase() },
                d, studentsIn, quizzesIn,
            )
            Spacer(Modifier.height(Spacing.sm))
        }
        val loose = classes.filter { k -> modules.none { it.id == k.moduleId } }
        if (loose.isNotEmpty() && modules.isNotEmpty()) item("course-loose-" + course.id) {
            SectionHeader("Classes without a subject")
            loose.forEach { k -> ClassRow(k, d, studentsIn[k.id]?.size ?: 0, quizzesIn[k.id] ?: 0) }
        }
    }
}

/** Three-step explanation of course → subject → class, for anyone new to the admin side. */
@Composable
private fun HowItFits() {
    ForensimCard {
        Text("How courses are organised", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(Spacing.sm))
        Step(1, Accent.MAROON, "Course", "The whole program, for example Forensic Science for Criminology.")
        Step(2, Accent.INDIGO, "Subject", "One forensic topic in the course, with its own lessons and built-in quizzes.")
        Step(3, Accent.TEAL, "Class", "A section a professor opens for a subject (4A, 3A …). Students join it with its join code.")
    }
}

@Composable
private fun Step(n: Int, accent: Accent, title: String, body: String) {
    val c = accent.colors()
    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Box(Modifier.size(24.dp).clip(RoundedCornerShape(8.dp)).background(c.container), contentAlignment = Alignment.Center) {
            Text("$n", style = MaterialTheme.typography.labelMedium, color = c.content, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.labelLarge)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SubjectCard(
    m: LearningModule,
    accent: Accent,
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
            AccentIconTile(moduleIcon(m.slug), accent, size = 44.dp)
            Column(Modifier.weight(1f)) {
                Text(m.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    listOf(
                        "$lessons lesson${if (lessons == 1) "" else "s"}",
                        "${classes.size} class${if (classes.size == 1) "" else "es"}",
                        "$students student${if (students == 1) "" else "s"}",
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            AccentChip(if (m.published) "Published" else "Hidden", if (m.published) Accent.EMERALD else Accent.ROSE)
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
            AccentIconTile(PhIcons.UsersThree, Accent.TEAL, size = 32.dp)
            Spacer(Modifier.width(Spacing.sm))
            Column(Modifier.weight(1f)) {
                Text(section, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    (prof?.fullName?.ifBlank { prof.email } ?: "No professor assigned") +
                        (if (prof != null && prof.status != "active") " (archived)" else "") +
                        (k.term?.let { " · $it" } ?: ""),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        FlowRow(Modifier.padding(start = 40.dp, top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            AccentChip("Code ${k.joinCode}", Accent.INDIGO)
            AccentChip("$students student${if (students == 1) "" else "s"}", Accent.SKY)
            AccentChip("$quizzes quiz${if (quizzes == 1) "" else "zes"}", Accent.ROSE)
            AccentChip(
                when {
                    !k.joinOpen -> "Joining closed"
                    k.requireApproval -> "Needs approval"
                    else -> "Anyone can join"
                },
                if (!k.joinOpen) Accent.MAROON else if (k.requireApproval) Accent.AMBER else Accent.EMERALD,
            )
        }
    }
}
