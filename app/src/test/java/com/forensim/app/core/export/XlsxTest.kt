package com.forensim.app.core.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.time.LocalDate
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

class XlsxTest {
    private fun book() = XlsxWorkbook("Test").apply {
        sheet("Scores: Quiz 1/2") {
            title("Quiz scores")
            field("Exported", LocalDate.of(2026, 12, 11))
            blank()
            table(listOf("Student", "Score", "Percent", "Note"), listOf(
                listOf("Cruz, Ana & Co <b>", 8.0, XlsxPercent(0.8), "line one\nline two"),
                listOf("Santos \"Maria\"", 10, XlsxPercent(1.0), null),
            ))
        }
        sheet("Scores: Quiz 1/2") { row("duplicate name") }
    }

    private fun parts(bytes: ByteArray): Map<String, String> {
        val out = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { z -> generateSequence { z.nextEntry }.forEach { out[it.name] = z.readBytes().toString(Charsets.UTF_8) } }
        return out
    }

    @Test fun writesEveryPartAsWellFormedXml() {
        val p = parts(book().toByteArray())
        listOf("[Content_Types].xml", "_rels/.rels", "xl/workbook.xml", "xl/_rels/workbook.xml.rels", "xl/styles.xml",
            "xl/worksheets/sheet1.xml", "xl/worksheets/sheet2.xml", "docProps/core.xml", "docProps/app.xml").forEach { assertTrue(it, it in p) }
        val f = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        p.values.forEach { xml -> f.newDocumentBuilder().parse(ByteArrayInputStream(xml.toByteArray())) }
        // Header frozen and filterable; sheet names made legal and unique.
        assertTrue(p["xl/worksheets/sheet1.xml"]!!.contains("state=\"frozen\""))
        assertTrue(p["xl/worksheets/sheet1.xml"]!!.contains("<autoFilter ref=\"A4:D6\"/>"))
        assertTrue(p["xl/workbook.xml"]!!.contains("name=\"Scores  Quiz 1 2\""))
        assertTrue(p["xl/workbook.xml"]!!.contains("name=\"Scores  Quiz 1 2 (2)\""))
        // Numbers stay numbers; percent and date get their formats.
        assertTrue(p["xl/worksheets/sheet1.xml"]!!.contains("<c r=\"B5\" s=\"0\"><v>8</v></c>"))
        assertTrue(p["xl/worksheets/sheet1.xml"]!!.contains("<c r=\"C5\" s=\"3\"><v>0.8</v></c>"))
        assertTrue(p["xl/worksheets/sheet1.xml"]!!.contains("<c r=\"B2\" s=\"5\"><v>46367.000000</v></c>"))
    }

    @Test fun readerReadsBackText() {
        val rows = XlsxReader.firstSheet(book().toByteArray())!!
        assertEquals("Quiz scores", rows[0][0])
        assertEquals(listOf("Student", "Score", "Percent", "Note"), rows[3])
        assertEquals("Cruz, Ana & Co <b>", rows[4][0])
        assertEquals("Santos \"Maria\"", rows[5][0])
    }

    @Test fun columnLetters() {
        assertEquals("A", col(0)); assertEquals("Z", col(25)); assertEquals("AA", col(26)); assertEquals("AZ", col(51)); assertEquals("BA", col(52))
    }

    @Test fun fileNamesAreSafe() {
        assertEquals("Quiz 1 scores.xlsx", XlsxWorkbook.fileName("Quiz: 1/  scores"))
    }
}
