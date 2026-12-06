package com.forensim.app.feature.professor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.forensim.app.core.designsystem.ForensimCard
import com.forensim.app.core.designsystem.IconButton
import com.forensim.app.core.designsystem.OutlinedButton
import com.forensim.app.core.designsystem.Spacing
import com.forensim.app.core.designsystem.TextButton
import com.forensim.app.core.model.formatQuizTime
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

/** Problem with an open/close pair, or null when it is fine. */
internal fun scheduleProblem(opensAt: Instant?, closesAt: Instant?, now: Instant = Instant.now()): String? = when {
    opensAt != null && closesAt != null && !closesAt.isAfter(opensAt) -> "The closing time must be after the opening time."
    closesAt != null && !closesAt.isAfter(now) -> "The closing time is already in the past."
    else -> null
}

/**
 * "Opens" and "Closes" rows, each a date-and-time picker with a clear button. Leaving "Opens"
 * empty opens the quiz once it's published; leaving "Closes" empty keeps it open with no deadline.
 */
@Composable
internal fun QuizScheduleEditor(opensAt: Instant?, closesAt: Instant?, onOpensAt: (Instant?) -> Unit, onClosesAt: (Instant?) -> Unit) {
    ForensimCard {
        ScheduleRow("Opens", opensAt, emptyText = "Once published", onPick = onOpensAt)
        Spacer(Modifier.height(Spacing.sm))
        ScheduleRow("Closes", closesAt, emptyText = "No deadline", default = opensAt, onPick = onClosesAt)
        Spacer(Modifier.height(Spacing.xs))
        Text("Students can only take the quiz between these times. Leave Opens empty to open it once it's published. Times are in your phone's time zone.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        scheduleProblem(opensAt, closesAt)?.let {
            Spacer(Modifier.height(Spacing.xs))
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun ScheduleRow(label: String, value: Instant?, emptyText: String, default: Instant? = null, onPick: (Instant?) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(end = Spacing.sm).heightIn(min = 20.dp))
        Spacer(Modifier.weight(1f))
        OutlinedButton(onClick = { picking = true }, modifier = Modifier.heightIn(min = Spacing.touchTarget)
            .semantics { contentDescription = "$label: ${value?.let(::formatQuizTime) ?: emptyText}. Change" }) {
            Icon(Icons.Outlined.Event, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(Spacing.xs))
            Text(value?.let(::formatQuizTime) ?: emptyText, style = MaterialTheme.typography.labelLarge)
        }
        if (value != null) {
            IconButton(onClick = { onPick(null) }) { Icon(Icons.Outlined.Close, contentDescription = "Clear $label time") }
        }
    }
    if (picking) DateTimePickerDialog(initial = value ?: default, onDismiss = { picking = false }) { picked -> picking = false; onPick(picked) }
}

/** Date picker, then a time picker; returns the combined moment in the phone's time zone. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DateTimePickerDialog(initial: Instant?, onDismiss: () -> Unit, onPicked: (Instant) -> Unit) {
    val zone = ZoneId.systemDefault()
    val start = (initial ?: Instant.now().plusSeconds(3600)).atZone(zone)
    var date by remember { mutableStateOf<LocalDate?>(null) }
    val today = LocalDate.now(zone)
    if (date == null) {
        val dateState = rememberDatePickerState(
            // The date picker works in UTC midnights.
            initialSelectedDateMillis = start.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) =
                    !Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate().isBefore(today)
                override fun isSelectableYear(year: Int) = year >= today.year
            },
        )
        DatePickerDialog(
            onDismissRequest = onDismiss,
            confirmButton = {
                TextButton(onClick = {
                    dateState.selectedDateMillis?.let { date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                }, enabled = dateState.selectedDateMillis != null) { Text("Next") }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        ) { DatePicker(dateState) }
    } else {
        val is24h = android.text.format.DateFormat.is24HourFormat(LocalContext.current)
        val timeState = rememberTimePickerState(start.hour, start.minute, is24h)
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Pick a time") },
            text = { Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { TimePicker(timeState) } },
            confirmButton = {
                TextButton(onClick = {
                    onPicked(ZonedDateTime.of(date, LocalTime.of(timeState.hour, timeState.minute), zone).toInstant())
                }) { Text("Set") }
            },
            dismissButton = { TextButton(onClick = { date = null }) { Text("Back") } },
        )
    }
}

/** Dialog for editing an existing quiz's schedule. */
@Composable
internal fun EditScheduleDialog(opensAt: Instant?, closesAt: Instant?, onDismiss: () -> Unit, onSave: (Instant?, Instant?) -> Unit) {
    var from by remember { mutableStateOf(opensAt) }
    var until by remember { mutableStateOf(closesAt) }
    val problem = from?.let { f -> until?.let { u -> if (!u.isAfter(f)) "The closing time must be after the opening time." else null } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Quiz schedule") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                ScheduleRow("Opens", from, emptyText = "Once published") { from = it }
                ScheduleRow("Closes", until, emptyText = "No deadline", default = from) { until = it }
                problem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(from, until) }, enabled = problem == null) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
