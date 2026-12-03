package com.eevdf.capabilities.taskwake

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The scheduled wake's optional Linux rule ("linux preemption rule" in Settings ▸ core ▸ rules). */
class WakeRulesLinuxTest {

    private val dl = "dl_sched_class"
    private val rt = "rt_sched_class"
    private val fair = "fair_sched_class"
    private val never = Long.MAX_VALUE

    private fun linux(wc: String, wp: Int, wd: Long = never, cc: String, cp: Int, cd: Long = never) =
        WakeRules.canPreemptLinux(wc, wp, wd, cc, cp, cd)

    @Test fun `equal realtime priority preempts by the original rule but not by the linux rule`() {
        assertTrue(WakeRules.canPreempt(rt, 50, rt, 50))
        assertFalse(linux(rt, 50, cc = rt, cp = 50))
    }

    @Test fun `realtime needs a strictly higher priority`() {
        assertTrue(linux(rt, 60, cc = rt, cp = 50))
        assertFalse(linux(rt, 40, cc = rt, cp = 50))
    }

    @Test fun `deadline needs a strictly earlier deadline`() {
        assertTrue(linux(dl, 4, wd = 1_000L, cc = dl, cp = 4, cd = 2_000L))
        assertFalse(linux(dl, 4, wd = 2_000L, cc = dl, cp = 4, cd = 2_000L))
        assertFalse(linux(dl, 4, wd = 3_000L, cc = dl, cp = 4, cd = 2_000L))
    }

    @Test fun `deadline is decided by the deadline, not by the priority number`() {
        // a much higher priority number does not help a later deadline
        assertFalse(linux(dl, 99, wd = 5_000L, cc = dl, cp = 1, cd = 2_000L))
        assertTrue(linux(dl, 1, wd = 1_000L, cc = dl, cp = 99, cd = 2_000L))
    }

    @Test fun `a different class is decided by the class exactly as before`() {
        assertTrue(linux(dl, 1, wd = never - 1, cc = rt, cp = 99))
        assertTrue(linux(rt, 1, cc = fair, cp = 9))
        assertFalse(linux(fair, 9, cc = rt, cp = 1))
        assertFalse(linux(rt, 99, cc = dl, cp = 1, cd = 5L))
    }

    @Test fun `ordinary tasks keep the original rule, equal priority included`() {
        assertTrue(linux(fair, 4, cc = fair, cp = 4))
        assertTrue(linux(fair, 5, cc = fair, cp = 4))
        assertFalse(linux(fair, 3, cc = fair, cp = 4))
    }

    @Test fun `the original rule is untouched by the new one`() {
        assertTrue(WakeRules.canPreempt(dl, 1, rt, 99))
        assertTrue(WakeRules.canPreempt(rt, 50, rt, 50))
        assertFalse(WakeRules.canPreempt(rt, 40, rt, 50))
    }
}
