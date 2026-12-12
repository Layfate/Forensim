package com.forensim.app.feature.simulation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.forensim.app.core.designsystem.DashboardStats
import com.forensim.app.core.designsystem.ForensimCard
import com.forensim.app.core.designsystem.ForensimTheme
import com.forensim.app.core.designsystem.Spacing
import com.forensim.app.core.designsystem.StatusChip
import com.forensim.app.core.designsystem.TextButton
import com.forensim.app.core.designsystem.Tone
import com.forensim.app.core.model.SimEventDto
import com.forensim.app.engine.ReportItem
import com.forensim.app.engine.SimMode
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// ----------------------------------------------------------------------------- data

/** Facts for the report header, read from the event log. */
internal data class ReportFacts(val startedAt: Instant?, val activeSeconds: Long, val actions: Int, val logSignedAt: Instant?)

/** Gaps longer than this between two actions count as a break (the case was left and resumed). */
private const val BREAK_SECONDS = 10 * 60L

private fun eventTime(e: SimEventDto): Instant? = e.clientTs?.let {
    runCatching { Instant.parse(it) }.getOrNull() ?: runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull()
}

internal fun reportFacts(events: List<SimEventDto>): ReportFacts {
    val times = events.mapNotNull(::eventTime).sorted()
    // Time actually spent working: add up the gaps between actions, skipping long breaks.
    val active = times.zipWithNext { a, b -> Duration.between(a, b).seconds }.filter { it in 0..BREAK_SECONDS }.sum()
    return ReportFacts(
        startedAt = times.firstOrNull(),
        activeSeconds = active,
        actions = events.size,
        logSignedAt = events.firstOrNull { it.action == "sign_log" }?.let(::eventTime),
    )
}

internal enum class CheckLevel { OK, FIX, NOTE }

/** One line of "Before you submit". [fixInScene]: going back to the 3D scene can fix it. */
internal data class ReportCheck(val text: String, val level: CheckLevel, val fixInScene: Boolean = false)

/**
 * What still needs attention before submitting. Only uses what the student did themselves (and,
 * outside graded cases, the found/total count the HUD already shows), so it never gives away
 * missed evidence or which container was right.
 */
internal fun reportChecks(
    items: List<ReportItem>, logSigned: Boolean, mode: SimMode, found: Int, total: Int?,
    needsConclusion: Boolean, isCase: Boolean,
    /** Items the conclusion says something about (supports, contradicts or uncertain). */
    classified: Int,
    openQuestions: String = "",
    /** Overall photos of the scene; null when not tracked. */
    sceneShots: Int? = null,
): List<ReportCheck> {
    val out = mutableListOf<ReportCheck>()
    if (!logSigned) out += ReportCheck("Sign the scene entry log by the door.", CheckLevel.FIX, fixInScene = true)
    if (sceneShots == 0) out += ReportCheck("You haven't taken any overall photos of the scene.", CheckLevel.NOTE, fixInScene = true)
    if (mode != SimMode.ASSESSMENT && total != null && found < total) {
        out += ReportCheck("You've found $found of $total items. Search the room for the rest.", CheckLevel.FIX, fixInScene = true)
    }
    items.filter { it.collected && it.packaging == null }.forEach {
        out += ReportCheck("${it.name} isn't packaged. Seal it from the inventory.", CheckLevel.FIX, fixInScene = true)
    }
    items.filter { it.packaging != null && it.handedTo == null }.forEach {
        out += ReportCheck("${it.name} is sealed but not handed over. Hand it over from the inventory.", CheckLevel.FIX, fixInScene = true)
    }
    items.filter { !it.collected && it.marked && !it.leftInPlace }.forEach {
        out += ReportCheck("${it.name} is marked but still in the scene. Collect it, or leave it in place with a note.", CheckLevel.FIX, fixInScene = true)
    }
    if (isCase && needsConclusion) out += ReportCheck("Choose what happened in Your conclusion above.", CheckLevel.FIX)
    if (isCase && !needsConclusion && classified == 0 && items.isNotEmpty()) {
        out += ReportCheck("You haven't said how any item relates to your conclusion.", CheckLevel.NOTE)
    }
    if (isCase && !needsConclusion && openQuestions.isBlank()) {
        out += ReportCheck("Say what still needs confirmation before your conclusion is final.", CheckLevel.NOTE)
    }
    items.filter { it.collected && !it.documented }.forEach {
        val missing = listOfNotNull(
            if (!it.marked) "marker" else null,
            if (!it.photographed) "photo" else null,
            if (!it.scalePhotographed) "scale photo" else null,
        ).joinToString(", ")
        out += ReportCheck("${it.name} was collected before it was fully documented (no $missing).", CheckLevel.NOTE)
    }
    if (mode != SimMode.ASSESSMENT) items.filter { it.contaminated }.forEach {
        out += ReportCheck(if (it.glovesReused) "${it.name} was collected with gloves that had handled another item."
            else "${it.name} was collected without gloves.", CheckLevel.NOTE)
    }
    return out
}

