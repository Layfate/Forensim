package com.forensim.app.feature.ar

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import java.io.File
import java.io.FileOutputStream

/**
 * The printable scan cards: every [ScanTargets] picture at its scanning size (9 cm wide), four to
 * an A4 page, each with its name. Opened in Android's print screen, which can also "Save as PDF".
 * The pictures also scan from another phone or computer screen.
 */
object ScanSheet {
    private const val PT_PER_MM = 72f / 25.4f
    private const val A4_W = 595
    private const val A4_H = 842
    private const val PER_PAGE = 4

    private val pages get() = (ScanTargets.all.size + PER_PAGE - 1) / PER_PAGE

    fun writePdf(context: Context, file: File) {
        val doc = PdfDocument()
        val title = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 16f; isFakeBoldText = true }
        val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.DKGRAY; textSize = 10f }
        val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 12f; isFakeBoldText = true }
        val frame = Paint().apply { color = Color.LTGRAY; style = Paint.Style.STROKE; strokeWidth = 0.6f }
        val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
        val w = ScanTargets.PRINT_WIDTH_M * 1000 * PT_PER_MM
        ScanTargets.all.chunked(PER_PAGE).forEachIndexed { pageIndex, targets ->
            val page = doc.startPage(PdfDocument.PageInfo.Builder(A4_W, A4_H, pageIndex + 1).create())
            val c: Canvas = page.canvas
            c.drawColor(Color.WHITE)
            c.drawText("ForenSim scan cards  (${pageIndex + 1}/$pages)", 40f, 46f, title)
            c.drawText("Print at 100%. Open Evidence lab > Scan evidence and point the camera at a picture: its evidence file appears on it.",
                40f, 64f, small)
            targets.forEachIndexed { i, t ->
                val bmp = context.assets.open(t.asset).use { BitmapFactory.decodeStream(it) } ?: return@forEachIndexed
                val h = w * bmp.height / bmp.width
                val col = i % 2
                val row = i / 2
                val left = 40f + col * ((A4_W - 80f) / 2) + ((A4_W - 80f) / 2 - w) / 2
                val top = 80f + row * (h + 44f)
                c.drawBitmap(bmp, null, RectF(left, top, left + w, top + h), smooth)
                c.drawRect(RectF(left - 6, top - 6, left + w + 6, top + h + 6), frame)
                c.drawText(t.content.title, left, top + h + 22f, label)
                c.drawText(t.content.kicker, left, top + h + 36f, small)
                bmp.recycle()
            }
            doc.finishPage(page)
        }
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()
    }

    /** Opens the system print screen for the scan cards. */
    fun print(context: Context) {
        val file = File(context.cacheDir, "forensim-scan-cards.pdf")
        writePdf(context, file)
        val pm = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
        pm.print("ForenSim scan cards", object : PrintDocumentAdapter() {
            override fun onLayout(old: PrintAttributes?, new: PrintAttributes, cancel: CancellationSignal?,
                                  callback: LayoutResultCallback, extras: Bundle?) {
                if (cancel?.isCanceled == true) { callback.onLayoutCancelled(); return }
                callback.onLayoutFinished(PrintDocumentInfo.Builder("forensim-scan-cards.pdf")
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(pages).build(), true)
            }

            override fun onWrite(pages: Array<out PageRange>?, destination: ParcelFileDescriptor,
                                 cancel: CancellationSignal?, callback: WriteResultCallback) {
                try {
                    file.inputStream().use { input -> FileOutputStream(destination.fileDescriptor).use { input.copyTo(it) } }
                    callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                } catch (e: Exception) {
                    callback.onWriteFailed(e.message)
                }
            }
        }, PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build())
    }
}
