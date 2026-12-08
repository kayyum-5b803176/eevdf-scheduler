package com.eevdf.capabilities.callautoswitch

import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.TaskSelectRequest
import com.eevdf.kernel.eventbus.Topics

/** What a phone call interrupted: the task (and placement) that was current and whether it was running. */
internal data class CallReturn(
    /** A call switch is in progress (the call started and has not ended yet). */
    val active: Boolean,
    val taskId: String?,
    val symlinkId: String?,
    val membershipId: String?,
    val wasRunning: Boolean,
)

/** Where [CallSwitchFlow] keeps [CallReturn] — call-autoswitch's own storage (preferences on the phone; memory in tests). */
internal interface CallReturnStore {
    fun begin(taskId: String?, symlinkId: String?, membershipId: String?, wasRunning: Boolean)
    fun load(): CallReturn
    fun clear()
}

/**
 * The call switch itself — pure orchestration over the event bus, with no Android types, so it runs (and is tested) on the
 * JVM against the real bus.
 *
 * It never reads or writes a task, the database, run time or an alarm. To switch it ASKS the timer owner, over the bus, the
 * way task-wake does for a preempt:
 *
 *   to the call task   timer.state-requested             what is current, is it running?   (remembered in [store] — the
 *                                                         call task itself too: it is treated like any other task)
 *                      scheduler.task-select-requested   select the task holding the call's INT slot
 *                      timer.state-requested             did that take? (no INT task assigned → nothing happens, nothing paused)
 *                      timer.pause-requested             pause whatever runs (a call task that was already running is paused here)
 *                      timer.start-requested             start the call task
 *   back               timer.pause-requested             pause the call task
 *                      scheduler.task-select-requested   select what the call interrupted, or nothing
 *                      timer.state-requested             is it current again?
 *                      timer.start-requested             start it — only if it was running before the call
 *
 * THE MODE (v6.84.0). Calls only switch while call switching is ON — the hover bubble's GREEN, the default. In BLUE nothing
 * is switched: a call start and end only show / hide the bubble, so it can be tapped. The mode is saved (database, over the
 * bus; see [switchOn] / [saveSwitchOn]) and stays as the user left it, across calls, until the bubble is tapped:
 *
 *   call started   green → "to the call task"          blue → nothing
 *   call ended     green → "back"                       blue → nothing (nothing was remembered)
 *   tap, green     save blue, then "back"               (as if the call had ended; the later call end then does nothing)
 *   tap, blue      "to the call task", then save green  (remembers the task current NOW); stays blue if that failed
 *
 * The owner does every pause, select and start, credits the run, schedules the alarm and handles expiry — so a task this
 * starts is counted, and expires, exactly like one started with the Start button.
 */
internal class CallSwitchFlow(
    private val bus: EventBus,
    private val store: CallReturnStore,
    private val callSlot: () -> String?,
    private val detectionEnabled: () -> Boolean,
    /** Is call switching ON (green)? Asked fresh each time. The default keeps the behaviour from before the mode existed. */
    private val switchOn: suspend () -> Boolean = { true },
    /** Saves the mode; returns when it is written. */
    private val saveSwitchOn: suspend (Boolean) -> Unit = {},
) {

    suspend fun onCallStarted() {
        if (!detectionEnabled()) return
        val slot = callSlot() ?: return

        if (switchOn()) {
            if (!switchToCallTask(slot, "Call started → {task}")) return
        } else {
            store.clear()   // blue: nothing is switched, so there is nothing to return to
        }
        bus.publish(Topics.OVERLAY_CALL_STARTED_REQUESTED, Unit, CAPABILITY_ID)
    }

    suspend fun onCallEnded() {
        switchBack("Call ended → {task}", "Call ended")
        bus.publish(Topics.OVERLAY_CALL_ENDED_REQUESTED, Unit, CAPABILITY_ID)
    }

    /** A tap on the hover bubble (during a call): flip the mode and do the switch that goes with it. */
    suspend fun onBubbleTapped() {
        val slot = callSlot() ?: return
        if (switchOn()) {
            saveSwitchOn(false)
            switchBack("Switch off → {task}", "Switch off")
        } else if (switchToCallTask(slot, "Switch on → {task}")) {
            saveSwitchOn(true)
        }
    }

    /**
     * Remembers what is current and switches to the call task (starting it). False — nothing remembered and nothing paused —
     * when no INT task holds the slot or the timer owner does not answer: then nothing was switched.
     */
    private suspend fun switchToCallTask(slot: String, message: String): Boolean {
        val before = bus.request(Topics.TIMER_STATE_REQUESTED, Unit, CAPABILITY_ID)

        // Remember what this interrupts — whatever is current, the call task included (it is treated like any other task, so a
        // call ends back on it in the state it had, never closing or pausing it for good).
        if (CallSwitchRules.hasSomethingToReturnTo(before)) {
            store.begin(before!!.taskId, before.symlinkId, before.membershipId, before.running)
        } else {
            store.begin(null, null, null, false)
        }

        bus.publish(
            Topics.TASK_SELECT_REQUESTED,
            TaskSelectRequest(interruptSlot = slot, message = message),
            CAPABILITY_ID,
        )
        // No INT task holds the slot (or it is hidden): the request was ignored and nothing changed. Pausing and starting now
        // would stop the user's task for nothing — so only go on if the call task really is current.
        val after = bus.request(Topics.TIMER_STATE_REQUESTED, Unit, CAPABILITY_ID)
        if (!CallSwitchRules.callTaskIsCurrent(after, slot)) {
            store.clear()
            return false
        }
        // First pause, then start: whatever was running stops (when the call task itself was running, this is what makes
        // the start clean), then the call task starts. Selecting a different task already paused the old one; this is then
        // a no-op for the owner.
        bus.publish(Topics.TIMER_PAUSE_REQUESTED, Unit, CAPABILITY_ID)
        bus.publish(Topics.TIMER_START_REQUESTED, Unit, CAPABILITY_ID)
        return true
    }

    /** Puts back what the switch interrupted. Does nothing when no switch is remembered (blue, or already put back). */
    private suspend fun switchBack(message: String, noTaskMessage: String) {
        val memory = store.load()
        store.clear()
        if (!memory.active) return

        bus.publish(Topics.TIMER_PAUSE_REQUESTED, Unit, CAPABILITY_ID)   // the call task: its run is credited by the owner
        val previous = memory.taskId
        if (previous != null) {
            bus.publish(
                Topics.TASK_SELECT_REQUESTED,
                TaskSelectRequest(
                    taskId = previous, symlinkId = memory.symlinkId, membershipId = memory.membershipId,
                    message = message,
                ),
                CAPABILITY_ID,
            )
            // If that task is gone, finished or asleep the request was ignored; then there is nothing to resume.
            if (memory.wasRunning) {
                val after = bus.request(Topics.TIMER_STATE_REQUESTED, Unit, CAPABILITY_ID)
                if (CallSwitchRules.previousIsCurrent(after, previous)) {
                    bus.publish(Topics.TIMER_START_REQUESTED, Unit, CAPABILITY_ID)
                }
            }
        } else {
            // Nothing was selected before the switch: close the card again.
            bus.publish(Topics.TASK_SELECT_REQUESTED, TaskSelectRequest(none = true, message = noTaskMessage), CAPABILITY_ID)
        }
    }

    private companion object {
        const val CAPABILITY_ID = "call-autoswitch"
    }
}
