package com.forensim.app.feature.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.forensim.app.core.designsystem.Banner
import com.forensim.app.core.designsystem.ForensimCard
import com.forensim.app.core.designsystem.OutlinedTextField
import com.forensim.app.core.designsystem.SectionHeader
import com.forensim.app.core.designsystem.Spacing
import com.forensim.app.core.designsystem.TextButton
import com.forensim.app.core.designsystem.Tone
import com.forensim.app.core.model.WeeklyActivity
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

// ----------------------------------------------------------------------------- weekly activity

private enum class Metric(val label: String, val value: (WeeklyActivity) -> Int) {
    ACTIVE("Active students", { it.activeStudents }),
    QUIZZES("Quiz attempts", { it.quizAttempts }),
    CASES("Simulation runs", { it.simulationRuns }),
    LESSONS("Lessons done", { it.lessonsCompleted }),
    AI("AI tutor", { it.aiRequests }),
    SIGNUPS("New accounts", { it.newAccounts }),
}

private fun weekLabel(iso: String): String =
    runCatching { LocalDate.parse(iso).format(DateTimeFormatter.ofPattern("MMM d", Locale.US)) }.getOrDefault(iso)

/** Bar chart of one activity measure per week (last 8 weeks), with chips to switch the measure. */
@Composable
internal fun WeeklyActivitySection(weeks: List<WeeklyActivity>) {
    if (weeks.isEmpty()) return
    var metric by rememberSaveable { mutableStateOf(Metric.ACTIVE) }
    val cs = MaterialTheme.colorScheme
    SectionHeader("Activity · last ${weeks.size} weeks")
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Metric.entries.forEach { m -> FilterChip(selected = metric == m, onClick = { metric = m }, label = { Text(m.label) }) }
    }
    Spacer(Modifier.height(Spacing.xs))
    val values = weeks.map(metric.value)
    val max = (values.maxOrNull() ?: 0).coerceAtLeast(1)
    ForensimCard {
        Text("${metric.label} per week (weeks start on Monday). This week so far: ${values.last()}.",
            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        Spacer(Modifier.height(Spacing.sm))
        Row(Modifier.fillMaxWidth().height(160.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Bottom) {
            weeks.zip(values).forEachIndexed { i, (w, v) ->
                Column(Modifier.weight(1f).fillMaxHeight()
                    .semantics { contentDescription = "Week of ${weekLabel(w.weekStart)}: $v" },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                    Text("$v", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                    Spacer(Modifier.height(2.dp))
                    val share = v.toFloat() / max
                    Box(Modifier.fillMaxWidth().fillMaxHeight(0.8f * share + 0.01f)
                        .background(if (i == weeks.lastIndex) cs.primary else cs.primary.copy(alpha = 0.55f),
                            RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)))
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            weeks.forEach { w ->
                Text(weekLabel(w.weekStart), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant,
                    textAlign = TextAlign.Center, maxLines = 2, modifier = Modifier.weight(1f))
            }
        }
    }
}

// ----------------------------------------------------------------------------- report export

private fun cell(v: Any?): String {
    val s = v?.toString() ?: ""
    return if (s.any { it == ',' || it == '"' || it == '\n' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
}

/** Everything on the Stats tab plus each class, as one CSV (opens in Excel / Google Sheets). */
internal fun adminReportCsv(d: AdminData, now: ZonedDateTime = ZonedDateTime.now()): String = buildString {
    val s = d.stats
    fun row(vararg v: Any?) = appendLine(v.joinToString(",") { cell(it) })
    row("ForenSim platform report")
    row("Generated", now.format(DateTimeFormatter.ofPattern("MMM d, yyyy h:mm a", Locale.US)))
    appendLine()
    row("Accounts")
    row("Students", s["students"] ?: 0)
    row("Professors", s["professors"] ?: 0)
    row("Administrators", s["admins"] ?: 0)
    appendLine()
    row("Course activity (all time)")
    row("Classes", s["classes"] ?: 0)
    row("Published modules", s["published_modules"] ?: 0)
    row("Quiz attempts", s["quiz_attempts"] ?: 0)
    row("Simulation runs", s["simulation_attempts"] ?: 0)
    appendLine()
    row("AI tutor (last 7 days)")
    row("Requests", s["ai_requests_7d"] ?: 0)
    row("Blocked", s["ai_blocked_7d"] ?: 0)
    if (d.weekly.isNotEmpty()) {
        appendLine()
        row("Weekly activity")
        row("Week starting", "Active students", "New accounts", "Quiz attempts", "Simulation runs", "Lessons done", "AI tutor requests")
        d.weekly.forEach { w -> row(w.weekStart, w.activeStudents, w.newAccounts, w.quizAttempts, w.simulationRuns, w.lessonsCompleted, w.aiRequests) }
    }
    if (d.classes.isNotEmpty()) {
        appendLine()
        row("Classes")
        row("Subject", "Class", "Term", "Professor", "Students", "Waiting for approval")
        val names = d.users.associate { it.userId to it.fullName.ifBlank { it.email.orEmpty() } }
        d.classes.sortedBy { it.name.lowercase() }.forEach { k ->
            val subject = d.modules.firstOrNull { it.id == k.moduleId }?.title ?: d.courses.firstOrNull { it.id == k.courseId }?.title.orEmpty()
            val members = d.enrollments.filter { it.classId == k.id }
            row(subject, k.name, k.term.orEmpty(), k.professorId?.let(names::get).orEmpty(),
                members.count { it.status == "active" }, members.count { it.status == "pending" })
        }
    }
}

/** "Download report" for the Stats tab: saves [adminReportCsv] where the admin chooses. */
@Composable
internal fun DownloadReportButton(d: AdminData, onResult: (String) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val save = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        onResult(runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
                out.write(adminReportCsv(d).toByteArray(Charsets.UTF_8))
            } ?: error("no stream")
            "Report downloaded."
        }.getOrElse { "Couldn't save the report. Try again." })
    }
    androidx.compose.material3.OutlinedButton(
        onClick = { save.launch("ForenSim report ${LocalDate.now()}.csv") },
        modifier = Modifier.fillMaxWidth().heightIn(min = Spacing.touchTarget),
    ) {
        Icon(Icons.Outlined.Download, contentDescription = null)
        Spacer(Modifier.padding(start = Spacing.xs))
        Text("Download report (CSV)")
    }
}

// ----------------------------------------------------------------------------- add several professors

/** One line of the list the admin pasted or picked. */
data class NewStaffRow(val name: String, val email: String)

/** Result of creating one account; [password] is the generated temporary password. */
data class BulkResult(val name: String, val email: String, val password: String, val error: String?)

private val EMAIL = Regex("""^[^@\s]+@[^@\s]+\.[^@\s]+$""")

/**
 * Reads "Full name, Email" lines (either order; comma, semicolon or tab). Skips a header line and
 * blank lines. Returns the rows and the lines it couldn't read.
 */
internal fun parseStaffList(text: String): Pair<List<NewStaffRow>, List<String>> {
    val rows = mutableListOf<NewStaffRow>()
    val bad = mutableListOf<String>()
    text.lineSequence().map { it.trim().removePrefix(Char(0xFEFF).toString()) }.filter { it.isNotEmpty() }.forEach { line ->
        val parts = line.split(',', ';', '\t').map { it.trim().trim('"').trim() }.filter { it.isNotEmpty() }
        val email = parts.firstOrNull { EMAIL.matches(it) }
        val name = parts.filter { it != email }.joinToString(" ")
        when {
            email == null && parts.any { it.equals("email", true) || it.equals("e-mail", true) } -> Unit // header
            email == null || name.length < 2 -> bad += line
            rows.any { it.email.equals(email, true) } -> Unit // duplicate line
            else -> rows += NewStaffRow(name, email.lowercase())
        }
    }
    return rows to bad
}

/** A temporary password that meets the staff policy (10+ chars, upper, lower, digit, symbol). */
internal fun temporaryPassword(random: java.security.SecureRandom = java.security.SecureRandom()): String {
    val upper = "ABCDEFGHJKLMNPQRSTUVWXYZ"; val lower = "abcdefghijkmnopqrstuvwxyz"; val digits = "23456789"; val symbols = "!@#$%*?"
    val all = upper + lower + digits + symbols
    val chars = mutableListOf(upper.random(random), lower.random(random), digits.random(random), symbols.random(random))
    repeat(8) { chars += all.random(random) }
    chars.shuffle(random)
    return chars.joinToString("")
}

private fun String.random(r: java.security.SecureRandom) = this[r.nextInt(length)]

private fun accountListCsv(results: List<BulkResult>) = buildString {
    appendLine("Full name,Email,Temporary password,Result")
    results.forEach { r -> appendLine(listOf(r.name, r.email, if (r.error == null) r.password else "", r.error ?: "Created").joinToString(",") { cell(it) }) }
}

/** Paste or pick a list of professors; creates each account with its own temporary password. */
@Composable
internal fun BulkProfessorsDialog(vm: AdminViewModel, onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var text by rememberSaveable { mutableStateOf("") }
    val (rows, bad) = remember(text) { parseStaffList(text) }
    val results = vm.bulkResults
    val running = vm.bulkRunning
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } }
            .getOrNull()?.let { text = it }
    }
    var saved by remember { mutableStateOf<String?>(null) }
    val save = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        saved = runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
                out.write(accountListCsv(results.orEmpty()).toByteArray(Charsets.UTF_8))
            } ?: error("no stream")
            "Saved. Share each password privately, then delete the file."
        }.getOrElse { "Couldn't save the file. Try again." }
    }
    val finished = results != null && !running
    AlertDialog(
        onDismissRequest = { if (!running) { vm.clearBulk(); onDismiss() } },
        title = { Text("Add several professors") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                if (results == null) {
                    Text("One professor per line: full name and email, separated by a comma. You can also pick a CSV file saved from Excel or Google Sheets.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(text, { text = it }, label = { Text("Professors") },
                        placeholder = { Text("Maria Santos, maria.santos@school.edu\nJuan Cruz, juan.cruz@school.edu") },
                        minLines = 4, modifier = Modifier.fillMaxWidth())
                    TextButton(onClick = { pick.launch(arrayOf("text/*", "text/csv", "text/comma-separated-values", "application/vnd.ms-excel")) }) {
                        Text("Pick a CSV file")
                    }
                    if (rows.isNotEmpty()) Text("${rows.size} professor account(s) will be created, each with its own temporary password.",
                        style = MaterialTheme.typography.bodyMedium)
                    if (bad.isNotEmpty()) Banner("Skipped ${bad.size} line(s) without a name and a valid email: " +
                        bad.take(3).joinToString("; ") + if (bad.size > 3) "…" else "", Tone.ATTENTION)
                } else {
                    val done = results.size
                    val ok = results.count { it.error == null }
                    if (running) {
                        Text("Creating accounts… $done of ${vm.bulkTotal}", style = MaterialTheme.typography.bodyMedium)
                        LinearProgressIndicator(progress = { done.toFloat() / vm.bulkTotal.coerceAtLeast(1) }, modifier = Modifier.fillMaxWidth())
                    } else {
                        Text("Created $ok of ${results.size} account(s).", style = MaterialTheme.typography.titleSmall)
                        Text("Save the account list now: it's the only place the temporary passwords are shown. Each professor can change theirs after signing in.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    results.filter { it.error != null }.forEach { r -> Text("${r.email}: ${r.error}", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error) }
                    saved?.let { Banner(it, Tone.PRIMARY) }
                }
            }
        },
        confirmButton = {
            when {
                results == null -> TextButton(onClick = { vm.createProfessors(rows) }, enabled = rows.isNotEmpty()) {
                    Text("Create ${rows.size} account(s)")
                }
                finished && results.any { it.error == null } -> TextButton(onClick = { save.launch("ForenSim professor accounts.csv") }) {
                    Text("Save account list")
                }
                else -> Unit
            }
        },
        dismissButton = {
            TextButton(onClick = { vm.clearBulk(); onDismiss() }, enabled = !running) { Text(if (finished) "Done" else "Cancel") }
        },
    )
}
