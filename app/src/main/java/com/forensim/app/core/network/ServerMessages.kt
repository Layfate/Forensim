package com.forensim.app.core.network

/**
 * Turns the server's short or technical error text into a clear sentence for the person using the
 * app: what went wrong and, where it helps, what to do next. Messages that are already written
 * for people pass through, only tidied (capital first letter, closing full stop).
 *
 * Sources: the database's own `raise exception` texts (supabase/migrations), Postgres and
 * PostgREST errors, and Supabase Auth (GoTrue) errors.
 */
internal object ServerMessages {

    /** Exact server texts (case-insensitive) and what to show instead. */
    private val EXACT: Map<String, String> = mapOf(
        "not permitted" to "You don't have permission to do that.",
        "not signed in" to "You're signed out. Sign in again to continue.",
        "account inactive" to "Your account is inactive. Contact your administrator to reactivate it.",
        "administrator role required" to "Only administrators can do that.",
        "professor role required" to "Only professors can do that.",
        "attempt not found" to "That attempt couldn't be found. Refresh the page and try again.",
        "attempt already submitted" to "This attempt has already been submitted.",
        "quiz not available" to "This quiz isn't available. Your professor may have hidden or removed it.",
        "quiz window has closed" to "This quiz has closed, so answers can no longer be submitted.",
        "this quiz is closed" to "This quiz has closed, so answers can no longer be submitted.",
        "quiz is not open yet" to "This quiz isn't open yet. Check its opening time.",
        "this quiz is not open yet" to "This quiz isn't open yet. Check its opening time.",
        "time limit exceeded" to "The time limit for this quiz has passed.",
        "no attempts remaining" to "You've used all your attempts for this quiz.",
        "you have already taken this quiz" to "You've already taken this quiz.",
        "review is available after submission" to "You can review your answers after you submit the quiz.",
        "practice question not available" to "This practice question isn't available anymore.",
        "invalid question or option" to "That answer couldn't be saved. Refresh the quiz and try again.",
        "user not found" to "That account no longer exists.",
        "unknown case type" to "That case type isn't available.",
        "invalid evidence list" to "Choose valid evidence items for this case.",
        "evidence does not match the case type" to "Some of the chosen evidence doesn't fit this case type. Choose again.",
        "invalid victim" to "The victim settings aren't valid for this case. Choose again.",
        "scenario not available" to "This case isn't available anymore.",
        "unknown training part" to "That training part isn't available.",
        "progress is too large to save" to "This case has too much saved progress to store. Submit it or start again.",
        "status must be active or archived" to "Choose Active or Inactive.",
        "status must be active or inactive" to "Choose Active or Inactive.",
        "invalid pdf location" to "That PDF couldn't be found. Upload it again.",
        "type an answer" to "Type an answer first.",
        "enter a class code" to "Enter the class code your professor gave you.",
    )

    fun polish(code: Int, raw: String, errorCode: String?): String {
        val text = raw.trim()
        val lower = text.lowercase()
        EXACT[lower.trimEnd('.', '!')]?.let { return it }
        // admin_set_role: 5 status changes in 24 hours; the server gives the unlock time in UTC.
        STATUS_LOCK.find(text)?.let { m ->
            val local = runCatching { java.time.Instant.parse(m.groupValues[1]).atZone(java.time.ZoneId.systemDefault()) }.getOrNull()
            return "This account's status was changed 5 times in the last 24 hours, so it's locked. " +
                (local?.let { "You can change it again ${whenText(it)}." } ?: "Try again in 24 hours.")
        }
        val mapped = when {
            // Supabase Auth
            errorCode == "user_already_exists" || lower.contains("user already registered") ->
                "An account with this e-mail already exists. Sign in instead, or reset your password."
            errorCode == "email_not_confirmed" || lower.contains("email not confirmed") ->
                "Confirm your e-mail first: open the link we sent you, then sign in."
            errorCode == "email_address_invalid" || (lower.startsWith("email address") && lower.contains("invalid")) ->
                "That e-mail address can't be used. Use your Gmail or school e-mail."
            errorCode == "weak_password" || lower.contains("known to be weak") || lower.contains("easy to guess") ->
                "That password is too common or has appeared in a data breach. Choose a different one."
            errorCode == "signup_disabled" || lower.contains("signups not allowed") ->
                "New sign-ups are switched off right now. Ask your administrator."
            errorCode == "over_email_send_rate_limit" || lower.contains("email rate limit") ->
                "Too many e-mails were sent to this address. Wait a few minutes and try again."
            errorCode == "user_banned" || lower.contains("user is banned") ->
                "This account has been suspended. Contact your administrator."
            lower.contains("jwt expired") || errorCode == "PGRST301" -> "Your session has expired. Please sign in again."
            // Postgres / PostgREST
            errorCode == "23505" || lower.startsWith("duplicate key") -> "That already exists. Use a different name or value."
            errorCode == "23503" || lower.contains("violates foreign key") -> "That item no longer exists. Refresh and try again."
            errorCode == "23514" || lower.contains("violates check constraint") -> "Some of the details aren't valid. Check them and try again."
            errorCode == "23502" || lower.contains("violates not-null") -> "A required detail is missing. Fill in every field and try again."
            errorCode == "22001" || lower.contains("value too long") -> "One of the fields is too long. Shorten it and try again."
            errorCode == "22P02" || lower.startsWith("invalid input syntax") -> "Some of the details aren't in the right format."
            errorCode == "PGRST116" -> "That item couldn't be found. It may have been deleted."
            errorCode == "PGRST202" || errorCode == "42883" -> "This feature needs a server update. Contact your administrator."
            errorCode == "42501" && lower.contains("permission denied") -> "You don't have permission to do that."
            code == 403 -> "You don't have permission to do that."
            code == 404 -> "That item couldn't be found. It may have been deleted."
            code == 413 || lower.contains("payload too large") || lower.contains("exceeded the maximum allowed size") ->
                "That file is too large to upload."
            lower.startsWith("request failed (") -> "Something went wrong. Please try again."
            else -> null
        }
        return mapped ?: tidy(text)
    }

    private val STATUS_LOCK = Regex("changed 5 times in 24 hours\\. It can be changed again after (\\S+?)\\.?$", RegexOption.IGNORE_CASE)

    private fun whenText(t: java.time.ZonedDateTime): String {
        val today = java.time.LocalDate.now(t.zone)
        val time = t.format(java.time.format.DateTimeFormatter.ofPattern("h:mm a"))
        return when (t.toLocalDate()) {
            today -> "today at $time"
            today.plusDays(1) -> "tomorrow at $time"
            else -> t.format(java.time.format.DateTimeFormatter.ofPattern("MMM d")) + " at $time"
        }
    }

    /** Capital first letter and a closing full stop, so every message reads as a sentence. */
    fun tidy(text: String): String {
        if (text.isBlank()) return "Something went wrong. Please try again."
        val t = text.trim().replaceFirstChar { it.uppercase() }
        return if (t.last().isLetterOrDigit() || t.last() == ')' || t.last() == '"') "$t." else t
    }
}
