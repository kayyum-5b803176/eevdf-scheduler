package com.eevdf.capabilities.taskstorage

import com.eevdf.capabilities.taskstorage.RunUsage.Ended
import com.eevdf.capabilities.taskstorage.RunUsage.Used
import org.junit.Assert.assertEquals
import org.junit.Test

class RunUsageTest {

    private val t0 = 1_800_000_000_000L
    private fun at(minutes: Long) = t0 + minutes * 60_000
    private fun run(endMinute: Long, minutes: Long) = Ended(at(endMinute), minutes * 60)

    @Test fun `no runs, nothing used`() = assertEquals(Used(0, 0), RunUsage.quota(emptyList(), 300, 600))

    @Test fun `the budget comes back between two runs`() {
        // 5 minutes per 10: half a second comes back per second. 4 used, 6 minutes later 3 are back, then 2 more used.
        assertEquals(Used(at(6), 180), RunUsage.quota(listOf(run(0, 4), run(6, 2)), 300, 600))
    }

    @Test fun `it never comes back below zero`() = assertEquals(Used(at(500), 60), RunUsage.quota(listOf(run(0, 4), run(500, 1)), 300, 600))

    @Test fun `over the quota is kept as debt`() = assertEquals(Used(at(20), 1200), RunUsage.quota(listOf(run(20, 20)), 300, 600))

    @Test fun `the same runs always give the same answer`() {
        val runs = (1L..200L).map { run(it * 7, it % 5 + 1) }
        assertEquals(RunUsage.quota(runs, 300, 600), RunUsage.quota(runs.toList(), 300, 600))
    }

    @Test fun `the deadline budget counts the runs of one period`() {
        assertEquals(Used(at(60), 600), RunUsage.deadline(listOf(run(10, 5), run(70, 4), run(110, 6)), at(0), 3600, 1200))
    }

    @Test fun `runs before the person's new period do not count`() {
        assertEquals(Used(at(100), 0), RunUsage.deadline(listOf(run(70, 4), run(90, 6)), at(100), 3600, 1200))
    }

    @Test fun `a run on the edge belongs to the new period`() = assertEquals(Used(at(60), 60), RunUsage.deadline(listOf(run(59, 3), run(60, 1)), at(0), 3600, 1200))

    @Test fun `never more than the budget`() = assertEquals(Used(at(0), 300), RunUsage.deadline(listOf(run(10, 10)), at(0), 3600, 300))

    @Test fun `asking again from a later period start gives the same`() {
        val runs = listOf(run(10, 5), run(70, 4), run(110, 6))
        val once = RunUsage.deadline(runs, at(0), 3600, 1200)
        assertEquals(once, RunUsage.deadline(runs, once.at, 3600, 1200))
    }
}
