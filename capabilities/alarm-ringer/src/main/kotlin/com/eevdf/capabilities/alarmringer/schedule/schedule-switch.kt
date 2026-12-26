package com.eevdf.capabilities.alarmringer

import android.content.Context
import com.eevdf.kernel.eventbus.RestoreRequest
import com.eevdf.kernel.network.CoreRouter

/** The timer saved as "counting down" ([AlarmState.Scheduled]), as other folders see it. */
internal typealias ScheduledTimer = AlarmState.Scheduled

/** The timer saved as "ringing" ([AlarmState.Ringing]), as other folders see it. */
internal typealias RingingTimer = AlarmState.Ringing

/** What a restore does with the saved timer: the answer of [TimerRestorePlan], named here so the folder that acts on it does not import the plan. */
internal enum class RestoreAction {
    /** Nothing saved to restore (idle, or already ringing). */
    NONE,

    /** Still in the future: put the alarm back with the same trigger time. */
    REARM,

    /** Due, but not more than 2 minutes ago: ring it as a normal expiry. */
    RING_LATE,

    /** More than 2 minutes late: a silent notice now; the app finishes the run and rings once when it is opened. */
    MISSED,
}

/** The decision of a restore and the saved timer it is about ([timer] is null only for [RestoreAction.NONE]). */
internal class RestorePlan(val action: RestoreAction, val timer: ScheduledTimer?)

/**
 * The switch of the `schedule/` folder (7.41.0): the ONLY file of this folder that another folder of alarm-ringer may use. It owns
 * the saved alarm state and AlarmManager; what it offers is what the other folders need, and nothing more. A call from another
 * folder passes through here, so a change inside this folder (the scheduler, the saved state, the restore plan) is invisible to them
 * as long as these functions keep their meaning. The packets of the network are not used here on purpose: most callers are Android
 * callbacks (a receiver, a service) that need the answer at once, and the ring must not wait on a timeout.
 */
internal object ScheduleSwitch {

    /** Registers what this folder answers on the packet network (7.46.0): `saved-timer.plan` and `saved-timer.cancel`. */
    fun serve(context: Context, net: CoreRouter) = ScheduleEndpoints(context, net).serve()

    /** Disarms AlarmManager and forgets the saved timer (a pause, or a timer that ended). */
    fun cancel(context: Context) = AlarmScheduler.cancel(context)

    /** Stops what is ringing in the saved state. */
    fun stop(context: Context) = AlarmScheduler.stop(context)

    /** The alarm went off: saved "counting down" becomes "ringing", once. False when it was not counting down (a duplicate). */
    fun onAlarmFired(context: Context): Boolean = AlarmScheduler.onAlarmFired(context)

    /** Is the AlarmManager alarm still armed in the system? */
    fun isArmedInSystem(context: Context): Boolean = AlarmScheduler.isArmedInSystem(context)

    /** Puts a saved timer back into AlarmManager with its original trigger time. */
    fun rearm(context: Context, timer: ScheduledTimer) = AlarmScheduler.rearm(context, timer)

    /** The saved timer when it is counting down, else null. */
    fun scheduledTimer(context: Context): ScheduledTimer? = AlarmScheduler.currentState(context) as? ScheduledTimer

    /** The saved timer when it is ringing, else null. */
    fun ringingTimer(context: Context): RingingTimer? = AlarmScheduler.currentState(context) as? RingingTimer

    /** What a restore at [req]'s time should do with the saved timer. */
    fun planRestore(context: Context, req: RestoreRequest): RestorePlan {
        val state = AlarmState.read(context, req.nowEpochMs)
        return RestorePlan(TimerRestorePlan.decide(state, req), state as? ScheduledTimer)
    }
}
