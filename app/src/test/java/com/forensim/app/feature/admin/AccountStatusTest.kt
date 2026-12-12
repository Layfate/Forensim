package com.forensim.app.feature.admin

import com.forensim.app.core.model.StatusLock
import com.forensim.app.core.network.ServerMessages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class AccountStatusTest {
    private val now = Instant.parse("2026-12-11T08:00:00Z")

    @Test fun countsChangesLeft() {
        assertEquals(5, AccountStatus.remaining(null, now))
        assertEquals(2, AccountStatus.remaining(StatusLock("u", changes = 3), now))
        assertEquals(0, AccountStatus.remaining(StatusLock("u", changes = 5, lockedUntil = "2026-12-12T07:30:00Z"), now))
    }

    @Test fun lockLastsUntilTheServersTime() {
        assertNotNull(AccountStatus.lockedUntil(StatusLock("u", 5, "2026-12-12T07:30:00+00:00"), now))
        assertNull(AccountStatus.lockedUntil(StatusLock("u", 5, "2026-12-11T07:59:00Z"), now)) // already expired
        assertNull(AccountStatus.lockedUntil(StatusLock("u", 4, null), now))
    }

    @Test fun serverLockErrorReadsInLocalTime() {
        val msg = ServerMessages.polish(400,
            "This account's status was changed 5 times in 24 hours. It can be changed again after 2099-01-02T03:04:00Z", "22023")
        assertTrue(msg, msg.startsWith("This account's status was changed 5 times in the last 24 hours, so it's locked. You can change it again "))
    }
}
