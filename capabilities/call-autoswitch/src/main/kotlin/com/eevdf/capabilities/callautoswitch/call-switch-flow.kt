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
 *   call started   timer.state-requested             what is current, is it running?   (remembered in [store])
 *                  scheduler.task-select-requested   select the task holding the call's INT slot
 *                  timer.state-requested             did that take? (no INT task assigned → nothing happens)
 *                  timer.start-requested             start it
 *   call ended     timer.pause-requested             pause the call task
 *                  scheduler.task-select-requested   select what the call interrupted, or nothing
 *                  timer.state-requested             is it current again?
 *                  timer.start-requested             start it — only if it was running before the call
 *
 * The owner does every pause, select and start, credits the run, schedules the alarm and handles expiry — so a task this
 * starts is counted, and expires, exactly like one started with the Start button.
 */
internal class CallSwitchFlow(
    private val bus: EventBus,
    private val store: CallReturnStore,
    private val callSlot: () -> String?,
    private val detectionEnabled: () -> Boolean,
) {

    suspend fun onCallStarted() {
        if (!detectionEnabled()) return
        val slot = callSlot() ?: return

        val before = bus.request(Topics.TIMER_STATE_REQUESTED, Unit, CAPABILITY_ID)

        // Remember what the call interrupts (nothing, if the call task is already the current one).
        if (CallSwitchRules.hasSomethingToReturnTo(before, slot)) {
            store.begin(before!!.taskId, before.symlinkId, before.membershipId, before.running)
        } else {
            store.begin(null, null, null, false)
        }

        if (!CallSwitchRules.callTaskIsRunning(before, slot)) {
            bus.publish(
                Topics.TASK_SELECT_REQUESTED,
                TaskSelectRequest(interruptSlot = slot, message = "Call started → {task}"),
                CAPABILITY_ID,
            )
            // No INT task holds the slot (or it is hidden): the request was ignored and nothing changed. Starting now would
            // start whatever happens to be current — so only start the call task if it really is current.
            val after = bus.request(Topics.TIMER_STATE_REQUESTED, Unit, CAPABILITY_ID)
            if (!CallSwitchRules.callTaskIsCurrent(after, slot)) {
                store.clear()
                return
            }
            bus.publish(Topics.TIMER_START_REQUESTED, Unit, CAPABILITY_ID)
        }
        bus.publish(Topics.OVERLAY_CALL_STARTED_REQUESTED, Unit, CAPABILITY_ID)
    }

    suspend fun onCallEnded() {
        val memory = store.load()
        store.clear()

        if (memory.active) {
            bus.publish(Topics.TIMER_PAUSE_REQUESTED, Unit, CAPABILITY_ID)   // the call task: its run is credited by the owner
            val previous = memory.taskId
            if (previous != null) {
                bus.publish(
                    Topics.TASK_SELECT_REQUESTED,
                    TaskSelectRequest(
                        taskId = previous, symlinkId = memory.symlinkId, membershipId = memory.membershipId,
                        message = "Call ended → {task}",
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
                // Nothing was selected before the call: close the card again.
                bus.publish(Topics.TASK_SELECT_REQUESTED, TaskSelectRequest(none = true, message = "Call ended"), CAPABILITY_ID)
            }
        }
        bus.publish(Topics.OVERLAY_CALL_ENDED_REQUESTED, Unit, CAPABILITY_ID)
    }

    private companion object {
        const val CAPABILITY_ID = "call-autoswitch"
    }
}
