package com.eevdf.capabilities.taskwake

import com.eevdf.capabilities.taskwake.ClassWakeRules.Entity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The class wake's rules: Linux wakeup preemption, throttling, deadline periods. */
class ClassWakeRulesTest {

    private val dl = ClassWakeRules.DL
    private val rt = ClassWakeRules.RT
    private val fair = ClassWakeRules.FAIR

    private fun rtE(p: Int) = Entity(rt, rtPriority = p)
    private fun dlE(deadline: Long) = Entity(dl, dlDeadlineMs = deadline)
    private val fairE = Entity(fair)

    // ── Who may preempt whom ──────────────────────────────────────────────────

    @Test fun `a higher class always preempts`() {
        assertTrue(ClassWakeRules.canPreempt(dlE(1_000L), rtE(99)))
        assertTrue(ClassWakeRules.canPreempt(dlE(1_000L), fairE))
        assertTrue(ClassWakeRules.canPreempt(rtE(1), fairE))
        assertTrue(ClassWakeRules.canPreempt(rtE(1), Entity("idle_sched_class")))
    }

    @Test fun `a lower class never preempts, whatever its numbers`() {
        assertFalse(ClassWakeRules.canPreempt(rtE(99), dlE(Long.MAX_VALUE - 1)))
        assertFalse(ClassWakeRules.canPreempt(fairE, rtE(1)))
        assertFalse(ClassWakeRules.canPreempt(dlE(1L), Entity("stop_sched_class")))
    }

    @Test fun `realtime needs a strictly higher priority — equal does not preempt`() {
        assertTrue(ClassWakeRules.canPreempt(rtE(60), rtE(50)))
        assertFalse(ClassWakeRules.canPreempt(rtE(50), rtE(50)))
        assertFalse(ClassWakeRules.canPreempt(rtE(40), rtE(50)))
    }

    @Test fun `deadline needs a strictly earlier deadline`() {
        assertTrue(ClassWakeRules.canPreempt(dlE(1_000L), dlE(2_000L)))
        assertFalse(ClassWakeRules.canPreempt(dlE(2_000L), dlE(2_000L)))
        assertFalse(ClassWakeRules.canPreempt(dlE(3_000L), dlE(2_000L)))
    }

    @Test fun `two fair tasks never preempt each other as a class wake`() {
        assertFalse(ClassWakeRules.canPreempt(fairE, fairE))
    }

    // ── Throttling: acting as fair ────────────────────────────────────────────

    @Test fun `a deadline task without budget acts as fair`() {
        assertEquals(fair, ClassWakeRules.effectiveClass(dl, dlHoldsBudget = false, rtWindowOpen = true))
        assertEquals(dl, ClassWakeRules.effectiveClass(dl, dlHoldsBudget = true, rtWindowOpen = false))
    }

    @Test fun `a realtime task outside its window acts as fair`() {
        assertEquals(fair, ClassWakeRules.effectiveClass(rt, dlHoldsBudget = true, rtWindowOpen = false))
        assertEquals(rt, ClassWakeRules.effectiveClass(rt, dlHoldsBudget = false, rtWindowOpen = true))
    }

    @Test fun `stop and idle stay as declared and unknown counts as fair`() {
        assertEquals("stop_sched_class", ClassWakeRules.effectiveClass("stop_sched_class", false, false))
        assertEquals("idle_sched_class", ClassWakeRules.effectiveClass("idle_sched_class", false, false))
        assertEquals(fair, ClassWakeRules.effectiveClass("nonsense", true, true))
    }

    // ── Ordering candidates ───────────────────────────────────────────────────

    @Test fun `candidates order by class, then priority, then deadline`() {
        val sorted = listOf(rtE(70), dlE(5_000L), rtE(90), dlE(1_000L))
            .sortedWith { a, b -> ClassWakeRules.compare(a, b) }
        assertEquals(listOf(dlE(1_000L), dlE(5_000L), rtE(90), rtE(70)), sorted)
    }

    // ── A missed alarm ────────────────────────────────────────────────────────

    @Test fun `an armed target that is already past was missed`() {
        assertEquals(5_000L, ClassWakeRules.missedAlarmTarget(armedAtMs = 5_000L, nowMs = 9_000L))
    }

    @Test fun `a target that is now counts as due`() {
        assertEquals(5_000L, ClassWakeRules.missedAlarmTarget(5_000L, 5_000L))
    }

    @Test fun `a target still ahead was not missed`() {
        assertNull(ClassWakeRules.missedAlarmTarget(9_000L, 5_000L))
    }

    @Test fun `no alarm armed means nothing was missed`() {
        assertNull(ClassWakeRules.missedAlarmTarget(0L, 5_000L))
        assertNull(ClassWakeRules.missedAlarmTarget(-1L, 5_000L))
    }
}
