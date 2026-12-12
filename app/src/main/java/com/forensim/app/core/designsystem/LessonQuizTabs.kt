package com.forensim.app.core.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.forensim.app.R
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Sections of a subject class page. Chat opens its own screen, so it isn't one of these. */
enum class ClassSection { STUDENTS, LESSONS, QUIZZES }

/**
 * Subject class navigation, two rows:
 *   Chats | Students      (Students only for the professor; students get Chats full width)
 *   Lessons | Quizzes
 * Chats opens the class chat; the others switch which list the page shows. A red dot on Students
 * means join requests are waiting.
 */
@Composable
fun ClassSectionTabs(
    section: ClassSection,
    lessons: Int,
    quizzes: Int,
    onSelect: (ClassSection) -> Unit,
    onOpenChat: (() -> Unit)?,
    students: Int? = null,
    pendingRequests: Int = 0,
    modifier: Modifier = Modifier,
) {
    val chats = stringResource(R.string.chats)
    val studentsLabel = stringResource(R.string.students)
    val lessonsLabel = stringResource(R.string.lessons)
    val quizzesLabel = stringResource(R.string.quizzes)
    val waiting = pluralStringResource(R.plurals.join_requests_waiting, pendingRequests, pendingRequests)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        // Side by side when two fit; one per row, full width, on a narrow screen or with large
        // text, so labels and counts are never cut off.
        val stacked = tight(maxWidth)
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            if (onOpenChat != null || students != null) {
                AdaptiveRow(stacked) { m ->
                    onOpenChat?.let { open ->
                        TabButton(chats, null, Icons.Outlined.Forum, selected = false, m, arrow = true, onClick = open)
                    }
                    students?.let { n ->
                        TabButton(studentsLabel, n, Icons.Outlined.Group, selected = section == ClassSection.STUDENTS, m,
                            alert = pendingRequests > 0, alertLabel = waiting) {
                            onSelect(ClassSection.STUDENTS)
                        }
                    }
                }
            }
            AdaptiveRow(stacked, Modifier.selectableGroup()) { m ->
                TabButton(lessonsLabel, lessons, Icons.AutoMirrored.Outlined.MenuBook, selected = section == ClassSection.LESSONS, m) {
                    onSelect(ClassSection.LESSONS)
                }
                TabButton(quizzesLabel, quizzes, Icons.Outlined.Quiz, selected = section == ClassSection.QUIZZES, m) {
                    onSelect(ClassSection.QUIZZES)
                }
            }
        }
    }
}

/**
 * True when two controls side by side would be too narrow for their label and count: each needs
 * about 150 dp at normal text size, growing with the text size setting.
 */
@Composable
internal fun tight(width: androidx.compose.ui.unit.Dp): Boolean {
    val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
    return width / 2 < 150.dp * scale
}

/** A row of equal controls, or a column of full-width ones when [stacked]. */
@Composable
private fun AdaptiveRow(stacked: Boolean, modifier: Modifier = Modifier, content: @Composable (Modifier) -> Unit) {
    if (stacked) {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) { content(Modifier.fillMaxWidth()) }
    } else {
        Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) { content(Modifier.weight(1f)) }
    }
}

/** Lessons | Quizzes only (kept for screens without chat or a roster). */
@Composable
fun LessonQuizTabs(showQuizzes: Boolean, lessons: Int, quizzes: Int, onSelect: (quizzes: Boolean) -> Unit, modifier: Modifier = Modifier) {
    ClassSectionTabs(if (showQuizzes) ClassSection.QUIZZES else ClassSection.LESSONS, lessons, quizzes,
        onSelect = { onSelect(it == ClassSection.QUIZZES) }, onOpenChat = null, modifier = modifier)
}

@Composable
private fun TabButton(
    label: String,
    count: Int?,
    icon: ImageVector,
    selected: Boolean,
    modifier: Modifier,
    arrow: Boolean = false,
    alert: Boolean = false,
    alertLabel: String? = null,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val interaction = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Box(modifier) {
        Surface(
            selected = selected,
            onClick = onClick,
            interactionSource = interaction,
            shape = RoundedCornerShape(12.dp),
            color = if (selected) cs.primary else cs.surfaceContainer,
            contentColor = if (selected) cs.onPrimary else cs.onSurface,
            border = if (selected) null else BorderStroke(1.dp, cs.outlineVariant),
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).pressScale(interaction, PressScale.CARD).semantics {
                role = if (arrow) Role.Button else Role.Tab
                alertLabel?.takeIf { alert }?.let { contentDescription = "$label, $it" }
            },
        ) {
            Row(Modifier.padding(horizontal = Spacing.md, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(Spacing.sm))
                Text(label, style = MaterialTheme.typography.titleMedium)
                if (count != null) {
                    Spacer(Modifier.width(Spacing.sm))
                    Surface(shape = CircleShape, color = if (selected) cs.onPrimary else cs.surfaceContainerHighest,
                        contentColor = if (selected) cs.primary else cs.onSurfaceVariant) {
                        Text("$count", style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = TabularNumbers),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
                    }
                }
                if (arrow) {
                    Spacer(Modifier.width(Spacing.xs))
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null, modifier = Modifier.size(16.dp),
                        tint = cs.onSurfaceVariant)
                }
            }
        }
        if (alert) {
            Box(Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 8.dp).size(10.dp).background(cs.error, CircleShape))
        }
    }
}

/**
 * Graded | Practice switch above a quiz list: a compact two-part control, lighter than the class
 * tabs above it so it reads as a filter inside the Quizzes section.
 */
@Composable
fun QuizKindTabs(graded: Boolean, gradedCount: Int, practiceCount: Int, onSelect: (graded: Boolean) -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val gradedLabel = stringResource(R.string.quiz_kind_graded)
    val practiceLabel = stringResource(R.string.quiz_kind_practice)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val box = Modifier.fillMaxWidth().background(cs.surfaceContainerHighest, RoundedCornerShape(12.dp)).padding(4.dp).selectableGroup()
        if (tight(maxWidth)) {
            Column(box, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                KindSegment(gradedLabel, gradedCount, selected = graded, Modifier.fillMaxWidth()) { onSelect(true) }
                KindSegment(practiceLabel, practiceCount, selected = !graded, Modifier.fillMaxWidth()) { onSelect(false) }
            }
        } else {
            Row(box, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                KindSegment(gradedLabel, gradedCount, selected = graded, Modifier.weight(1f)) { onSelect(true) }
                KindSegment(practiceLabel, practiceCount, selected = !graded, Modifier.weight(1f)) { onSelect(false) }
            }
        }
    }
}

@Composable
private fun KindSegment(label: String, count: Int, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        selected = selected,
        onClick = onClick,
        shape = RoundedCornerShape(9.dp),
        color = if (selected) cs.surface else androidx.compose.ui.graphics.Color.Transparent,
        contentColor = if (selected) cs.onSurface else cs.onSurfaceVariant,
        border = if (selected) BorderStroke(1.dp, cs.outlineVariant) else null,
        modifier = modifier.heightIn(min = 44.dp).semantics { role = Role.Tab; contentDescription = "$label quizzes, $count" },
    ) {
        Row(Modifier.padding(horizontal = Spacing.sm, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center) {
            Text(label, style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Medium))
            Spacer(Modifier.width(6.dp))
            Text("$count", style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = TabularNumbers),
                color = if (selected) cs.onSurfaceVariant else cs.outline)
        }
    }
}
