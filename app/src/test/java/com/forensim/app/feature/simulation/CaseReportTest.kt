package com.forensim.app.feature.simulation

import com.forensim.app.core.model.SimEventDto
import com.forensim.app.engine.ReportItem
import com.forensim.app.engine.SimMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class CaseReportTest {
    private fun ev(seq: Int, action: String, ts: String) = SimEventDto(seq = seq, action = action, clientTs = ts)

    private fun item(
        n: Int?, collected: Boolean = true, packaged: Boolean = true, documented: Boolean = true, contaminated: Boolean = false,
        left: Boolean = false,
    ) = ReportItem(
        evidenceId = "e$n", itemNumber = n, description = "Bloodstain", location = "floor",
        marked = documented, photographed = documented, scalePhotographed = documented,
        collectionMethod = if (collected) "Swab the stain" else null, collectedAt = if (collected) Instant.EPOCH else null,
        packaging = if (collected && packaged) "Paper bag" else null, sealedAt = null, contaminated = contaminated,
        handedTo = if (collected && packaged) "Lab intake" else null, leftInPlace = left,
    )

    @Test fun activeTimeSkipsLongBreaks() {
        val facts = reportFacts(listOf(
            ev(1, "sign_log", "2026-12-06T08:00:00Z"),
            ev(2, "marker", "2026-12-06T08:05:00Z"),   // +5 min counts
            ev(3, "collect", "2026-12-06T12:00:00Z"),  // +4 h break, skipped
            ev(4, "package", "2026-12-06T12:02:00Z"),  // +2 min counts
        ))
        assertEquals(7 * 60L, facts.activeSeconds)
        assertEquals(Instant.parse("2026-12-06T08:00:00Z"), facts.startedAt)
        assertEquals(Instant.parse("2026-12-06T08:00:00Z"), facts.logSignedAt)
        assertEquals(4, facts.actions)
    }

    @Test fun everythingDoneHasNoChecks() {
        val checks = reportChecks(listOf(item(1)), logSigned = true, mode = SimMode.PRACTICE, found = 1, total = 1,
            needsConclusion = false, isCase = false, classified = 0, sceneShots = 2)
        assertTrue(checks.isEmpty())
    }

    @Test fun leftInPlaceIsAChoiceButUnsentPackagesAreNot() {
        val ok = reportChecks(listOf(item(1, collected = false, left = true)), logSigned = true, mode = SimMode.PRACTICE,
            found = 1, total = null, needsConclusion = false, isCase = true, classified = 1, openQuestions = "Lab comparison of the print")
        assertTrue(ok.isEmpty())
        val notSent = reportChecks(listOf(item(1).copy(handedTo = null)), logSigned = true, mode = SimMode.PRACTICE,
            found = 1, total = null, needsConclusion = false, isCase = true, classified = 0)
        assertTrue(notSent.any { it.level == CheckLevel.FIX && "not handed over" in it.text })
        assertTrue(notSent.any { it.level == CheckLevel.NOTE && "how any item relates" in it.text })
        assertTrue(notSent.any { it.level == CheckLevel.NOTE && "still needs confirmation" in it.text })
    }

    @Test fun flagsFixableAndNotes() {
        val checks = reportChecks(
            listOf(item(1, packaged = false), item(2, collected = false), item(3, documented = false, contaminated = true)),
            logSigned = false, mode = SimMode.PRACTICE, found = 3, total = 5,
            needsConclusion = false, isCase = false, classified = 0, sceneShots = 0,
        )
        val fix = checks.filter { it.level == CheckLevel.FIX }.map { it.text }
        assertTrue(fix.any { "scene entry log" in it })
        assertTrue(fix.any { "3 of 5" in it })
        assertTrue(fix.any { "Item 1" in it && "packaged" in it })
        assertTrue(fix.any { "Item 2" in it && "still in the scene" in it })
        val notes = checks.filter { it.level == CheckLevel.NOTE }.map { it.text }
        assertTrue(notes.any { "fully documented" in it })
        assertTrue(notes.any { "without gloves" in it })
        assertTrue(notes.any { "overall photos" in it })
    }

    @Test fun gradedCasesDontRevealCountsOrContamination() {
        val checks = reportChecks(listOf(item(1, contaminated = true)), logSigned = true, mode = SimMode.ASSESSMENT,
            found = 1, total = 4, needsConclusion = false, isCase = true, classified = 1)
        assertTrue(checks.none { "of 4" in it.text || "gloves" in it.text })
    }
}
