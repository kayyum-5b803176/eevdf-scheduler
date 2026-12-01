package com.eevdf.capabilities.callautoswitch

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.eevdf.capabilities.settingsstorage.state.AutoSwitchPrefs
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.TaskSelectRequest
import com.eevdf.kernel.eventbus.Topics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * What a tap on the hover bubble DOES — now as requests to the timer owner, never as writes.
 *
 * Decision table (unchanged):
 *   call task is running            → pause it                                    (green → blue)
 *   another task is running         → pause it, switch to the call task, start it (blue → green)
 *   nothing is running              → switch to the call task, start it           (blue → green)
 *
 * It asks over the bus, the same way [CallSwitchHandler] does: `timer.state-requested` to see where things stand,
 * then `timer.pause-requested`, or `scheduler.task-select-requested` for the call's INT slot followed by
 * `timer.start-requested`. The owner pauses whatever runs when it selects, credits the run, schedules the alarm and handles
 * expiry. The call task is found by its INT SLOT (the one chosen in Auto Switch), not by a stored task id — nothing ever
 * stored one, which is why a tap used to do nothing on a fresh install.
 */
internal class BubbleTapHandler(
    private val context: Context,
    private val bus: EventBus,
    private val scope: CoroutineScope,
) {

    /** A genuine tap (not a drag): a short buzz, then the request(s). */
    fun onBubbleTapped() {
        performHapticFeedback()
        scope.launch { toggleCallTask() }
    }

    private suspend fun toggleCallTask() {
        val slot = AutoSwitchPrefs.getCallSlot(context) ?: return
        val state = bus.request(Topics.TIMER_STATE_REQUESTED, Unit, CAPABILITY_ID)

        if (CallSwitchRules.callTaskIsRunning(state, slot)) {
            bus.publish(Topics.TIMER_PAUSE_REQUESTED, Unit, CAPABILITY_ID)
            return
        }

        bus.publish(Topics.TASK_SELECT_REQUESTED, TaskSelectRequest(interruptSlot = slot), CAPABILITY_ID)
        // Only start if the call task really became current (no INT task on the slot → the request was ignored).
        val after = bus.request(Topics.TIMER_STATE_REQUESTED, Unit, CAPABILITY_ID)
        if (CallSwitchRules.callTaskIsCurrent(after, slot)) {
            bus.publish(Topics.TIMER_START_REQUESTED, Unit, CAPABILITY_ID)
        }
    }

    /**
     * Short confirmation buzz on a bubble tap. Uses EFFECT_CLICK (API 29+) for a crisp tick, falls back to a 40ms
     * pulse on older devices. Intentionally brief so it feels like acknowledgement, not an alarm.
     */
    private fun performHapticFeedback() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(VibratorManager::class.java)
                vm?.defaultVibrator?.let { vib ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        vib.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
                    } else {
                        @Suppress("DEPRECATION")
                        vib.vibrate(40L)
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                val vib = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    vib?.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
                } else {
                    @Suppress("DEPRECATION")
                    vib?.vibrate(40L)
                }
            }
        } catch (_: Exception) { /* Vibrator not available — silent fallback */ }
    }

    private companion object {
        const val CAPABILITY_ID = "call-autoswitch"
    }
}
