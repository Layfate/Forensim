package com.forensim.app.feature.simulation

import com.forensim.app.core.network.ApiException
import com.forensim.app.feature.simulation.CaseCode.Scan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CaseCodeTest {
    private val code = "K7M2QX"

    @Test fun newQrRoundTrips() {
        val qr = CaseCode.qrContent(code)
        assertTrue(qr.startsWith("FORENSIM:CASE:2:K7M2QX:"))
        assertEquals(Scan.Valid(code), CaseCode.parseScan(qr))
    }

    @Test fun lowercaseAndPaddedQrStillReads() {
        assertEquals(Scan.Valid(code), CaseCode.parseScan("  " + CaseCode.qrContent(code).lowercase() + "\n"))
    }

    @Test fun oldVersionOneQrStillWorks() {
        assertEquals(Scan.Valid(code), CaseCode.parseScan("FORENSIM:CASE:K7M2QX"))
    }

    @Test fun bareCodeQrIsAccepted() {
        assertEquals(Scan.Valid(code), CaseCode.parseScan("k7m2qx"))
    }

    @Test fun wrongCheckCharacterIsDamaged() {
        val qr = CaseCode.qrContent(code)
        val good = qr.last()
        val bad = CaseCode.ALPHABET.first { it != good }
        assertEquals(Scan.Damaged, CaseCode.parseScan(qr.dropLast(1) + bad))
    }

    @Test fun everySingleCharacterMistakeIsCaught() {
        val check = CaseCode.checkChar(code)
        for (i in code.indices) for (c in CaseCode.ALPHABET) {
            if (c == code[i]) continue
            val typo = code.substring(0, i) + c + code.substring(i + 1)
            assertNotEquals("$typo should not share $code's check", check, CaseCode.checkChar(typo))
        }
    }

    @Test fun adjacentSwapsAreCaught() {
        val check = CaseCode.checkChar(code)
        for (i in 0 until code.length - 1) {
            if (code[i] == code[i + 1]) continue
            val swapped = code.substring(0, i) + code[i + 1] + code[i] + code.substring(i + 2)
            assertNotEquals(check, CaseCode.checkChar(swapped))
        }
    }

    @Test fun damagedForensimPayloads() {
        assertEquals(Scan.Damaged, CaseCode.parseScan("FORENSIM:CASE:2:K7M2QX"))
        assertEquals(Scan.Damaged, CaseCode.parseScan("FORENSIM:CASE:2:K7M2Q0:A"))
        assertEquals(Scan.Damaged, CaseCode.parseScan("FORENSIM:CASE:XYZ"))
        assertEquals(Scan.Damaged, CaseCode.parseScan("FORENSIM:CASE:1:K7M2QX:A"))
    }

    @Test fun newerVersionIsReported() {
        assertEquals(Scan.Newer, CaseCode.parseScan("FORENSIM:CASE:3:K7M2QX:A:extra"))
    }

    @Test fun linksAreNeverCases() {
        // Used to be read as "HTTPXY" after stripping punctuation.
        assertEquals(Scan.Link, CaseCode.parseScan("http://x.y"))
        assertEquals(Scan.Link, CaseCode.parseScan("https://evil.example/FORENSIM:CASE:K7M2QX"))
        assertEquals(Scan.Link, CaseCode.parseScan("www.example.com"))
    }

    @Test fun otherQrsAreForeign() {
        assertEquals(Scan.Foreign, CaseCode.parseScan(null))
        assertEquals(Scan.Foreign, CaseCode.parseScan(""))
        assertEquals(Scan.Foreign, CaseCode.parseScan("WIFI:S:Lab;T:WPA;P:secret;;"))
        assertEquals(Scan.Foreign, CaseCode.parseScan("K7M2QX please"))
        assertEquals(Scan.Foreign, CaseCode.parseScan("K7M-2QX"))
        assertEquals(Scan.Foreign, CaseCode.parseScan("FORENSIM:CASE:K7M2QX\u0000"))
        assertEquals(Scan.Foreign, CaseCode.parseScan("FORENSIM:CASE:" + "A".repeat(60)))
        assertEquals(Scan.Foreign, CaseCode.parseScan("X".repeat(1000)))
    }

    @Test fun everyRejectionHasAMessage() {
        listOf(Scan.Damaged, Scan.Newer, Scan.Link, Scan.Foreign).forEach { assertTrue(CaseCode.scanProblem(it)!!.isNotBlank()) }
        assertNull(CaseCode.scanProblem(Scan.Valid(code)))
    }

    @Test fun typedCodes() {
        assertEquals(code, CaseCode.parseTyped(" k7m-2qx "))
        assertNull(CaseCode.parseTyped("K7M2Q"))
        assertNull(CaseCode.parseTyped("K7M2Q0"))
        assertEquals("ABCDEF", CaseCode.clean("abcdefgh"))
        assertEquals("K7M2QX", CaseCode.clean("K7M2QXÉ"))
        assertNull(CaseCode.typedProblem("K7M"))
        assertTrue(CaseCode.typedProblem("K7M2Q0") != null)
        assertNull(CaseCode.typedProblem(code))
    }

    @Test fun simSourceOnlyAcceptsValidCodes() {
        assertEquals(SimSource.Case(code), SimSource.parse("case:K7M2QX"))
        assertTrue(SimSource.parse("case:K7M2Q0") is SimSource.Unavailable)
        assertTrue(SimSource.parse("case:../../etc") is SimSource.Unavailable)
    }

    @Test fun serverErrorsBecomeClearMessages() {
        fun msg(status: Int, text: String, sqlState: String? = null) = CaseCode.openError(ApiException(status, text, sqlState), code).message
        assertTrue(msg(404, "No case found with that code. Check it and try again.", "P0002").startsWith("There's no case with the code K7M2QX"))
        assertTrue(msg(400, "This case has been closed by your professor.").contains("closed"))
        assertTrue(msg(403, "This case belongs to a class you have not joined. Join the class first.").contains("Join that class"))
        assertTrue(msg(400, "You have already submitted this graded case.").contains("already submitted"))
        assertTrue(msg(403, "Not permitted").contains("another professor"))
        assertEquals("You're offline.", msg(0, "You're offline."))
    }
}
