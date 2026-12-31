package com.eevdf.capabilities.taskscheduling

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Edge cases of the fair class that EevdfSchedulerTest does not cover. */
class EevdfEdgeCasesTest {

    private fun t(id: String, priority: Int = 4, vruntime: Double = 0.0, running: Boolean = false) =
        SchedTask(
            id = id, parentId = null, isGroup = false, isCompleted = false, isRunning = running,
            priority = priority, timeSliceSeconds = 60L, vruntime = vruntime,
        )

    // ── EEVDF edge cases ─────────────────────────────────────────────────────

    @Test fun `averageVruntime of an empty list is zero`() {
        assertEquals(0.0, EevdfScheduler.averageVruntime(emptyList()), 1e-9)
    }

    @Test fun `advanceVruntime scales inversely with weight`() {
        assertEquals(15.0, EevdfScheduler.advanceVruntime(t("a", priority = 4), 60L), 1e-9)
        assertEquals(7.5, EevdfScheduler.advanceVruntime(t("a", priority = 8), 60L), 1e-9)
    }

    /**
     * KNOWN BUG (locked in deliberately): SchedTask.weight is
     * `internalWeight ?: priority.toDouble()`, with no floor. A task saved with
     * priority 0 divides by zero in recalculate(), producing an infinite
     * virtualDeadline, and advanceVruntime silently refuses to advance it - the
     * task can then never fall behind and can starve the queue.
     *
     * Fix: clamp weight to at least 1.0 in SchedTask, then update this test.
     */
    @Test fun `KNOWN BUG zero priority produces an infinite virtual deadline`() {
        val zero = t("zero", priority = 0)
        val out = EevdfScheduler.recalculate(listOf(zero)).single()
        assertTrue("weight 0 divides by zero", out.virtualDeadline.isInfinite() || out.virtualDeadline.isNaN())
        assertEquals("and run time is never credited", 0.0, EevdfScheduler.advanceVruntime(zero, 60L), 1e-9)
    }
}