// ----------------------------------------------------------------------------- formatting

private val dateTime = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm")
private val clock = DateTimeFormatter.ofPattern("HH:mm")
private val clockSeconds = DateTimeFormatter.ofPattern("HH:mm:ss")
private fun Instant.local() = atZone(ZoneId.systemDefault())

private fun duration(seconds: Long): String = when {
    seconds < 60 -> "Under 1 min"
    seconds < 3600 -> "${seconds / 60} min"
    else -> "${seconds / 3600} h ${seconds % 3600 / 60} min"
}

// ----------------------------------------------------------------------------- header

/**
 * Report heading: case name and code line, who investigated, when, how long, then item counts.
 * [reportedAt] is when this page was opened.
 */
@Composable
internal fun ReportHeader(title: String, subtitle: String?, investigator: String, facts: ReportFacts, items: List<ReportItem>, reportedAt: Instant) {
    val cs = MaterialTheme.colorScheme
    ForensimCard {
        Text("CASE REPORT", style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.08.em), color = cs.onSurfaceVariant)
        Spacer(Modifier.height(Spacing.xs))
        Text(title, style = MaterialTheme.typography.titleLarge, color = cs.onSurface, modifier = Modifier.semantics { heading() })
        subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant) }
        Spacer(Modifier.height(Spacing.md))
        HorizontalDivider(color = cs.outlineVariant)
        Spacer(Modifier.height(Spacing.sm))
        FactRow("Investigator" to investigator, "Report date" to reportedAt.local().format(dateTime))
        FactRow(
            "Started" to (facts.startedAt?.local()?.format(dateTime) ?: "—"),
            "Time on scene" to if (facts.startedAt == null) "—" else duration(facts.activeSeconds),
        )
        FactRow(
            "Scene log" to (facts.logSignedAt?.let { "Signed ${it.local().format(clock)}" } ?: "Not signed"),
            "Actions recorded" to facts.actions.toString(),
        )
    }
    Spacer(Modifier.height(Spacing.sm))
    DashboardStats(
        "Items" to items.size.toString(),
        "Collected" to items.count { it.collected }.toString(),
        "Sealed" to items.count { it.packaging != null }.toString(),
    )
}

/** Two label/value cells side by side. */
@Composable
private fun FactRow(left: Pair<String, String>, right: Pair<String, String>) {
    Row(Modifier.fillMaxWidth().padding(vertical = Spacing.xs), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Fact(left.first, left.second, Modifier.weight(1f))
        Fact(right.first, right.second, Modifier.weight(1f))
    }
}

