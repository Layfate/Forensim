package com.forensim.app.feature

import com.forensim.app.core.model.CourseClass
import com.forensim.app.core.model.Enrollment
import com.forensim.app.core.model.Profile
import com.forensim.app.core.model.Quiz
import com.forensim.app.core.model.QuizAttempt
import com.forensim.app.core.model.SubjectClass
import com.forensim.app.feature.professor.TeachingData
import com.forensim.app.feature.professor.matchesRosterQuery
import com.forensim.app.feature.professor.recentSubmissions
import com.forensim.app.feature.student.StudentDashboard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

/** What each Home puts first: the student's next graded quiz, the professor's newest submissions. */
class HomePriorityTest {
    private val now: Instant = Instant.now()
    private fun at(days: Long, hours: Long = 0) = now.plus(Duration.ofDays(days)).plus(Duration.ofHours(hours)).toString()
    private fun quiz(id: String, kind: String = "graded", from: String? = null, until: String? = null, classId: String? = "c1", module: String = "m1") =
        Quiz(id = id, moduleId = module, title = "Quiz $id", kind = kind, classId = classId, availableFrom = from, availableUntil = until, published = true)
    private fun attempt(quiz: String, status: String, student: String = "s1", submitted: String? = null, score: Double? = null) = QuizAttempt(
        id = "$quiz-$student", quizId = quiz, studentId = student, attemptNumber = 1, status = status,
        startedAt = at(-1), submittedAt = submitted, score = score, maxScore = 10.0,
    )
    private fun dashboard(quizzes: List<Quiz>, attempts: List<QuizAttempt> = emptyList()) = StudentDashboard(
        modules = emptyList(), lessons = emptyList(), completed = emptySet(), quizzes = quizzes, attempts = attempts,
        simAttempts = emptyList(), classes = emptyList(), notice = null, fromCache = false,
        subjects = listOf(
            SubjectClass(classId = "c1", moduleId = "m1", name = "Forensic Photography · 3A", title = "Forensic Photography", joinCode = "K7QM2X"),
            SubjectClass(classId = "c2", moduleId = "m2", name = "Ballistics", title = "Ballistics", joinCode = "ABCD23", status = "pending"),
        ),
    )

    @Test fun studentHomeLeadsWithTheStartedQuizThenTheNearestDeadline() {
        val later = quiz("later", until = at(5))
        val soon = quiz("soon", until = at(1))
        val noDeadline = quiz("open")
        val notYet = quiz("notyet", from = at(2), until = at(9))
        val practice = quiz("practice", kind = "practice", until = at(0, 1))
        assertEquals("soon", dashboard(listOf(later, noDeadline, notYet, practice, soon)).upNext(now)?.id)
        // A quiz already started comes first, even with a later deadline.
        assertEquals("later", dashboard(listOf(later, soon), listOf(attempt("later", "in_progress"))).upNext(now)?.id)
        // Submitted quizzes drop out; with nothing open, the next one to open shows.
        assertEquals("notyet", dashboard(listOf(soon, notYet), listOf(attempt("soon", "submitted"))).upNext(now)?.id)
        assertNull(dashboard(listOf(practice)).upNext(now))
    }

    @Test fun aQuizIsLabelledWithTheStudentsApprovedClass() {
        val d = dashboard(emptyList())
        assertEquals("c1", d.classOf(quiz("q", classId = "c1"))?.classId)
        // Built-in quizzes match by subject; a pending class is never used.
        assertEquals("c1", d.classOf(quiz("b", classId = null, module = "m1"))?.classId)
        assertNull(d.classOf(quiz("x", classId = null, module = "m2")))
    }

    @Test fun rosterSearchMatchesNameStudentIdOrEmail() {
        val p = Profile(id = "s1", fullName = "José Dela Cruz", email = "jdc@school.edu", studentId = "2024-0117")
        assertTrue(matchesRosterQuery("", "José Dela Cruz", p))
        assertTrue(matchesRosterQuery("jose", "José Dela Cruz", p))
        assertTrue(matchesRosterQuery("cruz dela", "José Dela Cruz", p))
        assertTrue(matchesRosterQuery("0117", "José Dela Cruz", p))
        assertTrue(matchesRosterQuery("JDC@", "José Dela Cruz", p))
        assertFalse(matchesRosterQuery("santos", "José Dela Cruz", p))
        assertFalse(matchesRosterQuery("2025", "José Dela Cruz", p))
    }

    @Test fun professorHomeGroupsRecentSubmissionsByClass() {
        val photo = CourseClass(id = "c1", courseId = "co", name = "Photography · 3A", joinCode = "AAA111", moduleId = "m1")
        val ballistics = CourseClass(id = "c2", courseId = "co", name = "Ballistics · 3B", joinCode = "BBB222", moduleId = "m2")
        val other = CourseClass(id = "c3", courseId = "co", name = "Photography · 3C", joinCode = "CCC333", moduleId = "m1")
        fun enrol(k: String, s: String) = Enrollment(k, s, "active", at(-30))
        val d = TeachingData(
            courses = emptyList(),
            classes = listOf(photo, ballistics, other),
            roster = mapOf(
                "c1" to listOf(enrol("c1", "s1"), enrol("c1", "s2")),
                "c2" to listOf(enrol("c2", "s1")),
                "c3" to listOf(enrol("c3", "s3")),
            ),
            profiles = emptyMap(), modules = emptyList(), lessons = emptyList(),
            quizzes = listOf(quiz("p1", classId = "c1"), quiz("b1", classId = "c2", module = "m2"), quiz("builtin", classId = null, module = "m1")),
            quizAttempts = listOf(
                attempt("p1", "submitted", "s1", at(0, -3), 8.0),
                attempt("p1", "submitted", "s2", at(0, -1), 6.0),
                attempt("b1", "submitted", "s1", at(0, -2), 9.0),
                attempt("builtin", "submitted", "s3", at(0, -5), 7.0), // built-in quiz: the student's class of that subject
                attempt("b1", "in_progress", "s1"),
                attempt("p1", "submitted", "s1", at(-30), 5.0).copy(id = "old"), // older than two weeks
            ),
            simAttempts = emptyList(), progress = emptyList(),
        )
        val groups = recentSubmissions(d, now = now)
        assertEquals(listOf("c1", "c2", "c3"), groups.map { it.first.id })
        assertEquals(listOf("s2", "s1"), groups[0].second.map { it.studentId })
        assertEquals(listOf("b1"), groups[1].second.map { it.quizId })
        assertEquals(listOf("builtin"), groups[2].second.map { it.quizId })
        assertEquals(1, recentSubmissions(d, perClass = 1, now = now)[0].second.size)
    }
}
