package com.forensim.app.feature.classes

import com.forensim.app.core.model.SubjectClass
import com.forensim.app.core.network.ApiException

/**
 * Class codes as students type them: cleaning the input, checking it before it is sent, and
 * turning the server's answer into a clear message. Shared by Home, Classes and onboarding so the
 * three "Join a class" boxes behave the same.
 */
object ClassCodes {
    /** Codes made by the app are 6 characters; older codes can be longer and contain a hyphen. */
    const val MIN_LENGTH = 6
    const val MAX_LENGTH = 16

    /** Upper case, A-Z / 0-9 / hyphen only (spaces, dots and pasted punctuation are dropped). */
    fun clean(input: String): String =
        input.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' || it == '-' }.take(MAX_LENGTH)

    /** What is wrong with [code] before asking the server, or null when it is worth sending. */
    fun problem(code: String): String? {
        val c = code.trim().trim('-')
        return when {
            c.isEmpty() -> "Enter the class code your professor gave you."
            c.count { it != '-' } < MIN_LENGTH ->
                "Class codes are at least $MIN_LENGTH letters and numbers, like K7QM2X. Check the code and try again."
            else -> null
        }
    }

    /**
     * When the student already belongs to (or is waiting for) the class with this code, the message
     * to show instead of joining again. Uses the classes already on the phone, so it needs no request.
     */
    fun alreadyJoined(code: String, subjects: List<SubjectClass>?): String? {
        val match = subjects.orEmpty().firstOrNull { it.joinCode?.equals(code.trim(), ignoreCase = true) == true } ?: return null
        val name = label(match)
        return if (match.pending) "You already asked to join $name. Your professor hasn't approved the request yet."
               else "You're already in $name. Open it from your classes."
    }

    /** Confirmation after a successful join; [joined] is the class when it is already in the list. */
    fun joinedMessage(status: String, joined: SubjectClass?): String {
        val name = joined?.let(::label)
        return if (status == "pending")
            "Request sent${name?.let { " to join $it" } ?: ""}. You can open the subject as soon as your professor approves you."
        else "You joined ${name ?: "the class"}. Its lessons and quizzes are now in your classes."
    }

    /** A clear reason the join failed, for any error (server, offline or unexpected). */
    fun joinError(e: Throwable, code: String): String {
        val api = e as? ApiException ?: return "Couldn't join the class. Try again in a moment."
        val msg = api.message
        return when {
            api.isNetwork -> "You're offline. Connect to the internet, then tap Join again."
            api.status == 429 -> "Too many attempts. Wait a minute, then try the code again."
            // Servers before 20261212000001 send one message for both cases.
            msg.contains("not recognised or enrollment is closed", true) ->
                "No open class uses the code ${code.trim()}. Check it with your professor; if it is correct, the class may have closed enrollment."
            msg.contains("no class uses this code", true) || api.code == "P0002" ->
                "No class uses the code ${code.trim()}. Check each letter and number with your professor and try again."
            msg.contains("not accepting new students", true) || msg.contains("enrollment is closed", true) ->
                "This class isn't accepting new students right now. Ask your professor to open enrollment."
            msg.contains("only active student", true) || api.code == "42501" ->
                "Only active student accounts can join a class. If you're a student and see this, contact your administrator."
            else -> msg.ifBlank { "Couldn't join the class. Try again in a moment." }
        }
    }

    fun label(s: SubjectClass): String = s.title.ifBlank { s.name }.let { title ->
        val section = s.name.substringAfter(" · ", "").ifBlank { null }
        if (section != null && !title.contains(section)) "$title ($section)" else title
    }
}
