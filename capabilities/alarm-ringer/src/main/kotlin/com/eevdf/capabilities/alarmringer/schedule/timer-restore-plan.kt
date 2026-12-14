package com.eevdf.capabilities.alarmringer

import com.eevdf.kernel.eventbus.RestoreRequest

/**
 * What to do with the saved timer alarm when the system may have forgotten it ([com.eevdf.kernel.eventbus.Topics.SYSTEM_RESTORE_REQUESTED]).
 * Pure, so it is unit-tested without a phone. The saved [AlarmState] is the source of truth: it is written before every
 * AlarmManager call and cleared on pause / stop, so `Scheduled` means a timer that should be counting down.
 */
internal object TimerRestorePlan {

    fun decide(state: AlarmState, req: RestoreRequest): RestoreAction = when (state) {
        is AlarmState.Scheduled -> when {
            state.triggerEpoch > req.nowEpochMs -> RestoreAction.REARM
            req.isMissed(state.triggerEpoch) -> RestoreAction.MISSED
            else -> RestoreAction.RING_LATE
        }
        else -> RestoreAction.NONE
    }
}
