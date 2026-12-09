package com.forensim.app.feature.admin

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.forensim.app.core.designsystem.Accent
import com.forensim.app.core.designsystem.AccentChip
import com.forensim.app.core.designsystem.AccentIconTile
import com.forensim.app.core.designsystem.Banner
import com.forensim.app.core.designsystem.DashboardStats
import com.forensim.app.core.designsystem.ForensimCard
import com.forensim.app.core.designsystem.PhIcons
import com.forensim.app.core.designsystem.Spacing
import com.forensim.app.core.designsystem.Tone
import com.forensim.app.core.designsystem.colors
import com.forensim.app.core.model.AuditEntry
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** What part of the system an audit entry is about; drives the filter chips, icon and colour. */
internal enum class AuditGroup(val label: String, val accent: Accent, val icon: ImageVector) {
    ACCOUNTS("Accounts", Accent.SKY, PhIcons.UserGear),
    CLASSES("Classes", Accent.TEAL, PhIcons.UsersThree),
    LESSONS("Subjects & lessons", Accent.INDIGO, PhIcons.BookOpenText),
    QUIZZES("Quizzes", Accent.ROSE, PhIcons.Exam),
    CASES("Cases & simulations", Accent.VIOLET, PhIcons.Detective),
    SETTINGS("Settings", Accent.AMBER, PhIcons.Gear),
    ;

    companion object {
        fun of(action: String): AuditGroup = when (action.substringBefore('.')) {
            "user" -> ACCOUNTS
            "class" -> CLASSES
            "lesson", "module" -> LESSONS
            "quiz" -> QUIZZES
            "case", "simulation" -> CASES
            else -> SETTINGS
        }
    }
}

/** An audit entry in plain words: what happened, who did it, and labelled details. */
internal data class AuditView(
    val group: AuditGroup,
    val headline: String,
    val actor: String,
    val actorRole: String?,
    val details: List<Pair<String, String>>,
    /** Account and settings changes are highlighted, since they affect who can use the system. */
    val important: Boolean,
)

private val zone: ZoneId get() = ZoneId.systemDefault()
private fun parse(iso: String) = runCatching { OffsetDateTime.parse(iso).atZoneSameInstant(zone) }.getOrNull()

