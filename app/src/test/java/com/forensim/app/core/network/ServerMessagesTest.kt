package com.forensim.app.core.network

import org.junit.Assert.assertEquals
import org.junit.Test

class ServerMessagesTest {
    @Test fun rewordsTerseServerTexts() {
        assertEquals("You don't have permission to do that.", ServerMessages.polish(400, "Not permitted", "42501"))
        assertEquals("You've used all your attempts for this quiz.", ServerMessages.polish(400, "No attempts remaining", "P0001"))
        assertEquals("That already exists. Use a different name or value.",
            ServerMessages.polish(409, "duplicate key value violates unique constraint \"classes_join_code_key\"", "23505"))
        assertEquals("An account with this e-mail already exists. Sign in instead, or reset your password.",
            ServerMessages.polish(422, "User already registered", "user_already_exists"))
    }

    @Test fun keepsWrittenMessagesAndTidiesThem() {
        assertEquals("You can open at most 40 classes.", ServerMessages.polish(400, "You can open at most 40 classes", "22023"))
        assertEquals("No case found with that code. Check it and try again.",
            ServerMessages.polish(400, "No case found with that code. Check it and try again.", "P0002"))
        assertEquals("Question 3 has no text.", ServerMessages.polish(400, "question 3 has no text", null))
    }
}
