package com.forensim.app.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class QuizScheduleTest {
    private fun quiz(from: String?, until: String?) =
        Quiz(id = "q", moduleId = "m", title = "T", kind = "graded", availableFrom = from, availableUntil = until)

    private val now = Instant.parse("2026-12-06T08:00:00Z")

    @Test fun unscheduledQuizIsOpen() {
        assertEquals(QuizWindow.OPEN, quiz(null, null).window(now))
        assertNull(quiz(null, null).scheduleLine(now))
    }

    @Test fun beforeOpeningIsNotYetOpen() {
        assertEquals(QuizWindow.NOT_YET_OPEN, quiz("2026-12-06T09:00:00+00:00", null).window(now))
    }

    @Test fun afterClosingIsClosed() {
        assertEquals(QuizWindow.CLOSED, quiz(null, "2026-12-06T07:59:59+00:00").window(now))
    }

    @Test fun insideWindowIsOpen() {
        assertEquals(QuizWindow.OPEN, quiz("2026-12-06T07:00:00+00:00", "2026-12-06T09:00:00Z").window(now))
    }

    @Test fun parsesPostgrestOffsets() {
        assertEquals(Instant.parse("2026-12-06T00:00:00Z"), parseTimestamp("2026-12-06T08:00:00+08:00"))
        assertNull(parseTimestamp("not a date"))
    }
}