internal fun describe(a: AuditEntry, d: AdminData): AuditView {
    val det = a.details as? JsonObject ?: JsonObject(emptyMap())
    fun s(key: String): String? = when (val v = det[key]) {
        null, JsonNull -> null
        is JsonPrimitive -> v.contentOrNull?.takeIf { it.isNotBlank() }
        else -> v.toString()
    }
    fun person(id: String?): String? = id?.let { uid -> d.users.firstOrNull { it.userId == uid }?.let { u -> u.fullName.ifBlank { u.email ?: "" } } }
        ?.takeIf { it.isNotBlank() }
    fun klass(id: String?): String? = id?.let { kid -> d.classes.firstOrNull { it.id == kid }?.name }
    fun roleWord(r: String?) = when (r?.lowercase()) { "admin" -> "administrator"; null -> "?"; else -> r.lowercase() }
    fun quizName() = s("title")?.let { "\"$it\"" } ?: "a quiz"

    val actorUser = d.users.firstOrNull { it.userId == a.actorId }
    val actor = actorUser?.let { it.fullName.ifBlank { it.email ?: "Unknown user" } } ?: "System (automatic)"
    val actorRole = actorUser?.role?.let { com.forensim.app.core.model.Role.from(it)?.label ?: it }
    val targetUser = person(a.objectId) ?: s("email") ?: "an account"
    val thisClass = klass(a.objectId) ?: klass(s("class_id")) ?: klass(s("class")) ?: s("name")

    val headline = when (a.action) {
        "user.create" -> "Created a ${roleWord(s("role"))} account for ${s("email") ?: targetUser}"
        "user.delete" -> "Deleted the account ${s("email") ?: targetUser}"
        "user.archive" -> "Archived $targetUser's account (can no longer sign in)"
        "user.restore" -> "Restored $targetUser's account"
        "user.role_change" -> "Changed $targetUser's role from ${roleWord(s("from_role"))} to ${roleWord(s("to_role"))}"
        "class.create" -> "Opened a new class" + (thisClass?.let { " $it" } ?: s("subject")?.let { " for $it" } ?: "")
        "class.delete" -> "Deleted the class ${thisClass ?: ""}".trim()
        "class.remove_student" -> "Removed ${person(s("student_id")) ?: "a student"} from ${thisClass ?: "a class"}"
        "class.approve_join" -> "Let ${person(s("student_id")) ?: "a student"} join ${thisClass ?: "a class"}"
        "class.decline_join" -> "Declined ${person(s("student_id")) ?: "a student"}'s request to join ${thisClass ?: "a class"}"
        "class.unlock_all" -> "Unlocked every lesson in ${thisClass ?: "a class"}"
        "class.lock_all" -> "Locked every lesson in ${thisClass ?: "a class"}"
        "lesson.upload_pdf" -> "Uploaded the PDF lesson ${s("title")?.let { "\"$it\"" } ?: ""}".trim()
        "lesson.publish" -> "Made a lesson visible to students"
        "lesson.unpublish" -> "Hid a lesson from students"
        "module.create" -> "Created the subject ${s("title") ?: ""}".trim()
        "module.publish" -> "Published the subject ${s("title") ?: ""}".trim()
        "module.unpublish" -> "Unpublished the subject ${s("title") ?: ""}".trim()
        "quiz.create" -> "Created the ${s("kind") ?: ""} quiz ${quizName()}".replace("  ", " ") + (thisClass?.let { " in $it" } ?: "")
        "quiz.delete" -> "Deleted the quiz ${quizName()}"
        "quiz.publish" -> "Opened a quiz to students"
        "quiz.unpublish" -> "Hid a quiz from students"
        "quiz.schedule" -> "Changed when a quiz opens and closes"
        "quiz.review_policy" -> "Changed when students may review their quiz answers"
        "quiz.assign_classes" -> "Shared a quiz with " + ((det["classes"] as? JsonArray)?.size?.let { "$it classes" } ?: "other classes")
        "quiz.remove_from_class" -> "Removed a built-in quiz from ${thisClass ?: "a class"}"
        "quiz.restore_to_class" -> "Put a built-in quiz back in ${thisClass ?: "a class"}"
        "case.create" -> "Generated a ${s("case_type")?.replace('_', ' ') ?: "crime-scene"} case" + (s("code")?.let { " (code $it)" } ?: "")
        "simulation.feedback_release" -> "Released simulation feedback to a student"
        "settings.update" -> when (a.objectId) {
            "system_notice" -> if (s("value") == null) "Cleared the system notice" else "Published a system notice to all users"
            "ai_daily_limit" -> "Set the AI tutor limit to ${s("value")} questions per user per day"
            else -> "Changed the setting ${a.objectId ?: ""}".trim()
        }
        else -> a.action.replace('.', ' ').replace('_', ' ').replaceFirstChar { it.uppercase() }
    }

    val details = buildList {
        det.forEach { (key, v) ->
            val label = when (key) {
                "kind" -> "Type"; "title" -> "Title"; "name" -> "Name"; "email" -> "E-mail"
                "questions" -> "Questions"; "available_from" -> "Opens"; "available_until" -> "Closes"
                "code" -> "Code"; "subject" -> "Subject"; "graded" -> "Graded"; "victim" -> "Victim"
                "red_herrings" -> "Decoy items"; "case_type" -> "Case type"; "policy" -> "Answer review"
                "role" -> "Role"; "from_role" -> "Old role"; "to_role" -> "New role"
                "from_status" -> "Old status"; "to_status" -> "New status"; "value" -> "Value"; "count" -> "Students"
                "class_id", "class" -> "Class"; "student_id" -> "Student"; "classes" -> "Classes"
                else -> key.replace('_', ' ').replaceFirstChar { it.uppercase() }
            }
            val text: String? = when {
                key == "class_id" || key == "class" -> klass(s(key))
                key == "student_id" -> person(s(key))
                key == "classes" -> (v as? JsonArray)?.mapNotNull { klass((it as? JsonPrimitive)?.contentOrNull) }?.joinToString(", ")?.ifBlank { null }
                key == "available_from" || key == "available_until" -> s(key)?.let { iso ->
                    parse(iso)?.format(DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a")) ?: iso }
                key == "policy" -> when (s(key)) {
                    "never" -> "Never"; "after_submit" -> "Right after submitting"; "after_close" -> "After the quiz closes"; else -> s(key)
                }
                (v as? JsonPrimitive)?.booleanOrNull != null -> if ((v as JsonPrimitive).booleanOrNull == true) "Yes" else "No"
                key.endsWith("_id") || key == "path" -> null
                else -> s(key)?.replaceFirstChar { it.uppercase() }
            }
            if (!text.isNullOrBlank()) add(label to text)
        }
    }
    val group = AuditGroup.of(a.action)
    return AuditView(group, headline, actor, actorRole, details,
        important = group == AuditGroup.ACCOUNTS || group == AuditGroup.SETTINGS || a.action.endsWith(".delete"))
}

private fun dayLabel(day: LocalDate): String {
    val today = LocalDate.now(zone)
    return when (day) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> day.format(DateTimeFormatter.ofPattern(if (day.year == today.year) "EEEE, d MMMM" else "EEEE, d MMMM yyyy"))
    }
}

