package com.eevdf.capabilities.taskscheduling

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoadRuleTest {

    private val t0 = 1_800_000_000_000L
    private val hour = 3_600_000L
    private val half = Effort.even(50.0)
    private fun shown(load: Load) = LoadRule.shown(load.effort)

    @Test fun `pressing start changes nothing, however long the task rested`() {
        for (hours in listOf(0L, 1L, 24L, 24L * 7, 24L * 365)) {
            val last = Load(t0 - hours * hour, half)
            assertEquals(shown(LoadRule.rested(last, t0)), shown(LoadRule.afterRun(last, t0, t0, half)), 1e-9)
        }
    }

    @Test fun `a task that never ran starts at zero and climbs`() {
        assertEquals(0.0, shown(LoadRule.afterRun(null, t0, t0, half)), 0.0)
        val tenMinutes = shown(LoadRule.afterRun(null, t0, t0 + hour / 6, half))
        assertTrue(tenMinutes in 0.5..0.8)
        assertTrue(shown(LoadRule.afterRun(null, t0, t0 + hour, half)) > tenMinutes)
    }

    @Test fun `it never passes the effort, and a very long run reaches it`() = assertEquals(50.0, shown(LoadRule.afterRun(null, t0, t0 + 2000 * hour, half)), 1e-6)

    @Test fun `thinking fades first, feelings last`() {
        val (c, p, e) = LoadRule.rested(Load(t0, Effort.even(80.0)), t0 + 24 * hour).effort
        assertTrue(c < p && p < e)
    }

    @Test fun `asking on the way does not change the end`() {
        val direct = LoadRule.afterRun(Load(t0 - 5 * hour, half), t0, t0 + 2 * hour, Effort(90.0, 20.0, 60.0))
        val onTheWay = LoadRule.afterRun(LoadRule.afterRun(Load(t0 - 5 * hour, half), t0, t0 + hour, Effort(90.0, 20.0, 60.0)), t0 + hour, t0 + 2 * hour, Effort(90.0, 20.0, 60.0))
        assertEquals(shown(direct), shown(onTheWay), 1e-9)
    }

    @Test fun `a load that no run can lead to is known`() {
        val end = t0 + hour / 6
        assertFalse(LoadRule.isPossible(Load(end, half), null, t0))                                        // the old first run: full at once
        assertTrue(LoadRule.isPossible(LoadRule.afterRun(null, t0, end, Effort.even(100.0)), null, t0))
        assertTrue(LoadRule.isPossible(Load(end, Effort.NONE), null, t0))
    }
}
