package com.eevdf.capabilities.taskscheduling

import org.junit.Assert.assertEquals
import org.junit.Test

class QuotaRuleTest {

    private val t0 = 1_800_000_000_000L
    private fun at(minutes: Long) = t0 + minutes * 60_000
    private fun run(endMinute: Long, minutes: Long) = RunEnd(at(endMinute), minutes * 60)

    @Test fun `no runs, nothing used`() = assertEquals(Usage(0, 0), QuotaRule.after(emptyList(), 300, 600))

    @Test fun `the budget comes back between two runs`() {
        // 5 minutes per 10: half a second comes back per second. 4 used, 6 minutes later 3 are back, then 2 more used.
        assertEquals(Usage(at(6), 180), QuotaRule.after(listOf(run(0, 4), run(6, 2)), 300, 600))
    }

    @Test fun `it never comes back below zero`() = assertEquals(Usage(at(500), 60), QuotaRule.after(listOf(run(0, 4), run(500, 1)), 300, 600))

    @Test fun `over the quota is kept as debt`() = assertEquals(Usage(at(20), 1200), QuotaRule.after(listOf(run(20, 20)), 300, 600))

    @Test fun `the same runs always give the same answer`() {
        val runs = (1L..200L).map { run(it * 7, it % 5 + 1) }
        assertEquals(QuotaRule.after(runs, 300, 600), QuotaRule.after(runs.toList(), 300, 600))
    }

    @Test fun `it is back exactly when it says`() {
        val random = java.util.Random(4)
        repeat(3000) {
            val quota = 1L + random.nextInt(4000); val period = 1L + random.nextInt(90_000); val usage = Usage(at(0), random.nextInt(9000).toLong())
            val now = at(0) + random.nextInt(2_000_000)
            fun over(t: Long) = QuotaRule.isOver(QuotaRule.used(usage, quota, period, t), quota)
            val wait = QuotaRule.backInMs(usage, quota, period, now)
            if (wait == null) assertEquals(false, over(now)) else { assertEquals(true, over(now)); assertEquals(true, over(now + wait - 1)); assertEquals(false, over(now + wait)) }
        }
    }
}
