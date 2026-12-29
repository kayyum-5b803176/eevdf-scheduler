package com.eevdf.capabilities.sound

import android.content.Context
import com.eevdf.kernel.eventbus.CapabilityStart
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.SoundCue
import com.eevdf.kernel.eventbus.Topics
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Multicasts
import com.eevdf.kernel.network.SequenceWatch
import com.eevdf.kernel.network.toAlarmRingingEvent

/**
 * This capability's ONLY bus wiring. [SoundManager] is never called from
 * anywhere else — every trigger arrives here as a topic, and every real
 * playback action this handler causes is itself published back out as a
 * topic, so the bus-log screen shows the actual thing that happened, not
 * just the request for it.
 *
 * WHY [Topics.SOUND_STOPPED] ONLY FOLLOWS [Multicasts.ALARM_CHANGED]
 * ------------------------------------------------------------------
 * [Topics.SOUND_CUE_REQUESTED] triggers a one-shot action cue
 * (`playExecuteSound`/`playWaitSound`) that completes on its own — there is
 * no explicit "stop" call for it to publish a stopped event from, and no
 * Android API gives a reliable external completion callback for it either.
 * Only the alarm path has an explicit, externally-triggered stop
 * ([Multicasts.ALARM_CHANGED]), so only that path has a corresponding
 * [Topics.SOUND_STOPPED].
 */
class SoundCueHandler(
    private val appContext: Context,
    private val bus: EventBus,
    net: CoreRouter,
) : CapabilityStart {
    private val alarms = SequenceWatch()

    init {
        net.serve(ALARM_CHANGED, "sound-cue-handler.kt", EndpointHandler<Fields, Unit> { fields -> onAlarm(fields) })
        net.subscribe(Multicasts.ALARM_CHANGED, ALARM_CHANGED)
        // task-wake's preempt card is waiting for an answer: ring the wake's profile like an
        // alarm of that task type, and stop as soon as it is answered. Not ALARM_CHANGED: that
        // report means "a timer expired" and other capabilities (multi-device sync) act on it.
        bus.subscribe(Topics.WAKE_ALERT_REQUESTED, CAPABILITY_ID) { profile ->
            SoundManager.startAlarmForType(appContext, prefs(), profile)
            bus.publish(Topics.SOUND_STARTED, "wake:$profile", CAPABILITY_ID)
        }
        bus.subscribe(Topics.WAKE_ALERT_STOP_REQUESTED, CAPABILITY_ID) {
            SoundManager.stop(appContext)
            bus.publish(Topics.SOUND_STOPPED, Unit, CAPABILITY_ID)
        }
        bus.subscribe(Topics.SOUND_CUE_REQUESTED, CAPABILITY_ID) { cue ->
            when (cue) {
                SoundCue.EXECUTE -> SoundManager.playExecuteSound(appContext, prefs())
                SoundCue.WAIT    -> SoundManager.playWaitSound(appContext, prefs())
            }
            bus.publish(Topics.SOUND_STARTED, "cue:${cue.name}", CAPABILITY_ID)
        }
    }

    /** The timer alarm rings or was stopped. One at a time and by number, so a stop is never followed by the start it belongs to. */
    private suspend fun onAlarm(fields: Fields) {
        val event = fields.toAlarmRingingEvent()
        val done = synchronized(alarms) {
            when {
                alarms.accept(fields).stale -> null
                event == null -> { SoundManager.stop(appContext); STOPPED }
                // Another synced phone is the one ringing (Handover mode).
                event.silent -> null
                else -> { SoundManager.startAlarmForType(appContext, prefs(), event.taskType); STARTED }
            }
        }
        when (done) {
            STARTED -> bus.publish(Topics.SOUND_STARTED, "alarm:${event?.taskType}", CAPABILITY_ID)
            STOPPED -> bus.publish(Topics.SOUND_STOPPED, Unit, CAPABILITY_ID)
        }
    }

    private fun prefs() = appContext.getSharedPreferences("eevdf_prefs", Context.MODE_PRIVATE)

    private companion object {
        const val CAPABILITY_ID = "sound"
        const val STARTED = "started"
        const val STOPPED = "stopped"
        val ALARM_CHANGED = Address("sound", "alarm.changed")
    }
}
