package com.eevdf.capabilities.taskscheduling

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** How the quota behaved before it had a place of its own. */
class QuotaCharacterizationTest {

    /** A real (non-sentinel) period start. */
    private val START = 1_700_000_000L

    // ── QuotaRule ──────────────────────────────────────────────────────────

    /** Uses are stored with the time they are for, in ms; these tests think in seconds. */
    private class Quota(val quotaSeconds: Long, periodStart: Long, usedSeconds: Long) {
        private val usage = Usage(periodStart * 1000, usedSeconds)
        fun usedAt(second: Long) = QuotaRule.used(usage, quotaSeconds, 86_400L, second * 1000)
        fun remainingAt(second: Long) = QuotaRule.left(usedAt(second), quotaSeconds)
        fun isExceededAt(second: Long) = QuotaRule.isOver(usedAt(second), quotaSeconds)
    }

    @Test fun `quota disabled when zero`() {
        assertFalse(QuotaRule.isOver(0L, 0L))
        assertEquals(-1L, QuotaRule.left(0L, 0L))
    }

    /**
     * a period start of 0 is a SENTINEL meaning "the period has not
     * started", not a real timestamp. usedAt() short-circuits on it and returns
     * raw usage with no leak-back.
     *
     * Latent quirk, deliberately recorded: epoch 0 is also a legal instant
     * (1 Jan 1970). A budget genuinely started then would never replenish. Not
     * reachable in practice, but it is why every other test here uses a
     * non-zero start.
     */
    @Test fun `zero period start is a sentinel meaning not started`() {
        val q = Quota(3600L, 0L, 600L)
        assertEquals("no leak-back when the period has not started", 600L, q.usedAt(999_999L))
    }

    @Test fun `quota leaks back over the period`() {
        // 3600s quota over an 86400s period; half a period elapsed replenishes 1800s.
        val q = Quota(3600L, START, 3600L)
        assertEquals(1800L, q.usedAt(START + 43_200L))
        assertEquals(1800L, q.remainingAt(START + 43_200L))
    }

    @Test fun `quota usage floors at zero after a full period`() {
        val q = Quota(3600L, START, 3600L)
        assertEquals(0L, q.usedAt(START + 200_000L))
        assertEquals(3600L, q.remainingAt(START + 200_000L))
    }

    @Test fun `quota exceeded exactly at the limit`() {
        // now == start, so nothing has replenished yet.
        val q = Quota(100L, START, 100L)
        assertTrue(q.isExceededAt(START))
    }

    @Test fun `quota is not exceeded once enough has leaked back`() {
        val q = Quota(100L, START, 100L)
        // 864s elapsed replenishes 1s of a 100s quota -> 99 used, under the limit.
        assertTrue(!q.isExceededAt(START + 864L))
    }
}
