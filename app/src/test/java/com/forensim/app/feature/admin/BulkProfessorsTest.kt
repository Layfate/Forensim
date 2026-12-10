package com.forensim.app.feature.admin

import com.forensim.app.core.auth.PasswordPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BulkProfessorsTest {
    @Test
    fun readsNameEmailLinesInEitherOrderAndSkipsHeader() {
        val (rows, bad) = parseStaffList(
            Char(0xFEFF) + "Full name,Email\n" +
                "Maria Santos, Maria.Santos@school.edu\n" +
                "juan.cruz@school.edu;Juan Cruz\n" +
                "\n" +
                "\"Dela Cruz, Ana\",ana@school.edu\n" +
                "Ana again,ANA@school.edu\n" +
                "No email here\n" +
                "x,short@school.edu\n",
        )
        assertEquals(listOf("Maria Santos" to "maria.santos@school.edu", "Juan Cruz" to "juan.cruz@school.edu",
            "Dela Cruz Ana" to "ana@school.edu"), rows.map { it.name to it.email })
        assertEquals(listOf("No email here", "x,short@school.edu"), bad)
    }

    @Test
    fun temporaryPasswordsMeetThePolicyAndDiffer() {
        val passwords = List(200) { temporaryPassword() }
        passwords.forEach { assertTrue("'$it' should meet the policy", PasswordPolicy.isValid(it)) }
        assertEquals(passwords.size, passwords.toSet().size)
    }
}
