package com.forensim.app.core.model

import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A quiz's open/close window, set by the professor. The server enforces it (students can't start
 * a graded quiz or read a practice quiz outside it); the app uses these helpers to show it.
 */
enum class QuizWindow { OPEN, NOT_YET_OPEN, CLOSED }

/** Parses a PostgREST timestamp ("2026-12-06T07:00:00+00:00" or "...Z"). */
fun parseTimestamp(value: String?): Instant? = value?.let {
    runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() ?: runCatching { Instant.parse(it) }.getOrNull()
}

val Quiz.opensAt: Instant? get() = parseTimestamp(availableFrom)
val Quiz.closesAt: Instant? get() = parseTimestamp(availableUntil)

fun Quiz.window(now: Instant = Instant.now()): QuizWindow = when {
    opensAt?.let { now.isBefore(it) } == true -> QuizWindow.NOT_YET_OPEN
    closesAt?.let { now.isAfter(it) } == true -> QuizWindow.CLOSED
    else -> QuizWindow.OPEN
}

private val dateTimeFormat = DateTimeFormatter.ofPattern("EEE, MMM d · h:mm a", Locale.getDefault())

/** "Mon, Dec 7 · 8:00 AM" in the phone's time zone. */
fun formatQuizTime(instant: Instant): String = instant.atZone(ZoneId.systemDefault()).format(dateTimeFormat)

/** One line for lists: "Opens Mon, Dec 7 · 8:00 AM", "Closes …", "Closed …" or null when unscheduled. */
fun Quiz.scheduleLine(now: Instant = Instant.now()): String? = when (window(now)) {
    QuizWindow.NOT_YET_OPEN -> "Opens ${formatQuizTime(opensAt!!)}"
    QuizWindow.CLOSED -> "Closed ${formatQuizTime(closesAt!!)}"
    QuizWindow.OPEN -> closesAt?.let { "Closes ${formatQuizTime(it)}" }
}
