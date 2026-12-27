package com.eevdf.capabilities.tasklistscreen

import androidx.lifecycle.viewModelScope
import com.eevdf.capabilities.runhistory.RunSession
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.kernel.eventbus.AlarmTimerExpireRequest
import com.eevdf.kernel.eventbus.AlarmTimerStartRequest
import com.eevdf.kernel.eventbus.Topics
import com.eevdf.capabilities.countdowntimer.TimerStartEvent
import com.eevdf.capabilities.taskstorage.TaskTimerState
import com.eevdf.capabilities.taskstorage.timerState
import com.eevdf.capabilities.taskstorage.withTimerState
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * The core timer state machine: start / pause / reset / skip / select / the
 * countdown-reaches-zero handler, and the persisted-selection + manual-hide
 * helpers that go with task selection.
 *
 * Extracted from TaskViewModel (Phase 10) — the fifth and last cluster, and
 * the biggest and most central one. Nearly every other delegate in this app
 * calls into this cluster (SchedulerDelegate,
 * InterruptDelegate, NoticeStateMachine, TaskCrudDelegate,
 * AlarmOverrunDelegate, StartupRecoveryDelegate, plus MainActivity and its
 * own delegates) — confirmed by grep across the whole feature/ tree before
 * writing a line of this file. Every one of those call sites goes through
 * vm.startTimer()/vm.pauseTimer()/etc. on TaskViewModel itself, never
 * anything in this file directly, so keeping every function here mirrored as
 * a same-signature facade on TaskViewModel (the same pattern used for all
 * four previous extractions) means none of them need to change. No behavior
 * changed — every line is the original, moved as-is.
 */
internal class TimerLifecycleDelegate(private val vm: TaskViewModel) {

    private val alarm by lazy { AlarmLine(vm.net, "timer-lifecycle-delegate.kt") }
    private val presses by lazy { PressLine(vm) }

    /** The save of the last Start or Pause made here; main thread. Until it is done the database still says what was before the tap. */
    var savingTap: Job? = null
        private set

    fun startTimer() {
        if (vm._timerRunning.value == true ||
            vm.notice.isDelayRunning()      ||
            vm.notice.isWaitRunning()) return

        val task      = vm.currentTask.value ?: return
        val remaining = vm._timerSeconds.value ?: task.remainingSeconds

        if (remaining <= 0) {
            // Slice already expired — engine's onFinish() never fired (user paused
            // at 0:00 before CountDownTimer could call back).
            vm.timerEngine.clear()
            onTimerFinished(task, session = null)
            return
        }

        val delaySecs = if (task.taskType == "NOTIFICATION") task.notificationDelaySeconds else 0L

        vm.notice.initSession(task)

        // Resume-type INITIAL: always restart execute from the full slice (0 elapsed).
        //
        // Two things must be corrected, not just the countdown seconds:
        //   1. effectiveRemaining — pass timeSliceSeconds so the engine countdown
        //      ticks down from the full duration.
        //   2. effectiveTask — reset timerState to Idle (accumulatedMs = 0) so
        //      TimerStartEvent.from() does NOT carry the accumulated 15 s from the
        //      previous Paused state into the new Running state.  Without this,
        //      the engine starts with accumulatedMs=15000 and the progress bar /
        //      remaining display begins at (30s − 15s) = 15 s even when we passed
        //      secs=30.  Resetting to Idle gives accumulatedMs=0 → full 30 s.
        //
        // Only applies to true resumes (Paused state); fresh starts and
        // pending-wait paths are unaffected.
        val isInitialResume = task.resumeType == "INITIAL" &&
            task.timerState is TaskTimerState.Paused &&
            !vm.notice.hasPendingWait()

        val effectiveTask      = if (isInitialResume) task.withTimerState(TaskTimerState.reset(), vm.clock.nowEpochMillis()) else task
        val effectiveRemaining = if (isInitialResume) task.timeSliceSeconds else remaining

        val pressedMs = vm.clock.nowEpochMillis()
        presses.start(
            task.id,
            limitMs = if (task.taskType == "NOTIFICATION") vm.notice.plannedMs(effectiveTask, effectiveRemaining, delaySecs, pressedMs)
            else TaskTimerState.remainingMs(TimerStartEvent.from(effectiveTask.timerState, pressedMs).toRunning, effectiveTask.timeSliceSeconds * 1000L, pressedMs),
            door = vm.activeRunMembershipId,
        )

        if (delaySecs > 0) {
            vm.notice.startDelayPhase(effectiveTask, effectiveRemaining, delaySecs)
        } else if (task.taskType == "NOTIFICATION") {
            // Route through resolveAfterDelay so a pending wait-cancel is handled
            // (timestamp resume or skip to next execute) even when there is no delay.
            vm.notice.resolveAfterDelay(effectiveTask, effectiveRemaining)
        } else {
            startActualTimer(effectiveTask, effectiveRemaining)
        }
    }

