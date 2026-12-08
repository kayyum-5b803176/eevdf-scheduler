package com.eevdf.capabilities.callautoswitch

import com.eevdf.kernel.eventbus.TimerStateSnapshot

/**
 * The few yes/no decisions of the call switch, as pure functions of what the timer owner reported
 * ([TimerStateSnapshot], from `timer.state-requested`) — so they are unit-tested on the JVM.
 *
 * The call switch never looks at tasks itself: "is the call task current" is "does the current task hold the call slot",
 * which the owner answers in [TimerStateSnapshot.interruptSlot].
 */
internal object CallSwitchRules {

    /** The call task (the INT task of [slot]) is the current task. */
    fun callTaskIsCurrent(state: TimerStateSnapshot?, slot: String): Boolean =
        state?.taskId != null && state.interruptSlot == slot

    /** The call task is current AND its timer is running. */
    fun callTaskIsRunning(state: TimerStateSnapshot?, slot: String): Boolean =
        callTaskIsCurrent(state, slot) && state?.running == true

    /**
     * Whether the call is interrupting something worth coming back to: a task is selected. The call task counts like any
     * other task (v6.84.2) — if it was already current, the call ends back on it in the state it had. Only "nothing
     * selected" (or no answer from the timer owner) leaves nothing to restore.
     */
    fun hasSomethingToReturnTo(state: TimerStateSnapshot?): Boolean =
        state?.taskId != null

    /** At call end: the task that was current before the call is current again, so it is safe to start it. */
    fun previousIsCurrent(state: TimerStateSnapshot?, previousTaskId: String): Boolean =
        state?.taskId == previousTaskId
}
