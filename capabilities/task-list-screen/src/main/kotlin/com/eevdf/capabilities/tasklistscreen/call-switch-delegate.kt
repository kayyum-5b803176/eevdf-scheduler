package com.eevdf.capabilities.tasklistscreen

import androidx.lifecycle.viewModelScope
import com.eevdf.kernel.eventbus.Topics
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.taskstorage.timerState
import kotlinx.coroutines.launch

/**
 * Handles the Auto Switch feature: automatically switches to a designated task
 * when a phone call starts, and restores the previous state when it ends.
 *
 * ── Dual-path architecture ────────────────────────────────────────────────────
 *
 * There are now two paths that can execute the call switch:
 *
 *   Path A — Background (preferred): [CallSwitchService] fires from the manifest
 *     BroadcastReceiver, writes DB directly, credits vruntime + RunLog, manages
 *     notifications and bubble.  Works even when the Activity is dead.
 *
 *   Path B — Foreground (UI sync): This delegate fires when the `phone.call-state-changed` bus topic
 *     is observed by MainActivity.  Its job is to synchronize ViewModel in-memory
 *     state (savedTaskBeforeCall, wasTimerRunning, LiveData) with what Path A
 *     already wrote to DB.  It must NOT double-write DB timer state or double-credit
 *     vruntime, because Path A already did that.
 *
 * Detection: if [CallSwitchService] already ran, the DB will show the call task
 * as Running (isRunning = true) when handleCallStarted() is called here.  In
 * that case we skip all DB writes and only update LiveData for UI display.
 *
 * ── State machine ─────────────────────────────────────────────────────────────
 *   callInProgress = false  (idle)
 *       ↓ handleCallStarted()
 *   callInProgress = true   (in call — timer running on call task)
 *       ↓ handleCallEnded()
 *   callInProgress = false  → restored to savedTaskBeforeCall
 */
internal class CallSwitchDelegate(private val vm: TaskViewModel) {

    /**
     * True while a call is in progress.  Separate from [savedTaskBeforeCall]
     * because savedTaskBeforeCall can legitimately be null (no card was open).
     */
    private var callInProgress:            Boolean = false

    /** The task card that was showing before the call started. Null = no card open. */
    private var savedTaskBeforeCall:       Task?   = null
    /** Placement [savedTaskBeforeCall] was actually being viewed through — see TaskInstanceRef's KDoc. */
    private var savedRefBeforeCall: TaskInstanceRef? = null

    /**
     * Whether the timer was actively running when the call arrived.
     * Restores the exact paused/running state after the call ends.
     */
    private var wasTimerRunningBeforeCall: Boolean = false

    /**
     * Called when the `phone.call-state-changed` bus topic delivers STARTED.
     *
     * If [CallSwitchService] already ran (detected by the call task being Running in DB),
     * we skip pauseTimer()/startTimer() to avoid double-crediting vruntime and
     * resetting the call task's startTimeEpoch.  Instead we only sync LiveData so
     * the UI displays the correct state.
     *
     * If [CallSwitchService] did NOT run (Activity was in foreground and handled it
     * before the service had a chance, or service was disabled), we execute the full
     * pause → switch → start sequence as before.
     *
     * ── ORDERING IS LOAD-BEARING — DO NOT REFACTOR ────────────────────────────
     *
     * pauseTimer() MUST run BEFORE we capture [savedTaskBeforeCall].
     * See the original kdoc for the full reproducer and explanation.
     */
    fun handleCallStarted(slot: String) {
        if (callInProgress) return   // guard: ignore nested / duplicate events
        callInProgress = true        // set now, before the lookup below suspends, so a duplicate event is ignored

        vm.viewModelScope.launch {
            // Resolve the interrupt task from its slot AT THE MOMENT THE CALL ARRIVES, and from the
            // DATABASE — the same lookup CallSwitchService uses. vm.interruptTask / interruptTaskB are
            // snapshots taken at start-up or when THIS view model assigned the task, so they are stale after
            // an assignment made on the Edit screen (a different view model), and their isRunning flag is never
            // current: that made the "did the service already run?" check below always answer no.
            val callTask = vm.repository.getInterruptTaskBySlot(slot)
            if (callTask == null) {
                callInProgress = false
                vm._toastMessage.value = "INT-$slot not assigned — add an interrupt task in the task list"
                return@launch
            }
            if (callTask.isCompleted) {
                callInProgress = false
                vm._toastMessage.value = "INT-$slot task is completed — assign a new one"
                return@launch
            }

            // ── Detect whether CallSwitchService already wrote the DB ─────────────
            // callTask is a fresh row: if it is Running, the service ran. In that case the DB has:
            // previous task = Paused, call task = Running, vruntime already credited.
            // We must not touch DB again.
            val callTaskAlreadyRunning = callTask.isRunning

            if (callTaskAlreadyRunning) {
                // Path A already ran — only sync ViewModel in-memory state.
                wasTimerRunningBeforeCall = vm._timerRunning.value == true

                // Capture whatever was on-screen before as the thing to return to.
                // If the current card IS already the call task, there was no prior task.
                val onScreen = vm.currentTask.value
                savedTaskBeforeCall = if (onScreen?.id == callTask.id) null else onScreen
                savedRefBeforeCall  = if (onScreen?.id == callTask.id) null else vm.currentInstanceRef.value

                // Sync LiveData to show call task card with correct remaining time.
                vm.currentTaskOwner.set(callTask)
                vm._timerSeconds.value = callTask.remainingSeconds
                vm._timerRunning.value = true

                vm._toastMessage.value = "Call started → \"${callTask.name}\""
            } else {
                // Path B — service did not run; execute the full switch ourselves.
                wasTimerRunningBeforeCall = vm._timerRunning.value == true

                // Pause FIRST.  See class kdoc above for why this ordering matters.
                vm.pauseTimer()

                savedTaskBeforeCall = vm.currentTask.value
                savedRefBeforeCall  = vm.currentInstanceRef.value

                vm.currentTaskOwner.set(callTask)
                vm._timerSeconds.value = callTask.remainingSeconds
                vm.startTimer()
                vm._toastMessage.value = "Call started → \"${callTask.name}\""

                // Bubble: the controller owns both the enablement check and the
                // foreground-start details.
                vm.viewModelScope.launch { vm.bus.publish(Topics.OVERLAY_CALL_STARTED_REQUESTED, Unit, "task-list-screen") }
            }
        }
    }

