package com.eevdf.capabilities.callautoswitch

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.eevdf.capabilities.runhistory.RunSession
import com.eevdf.capabilities.settingsstorage.state.AutoSwitchPrefs
import com.eevdf.capabilities.taskstorage.TaskRepository
import com.eevdf.capabilities.taskstorage.TaskTimerState
import com.eevdf.capabilities.taskstorage.timerState
import com.eevdf.capabilities.taskstorage.withTimerState
import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.eventbus.AlarmTimerStartRequest
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.LatestValue
import com.eevdf.kernel.eventbus.TimerRunningState
import com.eevdf.kernel.eventbus.Topics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * What a tap on the hover bubble DOES. Moved here unchanged from the old `BubbleOverlayService` when the bubble's window
 * moved to an accessibility service (6.67.0): the window mechanics changed, the tap behaviour did not.
 *
 * Decision table (mirrors TaskViewModel.handleBubbleTap):
 *   Running task == call task → pause call task             (green → blue)
 *   Running task != call task → pause it, start call task   (blue → green)
 *   No task running           → start call task             (blue → green)
 *
 * vruntime and RunLog are credited on every pause — same pattern as CallSwitchService — so stats are never lost
 * regardless of Activity state. The local [timerState] snapshot is updated before [onStateChanged] runs, so the dot
 * repaints with the new colour at once.
 */
internal class BubbleTapHandler(
    private val context: Context,
    private val bus: EventBus,
    private val clock: Clock,
    private val repository: TaskRepository,
    private val scope: CoroutineScope,
    private val timerState: LatestValue<TimerRunningState>,
    private val onStateChanged: () -> Unit,
) {

    /** A genuine tap (not a drag): a short buzz, then the tap action. */
    fun onBubbleTapped() {
        performHapticFeedback()
        dispatchTap()
    }

    /**
     * Single dispatch point for all bubble taps.
     *
     * `overlay.bubble-tapped` is heard by MainActivity while it is on screen (it calls the ViewModel's own handler);
     * the direct database path below always runs as well, exactly as before — the bubble is hidden while this app is
     * in front, so the two never both act on one tap in practice.
     */
    private fun dispatchTap() {
        scope.launch { bus.publish(Topics.BUBBLE_TAPPED, Unit, CAPABILITY_ID) }
        handleTapInBackground()
    }

    private fun handleTapInBackground() {
        val callTaskId = AutoSwitchPrefs.getCallTaskId(context) ?: return
        scope.launch {
            val repo = repository
            val nowMs = clock.nowEpochMillis()

            val runningTask = repo.getRunningTask()

            if (runningTask?.id == callTaskId) {
                // ── Call task is running → pause it ──────────────────────────
                val startEpoch = runningTask.startTimeEpoch
                val paused     = runningTask.withTimerState(
                    TaskTimerState.pause(runningTask.timerState, nowMs), nowMs)
                repo.update(paused)

                val session = RunSession.Paused(runningTask.id, startEpoch, nowMs)
                if (session.wallClockSeconds > 0 && startEpoch > 0L)
                    repo.updateVruntimeAfterRun(paused, session)

                scope.launch {
                    timerState.setAndPublish(
                        bus, Topics.TIMER_RUNNING_CHANGED, TimerRunningState(), CAPABILITY_ID,
                    )
                }
                scope.launch { bus.publish(Topics.ALARM_TIMER_PAUSE_REQUESTED, Unit, CAPABILITY_ID) }

            } else {
                // ── Switch to call task ───────────────────────────────────────
                if (runningTask != null) {
                    val startEpoch = runningTask.startTimeEpoch
                    val paused     = runningTask.withTimerState(
                        TaskTimerState.pause(runningTask.timerState, nowMs), nowMs)
                    repo.update(paused)

                    val session = RunSession.Paused(runningTask.id, startEpoch, nowMs)
                    if (session.wallClockSeconds > 0 && startEpoch > 0L)
                        repo.updateVruntimeAfterRun(paused, session)
                }

                val callTask = repo.getTaskById(callTaskId)
                if (callTask == null || callTask.isCompleted) return@launch

                val runState        = TaskTimerState.resume(callTask.timerState, nowMs)
                val runningCallTask = callTask.withTimerState(runState, nowMs)
                repo.update(runningCallTask)

                scope.launch {
                    timerState.setAndPublish(
                        bus, Topics.TIMER_RUNNING_CHANGED,
                        TimerRunningState(true, true, true),
                        CAPABILITY_ID,
                    )
                }
                scope.launch {
                    bus.publish(
                        Topics.ALARM_TIMER_START_REQUESTED,
                        AlarmTimerStartRequest(
                            callTask.name,
                            runningCallTask.remainingSeconds,
                            callTask.taskType,
                            runningCallTask.remainingSeconds,
                        ),
                        CAPABILITY_ID,
                    )
                }
            }

            // Force the dot to repaint now — don't wait for the next tick
            onStateChanged()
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
