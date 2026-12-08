package com.eevdf.capabilities.callautoswitch

import com.eevdf.kernel.eventbus.TimerStateSnapshot
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The call switch's yes/no decisions, as functions of what the timer owner reported. */
class CallSwitchRulesTest {

    private fun state(taskId: String? = "t1", slot: String? = null, running: Boolean = false) =
        TimerStateSnapshot(taskId = taskId, taskName = taskId, running = running, interruptSlot = slot)

    // ── is the call task current / running ────────────────────────────────────

    @Test fun callTaskIsCurrent_whenTheCurrentTaskHoldsTheCallSlot() =
        assertTrue(CallSwitchRules.callTaskIsCurrent(state(slot = "A"), "A"))

    @Test fun callTaskIsNotCurrent_forAnotherSlot() =
        assertFalse(CallSwitchRules.callTaskIsCurrent(state(slot = "B"), "A"))

    @Test fun callTaskIsNotCurrent_forAnOrdinaryTask() =
        assertFalse(CallSwitchRules.callTaskIsCurrent(state(slot = null), "A"))

    @Test fun callTaskIsNotCurrent_whenNothingIsSelected() =
        assertFalse(CallSwitchRules.callTaskIsCurrent(state(taskId = null, slot = "A"), "A"))

    @Test fun callTaskIsNotCurrent_whenTheOwnerDidNotAnswer() =
        assertFalse(CallSwitchRules.callTaskIsCurrent(null, "A"))

    @Test fun callTaskIsRunning_needsBothCurrentAndRunning() {
        assertTrue(CallSwitchRules.callTaskIsRunning(state(slot = "A", running = true), "A"))
        assertFalse(CallSwitchRules.callTaskIsRunning(state(slot = "A", running = false), "A"))
        assertFalse(CallSwitchRules.callTaskIsRunning(state(slot = null, running = true), "A"))
        assertFalse(CallSwitchRules.callTaskIsRunning(null, "A"))
    }

    // ── is there something to come back to ────────────────────────────────────

    @Test fun somethingToReturnTo_anOrdinaryTaskIsSelected() =
        assertTrue(CallSwitchRules.hasSomethingToReturnTo(state(slot = null, running = true)))

    @Test fun somethingToReturnTo_aPausedTaskStillCounts() =
        assertTrue(CallSwitchRules.hasSomethingToReturnTo(state(slot = null, running = false)))

    @Test fun nothingToReturnTo_whenNothingIsSelected() =
        assertFalse(CallSwitchRules.hasSomethingToReturnTo(state(taskId = null)))

    @Test fun somethingToReturnTo_theCallTaskCountsLikeAnyOtherTask() {
        assertTrue(CallSwitchRules.hasSomethingToReturnTo(state(slot = "A", running = true)))
        assertTrue(CallSwitchRules.hasSomethingToReturnTo(state(slot = "A", running = false)))
    }

    @Test fun nothingToReturnTo_whenTheOwnerDidNotAnswer() =
        assertFalse(CallSwitchRules.hasSomethingToReturnTo(null))

    // ── at call end ───────────────────────────────────────────────────────────

    @Test fun previousIsCurrent_onlyWhenTheSameTaskIsCurrent() {
        assertTrue(CallSwitchRules.previousIsCurrent(state(taskId = "t1"), "t1"))
        assertFalse(CallSwitchRules.previousIsCurrent(state(taskId = "t2"), "t1"))
        assertFalse(CallSwitchRules.previousIsCurrent(state(taskId = null), "t1"))
        assertFalse(CallSwitchRules.previousIsCurrent(null, "t1"))
    }
}
