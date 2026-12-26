package com.eevdf.capabilities.alarmringer

import android.content.Context
import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields

/**
 * What the `ring/` folder answers on the packet network (7.46.0): ring now, pause the countdown, stop the ring, disarm the scheduled
 * alarm, and let go of the "already ringing" guard. The command handler asks with flat [Fields]; it never names the expiry or the
 * service. Registered through [RingSwitch.serve]. All are critical (the manifest's `serves`).
 */
internal class RingEndpoints(
    private val context: Context,
    private val bus: EventBus,
    private val net: CoreRouter,
    private val clock: Clock,
) {

    fun serve() {
        // {task, type}: rings now. Only the first expiry rings; it decides how, claims the notification and starts the service.
        net.serve(RING_NOW, "ring-endpoints.kt", EndpointHandler<Fields, Unit> { f ->
            AlarmExpiry.requestRing(context, bus, net, clock, f.string("task"), f.string("type"))
        })
        // The countdown pause: AlarmManager is disarmed and a running service is told.
        net.serve(PAUSE, "ring-endpoints.kt", EndpointHandler<Fields, Unit> { _ ->
            AlarmForegroundService.timerPause(context)
        })
        // Stops the ring: the saved state, the handoff guard, and a running service.
        net.serve(STOP, "ring-endpoints.kt", EndpointHandler<Fields, Unit> { _ ->
            AlarmForegroundService.stopAlarm(context)
        })
        // Disarms the scheduled alarm without touching a ring.
        net.serve(CANCEL_SCHEDULED, "ring-endpoints.kt", EndpointHandler<Fields, Unit> { _ ->
            AlarmForegroundService.cancelScheduledAlarm(context)
        })
        // Android refused to show or start the ring: let go of the "already ringing" guard and the wake lock so a later expiry still rings.
        net.serve(ABANDON, "ring-endpoints.kt", EndpointHandler<Fields, Unit> { _ ->
            AlarmRingHandoff.clear()
            AlarmWakeLock.release()
        })
    }

    private companion object {
        val RING_NOW = Address("alarm-ringer", "ring", "alarm.start")
        val PAUSE = Address("alarm-ringer", "ring", "countdown.pause")
        val STOP = Address("alarm-ringer", "ring", "alarm.stop")
        val CANCEL_SCHEDULED = Address("alarm-ringer", "ring", "alarm.cancel")
        val ABANDON = Address("alarm-ringer", "ring", "guard.delete")
    }
}
