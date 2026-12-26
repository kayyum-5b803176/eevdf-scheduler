package com.eevdf.capabilities.alarmringer

import android.content.Context
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields

/**
 * What the `schedule/` folder answers on the packet network (7.46.0): arm the timer alarm, and cancel it when it is the named
 * timer's. The command handler asks with flat [Fields]; it never names [AlarmScheduler]. Registered through [ScheduleSwitch.serve].
 * Both addresses are critical (the manifest's `serves`), so a quarantined capability still arms its alarms.
 */
internal class ScheduleEndpoints(private val context: Context, private val net: CoreRouter) {

    fun serve() {
        // {task, secs, type}: saves the timer and arms AlarmManager to fire after [secs].
        net.serve(ARM, "schedule-endpoints.kt", EndpointHandler<Fields, Unit> { f ->
            AlarmScheduler.schedule(context, f.string("task"), f.long("secs"), f.string("type"))
        })
        // {task}: forgets the saved timer and disarms AlarmManager, but only when the saved timer is counting down for [task].
        net.serve(CANCEL_FOR, "schedule-endpoints.kt", EndpointHandler<Fields, Unit> { f ->
            val saved = AlarmScheduler.currentState(context) as? AlarmState.Scheduled
            if (saved?.taskName == f.string("task")) AlarmScheduler.cancel(context)
        })
    }

    private companion object {
        val ARM = Address("alarm-ringer", "schedule", "saved-timer.plan")
        val CANCEL_FOR = Address("alarm-ringer", "schedule", "saved-timer.cancel")
    }
}
