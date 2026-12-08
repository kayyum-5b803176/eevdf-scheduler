package com.eevdf.capabilities.alarmringer

import com.eevdf.capabilities.alarmringer.TimerRestorePlan.Action
import com.eevdf.kernel.eventbus.RestoreReason
import com.eevdf.kernel.eventbus.RestoreRequest
import org.junit.Assert.assertEquals
import org.junit.Test

/** What a restore does with the saved timer alarm: put it back, ring it late, or announce it as missed. */
class TimerRestorePlanTest {

    private val now = 1_000_000_000L
    private val twoMinutes = RestoreRequest.MISSED_AFTER_MS

    private fun scheduled(triggerEpoch: Long) = AlarmState.Scheduled("Write report", triggerEpoch, "DEFAULT")
    private fun request(reason: RestoreReason = RestoreReason.BOOT) = RestoreRequest(reason, now)

    @Test
    fun `a timer still in the future is re-armed`() {
        assertEquals(Action.REARM, TimerRestorePlan.decide(scheduled(now + 60_000L), request()))
    }

    @Test
    fun `a timer due this very moment is rung, not re-armed`() {
        assertEquals(Action.RING_LATE, TimerRestorePlan.decide(scheduled(now), request()))
    }

    @Test
    fun `a timer up to two minutes late rings as a normal expiry`() {
        assertEquals(Action.RING_LATE, TimerRestorePlan.decide(scheduled(now - twoMinutes), request()))
    }

    @Test
    fun `a timer more than two minutes late is missed`() {
        assertEquals(Action.MISSED, TimerRestorePlan.decide(scheduled(now - twoMinutes - 1), request()))
    }

    @Test
    fun `nothing is restored when idle or already ringing`() {
        assertEquals(Action.NONE, TimerRestorePlan.decide(AlarmState.Idle, request()))
        assertEquals(Action.NONE, TimerRestorePlan.decide(AlarmState.Ringing("Write report", "DEFAULT", now - 5_000L), request()))
    }

    @Test
    fun `the reason does not change the decision`() {
        for (reason in RestoreReason.values()) {
            assertEquals(Action.REARM, TimerRestorePlan.decide(scheduled(now + 1_000L), request(reason)))
            assertEquals(Action.MISSED, TimerRestorePlan.decide(scheduled(now - 10 * 60_000L), request(reason)))
        }
    }
}