    /**
     * Builds a Running state, persists it to DB, then hands off to the timer engine.
     * Single entry point for starting an execute countdown — called by the ViewModel
     * directly and by NoticeStateMachine.startExecutePhase (same package now).
     *
     * @param remaining  Execute-slice seconds remaining — drives the engine countdown and
     *                   the notification chronometer.
     * @param alarmSecs  Total seconds until the AlarmManager should fire.  For NOTIFICATION
     *                   tasks `NoticeStateMachine.startExecutePhase` passes the pre-computed
     *                   sum of all remaining (execute + wait) cycles so the alarm is set ONCE
     *                   and never cancelled mid-cycle.  Defaults to [remaining] for all other
     *                   task types (alarm fires when the single execute slice expires).
     */
    fun startActualTimer(task: Task, remaining: Long, alarmSecs: Long = remaining) {
        val nowMs   = vm.clock.nowEpochMillis()
        val event   = TimerStartEvent.from(task.timerState, nowMs)
        val running = event.toRunning
        val updated = task.withTimerState(running, nowMs)

        vm._timerRunning.value = true
        // Update the dispatched task with the Running state so tick observer copies carry
        // the correct startTimeEpoch (needed for live progressPercent calculation).
        // Preserve whatever placement is ALREADY selected — this is a field
        // refresh on the same task, never an identity switch. Without the
        // explicit ref here, set()'s default silently recomputes "real,"
        // discarding a hardlink/symlink selection the instant Start is
        // pressed (that was exactly this bug).
        vm.currentTaskOwner.set(updated, vm.currentInstanceRef.value)
        // Record which task ran inside each ancestor group so the Queue tab's
        // global-rotate Next can return to the most recently used task per group.
        vm.lastRun.update(task, vm.activeTasks.value ?: emptyList())
        savingTap = vm.viewModelScope.launch {
            vm.repository.update(updated)
        }
        vm.viewModelScope.launch {
            alarm.start(AlarmTimerStartRequest(task.name, remaining, task.taskType, alarmSecs))
        }
        vm.timerEngine.start(updated)
    }

    fun pauseTimer() {
        // Notice-phase cancellations take priority
        recordNoticeStop()
        if (vm.notice.isDelayRunning()) { vm.notice.cancelDelayPhase(); return }
        if (vm.notice.isWaitRunning())  { vm.notice.cancelWaitPhase();  return }

        vm.stopAlarmSound()

        val nowMs   = vm.clock.nowEpochMillis()
        val result  = vm.timerEngine.pause(nowMs)
        val session = result?.second   // RunSession.Paused; null if engine was idle
        vm._timerRunning.value = false

        val task = vm.currentTask.value
        if (result != null) {
            val paused = result.first
            presses.stop(paused.id)
            // Same reasoning as startActualTimer — a field refresh, not a
            // switch; preserve whatever placement is already selected.
            vm.currentTaskOwner.set(paused, vm.currentInstanceRef.value)
            vm._timerSeconds.value = paused.remainingSeconds
            savingTap = vm.viewModelScope.launch { vm.repository.update(paused) }
            // Clear the engine so stale activeTask can't overwrite the current task on
            // the next pauseTimer() call (fixes Next-stuck / random-jump bug).
            vm.timerEngine.clear()
        }

        if (task != null && task.taskType == "NOTIFICATION") {
            vm.notice.handlePause(task.id, session?.wallClockSeconds ?: 0L, nowMs)
        } else if (session != null && session.wallClockSeconds > 0) {
            applyVruntimeUpdate(session)
        }
        vm.viewModelScope.launch { alarm.pause() }
    }

