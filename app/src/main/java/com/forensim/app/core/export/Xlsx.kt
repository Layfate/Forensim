package com.forensim.app.core.export

import java.io.OutputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * A small Excel (.xlsx) writer for ForenSim's downloads: no library, just the Office Open XML
 * parts zipped together. Sheets get a title, labelled summary rows and tables with a bold, shaded
 * header that stays in view (frozen) and has filter buttons. Numbers stay numbers, percentages are
 * real percentages and dates are real dates, so they sort and add up in Excel or Google Sheets.
 *
 * ```
 * val book = XlsxWorkbook("Quiz scores").apply {
 *     sheet("Scores") {
 *         title("Quiz 1 scores")
 *         table(listOf("Student", "Score", "Percent"), rows.map { listOf(it.name, it.score, XlsxPercent(it.pct)) })
 *     }
 * }
 * book.writeTo(outputStream)
 * ```
 */
class XlsxWorkbook(private val title: String = "ForenSim export") {
    private val sheets = mutableListOf<XlsxSheet>()

    /** Adds a sheet. Names are made Excel-safe (max 31 characters, no \ / ? * [ ] :) and unique. */
    fun sheet(name: String, build: XlsxSheet.() -> Unit): XlsxSheet {
        var safe = name.replace(Regex("[\\\\/?*\\[\\]:]"), " ").trim().ifEmpty { "Sheet" }.take(31)
        var n = 2
        val base = safe
        while (sheets.any { it.name.equals(safe, ignoreCase = true) }) safe = "${base.take(28)} (${n++})"
        return XlsxSheet(safe).apply(build).also { sheets += it }
    }

    /** The sheets in order (read by tests). */
    val allSheets: List<XlsxSheet> get() = sheets

