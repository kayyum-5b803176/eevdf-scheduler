package com.eevdf.capabilities.taskscheduling

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** How the deadline budget behaved before it had a place of its own. */
class DlBudgetCharacterizationTest {

    // ── DlBudget ─────────────────────────────────────────────────────────────

    @Test fun `dl unconfigured without runtime and deadline`() {
        assertFalse(DlBudget(runtimeSeconds = 0L, deadlineSeconds = 100L).isConfigured)
        assertFalse(DlBudget(runtimeSeconds = 100L, deadlineSeconds = 0L).isConfigured)
        assertTrue(DlBudget(runtimeSeconds = 100L, deadlineSeconds = 200L).isConfigured)
    }

    @Test fun `dl period falls back to deadline when unset`() {
        assertEquals(200L, DlBudget(runtimeSeconds = 100L, deadlineSeconds = 200L).effectivePeriodSeconds)
        assertEquals(500L, DlBudget(runtimeSeconds = 100L, deadlineSeconds = 200L, periodSeconds = 500L).effectivePeriodSeconds)
    }

    /** Same sentinel as the quota: 0L start means never started -> full budget. */
    @Test fun `dl zero period start means the budget is untouched`() {
        val dl = DlBudget(
            runtimeSeconds = 100L, deadlineSeconds = 200L, periodSeconds = 200L,
            periodStartEpochSeconds = 0L, runtimeUsedSeconds = 999L,
        )
        assertTrue("never started -> active regardless of recorded usage", dl.isBudgetActiveAt(1_000L))
    }

    @Test fun `dl budget replenishes once the period elapses`() {
        val dl = DlBudget(
            runtimeSeconds = 100L, deadlineSeconds = 200L, periodSeconds = 200L,
            periodStartEpochSeconds = 1_000L, runtimeUsedSeconds = 100L,
        )
        assertFalse("exhausted inside the period", dl.isBudgetActiveAt(1_100L))
        assertTrue("replenished after the period", dl.isBudgetActiveAt(1_200L))
    }
}