    /**
     * Hold-to-close action (Start/Pause long-press on the timer card).
     *
     * Pauses the running task — crediting the partial session's run time and
     * persisting the Paused state, so progress is NOT lost — then DESELECTS it by
     * clearing the current task. The currentTask observer in MainActivity then closes
     * the timer card and clears the running highlight in the adapters.
     *
     * This is distinct from the manual hide (isCardManuallyHidden), which keeps the
     * task selected and only hides the card. Here the task is fully deselected; the
     * task remains Paused (not reset), so reselecting it later resumes where it left
     * off.
     */
    fun pauseAndDeselect() {
        pauseTimer()
        vm.currentTaskOwner.set(null)
        vm.clearPersistedSelection()
    }

    fun resetTimer() {
        pauseTimer()
        vm.timerEngine.clear()
        vm.notice.resetState()
        val task  = vm.currentTask.value ?: return
        val reset = task.withTimerState(TaskTimerState.reset(), vm.clock.nowEpochMillis())
        vm._timerSeconds.value = reset.remainingSeconds
        vm.viewModelScope.launch {
            vm.repository.update(reset)
            // Same reasoning as startActualTimer/pauseTimer — field refresh,
            // not a switch; preserve the already-selected placement.
            vm.currentTaskOwner.setAsync(reset, vm.currentInstanceRef.value)
        }
    }

    /** Resets the timer slice of any task back to its default timeSliceSeconds. */
    fun resetSlice(task: Task) {
        if (task.id == vm.currentTask.value?.id) { resetTimer(); return }
        vm.viewModelScope.launch { vm.repository.update(task.withTimerState(TaskTimerState.reset(), vm.clock.nowEpochMillis())) }
    }

    fun skipTask() {
        vm.stopAlarmSound()
        pauseTimer()
        val task = vm.currentTask.value ?: return
        vm._toastMessage.value = "Skipped \"${task.name}\""
        vm.currentTaskOwner.set(null)
        vm.clearPersistedSelection()
        vm.scheduler.scheduleNext()
    }

    fun setCurrentTask(task: Task, requestedRef: TaskInstanceRef? = null) {
        // A door that hides this task (hardlink ACL) falls back to the real placement.
        val ref = vm.visibleRefOrReal(requestedRef)
        // Derived from the SAME ref passed in — never a separate assumption
        // set after the fact. That "set it afterward" pattern is exactly what
        // let this drift out of sync with the real selection previously.
        vm.activeRunMembershipId = ref?.membershipId
        pauseTimer()
        // Bug 1 fix — stale NoticePhase.Expired locking the button:
        //
        // After a NOTIFICATION task expires, triggerAlarmExpire() sets
        // _noticePhase = Expired (sync) then nulls the current task via postValue
        // (async).  By the time the user taps the task row, currentTask is
        // already null, so pauseTimer()'s `task != null` guard skips handlePause()
        // and the Expired phase is never cleared.  On the first re-select the
        // derive() therefore sees:  task != null  +  phase == Expired
        // -> TimerCardAction.Unavailable ("-") instead of Start.
        //
        // Fix: always reset notice state here, after pauseTimer() has already
        // handled any truly-running delay/wait/execute phase.  resetState() is
        // idempotent: if pauseTimer() already transitioned the phase to Idle
        // (normal cancel/pause paths) this is a harmless no-op.
        vm.notice.resetState()

        // If an expiry alarm is up when the user selects a (possibly different)
        // task, clear it synchronously so timerCardAction does not derive Expired
        // for the freshly-selected task on the next frame.
        if (vm._alarmTaskName.value != null) {
            vm.taskToRestoreAfterExpire = null
            vm.stopAlarmSound()
        }

        vm.currentTaskOwner.set(task, ref)
        vm._timerSeconds.value = task.remainingSeconds

        // Selecting a task is an explicit "open this card" gesture: clear any
        // prior manual-hide and persist the selection so it survives reboot.
        setCardManuallyHidden(false)
        vm.settings.saveSelectedTaskId(vm.currentInstanceRef.value)
    }

    /**
     * Persists the manual card-hidden flag so a hand-closed card stays closed
     * across app reopen / reboot. Called by MainActivity's key1-hold handler and
     * by [setCurrentTask] (which always reopens the card).
     */
    fun setCardManuallyHidden(hidden: Boolean) {
        vm.settings.saveCardManuallyHidden(hidden)
        // The card is drawn by timer-card: tell it (retained, so it is right the moment it draws).
        vm.viewModelScope.launch { vm.bus.publish(Topics.CARD_USER_HIDE, hidden, "task-list-screen") }
    }

