package com.forensim.app.core.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmailPolicyTest {
    private fun invalid(email: String) = EmailPolicy.checkNewAccount(email) as EmailPolicy.Result.Invalid

    @Test fun acceptsGmailOtherProvidersAndSchools() {
        listOf(
            "juan.delacruz@gmail.com", "Juan.DelaCruz@Gmail.com", "maria.santos+forensim@gmail.com", "student01@googlemail.com",
            "ana@yahoo.com", "ana@yahoo.com.ph", "ana@outlook.com", "ana@hotmail.com", "ana@icloud.com",
            "2021-00123@school.edu.ph", "j.cruz@students.mit.edu",
        ).forEach { assertTrue(it, EmailPolicy.isAllowedForNewAccount(it)) }
    }

    @Test fun rejectsMadeUpDomains() {
        listOf("abc@xxx.xxx", "test@test.com", "me@example.com", "a@forensim.test", "juan@company.ph").forEach {
            assertFalse(it, EmailPolicy.isAllowedForNewAccount(it))
        }
        assertTrue(invalid("abc@xxx.xxx").message.contains("@xxx.xxx"))
    }

    @Test fun rejectsMalformedAddresses() {
        listOf("", "juan", "juan@", "@gmail.com", "juan@@gmail.com", "ju an@gmail.com", "juan@gmail", "juan..cruz@yahoo.com",
            ".juan@yahoo.com", "juan.@yahoo.com", "juan@-gmail.com", "juan@gmail.c0m").forEach {
            assertFalse(it, EmailPolicy.isAllowedForNewAccount(it))
        }
    }

    @Test fun followsGmailUsernameRules() {
        assertFalse(EmailPolicy.isAllowedForNewAccount("abc@gmail.com")) // under 6 characters
        assertFalse(EmailPolicy.isAllowedForNewAccount("juan_cruz@gmail.com")) // underscore
        assertFalse(EmailPolicy.isAllowedForNewAccount("juan-cruz@gmail.com")) // hyphen
        assertFalse(EmailPolicy.isAllowedForNewAccount("a".repeat(31) + "@gmail.com"))
        assertTrue(EmailPolicy.isAllowedForNewAccount("juancruz@gmail.com"))
        assertTrue(EmailPolicy.isAllowedForNewAccount("juan.cruz.2004@gmail.com"))
    }

    @Test fun suggestsFixForTypos() {
        assertEquals("juan@gmail.com", invalid("juan@gmial.com").suggestion)
        assertEquals("juan@gmail.com", invalid("juan@gmail.con").suggestion)
        assertEquals("juan@yahoo.com", invalid("juan@yahooo.com").suggestion)
    }

    @Test fun signInOnlyNeedsAWellFormedAddress() {
        assertTrue(EmailPolicy.isWellFormed("prof@forensim.test"))
        assertFalse(EmailPolicy.isWellFormed("prof@forensim"))
    }
}
