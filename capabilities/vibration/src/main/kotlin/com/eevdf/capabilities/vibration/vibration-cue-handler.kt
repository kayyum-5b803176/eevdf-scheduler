package com.eevdf.capabilities.vibration

import android.content.Context
import com.eevdf.kernel.eventbus.CapabilityStart
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.Topics
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Multicasts
import com.eevdf.kernel.network.SequenceWatch
import com.eevdf.kernel.network.toAlarmRingingEvent

/**
 * This capability's ONLY bus wiring — mirrors `sound`'s `SoundCueHandler`.
 * See that class's KDoc for why [Topics.VIBRATION_STOPPED] only ever follows
 * [Multicasts.ALARM_CHANGED], never [Topics.VIBRATION_PREVIEW_REQUESTED] (a
 * one-shot, self-terminating preview has no explicit stop to hang a stopped
 * event off of).
 */
class VibrationCueHandler(
    private val appContext: Context,
    private val bus: EventBus,
    net: CoreRouter,
) : CapabilityStart {
    private val alarms = SequenceWatch()

    init {
        net.serve(ALARM_CHANGED, "vibration-cue-handler.kt", EndpointHandler<Fields, Unit> { fields -> onAlarm(fields) })
        net.subscribe(Multicasts.ALARM_CHANGED, ALARM_CHANGED)
        // task-wake's preempt card — see SoundCueHandler for why this is not ALARM_CHANGED.
        bus.subscribe(Topics.WAKE_ALERT_REQUESTED, CAPABILITY_ID) { profile ->
            VibrationManager.startAlarmForType(appContext, prefs(), profile)
            bus.publish(Topics.VIBRATION_STARTED, "wake:$profile", CAPABILITY_ID)
        }
        bus.subscribe(Topics.WAKE_ALERT_STOP_REQUESTED, CAPABILITY_ID) {
            VibrationManager.stop(appContext)
            bus.publish(Topics.VIBRATION_STOPPED, Unit, CAPABILITY_ID)
        }
        bus.subscribe(Topics.VIBRATION_PREVIEW_REQUESTED, CAPABILITY_ID) { patternId ->
            VibrationManager.preview(appContext, patternId)
            bus.publish(Topics.VIBRATION_STARTED, "preview:$patternId", CAPABILITY_ID)
        }
    }

    /** The timer alarm rings or was stopped. One at a time and by number, so a stop is never followed by the start it belongs to. */
    private suspend fun onAlarm(fields: Fields) {
        val event = fields.toAlarmRingingEvent()
        val done = synchronized(alarms) {
            when {
                alarms.accept(fields).stale -> null
                event == null -> { VibrationManager.stop(appContext); STOPPED }
                // Another synced phone is the one ringing (Handover mode).
                event.silent -> null
                else -> { VibrationManager.startAlarmForType(appContext, prefs(), event.taskType); STARTED }
            }
        }
        when (done) {
            STARTED -> bus.publish(Topics.VIBRATION_STARTED, "alarm:${event?.taskType}", CAPABILITY_ID)
            STOPPED -> bus.publish(Topics.VIBRATION_STOPPED, Unit, CAPABILITY_ID)
        }
    }

    private fun prefs() = appContext.getSharedPreferences("eevdf_prefs", Context.MODE_PRIVATE)

    private companion object {
        const val CAPABILITY_ID = "vibration"
        const val STARTED = "started"
        const val STOPPED = "stopped"
        val ALARM_CHANGED = Address("vibration", "alarm.changed")
    }
}
