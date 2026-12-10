package com.forensim.app.feature.quiz

import com.forensim.app.core.model.Question
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QuestionTypeLabelTest {
    private fun q(id: String, kind: String) = Question(id = id, quizId = "q", position = 0, prompt = "p", kind = kind)

    @Test
    fun choiceOnlyQuizHasNoLabel() {
        val all = listOf(q("1", "choice"), q("2", "choice"))
        assertNull(questionTypeLabel(all[0], all))
    }

    @Test
    fun singleOtherKindIsNamedWithoutParts() {
        val all = listOf(q("1", "true_false"), q("2", "true_false"))
        assertEquals("True or false", questionTypeLabel(all[0], all))
    }

    @Test
    fun groupedQuizNumbersPartsInOrder() {
        val all = listOf(q("1", "choice"), q("2", "true_false"), q("3", "fill_blank"))
        assertEquals("Part I · Multiple choice", questionTypeLabel(all[0], all))
        assertEquals("Part II · True or false", questionTypeLabel(all[1], all))
        assertEquals("Part III · Fill in the blank", questionTypeLabel(all[2], all))
    }

    @Test
    fun partsSkipKindsNotInTheQuiz() {
        val all = listOf(q("1", "true_false"), q("2", "fill_blank"))
        assertEquals("Part I · True or false", questionTypeLabel(all[0], all))
        assertEquals("Part II · Fill in the blank", questionTypeLabel(all[1], all))
    }

    @Test
    fun mixedOrderNamesTypesWithoutParts() {
        val all = listOf(q("1", "fill_blank"), q("2", "choice"), q("3", "true_false"))
        assertEquals("Multiple choice", questionTypeLabel(all[1], all))
        assertEquals("Fill in the blank", questionTypeLabel(all[0], all))
    }
}
