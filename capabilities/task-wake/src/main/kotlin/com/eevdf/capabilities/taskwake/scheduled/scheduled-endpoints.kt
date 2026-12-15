package com.eevdf.capabilities.taskwake

import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields

/**
 * What the `scheduled/` folder answers on the packet network (7.55.0): `select-preempting`, sent by `class-wake/` when a class wake's
 * card is answered with Preempt or Select. The sender sends the task's id; this folder reads the task itself. The sender holds the
 * [WakeState] lock while it waits, so the handler does not take it. Registered by [createScheduledWakes].
 */
internal class ScheduledEndpoints(private val s: WakeState, private val wakes: ScheduledWakes) {

    fun serve() {
        // {task}: remembers the current task and asks task-list-screen to select that one; never starts it.
        s.net.serve(ScheduledCalls.SELECT_PREEMPTING, "scheduled-endpoints.kt", EndpointHandler<Fields, Unit> { f ->
            val task = s.repository.getTaskById(f.string("task")) ?: return@EndpointHandler
            wakes.selectPreemptingLocked(task)
        })
    }
}
