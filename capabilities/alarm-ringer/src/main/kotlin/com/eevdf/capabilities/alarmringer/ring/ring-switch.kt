package com.eevdf.capabilities.alarmringer

import android.content.Context
import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.network.CoreRouter

/**
 * The switch of the `ring/` folder (7.41.0): the ONLY file of this folder that another folder of alarm-ringer may use. The ring
 * itself (the AlarmManager receiver, the expiry, the foreground service, the stop receiver, the handoff, the wake lock) stays
 * behind it. A call from another folder passes through here, so wrong changes in the ring cannot reach the other folders except
 * through these functions. The commands from the handler arrive as local packets (7.46.0, see [RingEndpoints]); a local packet never leaves the capability, so the ring does not depend on the core or the other capabilities.
 */
internal object RingSwitch {

    /** Rings now: only the first expiry rings; decides how, claims the notification, starts the service. */
    suspend fun requestRing(context: Context, bus: EventBus, net: CoreRouter, clock: Clock, taskName: String, taskType: String) =
        AlarmExpiry.requestRing(context, bus, net, clock, taskName, taskType)

    /** Registers what this folder answers on the packet network (7.46.0): `sound.start`, `sound.stop`, `sound.cancel`, `countdown.pause`, `guard.delete`. */
    fun serve(context: Context, bus: EventBus, net: CoreRouter, clock: Clock) = RingEndpoints(context, bus, net, clock).serve()

    // What the other folders put in an Intent that is meant for the ring (names only; the classes stay behind this file).
    const val EXTRA_TASK_NAME = AlarmForegroundService.EXTRA_TASK_NAME
    const val EXTRA_TASK_TYPE = AlarmForegroundService.EXTRA_TASK_TYPE
    const val ACTION_ALARM_DONE = AlarmForegroundService.ACTION_ALARM_DONE
    const val ACTION_STOP_ALARM = AlarmStopReceiver.ACTION_STOP_ALARM
    const val ACTION_TIMER_EXPIRED = AlarmStopReceiver.ACTION_TIMER_EXPIRED

    /** The receiver AlarmManager fires. */
    val ALARM_RECEIVER: Class<*> = TimerAlarmReceiver::class.java

    /** The receiver that stops a ringing alarm. */
    val STOP_RECEIVER: Class<*> = AlarmStopReceiver::class.java
}
