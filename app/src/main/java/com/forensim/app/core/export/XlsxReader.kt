package com.forensim.app.core.export

import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Reads the text of the first worksheet of an Excel workbook (.xlsx), enough to import a list such
 * as "Full name | Email" picked by an administrator. Formulas give their last saved value.
 */
object XlsxReader {
    /** True for a zip file (every .xlsx is one); CSV and text files are not. */
    fun isXlsx(bytes: ByteArray) = bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte() &&
        bytes[2].toInt() == 3 && bytes[3].toInt() == 4

    /** Rows of the first sheet, cells in column order (empty cells as ""). Null if unreadable. */
    fun firstSheet(bytes: ByteArray): List<List<String>>? = runCatching {
        val parts = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            generateSequence { zip.nextEntry }.forEach { e ->
                val name = e.name.removePrefix("/")
                if (name == "xl/sharedStrings.xml" || name == "xl/workbook.xml" || name == "xl/_rels/workbook.xml.rels" ||
                    name.startsWith("xl/worksheets/sheet")) {
                    // Guard against zip bombs: a list of names needs nowhere near 20 MB.
                    val data = zip.readBytes()
                    require(data.size < 20_000_000)
                    parts[name] = data
                }
            }
        }
        val shared = parts["xl/sharedStrings.xml"]?.let { xml ->
            val doc = parse(xml)
            doc.getElementsByTagNameAnyNs("si").map { si -> si.getElementsByTagNameAnyNs("t").joinToString("") { it.textContent } }
        }.orEmpty()
        val sheetPath = firstSheetPath(parts) ?: parts.keys.filter { it.startsWith("xl/worksheets/sheet") }.minOrNull() ?: return null
        val sheet = parse(parts[sheetPath] ?: return null)
        sheet.getElementsByTagNameAnyNs("row").map { row ->
            val cells = sortedMapOf<Int, String>()
            var next = 0
            row.getElementsByTagNameAnyNs("c").forEach { c ->
                val index = c.getAttribute("r").takeIf { it.isNotEmpty() }?.let(::columnIndex) ?: next
                next = index + 1
                val v = c.getElementsByTagNameAnyNs("v").firstOrNull()?.textContent
                val text = when (c.getAttribute("t")) {
                    "s" -> v?.toIntOrNull()?.let { shared.getOrNull(it) }
                    "inlineStr" -> c.getElementsByTagNameAnyNs("t").joinToString("") { it.textContent }
                    "b" -> if (v == "1") "TRUE" else "FALSE"
                    else -> v
                }
                cells[index] = text.orEmpty()
            }
            val width = (cells.keys.maxOrNull() ?: -1) + 1
            List(width) { cells[it].orEmpty() }
        }
    }.getOrNull()

    /** The first sheet as tab-separated lines (for list parsers that split on tabs and commas). */
    fun firstSheetAsLines(bytes: ByteArray): String? =
        firstSheet(bytes)?.joinToString("\n") { row -> row.joinToString("\t") { it.replace('\t', ' ').replace('\n', ' ').trim() } }

    private fun firstSheetPath(parts: Map<String, ByteArray>): String? {
        val wb = parts["xl/workbook.xml"]?.let(::parse) ?: return null
        val first = wb.getElementsByTagNameAnyNs("sheet").firstOrNull() ?: return null
        val rid = first.getAttributeNS("http://schemas.openxmlformats.org/officeDocument/2006/relationships", "id").ifEmpty { first.getAttribute("r:id") }
        val rels = parts["xl/_rels/workbook.xml.rels"]?.let(::parse) ?: return null
        val target = rels.getElementsByTagNameAnyNs("Relationship").firstOrNull { it.getAttribute("Id") == rid }?.getAttribute("Target") ?: return null
        return if (target.startsWith("/")) target.removePrefix("/") else "xl/" + target.removePrefix("./")
    }

    /** "C7" → 2. */
    private fun columnIndex(ref: String): Int = ref.takeWhile { it.isLetter() }.uppercase().fold(0) { acc, ch -> acc * 26 + (ch - 'A' + 1) } - 1

    private fun parse(xml: ByteArray): Element {
        val f = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            // No external entities or DTDs: the file comes from outside the app.
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            isExpandEntityReferences = false
        }
        return f.newDocumentBuilder().parse(ByteArrayInputStream(xml)).documentElement
    }

    private fun Element.getElementsByTagNameAnyNs(local: String): List<Element> {
        val list = getElementsByTagNameNS("*", local)
        return (0 until list.length).map { list.item(it) as Element }
    }
}
