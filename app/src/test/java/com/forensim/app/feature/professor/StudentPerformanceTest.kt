package com.forensim.app.feature.professor

import com.forensim.app.core.model.CourseClass
import com.forensim.app.core.model.Enrollment
import com.forensim.app.core.model.LearningModule
import com.forensim.app.core.model.Lesson
import com.forensim.app.core.model.LessonProgress
import com.forensim.app.core.model.LessonUnlock
import com.forensim.app.core.model.Profile
import com.forensim.app.core.model.Quiz
import com.forensim.app.core.model.QuizAttempt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class StudentPerformanceTest {
    private val now = Instant.parse("2026-12-06T08:00:00Z")
    private val k = CourseClass(id = "c1", courseId = "co", name = "Forensic Photography · CRIM 3A", joinCode = "ABC123", moduleId = "m1")
    private fun lesson(id: String, pos: Int) = Lesson(id = id, moduleId = "m1", position = pos, title = "Lesson $pos", published = true)
    private fun quiz(id: String, kind: String, until: String? = null) =
        Quiz(id = id, moduleId = "m1", title = "Quiz $id", kind = kind, classId = "c1", availableUntil = until, published = true)
    private fun attempt(quiz: String, score: Double, n: Int = 1, late: Boolean = false) = QuizAttempt(
        id = "$quiz-$n", quizId = quiz, studentId = "s1", attemptNumber = n, status = "submitted",
        startedAt = "2026-12-01T08:00:00Z", submittedAt = "2026-12-0${n}T09:00:00Z", late = late, score = score, maxScore = 10.0,
    )

    private val data = TeachingData(
        courses = emptyList(),
        classes = listOf(k),
        roster = mapOf("c1" to listOf(Enrollment("c1", "s1", "active", "2026-11-30T00:00:00Z"))),
        profiles = mapOf("s1" to Profile(id = "s1", fullName = "Ana, Cruz", email = "ana@example.com", studentId = "2024-001")),
        modules = listOf(LearningModule(id = "m1", courseId = "co", position = 1, slug = "photography", title = "Forensic Photography")),
        lessons = listOf(lesson("l1", 1), lesson("l2", 2), lesson("l3", 3)),
        quizzes = listOf(quiz("g1", "graded"), quiz("g2", "graded", until = "2026-12-05T00:00:00Z"), quiz("g3", "graded"), quiz("p1", "practice")),
        quizAttempts = listOf(attempt("g1", 8.0, late = true), attempt("p1", 4.0, 1), attempt("p1", 9.0, 2)),
        simAttempts = emptyList(),
        progress = listOf(LessonProgress("l1", "2026-12-02T10:00:00Z", "s1")),
        // Lesson 3 is still locked, so it isn't counted.
        lessonUnlocks = setOf(LessonUnlock("c1", "l1"), LessonUnlock("c1", "l2")),
    )

    @Test fun buildsStatusesAndBestPractice() {
        val r = studentReportCard(data, k, "s1", now)
        assertEquals(2, r.lessons.size)
        assertEquals(1, r.lessonsDone)
        assertEquals(listOf(QuizStatus.LATE, QuizStatus.MISSED, QuizStatus.NOT_TAKEN), r.graded.map { it.status })
        assertEquals(1, r.gradedTaken.size)
        val p = r.practice.single()
        assertEquals(9.0, p.score!!, 0.0)
        assertEquals(2, p.attempts)
    }

    @Test fun workbookHasSummaryAndTypedCells() {
        val book = studentWorkbook(studentReportCard(data, k, "s1", now), now)
        val rows = book.allSheets.single().values
        fun row(first: Any) = rows.first { r -> r.firstOrNull().let { (it as? com.forensim.app.core.export.XlsxStyled)?.value ?: it } == first }
        assertEquals("Ana, Cruz", row("Student")[1])
        assertEquals("1/2", row("Lessons completed")[1])
        assertTrue(rows.any { it == listOf("Category", "Item", "Status", "Score", "Max score", "Percent", "Attempts", "Date") })
        val graded = row("Graded quiz")
        assertEquals(listOf("Graded quiz", "Quiz g1", "Submitted late", 8.0, 10.0), graded.take(5))
        assertEquals(0.8, (graded[5] as com.forensim.app.core.export.XlsxPercent).fraction, 1e-9)
        val practice = row("Practice quiz")
        assertEquals("Best of 2", practice[2])
        assertEquals(2, practice[6])
        assertTrue(rows.any { it.take(3) == listOf("Lesson", "2. Lesson 2", "Not completed") })
        // Writes a real .xlsx (zip) file.
        val bytes = book.toByteArray()
        assertTrue(com.forensim.app.core.export.XlsxReader.isXlsx(bytes))
    }
}
