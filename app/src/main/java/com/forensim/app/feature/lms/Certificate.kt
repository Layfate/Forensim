package com.forensim.app.feature.lms

import android.content.Context
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import com.forensim.app.R
import com.forensim.app.core.designsystem.ForensimCard
import com.forensim.app.core.designsystem.Palette
import com.forensim.app.core.designsystem.Spacing
import java.io.OutputStream
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What goes on a subject-completion certificate. */
data class CertificateInfo(
    val student: String,
    val subject: String,
    val moduleNumber: Int,
    val className: String,
    val professor: String,
    val lessons: Int,
    val gradedQuizzes: Int,
    /** Average over the graded quizzes, e.g. "86%", or null when the subject has none. */
    val quizAverage: String?,
    val date: LocalDate = LocalDate.now(),
)

/** Draws a one-page A4 landscape certificate into [out]. */
fun writeCertificatePdf(context: Context, info: CertificateInfo, out: OutputStream) {
    val w = 842; val h = 595
    val doc = PdfDocument()
    val page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, 1).create())
    val c = page.canvas
    val maroon = Palette.DeepMaroon.toArgb()
    val ink = Palette.Ink.toArgb()
    val muted = Palette.InkMuted.toArgb()
    fun font(id: Int, fallback: Typeface) = runCatching { ResourcesCompat.getFont(context, id) }.getOrNull() ?: fallback
    val heading = font(R.font.poppins_bold, Typeface.DEFAULT_BOLD)
    val semi = font(R.font.poppins_semibold, Typeface.DEFAULT_BOLD)
    val body = font(R.font.inter_regular, Typeface.DEFAULT)
    val medium = font(R.font.inter_medium, Typeface.DEFAULT)

    // Double border.
    val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = maroon; strokeWidth = 3f }
    c.drawRoundRect(RectF(24f, 24f, w - 24f, h - 24f), 10f, 10f, frame)
    frame.strokeWidth = 1f
    c.drawRoundRect(RectF(34f, 34f, w - 34f, h - 34f), 6f, 6f, frame)

    fun text(s: String, y: Float, size: Float, face: Typeface, color: Int, maxWidth: Float = w - 140f) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = face; textSize = size; this.color = color; textAlign = Paint.Align.CENTER }
        // Shrink long lines (long names or subject titles) so they fit inside the frame.
        while (p.measureText(s) > maxWidth && p.textSize > 10f) p.textSize -= 1f
        c.drawText(s, w / 2f, y, p)
    }

    text("FORENSIM", 92f, 16f, semi, maroon)
    text("Certificate of Completion", 140f, 34f, heading, ink)
    text("This certifies that", 190f, 14f, body, muted)
    text(info.student, 240f, 30f, semi, maroon)
    val rule = Paint().apply { color = maroon; strokeWidth = 1f }
    c.drawLine(w / 2f - 180f, 256f, w / 2f + 180f, 256f, rule)
    text("has completed every lesson and graded quiz in", 292f, 14f, body, muted)
    text("Module ${info.moduleNumber}: ${info.subject}", 330f, 20f, semi, ink)
    val detail = buildList {
        add("${info.lessons} lesson${if (info.lessons == 1) "" else "s"}")
        if (info.gradedQuizzes > 0) add("${info.gradedQuizzes} graded quiz${if (info.gradedQuizzes == 1) "" else "zes"}")
        info.quizAverage?.let { add("quiz average $it") }
    }.joinToString(" · ")
    text(detail, 362f, 13f, medium, muted)

    // Signature-style footer: class and professor on the left, date on the right.
    val footY = 470f
    val left = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = medium; textSize = 13f; color = ink; textAlign = Paint.Align.CENTER }
    val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = body; textSize = 11f; color = muted; textAlign = Paint.Align.CENTER }
    val lx = 230f; val rx = w - 230f
    c.drawText(info.professor.ifBlank { "—" }, lx, footY, left)
    c.drawLine(lx - 120f, footY + 10f, lx + 120f, footY + 10f, rule)
    c.drawText("Professor · ${info.className}".take(60), lx, footY + 28f, small)
    c.drawText(info.date.format(DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.US)), rx, footY, left)
    c.drawLine(rx - 120f, footY + 10f, rx + 120f, footY + 10f, rule)
    c.drawText("Date issued", rx, footY + 28f, small)
    text("Issued by the ForenSim app. A training record, not a professional forensic qualification.", h - 50f, 9f, body, muted)

    doc.finishPage(page)
    try { doc.writeTo(out) } finally { doc.close() }
}

/** Shown on a subject once everything is done: download the certificate as a PDF. */
@Composable
fun CertificateCard(info: CertificateInfo) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var result by remember { mutableStateOf<String?>(null) }
    val save = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/pdf"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        result = runCatching {
            context.contentResolver.openOutputStream(uri)?.use { writeCertificatePdf(context, info, it) } ?: error("no stream")
            "Certificate saved."
        }.getOrElse { "Couldn't save the certificate. Try again." }
    }
    ForensimCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.WorkspacePremium, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(Spacing.md))
            androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                Text("Subject complete", style = MaterialTheme.typography.titleMedium)
                Text("You finished every lesson and graded quiz in this subject.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(Spacing.sm))
        androidx.compose.material3.OutlinedButton(
            onClick = {
                val safe = info.subject.replace(Regex("[\\\\/:*?\"<>|]"), " ").trim().ifEmpty { "Subject" }
                save.launch("ForenSim certificate - $safe.pdf")
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = Spacing.touchTarget),
        ) { Text("Download certificate (PDF)") }
        result?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = Spacing.xs)) }
    }
}