    /** Restored on startup by MainActivity to decide whether to show the card. */
    fun getCardManuallyHidden(): Boolean = vm.settings.getSavedCardManuallyHidden()

    /**
     * Re-seats the persisted last-selected task onto the card on startup, without
     * the side effects of [setCurrentTask] (no notice reset, no re-persist). Reads
     * the live row from the DB so paused/reset state is reflected. No-op if no id
     * is stored or the task no longer exists (e.g. it was deleted/completed).
     */
    fun restorePersistedSelection() {
        // Don't clobber a task already seated by the mid-run / alarm recovery paths.
        if (vm.currentTask.value != null || vm._alarmTaskName.value != null) return
        val savedRef = vm.settings.getSavedSelectedInstanceRef() ?: return
        vm.viewModelScope.launch {
            val task = vm.repository.getTaskById(savedRef.taskId)
            if (task == null || task.isCompleted) {
                vm.settings.saveSelectedTaskId(null)
                return@launch
            }
            // Restore through the SAME placement it was saved through — not
            // silently the real one (see TaskInstanceRef's KDoc).
            vm.currentTaskOwner.setAsync(task, savedRef)
            vm._timerSeconds.postValue(task.remainingSeconds)
        }
    }

    fun cancelNotice() {
        recordNoticeStop()
        vm.notice.cancelNotice()
    }

    /** A notice stopped during its delay or wait is a Stop press too; the engine is not running then. */
    private fun recordNoticeStop() {
        if (vm.notice.isDelayRunning() || vm.notice.isWaitRunning()) vm.currentTask.value?.let { presses.stop(it.id) }
    }

    fun stopTimer(completed: Boolean) {
        vm.stopAlarmSound()
        recordNoticeStop()
        if (vm._timerRunning.value == true) vm.currentTask.value?.let { presses.stop(it.id) }
        vm.timerEngine.clear()
        vm._timerRunning.value = false
        if (completed) {
            val task = vm.currentTask.value ?: return
            vm.viewModelScope.launch {
                vm.repository.markCompleted(task)
                vm.currentTaskOwner.setAsync(null)
                vm.clearPersistedSelection()
                vm._toastMessage.postValue("\"${task.name}\" completed!")
                vm.refreshSchedule()
            }
        }
    }

