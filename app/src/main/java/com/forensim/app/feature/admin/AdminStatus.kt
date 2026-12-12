package com.forensim.app.feature.admin

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.HowToReg
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PersonOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.forensim.app.core.designsystem.Accent
import com.forensim.app.core.designsystem.Banner
import com.forensim.app.core.designsystem.Spacing
import com.forensim.app.core.designsystem.TextButton
import com.forensim.app.core.designsystem.Tone
import com.forensim.app.core.model.AdminUser
import com.forensim.app.core.model.StatusLock
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Accounts are Active (can sign in) or Inactive (can't; their classes and results are kept).
 * An account's status can change at most [MAX_CHANGES] times in 24 hours; after that it is locked
 * for 24 hours from the last change. The server enforces this (admin_set_role); the app shows it.
 */
internal object AccountStatus {
    const val ACTIVE = "active"
    const val INACTIVE = "inactive"
    const val MAX_CHANGES = 5

    fun isActive(u: AdminUser) = u.status == ACTIVE

    /** When the account can change status again, or null if it can change now. */
    fun lockedUntil(lock: StatusLock?, now: Instant = Instant.now()): ZonedDateTime? =
        lock?.lockedUntil?.let { runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() }
            ?.takeIf { it.isAfter(now) }?.atZone(ZoneId.systemDefault())

    /** Changes still allowed before the lock (0 while locked). */
    fun remaining(lock: StatusLock?, now: Instant = Instant.now()): Int =
        if (lockedUntil(lock, now) != null) 0 else (MAX_CHANGES - (lock?.changes ?: 0)).coerceIn(0, MAX_CHANGES)

    /** "today at 3:04 PM", "tomorrow at 9:10 AM" or "Dec 14 at 8:00 AM". */
    fun whenText(t: ZonedDateTime, today: LocalDate = LocalDate.now(t.zone)): String {
        val time = t.format(DateTimeFormatter.ofPattern("h:mm a"))
        return when (t.toLocalDate()) {
            today -> "today at $time"
            today.plusDays(1) -> "tomorrow at $time"
            else -> t.format(DateTimeFormatter.ofPattern("MMM d")) + " at $time"
        }
    }

    fun lockedMessage(name: String, until: ZonedDateTime) =
        "$name's status was changed $MAX_CHANGES times in the last 24 hours, so it's locked. You can change it again ${whenText(until)}."
}

/** Activate / Deactivate pill for an account, or a disabled "Locked" pill while it is locked. */
@Composable
internal fun StatusActionButton(u: AdminUser, lock: StatusLock?, busy: Boolean, long: Boolean, onDeactivate: () -> Unit, onActivate: () -> Unit) {
    val until = AccountStatus.lockedUntil(lock)
    val active = AccountStatus.isActive(u)
    val suffix = if (long) " account" else ""
    when {
        until != null -> AccentActionButton("Locked until ${until.format(DateTimeFormatter.ofPattern("h:mm a"))}",
            Icons.Outlined.Lock, Accent.AMBER, onClick = {}, enabled = false)
        active -> AccentActionButton("Deactivate$suffix", Icons.Outlined.PersonOff, Accent.ROSE, onDeactivate, enabled = !busy)
        else -> AccentActionButton("Activate$suffix", Icons.Outlined.HowToReg, Accent.EMERALD, onActivate, enabled = !busy)
    }
}

/** Confirms a status change and says how many changes are left today. */
@Composable
internal fun StatusChangeDialog(u: AdminUser, activate: Boolean, lock: StatusLock?, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val name = u.fullName.ifBlank { u.email ?: "This account" }
    val until = AccountStatus.lockedUntil(lock)
    val left = AccountStatus.remaining(lock)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (activate) "Activate account?" else "Deactivate account?") },
        text = {
            Column {
                Text(
                    if (activate) "$name becomes active again and can sign in. Their earlier classes, progress and results are still there."
                    else "$name will be inactive and can't sign in. Their classes, progress, quiz attempts and case results are kept, and you can activate the account again from Inactive.",
                )
                Spacer(Modifier.height(Spacing.sm))
                when {
                    until != null -> Banner(AccountStatus.lockedMessage(name, until), Tone.ERROR)
                    left == 1 -> Banner("This is the last status change allowed for this account in 24 hours. After it, the status is locked until ${AccountStatus.whenText(ZonedDateTime.now().plusHours(24))}.", Tone.ATTENTION)
                    else -> Text("An account's status can change ${AccountStatus.MAX_CHANGES} times in 24 hours. $left change${if (left == 1) "" else "s"} left for this account.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = until == null) { Text(if (activate) "Activate" else "Deactivate") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
