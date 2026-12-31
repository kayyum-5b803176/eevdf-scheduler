package com.eevdf.capabilities.taskscheduling

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeadlineRuleTest {

    private val t0 = 1_800_000_000_000L
    private fun at(minutes: Long) = t0 + minutes * 60_000
    private fun run(endMinute: Long, minutes: Long) = RunEnd(at(endMinute), minutes * 60)

    @Test fun `the deadline budget counts the runs of one period`() {
        assertEquals(Usage(at(60), 600), DeadlineRule.after(listOf(run(10, 5), run(70, 4), run(110, 6)), at(0), 3600, 1200))
    }

    @Test fun `runs before the person's new period do not count`() {
        assertEquals(Usage(at(100), 0), DeadlineRule.after(listOf(run(70, 4), run(90, 6)), at(100), 3600, 1200))
    }

    @Test fun `a run on the edge belongs to the new period`() = assertEquals(Usage(at(60), 60), DeadlineRule.after(listOf(run(59, 3), run(60, 1)), at(0), 3600, 1200))

    @Test fun `never more than the budget`() = assertEquals(Usage(at(0), 300), DeadlineRule.after(listOf(run(10, 10)), at(0), 3600, 300))

    @Test fun `asking again from a later period start gives the same`() {
        val runs = listOf(run(10, 5), run(70, 4), run(110, 6))
        val once = DeadlineRule.after(runs, at(0), 3600, 1200)
        assertEquals(once, DeadlineRule.after(runs, once.at, 3600, 1200))
    }

    @Test fun `period start rolls forward by whole periods without a stored roll`() {
        // periods of 10 s from t=1000
        assertEquals(1_000L, DeadlineRule.periodAt(1_000L, 10L, 5_000L))
        assertEquals(11_000L, DeadlineRule.periodAt(1_000L, 10L, 11_000L))
        assertEquals(21_000L, DeadlineRule.periodAt(1_000L, 10L, 29_999L))
    }

    @Test fun `a period that never started opens now`() {
        assertEquals(7_000L, DeadlineRule.periodAt(0L, 10L, 7_000L))
    }

    @Test fun `absolute deadline is the period start plus the relative deadline`() {
        assertEquals(1_000L + 4_000L, DeadlineRule.deadlineAt(1_000L, 10L, 4L, 2_000L))
        assertEquals(11_000L + 4_000L, DeadlineRule.deadlineAt(1_000L, 10L, 4L, 12_000L))
    }

    @Test fun `next boundary is strictly after the given instant and repeats`() {
        assertEquals(11_000L, DeadlineRule.nextPeriod(1_000L, 10L, 1_000L))
        assertEquals(11_000L, DeadlineRule.nextPeriod(1_000L, 10L, 10_999L))
        assertEquals(21_000L, DeadlineRule.nextPeriod(1_000L, 10L, 11_000L))
        assertEquals(101_000L, DeadlineRule.nextPeriod(1_000L, 10L, 95_000L))
    }

    @Test fun `no boundary exists until the accounting has started`() {
        assertNull(DeadlineRule.nextPeriod(0L, 10L, 5_000L))
        assertNull(DeadlineRule.nextPeriod(1_000L, 0L, 5_000L))
    }
}
