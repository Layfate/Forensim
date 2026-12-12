package com.forensim.app.feature.classes

import com.forensim.app.core.model.SubjectClass
import com.forensim.app.core.network.ApiException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClassCodesTest {
    private val photo = SubjectClass(classId = "c1", moduleId = "m1", name = "Forensic Photography · 3A", title = "Forensic Photography", joinCode = "K7QM2X")
    private val ballistics = photo.copy(classId = "c2", title = "Forensic Ballistics", name = "Forensic Ballistics", joinCode = "ABCD23", status = "pending")

    @Test fun cleansTypedAndPastedCodes() {
        assertEquals("K7QM2X", ClassCodes.clean(" k7qm 2x. "))
        assertEquals("FSCI-3A26", ClassCodes.clean("fsci-3a26"))
        assertEquals(16, ClassCodes.clean("A".repeat(30)).length)
        assertEquals("ABC", ClassCodes.clean("äbc!?ABC").takeLast(3))
    }

    @Test fun checksLengthBeforeSending() {
        assertNotNull(ClassCodes.problem(""))
        assertNotNull(ClassCodes.problem("K7Q"))
        assertNotNull(ClassCodes.problem("---"))
        assertNull(ClassCodes.problem("K7QM2X"))
        assertNull(ClassCodes.problem("FSCI-3A26"))
    }

    @Test fun recognisesClassesAlreadyJoined() {
        val list = listOf(photo, ballistics)
        assertTrue(ClassCodes.alreadyJoined("k7qm2x", list)!!.startsWith("You're already in Forensic Photography (3A)"))
        assertTrue(ClassCodes.alreadyJoined("ABCD23", list)!!.contains("hasn't approved"))
        assertNull(ClassCodes.alreadyJoined("ZZZZ22", list))
    }

    @Test fun explainsEachServerError() {
        assertTrue(ClassCodes.joinError(ApiException(400, "No class uses this code", "P0002"), "ZZZZ22").contains("No class uses the code ZZZZ22"))
        assertTrue(ClassCodes.joinError(ApiException(400, "This class is not accepting new students right now", "55000"), "K7QM2X")
            .contains("isn't accepting new students"))
        assertTrue(ClassCodes.joinError(ApiException(400, "Join code not recognised or enrollment is closed", "P0002"), "K7QM2X")
            .contains("may have closed enrollment"))
        assertTrue(ClassCodes.joinError(ApiException(0, "offline"), "K7QM2X").contains("offline"))
        assertTrue(ClassCodes.joinError(IllegalStateException(), "K7QM2X").startsWith("Couldn't join"))
    }

    @Test fun confirmsJoinWithClassName() {
        assertTrue(ClassCodes.joinedMessage("active", photo).startsWith("You joined Forensic Photography (3A)"))
        assertTrue(ClassCodes.joinedMessage("pending", null).startsWith("Request sent."))
    }
}