/** Audit tab: explanation, summary numbers, category filter, then entries grouped by day. */
internal fun LazyListScope.auditItems(d: AdminData, filter: AuditGroup?, onFilter: (AuditGroup?) -> Unit) {
    val views = d.audit.map { it to describe(it, d) }
    val now = OffsetDateTime.now()
    item("audit-intro") {
        Banner("Every important change is recorded here automatically: who did it, what changed and when. " +
            "Entries can't be edited or deleted, so this is the system's tamper-proof history.", Tone.NEUTRAL, PhIcons.ShieldCheck)
        Spacer(Modifier.height(Spacing.sm))
        val week = d.audit.filter { e -> parse(e.createdAt)?.toOffsetDateTime()?.isAfter(now.minusDays(7)) == true }
        DashboardStats(
            "Today" to d.audit.count { e -> parse(e.createdAt)?.toLocalDate() == LocalDate.now(zone) }.toString(),
            "Last 7 days" to week.size.toString(),
            "People active" to week.mapNotNull { it.actorId }.distinct().size.toString(),
        )
        Spacer(Modifier.height(Spacing.md))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            FilterPill("All · ${views.size}", Accent.MAROON, PhIcons.ClockCounterClockwise, filter == null) { onFilter(null) }
            AuditGroup.entries.forEach { g ->
                val n = views.count { it.second.group == g }
                if (n > 0) FilterPill("${g.label} · $n", g.accent, g.icon, filter == g) { onFilter(if (filter == g) null else g) }
            }
        }
    }
    val shown = views.filter { filter == null || it.second.group == filter }
    if (shown.isEmpty()) item("audit-empty") {
        Spacer(Modifier.height(Spacing.md))
        Banner(if (filter == null) "Nothing has been recorded yet." else "No ${filter.label.lowercase()} changes recorded.", Tone.NEUTRAL)
    }
    shown.groupBy { parse(it.first.createdAt)?.toLocalDate() }.forEach { (day, entries) ->
        item("audit-day-$day") {
            Text(day?.let(::dayLabel) ?: "Unknown date", style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(top = Spacing.md, bottom = Spacing.xs))
        }
        items(entries, key = { "audit-" + it.first.id }) { (a, v) -> AuditCard(a, v) }
    }
}

@Composable
private fun FilterPill(text: String, accent: Accent, icon: ImageVector, on: Boolean, onClick: () -> Unit) {
    val c = accent.colors()
    Surface(
        onClick = onClick, shape = CircleShape,
        color = if (on) c.content else c.container,
        contentColor = if (on) MaterialTheme.colorScheme.surface else c.content,
        modifier = Modifier.semantics { selected = on },
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
            Text(text, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun AuditCard(a: AuditEntry, v: AuditView) {
    var open by rememberSaveable(a.id) { mutableStateOf(false) }
    val time = parse(a.createdAt)?.format(DateTimeFormatter.ofPattern("h:mm a")) ?: ""
    val hl = v.group.accent.colors()
    ForensimCard(
        modifier = Modifier.padding(bottom = Spacing.xs).animateContentSize(),
        onClick = if (v.details.isNotEmpty()) ({ open = !open }) else null,
        containerColor = if (v.important) hl.card else MaterialTheme.colorScheme.surfaceContainer,
        borderColor = if (v.important) hl.border else MaterialTheme.colorScheme.outlineVariant,
    ) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            AccentIconTile(v.group.icon, v.group.accent, size = 40.dp)
            Column(Modifier.weight(1f)) {
                Text(v.headline, style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("by ${v.actor}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f, fill = false), maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    v.actorRole?.let {
                        Spacer(Modifier.width(6.dp))
                        AccentChip(it, when (it.lowercase()) { "professor" -> Accent.VIOLET; "administrator", "admin" -> Accent.AMBER; else -> Accent.SKY })
                    }
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(time, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (v.details.isNotEmpty()) Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = if (open) "Hide details" else "Show details", tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp))
            }
        }
        if (open) {
            Spacer(Modifier.height(Spacing.sm))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(Spacing.xs))
            v.details.forEach { (k, value) ->
                Row(Modifier.padding(vertical = 2.dp)) {
                    Text(k, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(110.dp))
                    Text(value, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}