@Composable
private fun Fact(label: String, value: String, modifier: Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

// ----------------------------------------------------------------------------- evidence items

/**
 * One item: number badge, what and where, a tick for each procedure step, then the custody
 * details (how and when it was collected and sealed).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReportItemCard(
    item: ReportItem, investigator: String, showContamination: Boolean,
    /** Photos taken this run (overall, close-up with scale), as JPEG bytes. */
    photos: List<Pair<String, ByteArray>> = emptyList(),
) {
    val cs = MaterialTheme.colorScheme
    val fx = ForensimTheme.colors
    ForensimCard(Modifier.padding(bottom = Spacing.sm)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(36.dp).clip(CircleShape).background(cs.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                Text(item.itemNumber?.toString() ?: "–", style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
            }
            Spacer(Modifier.width(Spacing.md))
            Column(Modifier.weight(1f)) {
                Text(item.description, style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
                Text(item.location.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
            if (showContamination && item.contaminated) StatusChip("Contaminated", Tone.ERROR)
        }
        Spacer(Modifier.height(Spacing.sm))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            StepTick("Marker", item.marked)
            StepTick("Photo", item.photographed)
            StepTick("Scale photo", item.scalePhotographed)
            StepTick("Collected", item.collected)
            StepTick("Sealed", item.packaging != null)
        }
        if (photos.isNotEmpty()) {
            Spacer(Modifier.height(Spacing.sm))
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                photos.forEach { (caption, bytes) -> PhotoThumb(caption, bytes, Modifier.weight(1f)) }
                if (photos.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(Spacing.sm))
        if (item.collected) {
            Text(
                "Collected by $investigator" + (item.collectedAt?.let { ", ${it.local().format(clockSeconds)}" } ?: "") + " · ${item.collectionMethod}",
                style = MaterialTheme.typography.bodySmall, color = cs.onSurface,
            )
            Text(
                item.packaging?.let { "Sealed in ${it.lowercase()}" + (item.sealedAt?.let { t -> ", ${t.local().format(clockSeconds)}" } ?: "") } ?: "Not packaged",
                style = MaterialTheme.typography.bodySmall, color = if (item.packaging != null) fx.success else cs.error,
            )
            if (item.packaging != null) {
                Text(item.handedTo?.let { "Handed over to ${it.ifBlank { "custodian" }}" } ?: "Not handed over yet",
                    style = MaterialTheme.typography.bodySmall, color = if (item.handedTo != null) cs.onSurface else cs.error)
            }
        } else if (item.leftInPlace) {
            Text("Documented and left in place", style = MaterialTheme.typography.bodySmall, color = cs.onSurface)
            item.note?.let { Text("Note: $it", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant) }
        } else {
            Text("Documented, still in the scene", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
        if (showContamination && item.contaminated) {
            Text(if (item.glovesReused) "Collected with gloves used on another item" else "Collected without gloves",
                style = MaterialTheme.typography.bodySmall, color = cs.error)
        }
    }
}

/** One photo from the photo log, with its caption under it. */
@Composable
internal fun PhotoThumb(caption: String, bytes: ByteArray, modifier: Modifier) {
    val bitmap = androidx.compose.runtime.remember(bytes) {
        runCatching { android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
    }
    Column(modifier) {
        if (bitmap != null) {
            androidx.compose.foundation.Image(bitmap, contentDescription = caption, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.small))
        }
        Text(caption, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp))
    }
}

/** A procedure step: green check when done, an empty circle when not. */
@Composable
private fun StepTick(label: String, done: Boolean) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.semantics(mergeDescendants = true) { contentDescription = "$label: ${if (done) "done" else "not done"}" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (done) Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = ForensimTheme.colors.success, modifier = Modifier.size(16.dp))
        else Icon(Icons.Outlined.RadioButtonUnchecked, contentDescription = null, tint = cs.outline, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = if (done) cs.onSurface else cs.onSurfaceVariant)
    }
}

// ----------------------------------------------------------------------------- before you submit

/**
 * "Before you submit": what can still be fixed in the scene (with a link back to it), and notes
 * that can't be changed any more. A green line when everything is in order.
 */
@Composable
internal fun ReadinessCard(checks: List<ReportCheck>, canReturnToScene: Boolean, onFixInScene: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val fx = ForensimTheme.colors
    val toFix = checks.count { it.level == CheckLevel.FIX }
    val notes = checks.count { it.level == CheckLevel.NOTE }
    ForensimCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Before you submit", style = MaterialTheme.typography.titleMedium, color = cs.onSurface,
                modifier = Modifier.weight(1f).semantics { heading() })
            when {
                toFix > 0 -> StatusChip("$toFix to fix", Tone.ATTENTION)
                notes > 0 -> StatusChip("$notes note${if (notes == 1) "" else "s"}", Tone.NEUTRAL)
                else -> StatusChip("Ready", Tone.SUCCESS)
            }
        }
        Spacer(Modifier.height(Spacing.sm))
        if (checks.isEmpty()) {
            CheckLine(Icons.Filled.CheckCircle, fx.success, "Everything is in order. Your report is ready to submit.")
        }
        checks.forEach { c ->
            when (c.level) {
                CheckLevel.FIX -> CheckLine(Icons.Outlined.WarningAmber, fx.attention, c.text)
                CheckLevel.NOTE -> CheckLine(Icons.Outlined.Info, cs.onSurfaceVariant, c.text)
                CheckLevel.OK -> CheckLine(Icons.Filled.CheckCircle, fx.success, c.text)
            }
        }
        if (canReturnToScene && checks.any { it.fixInScene }) {
            Spacer(Modifier.height(Spacing.xs))
            TextButton(onClick = onFixInScene, modifier = Modifier.heightIn(min = Spacing.touchTarget)) { Text("Fix in scene") }
        }
        if (notes > 0) {
            Text("Notes can't be changed now; they're part of your record.", style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant, modifier = Modifier.padding(top = Spacing.xs))
        }
    }
}

@Composable
private fun CheckLine(icon: ImageVector, tint: androidx.compose.ui.graphics.Color, text: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(Spacing.sm))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
    }
}