    fun writeTo(out: OutputStream) {
        if (sheets.isEmpty()) sheet("Sheet1") {}
        val zip = ZipOutputStream(out)
        fun put(path: String, xml: String) {
            zip.putNextEntry(ZipEntry(path))
            zip.write(xml.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        put("[Content_Types].xml", contentTypes())
        put("_rels/.rels", ROOT_RELS)
        put("docProps/core.xml", coreProps())
        put("docProps/app.xml", APP_PROPS)
        put("xl/workbook.xml", workbook())
        put("xl/_rels/workbook.xml.rels", workbookRels())
        put("xl/styles.xml", STYLES)
        sheets.forEachIndexed { i, s -> put("xl/worksheets/sheet${i + 1}.xml", s.xml()) }
        zip.finish()
        zip.flush()
    }

    fun toByteArray(): ByteArray = java.io.ByteArrayOutputStream().also { writeTo(it) }.toByteArray()

    private fun contentTypes() = buildString {
        append(XML_HEAD)
        append("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">")
        append("<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>")
        append("<Default Extension=\"xml\" ContentType=\"application/xml\"/>")
        append("<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>")
        append("<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>")
        append("<Override PartName=\"/docProps/core.xml\" ContentType=\"application/vnd.openxmlformats-package.core-properties+xml\"/>")
        append("<Override PartName=\"/docProps/app.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.extended-properties+xml\"/>")
        sheets.indices.forEach { i ->
            append("<Override PartName=\"/xl/worksheets/sheet${i + 1}.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>")
        }
        append("</Types>")
    }

    private fun coreProps(): String {
        val now = java.time.Instant.now().truncatedTo(ChronoUnit.SECONDS).toString()
        return XML_HEAD + "<cp:coreProperties xmlns:cp=\"http://schemas.openxmlformats.org/package/2006/metadata/core-properties\" " +
            "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" xmlns:dcterms=\"http://purl.org/dc/terms/\" " +
            "xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\">" +
            "<dc:title>${esc(title)}</dc:title><dc:creator>ForenSim</dc:creator>" +
            "<dcterms:created xsi:type=\"dcterms:W3CDTF\">$now</dcterms:created>" +
            "<dcterms:modified xsi:type=\"dcterms:W3CDTF\">$now</dcterms:modified></cp:coreProperties>"
    }

    private fun workbook() = buildString {
        append(XML_HEAD)
        append("<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" ")
        append("xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">")
        append("<bookViews><workbookView/></bookViews><sheets>")
        sheets.forEachIndexed { i, s -> append("<sheet name=\"${esc(s.name)}\" sheetId=\"${i + 1}\" r:id=\"rId${i + 1}\"/>") }
        append("</sheets>")
        val filters = sheets.mapIndexedNotNull { i, s -> s.filterRange()?.let { i to (s to it) } }
        if (filters.isNotEmpty()) {
            append("<definedNames>")
            filters.forEach { (i, p) ->
                append("<definedName name=\"_xlnm._FilterDatabase\" localSheetId=\"$i\" hidden=\"1\">")
                append(esc("'" + p.first.name.replace("'", "''") + "'!" + absolute(p.second)))
                append("</definedName>")
            }
            append("</definedNames>")
        }
        append("</workbook>")
    }

    private fun workbookRels() = buildString {
        append(XML_HEAD)
        append("<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">")
        sheets.indices.forEach { i ->
            append("<Relationship Id=\"rId${i + 1}\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet${i + 1}.xml\"/>")
        }
        append("<Relationship Id=\"rId${sheets.size + 1}\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>")
        append("</Relationships>")
    }

    companion object {
        const val MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

        /** A file name without characters Android or Windows refuse, ending in .xlsx. */
        fun fileName(base: String): String =
            base.replace(Regex("[\\\\/:*?\"<>|]"), " ").replace(Regex("\\s+"), " ").trim().ifEmpty { "ForenSim" }.take(120) + ".xlsx"

        private fun absolute(range: String) = range.split(':').joinToString(":") { ref ->
            val col = ref.takeWhile { it.isLetter() }
            "$" + col + "$" + ref.drop(col.length)
        }
    }
}

/** A value shown as a percentage: 0.8 is "80.0%". */
data class XlsxPercent(val fraction: Double)

/** Cell looks. */
enum class XlsxStyle(internal val id: Int) { NORMAL(0), TITLE(1), HEADER(2), LABEL(6), NOTE(7), WRAP(8) }

/** A value in a chosen [style], e.g. a bold total. */
data class XlsxStyled(val value: Any?, val style: XlsxStyle)

class XlsxSheet internal constructor(val name: String) {
    internal class Row(val cells: List<Any?>, val style: XlsxStyle, val height: Double? = null)

    private val rows = mutableListOf<Row>()
    private var headerRow: Int? = null // 1-based
    private var tableEnd: Int? = null
    private var tableCols = 0
    private val fixedWidths = mutableMapOf<Int, Double>()

    /** Cell values row by row, as written (for tests and previews). */
    val values: List<List<Any?>> get() = rows.map { it.cells }

    /** Large bold title in the first column. */
    fun title(text: String) { rows += Row(listOf(text), XlsxStyle.TITLE, height = 24.0) }

    /** Grey explanatory line. */
    fun note(text: String) { rows += Row(listOf(text), XlsxStyle.NOTE) }

    /** Bold section heading. */
    fun section(text: String) { rows += Row(listOf(text), XlsxStyle.LABEL) }

    /** "Label: value" pair, label in bold. */
    fun field(label: String, value: Any?) { rows += Row(listOf(XlsxStyled(label, XlsxStyle.LABEL), value), XlsxStyle.NORMAL) }

    fun row(vararg cells: Any?) { rows += Row(cells.toList(), XlsxStyle.NORMAL) }

    fun blank() { rows += Row(emptyList(), XlsxStyle.NORMAL) }

    /** Fixes a column's width (in characters); otherwise widths follow the content. */
    fun width(column: Int, chars: Double) { fixedWidths[column] = chars }

    /**
     * A table: shaded bold header, then [data]. The first table on a sheet keeps its header in view
     * while scrolling and gets Excel's filter buttons.
     */
    fun table(headers: List<String>, data: List<List<Any?>>) {
        rows += Row(headers, XlsxStyle.HEADER, height = 20.0)
        if (headerRow == null) {
            headerRow = rows.size
            tableCols = headers.size
        }
        data.forEach { rows += Row(it, XlsxStyle.NORMAL) }
        if (tableEnd == null) tableEnd = rows.size
    }

    internal fun filterRange(): String? {
        val h = headerRow ?: return null
        val end = tableEnd ?: return null
        if (tableCols == 0) return null
        return "A$h:${col(tableCols - 1)}${maxOf(end, h)}"
    }

    internal fun xml(): String = buildString {
        append(XML_HEAD)
        append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" ")
        append("xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">")
        val maxCols = rows.maxOfOrNull { it.cells.size }?.coerceAtLeast(1) ?: 1
        append("<dimension ref=\"A1:${col(maxCols - 1)}${rows.size.coerceAtLeast(1)}\"/>")
        append("<sheetViews><sheetView workbookViewId=\"0\"")
        val h = headerRow
        if (h != null) {
            append("><pane ySplit=\"$h\" topLeftCell=\"A${h + 1}\" activePane=\"bottomLeft\" state=\"frozen\"/>")
            append("<selection pane=\"bottomLeft\" activeCell=\"A${h + 1}\" sqref=\"A${h + 1}\"/></sheetView>")
        } else append("/>")
        append("</sheetViews>")
        append("<sheetFormatPr defaultRowHeight=\"15\"/>")
        append("<cols>")
        for (c in 0 until maxCols) {
            val w = fixedWidths[c] ?: autoWidth(c)
            append("<col min=\"${c + 1}\" max=\"${c + 1}\" width=\"${"%.1f".format(java.util.Locale.US, w)}\" customWidth=\"1\"/>")
        }
        append("</cols><sheetData>")
        rows.forEachIndexed { r, row ->
            val n = r + 1
            append("<row r=\"$n\"")
            row.height?.let { append(" ht=\"$it\" customHeight=\"1\"") }
            append(">")
            row.cells.forEachIndexed { c, value -> cell(this, "${col(c)}$n", value, row.style) }
            append("</row>")
        }
        append("</sheetData>")
        filterRange()?.let { append("<autoFilter ref=\"$it\"/>") }
        append("<pageMargins left=\"0.5\" right=\"0.5\" top=\"0.75\" bottom=\"0.75\" header=\"0.3\" footer=\"0.3\"/>")
        append("<pageSetup orientation=\"landscape\" fitToWidth=\"1\" fitToHeight=\"0\"/>")
        append("</worksheet>")
    }

    /** Width from the longest text in the column (titles and notes don't stretch column A). */
    private fun autoWidth(c: Int): Double {
        val longest = rows.filter { it.style != XlsxStyle.TITLE && it.style != XlsxStyle.NOTE && !(it.style == XlsxStyle.LABEL && it.cells.size == 1) }
            .mapNotNull { it.cells.getOrNull(c) }
            .maxOfOrNull { display(it).lines().maxOf { line -> line.length } } ?: 0
        return (longest * 1.1 + 2).coerceIn(8.0, 60.0)
    }

    private fun display(v: Any?): String = when (v) {
        null -> ""
        is XlsxStyled -> display(v.value)
        is XlsxPercent -> "100.0%"
        is ZonedDateTime, is LocalDateTime -> "Dec 31, 2026 12:00 PM"
        is LocalDate -> "Dec 31, 2026"
        is Double -> if (v % 1.0 == 0.0) v.toLong().toString() else "%.2f".format(java.util.Locale.US, v)
        else -> v.toString()
    }

    private fun cell(sb: StringBuilder, ref: String, raw: Any?, rowStyle: XlsxStyle) {
        val (value, style) = if (raw is XlsxStyled) raw.value to raw.style else raw to rowStyle
        val s = style.id
        fun number(v: String, styleId: Int) = sb.append("<c r=\"$ref\" s=\"$styleId\"><v>$v</v></c>")
        when (value) {
            null -> if (s != 0) sb.append("<c r=\"$ref\" s=\"$s\"/>")
            is Int, is Long, is Short -> number(value.toString(), s)
            is Double, is Float -> {
                val d = (value as Number).toDouble()
                if (d.isNaN() || d.isInfinite()) text(sb, ref, "", s) else number(d.toBigDecimal().stripTrailingZeros().toPlainString(), s)
            }
            is XlsxPercent -> if (value.fraction.isNaN()) text(sb, ref, "", s)
                              else number(value.fraction.toBigDecimal().stripTrailingZeros().toPlainString(), if (s == 0) 3 else s)
            is ZonedDateTime -> number(serial(value.withZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime()), if (s == 0) 4 else s)
            is LocalDateTime -> number(serial(value), if (s == 0) 4 else s)
            is LocalDate -> number(serial(value.atStartOfDay()), if (s == 0) 5 else s)
            is Boolean -> text(sb, ref, if (value) "Yes" else "No", s)
            else -> text(sb, ref, value.toString(), if (s == 0 && value.toString().contains('\n')) XlsxStyle.WRAP.id else s)
        }
    }

    private fun text(sb: StringBuilder, ref: String, t: String, s: Int) {
        sb.append("<c r=\"$ref\" s=\"$s\" t=\"inlineStr\"><is><t xml:space=\"preserve\">")
        sb.append(esc(t.take(32_767)))
        sb.append("</t></is></c>")
    }

    /** Excel's date number: days since 30 Dec 1899, with the time as a fraction of a day. */
    private fun serial(t: LocalDateTime): String {
        val epoch = LocalDateTime.of(1899, 12, 30, 0, 0)
        val seconds = ChronoUnit.SECONDS.between(epoch, t)
        return "%.6f".format(java.util.Locale.US, seconds / 86_400.0)
    }
}

/** Column letters: 0 → A, 25 → Z, 26 → AA. */
internal fun col(index: Int): String {
    var i = index
    val sb = StringBuilder()
    do {
        sb.insert(0, 'A' + i % 26)
        i = i / 26 - 1
    } while (i >= 0)
    return sb.toString()
}

private const val XML_HEAD = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"

/** XML-escapes text and drops control characters XML can't hold. */
internal fun esc(s: String): String = buildString(s.length) {
    s.forEach { ch ->
        when {
            ch == '&' -> append("&amp;")
            ch == '<' -> append("&lt;")
            ch == '>' -> append("&gt;")
            ch == '"' -> append("&quot;")
            ch == '\t' || ch == '\n' || ch == '\r' -> append(ch)
            ch < ' ' || ch == '￾' || ch == '￿' -> Unit
            else -> append(ch)
        }
    }
}

private const val ROOT_RELS = XML_HEAD +
    "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
    "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>" +
    "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties\" Target=\"docProps/core.xml\"/>" +
    "<Relationship Id=\"rId3\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/extended-properties\" Target=\"docProps/app.xml\"/>" +
    "</Relationships>"

private const val APP_PROPS = XML_HEAD +
    "<Properties xmlns=\"http://schemas.openxmlformats.org/officeDocument/2006/extended-properties\">" +
    "<Application>ForenSim</Application></Properties>"

/**
 * Styles by index (XlsxStyle.id): 0 normal, 1 title, 2 table header, 3 percent, 4 date and time,
 * 5 date, 6 bold label, 7 grey note, 8 wrapped text.
 */
private const val STYLES = XML_HEAD +
    "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">" +
    "<numFmts count=\"3\">" +
    "<numFmt numFmtId=\"164\" formatCode=\"0.0%\"/>" +
    "<numFmt numFmtId=\"165\" formatCode=\"mmm d, yyyy h:mm AM/PM\"/>" +
    "<numFmt numFmtId=\"166\" formatCode=\"mmm d, yyyy\"/>" +
    "</numFmts>" +
    "<fonts count=\"5\">" +
    "<font><sz val=\"11\"/><color theme=\"1\"/><name val=\"Calibri\"/><family val=\"2\"/></font>" +
    "<font><b/><sz val=\"14\"/><color rgb=\"FF7A2335\"/><name val=\"Calibri\"/><family val=\"2\"/></font>" +
    "<font><b/><sz val=\"11\"/><color rgb=\"FFFFFFFF\"/><name val=\"Calibri\"/><family val=\"2\"/></font>" +
    "<font><b/><sz val=\"11\"/><color theme=\"1\"/><name val=\"Calibri\"/><family val=\"2\"/></font>" +
    "<font><i/><sz val=\"10\"/><color rgb=\"FF6B6B6B\"/><name val=\"Calibri\"/><family val=\"2\"/></font>" +
    "</fonts>" +
    "<fills count=\"3\">" +
    "<fill><patternFill patternType=\"none\"/></fill>" +
    "<fill><patternFill patternType=\"gray125\"/></fill>" +
    "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FF7A2335\"/><bgColor indexed=\"64\"/></patternFill></fill>" +
    "</fills>" +
    "<borders count=\"2\">" +
    "<border><left/><right/><top/><bottom/><diagonal/></border>" +
    "<border><left/><right/><top/><bottom style=\"thin\"><color rgb=\"FF5A1A27\"/></bottom><diagonal/></border>" +
    "</borders>" +
    "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>" +
    "<cellXfs count=\"9\">" +
    "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"><alignment vertical=\"top\"/></xf>" +
    "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/>" +
    "<xf numFmtId=\"0\" fontId=\"2\" fillId=\"2\" borderId=\"1\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\" applyAlignment=\"1\"><alignment vertical=\"center\"/></xf>" +
    "<xf numFmtId=\"164\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"><alignment vertical=\"top\"/></xf>" +
    "<xf numFmtId=\"165\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\" applyAlignment=\"1\"><alignment horizontal=\"left\" vertical=\"top\"/></xf>" +
    "<xf numFmtId=\"166\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\" applyAlignment=\"1\"><alignment horizontal=\"left\" vertical=\"top\"/></xf>" +
    "<xf numFmtId=\"0\" fontId=\"3\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"><alignment vertical=\"top\"/></xf>" +
    "<xf numFmtId=\"0\" fontId=\"4\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/>" +
    "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyAlignment=\"1\"><alignment vertical=\"top\" wrapText=\"1\"/></xf>" +
    "</cellXfs>" +
    "<cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles>" +
    "</styleSheet>"