    /**
     * Called when the `phone.call-state-changed` bus topic delivers ENDED.
     *
     * Same dual-path logic: if [CallSwitchService] already wrote the DB (restored
     * task is Running), skip timer DB writes and only update LiveData.
     *
     * Pauses the call task, then restores the previous card and timer state:
     *  - No card was open before → close the timer card (null).
     *  - Card was paused before  → restore card, leave timer paused.
     *  - Card was running before → restore card, resume the timer.
     */
    fun handleCallEnded() {
        if (!callInProgress) return
        callInProgress = false

        val returnTo   = savedTaskBeforeCall
        val returnRef  = savedRefBeforeCall
        val wasRunning = wasTimerRunningBeforeCall

        savedTaskBeforeCall       = null
        savedRefBeforeCall        = null
        wasTimerRunningBeforeCall = false

        vm.viewModelScope.launch {
            // ── Detect whether CallSwitchService already restored the DB ──────────
            // Read the row from the DATABASE: the in-memory pool (activeTasks) refreshes a moment after
            // the service's write, so it could still show the old state when this event arrives.
            val fresh = returnTo?.let { vm.repository.getTaskById(it.id) }
            val restoredByService = fresh?.isRunning == true

            if (restoredByService) {
                // Path A already ran — only sync LiveData.
                val freshTask = fresh ?: returnTo
                vm.currentTaskOwner.set(freshTask, returnRef)
                vm._timerSeconds.value = freshTask?.remainingSeconds ?: 0L
                vm._timerRunning.value = wasRunning
                vm._toastMessage.value = if (wasRunning)
                    "Call ended → resumed \"${freshTask?.name}\""
                else
                    "Call ended → \"${freshTask?.name}\" (paused)"
            } else {
                // Path B — service did not run; execute full restore ourselves.
                // pauseTimer() here credits vruntime for the call task session.
                vm.pauseTimer()

                if (returnTo == null) {
                    vm.currentTaskOwner.set(null)
                    vm._toastMessage.value = "Call ended"

                    vm.viewModelScope.launch { vm.bus.publish(Topics.OVERLAY_CALL_ENDED_REQUESTED, Unit, "task-list-screen") }
                    return@launch
                }

                vm.currentTaskOwner.set(returnTo, returnRef)
                vm._timerSeconds.value = returnTo.remainingSeconds

                if (wasRunning) {
                    vm.startTimer()
                    vm._toastMessage.value = "Call ended → resumed \"${returnTo.name}\""
                } else {
                    vm._toastMessage.value = "Call ended → \"${returnTo.name}\" (paused)"
                }

                vm.viewModelScope.launch { vm.bus.publish(Topics.OVERLAY_CALL_ENDED_REQUESTED, Unit, "task-list-screen") }
            }
        }
    }
}