    /**
     * Called when the countdown reaches zero.
     *
     * [taskOverride] is supplied by the app-killed recovery path in `init{}`
     * (via [StartupRecoveryDelegate]) where currentTask hasn't been set yet
     * (postValue is asynchronous).
     * [session] == null means vruntime was already applied by the caller.
     */
    fun onTimerFinished(
        taskOverride: Task?       = null,
        session:      RunSession? = null
    ) {
        val task = taskOverride ?: vm.currentTask.value ?: return

        val expiryEpochMs      = session?.endEpochMs ?: vm.clock.nowEpochMillis()
        val elapsedSinceExpiry = ((vm.clock.nowEpochMillis() - expiryEpochMs) / 1000L)
            .coerceAtLeast(0L)

        // Clear engine synchronously — before any suspend call — so that a user
        // interaction arriving before the coroutine runs sees Idle state and avoids
        // the Paused(sliceMs) → remainingSeconds=0 stuck-at-0:00 bug.
        vm.timerEngine.clear()

        vm.viewModelScope.launch {
            // NOTIFICATION tasks: do NOT cancel the alarm here.
            //
            // The alarm is now set for the FULL remaining cycle duration in
            // startExecutePhase (execute + all future wait/execute pairs), so it
            // cannot collide with CountDownTimer.onFinish() at execute boundaries —
            // the alarm fires at e.g. 30 s while execute ends at 10 s.
            //
            // The only remaining collision point is the FINAL wait phase where
            // CountDownTimer and AlarmManager both fire at the same epoch.
            // That race is handled in triggerAlarmExpire(), which cancels the
            // AlarmManager entry synchronously before starting the in-app expire
            // path, so onAlarmFired() finds AlarmState==Idle and returns false.
            // `freshTask` is what actually gets persisted/passed onward from here —
            // NOT `task`. updateVruntimeAfterRun recalculates virtualDeadline/
            // eligibleTime/lag on a separately-queried object, not on `task`
            // itself; continuing to use `task` after this call would silently
            // revert those fields back to stale values on the next write. See
            // TaskRepository.updateVruntimeAfterRun's doc comment and
            // ARCHITECTURE.md for the full history — this exact bug shipped
            // and was found via a real user report.
            val freshTask = if (session != null) {
                if (task.taskType != "NOTIFICATION") {
                    val membershipId = vm.activeRunMembershipId
                    vm.activeRunMembershipId = null   // one-shot: this session is now credited
                    vm.repository.updateVruntimeAfterRun(task, session, membershipId)
                } else {
                    vm.notice.accumulateSessionSeconds(session.wallClockSeconds)
                    task
                }
            } else {
                task
            }
            vm.repository.update(freshTask.withTimerState(TaskTimerState.reset(), vm.clock.nowEpochMillis()))
            vm._toastMessage.postValue("Time slice done for \"${task.name}\"")
            vm.refreshSchedule()

            // Auto mode used to auto-select and start the next task here,
            // driven by a persistent settings flag. Removed: Auto is now a
            // manual, one-shot action (see SchedulerDelegate.triggerAutoJump),
            // triggered only by tapping the Next/Auto button while it's
            // armed to "Auto" — never automatically on timer expiry.
            if (task.taskType == "NOTIFICATION") {
                vm.notice.handleExpiredNotificationTask(freshTask)
            } else {
                vm.viewModelScope.launch {
                    alarm.expire(AlarmTimerExpireRequest(task.name, task.taskType))
                }
                vm._alarmTaskName.postValue(task.name)
                vm._alarmElapsedSeconds.postValue(elapsedSinceExpiry)
                vm.startInAppOverrunCounter(task.name, elapsedSinceExpiry)
                // freshTask, not task — this is exactly what gets persisted the
                // next time the user restarts (via AlarmOverrunDelegate), so it
                // must carry the correct post-run virtualDeadline forward, not
                // the stale pre-run one. See the comment on `freshTask` above.
                vm.taskToRestoreAfterExpire = freshTask.withTimerState(TaskTimerState.reset(), vm.clock.nowEpochMillis())
                vm.taskToRestoreAfterExpireRef = vm.currentInstanceRef.value
                // Requirement #3: do NOT clear the persisted selection on expiry.
                // The merged card stays seated on the just-expired task (showing the
                // Expired/alarm state); keep its id stored so a reboot mid-alarm
                // reopens the card on the same task.
                vm.settings.saveSelectedTaskId(vm.currentInstanceRef.value)
                vm.currentTaskOwner.setAsync(null)
            }
        }
    }

    fun applyVruntimeUpdate(session: RunSession) {
        val task = vm.currentTask.value ?: return
        // Intentionally NOT cleared here (unlike the full-expiry path): a
        // pause is not a context switch. The same still-selected task can be
        // resumed and paused again any number of times and every one of
        // those sessions must keep crediting the same hardlink placement
        // until the user genuinely selects something else via setCurrentTask.
        val membershipId = vm.activeRunMembershipId
        vm.viewModelScope.launch {
            val freshTask = vm.repository.updateVruntimeAfterRun(task, session, membershipId)
            // Reassign the dispatched task to the authoritative post-run object —
            // otherwise it keeps holding a stale virtualDeadline forever, and
            // the next time the user taps Start, the code persists that stale
            // value right back over the DB's correct one. See
            // TaskRepository.updateVruntimeAfterRun's doc comment for the full
            // history — this exact bug shipped and was found via a real user
            // report. Guarded on the id still matching: if the user has
            // already switched to a different task while this write was in
            // flight, don't stomp on their current selection with this one's
            // stale-by-comparison data.
            if (vm.currentTask.value?.id == freshTask.id) {
                // Same reasoning as startActualTimer/pauseTimer — this is the
                // post-run accounting refresh on the SAME task, never an
                // identity switch. Without the explicit ref, this silently
                // reset the placement to real right after every run —
                // exactly the "accounting reverts to the real task" bug.
                vm.currentTaskOwner.setAsync(freshTask, vm.currentInstanceRef.value)
            }
            vm.refreshSchedule()
        }
    }
}
