package com.eevdf.kernel.eventbus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The one app-wide "missed" rule, and the restore topics' names. */
class RestoreRequestTest {

    private val now = 1_000_000_000L
    private val request = RestoreRequest(RestoreReason.BOOT, now)

    @Test
    fun `due in the future is not missed`() {
        assertFalse(request.isMissed(now + 1))
    }

    @Test
    fun `exactly two minutes late is not missed, one millisecond more is`() {
        assertFalse(request.isMissed(now - RestoreRequest.MISSED_AFTER_MS))
        assertTrue(request.isMissed(now - RestoreRequest.MISSED_AFTER_MS - 1))
    }

    @Test
    fun `the threshold is two minutes`() {
        assertEquals(120_000L, RestoreRequest.MISSED_AFTER_MS)
    }

    @Test
    fun `the restore topics are named and distinct`() {
        assertEquals("system.restore-requested", Topics.SYSTEM_RESTORE_REQUESTED.name)
        assertEquals("system.restore-reported", Topics.SYSTEM_RESTORE_REPORTED.name)
        assertNotEquals(Topics.SYSTEM_RESTORE_REQUESTED.name, Topics.SYSTEM_RESTORE_REPORTED.name)
    }
}
