package com.eevdf.capabilities.alarmringer

import com.eevdf.kernel.eventbus.RestoreRequest

/**
 * What to do with the saved timer alarm when the system may have forgotten it ([com.eevdf.kernel.eventbus.Topics.SYSTEM_RESTORE_REQUESTED]).
 * Pure, so it is unit-tested without a phone. The saved [AlarmState] is the source of truth: it is written before every
 * AlarmManager call and cleared on pause / stop, so `Scheduled` means a timer that should be counting down.
 */
internal object TimerRestorePlan {

    enum class Action {
        /** Nothing saved to restore (idle, or already ringing). */
        NONE,

        /** Still in the future: put the alarm back with the same trigger time. */
        REARM,

        /** Due, but not more than 2 minutes ago: ring it as a normal expiry. */
        RING_LATE,

        /** More than 2 minutes late: a silent notice now; the app finishes the run and rings once when it is opened. */
        MISSED,
    }

    fun decide(state: AlarmState, req: RestoreRequest): Action = when (state) {
        is AlarmState.Scheduled -> when {
            state.triggerEpoch > req.nowEpochMs -> Action.REARM
            req.isMissed(state.triggerEpoch) -> Action.MISSED
            else -> Action.RING_LATE
        }
        else -> Action.NONE
    }
}
