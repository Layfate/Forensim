package com.forensim.app.core.auth

/**
 * Which e-mail addresses can open a new ForenSim account.
 *
 * Students sign themselves up, so the address must be one that really receives mail: a Gmail
 * address (the default for most students), another major provider, or a school address (.edu).
 * Made-up domains such as "name@xxx.xxx" are refused before anything is sent to the server, and
 * common typos ("gmial.com") get a "Did you mean …?" suggestion.
 *
 * Only self sign-up (and a student changing their e-mail) uses this. Signing in accepts any
 * address, and administrators may create staff accounts on the school's own domain.
 *
 * To accept Gmail only, remove the other entries from [PROVIDERS] and set [ALLOW_SCHOOL_DOMAINS]
 * to false.
 */
object EmailPolicy {

    sealed interface Result {
        data object Ok : Result
        data class Invalid(val message: String, val suggestion: String? = null) : Result
    }

    /** Personal providers accepted for new accounts (lower case). */
    val PROVIDERS: Set<String> = setOf(
        "gmail.com", "googlemail.com",
        "yahoo.com", "yahoo.com.ph", "ymail.com", "rocketmail.com",
        "outlook.com", "outlook.ph", "hotmail.com", "live.com", "msn.com",
        "icloud.com", "me.com", "mac.com",
        "proton.me", "protonmail.com",
    )

    /** School addresses: any domain ending in ".edu" or ".edu.<country>" (e.g. ".edu.ph"). */
    const val ALLOW_SCHOOL_DOMAINS = true

    /** Misspellings people often type, mapped to the provider they meant. */
    private val TYPOS: Map<String, String> = mapOf(
        "gmial.com" to "gmail.com", "gmai.com" to "gmail.com", "gmal.com" to "gmail.com", "gamil.com" to "gmail.com",
        "gmaill.com" to "gmail.com", "gnail.com" to "gmail.com", "gmail.co" to "gmail.com", "gmail.con" to "gmail.com",
        "gmail.cm" to "gmail.com", "gmail.om" to "gmail.com", "gmail.cmo" to "gmail.com", "gmail.ocm" to "gmail.com",
        "gmail.comm" to "gmail.com", "gmail.ph" to "gmail.com", "gmail.com.ph" to "gmail.com", "gmali.com" to "gmail.com",
        "gemail.com" to "gmail.com", "g-mail.com" to "gmail.com", "gmailcom" to "gmail.com",
        "yaho.com" to "yahoo.com", "yahooo.com" to "yahoo.com", "yahoo.co" to "yahoo.com", "yahoo.con" to "yahoo.com",
        "yhoo.com" to "yahoo.com", "yahoo.ph" to "yahoo.com.ph",
        "hotmial.com" to "hotmail.com", "hotmai.com" to "hotmail.com", "hotmail.co" to "hotmail.com", "hotmail.con" to "hotmail.com",
        "hotmal.com" to "hotmail.com", "outlok.com" to "outlook.com", "outlook.co" to "outlook.com", "outlook.con" to "outlook.com",
        "outllook.com" to "outlook.com", "iclod.com" to "icloud.com", "icloud.co" to "icloud.com", "icoud.com" to "icloud.com",
    )

    /** Letters, digits and . _ % + - before the @; no leading, trailing or doubled dots. */
    private val LOCAL = Regex("^[A-Za-z0-9_%+-]+(\\.[A-Za-z0-9_%+-]+)*$")
    /** Labels of letters, digits and inner hyphens, ending in a top-level domain of 2+ letters. */
    private val DOMAIN = Regex("^([A-Za-z0-9]([A-Za-z0-9-]{0,61}[A-Za-z0-9])?\\.)+[A-Za-z]{2,24}$")
    private val SCHOOL = Regex("(^|\\.)edu(\\.[a-z]{2})?$")
    private val GMAIL = setOf("gmail.com", "googlemail.com")

    /** Shape only (something@domain.tld with legal characters). Used for sign-in and password reset. */
    fun isWellFormed(email: String): Boolean {
        val e = email.trim()
        if (e.length > 254 || e.count { it == '@' } != 1) return false
        val local = e.substringBefore('@')
        val domain = e.substringAfter('@')
        return local.length in 1..64 && LOCAL.matches(local) && DOMAIN.matches(domain)
    }

    /** Full check for a new account: well formed, a real provider or school, and a valid Gmail username. */
    fun checkNewAccount(email: String): Result {
        val e = email.trim()
        if (e.isEmpty()) return Result.Invalid("Enter your e-mail address.")
        if (!e.contains('@')) return Result.Invalid("An e-mail address needs an @, for example juan.delacruz@gmail.com.")
        val local = e.substringBefore('@')
        val domain = e.substringAfter('@').lowercase()
        TYPOS[domain]?.let { fixed ->
            val suggestion = "$local@$fixed"
            return Result.Invalid("Check the spelling of your e-mail. Did you mean $suggestion?", suggestion)
        }
        if (!isWellFormed(e)) return Result.Invalid("Enter a valid e-mail address, for example juan.delacruz@gmail.com.")
        if (domain in GMAIL) return checkGmailUsername(local)
        if (domain in PROVIDERS) return Result.Ok
        if (ALLOW_SCHOOL_DOMAINS && SCHOOL.containsMatchIn(domain)) return Result.Ok
        return Result.Invalid(
            "\"@$domain\" can't be used to sign up. Use your Gmail address, or a Yahoo, Outlook, iCloud or school (.edu) e-mail.",
        )
    }

    fun isAllowedForNewAccount(email: String) = checkNewAccount(email) == Result.Ok

    /**
     * Gmail usernames are 6–30 letters, numbers and periods, start and end with a letter or number,
     * and never have two periods in a row. Anything after a "+" is an alias tag and is ignored.
     */
    private fun checkGmailUsername(local: String): Result {
        val name = local.substringBefore('+')
        val letters = name.replace(".", "")
        return when {
            name.any { !it.isLetterOrDigit() && it != '.' } || name.any { it.code > 127 } ->
                Result.Invalid("Gmail usernames only use letters (a-z), numbers (0-9) and periods.")
            letters.length < 6 || name.length > 30 ->
                Result.Invalid("That isn't a valid Gmail address. Gmail usernames are 6 to 30 characters long.")
            name.startsWith('.') || name.endsWith('.') || ".." in name ->
                Result.Invalid("That isn't a valid Gmail address. Check the periods in your username.")
            else -> Result.Ok
        }
    }
}
