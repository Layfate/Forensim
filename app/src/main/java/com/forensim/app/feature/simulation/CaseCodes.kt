package com.forensim.app.feature.simulation

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.forensim.app.core.network.ApiException
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * Case codes: 6 characters from a 32-letter alphabet without look-alikes (no I, O, 0, 1), the same
 * alphabet the server draws codes from.
 *
 * QR payload, version 2: `FORENSIM:CASE:2:K7M2QX:C`, where C is a check character over the code
 * (Luhn mod 32). It catches a misread or damaged QR before anything is sent, and lets the scanner
 * tell "not a ForenSim QR" apart from "a ForenSim QR that didn't read properly". Version 1 QRs
 * (`FORENSIM:CASE:K7M2QX`, printed by app 0.4.x) are still accepted.
 *
 * Access is decided by the server, never by the QR: start_case checks that the case exists and is
 * open, and that a student is an active member of the case's class.
 */
object CaseCode {
    const val LENGTH = 6
    const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private const val PREFIX = "FORENSIM:CASE:"
    private const val VERSION = 2

    /** Longest text a ForenSim QR can hold; anything longer is something else. */
    private const val MAX_PAYLOAD = 40
    private val CODE = Regex("^[A-HJ-NP-Z2-9]{6}$")

    /** What a scanned QR turned out to be. */
    sealed interface Scan {
        data class Valid(val code: String) : Scan
        /** A ForenSim case QR whose check character doesn't match: damaged, blurred or edited. */
        data object Damaged : Scan
        /** A ForenSim case QR from a newer app version. */
        data object Newer : Scan
        /** A web address: never opened from here. */
        data object Link : Scan
        /** Any other QR (a class poster, a product, a Wi-Fi code...). */
        data object Foreign : Scan
    }

    /** The text to put in a case's QR. (The server only makes valid codes; anything else falls back to version 1.) */
    fun qrContent(code: String): String =
        if (isCode(code)) "$PREFIX$VERSION:$code:${checkChar(code)}" else "$PREFIX$code"

    fun isCode(text: String?) = text != null && CODE.matches(text)

    /** A typed code: exactly 6 valid characters after [clean], or null. */
    fun parseTyped(raw: String?): String? = raw?.let(::clean)?.takeIf(::isCode)

    /** Reads a scanned QR strictly: only a ForenSim case QR (or a bare 6-character code) is valid. */
    fun parseScan(raw: String?): Scan {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty() || text.length > 512) return Scan.Foreign
        val lower = text.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("www.")) return Scan.Link
        if (text.length > MAX_PAYLOAD || text.any { it.isISOControl() }) return Scan.Foreign
        val upper = text.uppercase()
        // A bare code (someone made their own QR from the code): the server still checks it.
        if (isCode(upper)) return Scan.Valid(upper)
        if (!upper.startsWith(PREFIX)) return Scan.Foreign
        val body = upper.removePrefix(PREFIX)
        // Version 1: the code alone.
        if (isCode(body)) return Scan.Valid(body)
        val parts = body.split(':')
        val version = parts.firstOrNull()?.toIntOrNull() ?: return Scan.Damaged
        return when {
            version > VERSION -> Scan.Newer
            version != VERSION || parts.size != 3 -> Scan.Damaged
            !isCode(parts[1]) || parts[2].length != 1 -> Scan.Damaged
            checkChar(parts[1]) != parts[2][0] -> Scan.Damaged
            else -> Scan.Valid(parts[1])
        }
    }

    /** What to tell the student about a scan that isn't a usable case, or null for a valid one. */
    fun scanProblem(scan: Scan): String? = when (scan) {
        is Scan.Valid -> null
        Scan.Damaged -> "This ForenSim QR didn't read properly. Hold the phone steady, move a little closer, or type the code under the QR."
        Scan.Newer -> "This case QR was made with a newer ForenSim. Update the app, or type the code under the QR."
        Scan.Link -> "This QR opens a website, not a ForenSim case. It wasn't opened."
        Scan.Foreign -> "This isn't a ForenSim case QR. Scan the QR on your professor's case screen, or type its 6-character code."
    }

    /** What is wrong with a typed code before it is sent, or null when it is complete. */
    fun typedProblem(code: String): String? = when {
        code.isEmpty() -> null
        code.length < LENGTH -> null // still typing
        !isCode(code) -> "Case codes use the letters A–Z (no I or O) and the numbers 2–9."
        else -> null
    }

    /** Typed input: uppercase, ASCII letters/digits only, max length. */
    fun clean(input: String) = input.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }.take(LENGTH)

    /** Luhn mod 32 check character over [code]: catches any single wrong character and most swaps. */
    fun checkChar(code: String): Char {
        val n = ALPHABET.length
        var factor = 2
        var sum = 0
        for (i in code.indices.reversed()) {
            var addend = factor * ALPHABET.indexOf(code[i])
            factor = if (factor == 2) 1 else 2
            addend = addend / n + addend % n
            sum += addend
        }
        return ALPHABET[(n - sum % n) % n]
    }

    /**
     * Why a case didn't open, from the server's answer. [retry] is false when opening the same code
     * again can't help (wrong code, closed case...): the page then offers going back to the code field.
     */
    data class OpenError(val message: String, val title: String? = null, val retry: Boolean = true)

    fun openError(e: ApiException, code: String): OpenError {
        val msg = e.message
        return when {
            e.isNetwork -> OpenError(msg)
            e.code == "P0002" || msg.contains("no case found", true) -> OpenError(
                "There's no case with the code $code. Check each letter and number with your professor, then enter it again.",
                "Invalid case code", retry = false)
            msg.contains("closed by your professor", true) -> OpenError(
                "Case $code has been closed by your professor, so it can't be opened any more.", "Case closed", retry = false)
            msg.contains("class you have not joined", true) -> OpenError(
                "Case $code belongs to a class you haven't joined. Join that class first, then open the case again.",
                "Class not joined", retry = false)
            msg.contains("already submitted", true) -> OpenError(
                "You've already submitted graded case $code. Your result is in My cases.", "Already submitted", retry = false)
            msg == "Not permitted" -> OpenError(
                "Case $code belongs to another professor's class, so you can't open it.", "Not your class", retry = false)
            msg == "Account inactive" -> OpenError(
                "Your account is inactive, so cases can't be opened. Contact your administrator.", "Account inactive", retry = false)
            else -> OpenError(msg.ifBlank { "Couldn't open case $code. Try again in a moment." })
        }
    }
}

/** Black-on-white QR for [content] with a quiet zone; [sizePx] square. */
fun qrImage(content: String, sizePx: Int = 720): ImageBitmap {
    // Q (25% recovery): still reads when projected, photographed at an angle or partly covered.
    val hints = mapOf(
        EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.Q,
        EncodeHintType.MARGIN to 4,
        EncodeHintType.CHARACTER_SET to "ISO-8859-1",
    )
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
    val pixels = IntArray(sizePx * sizePx) { i -> if (matrix[i % sizePx, i / sizePx]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    return Bitmap.createBitmap(pixels, sizePx, sizePx, Bitmap.Config.ARGB_8888).asImageBitmap()
}
