package com.eevdf.capabilities.taskscheduling

import com.eevdf.capabilities.logicgate.GateInput
import com.eevdf.kernel.network.CoreRouter

/** The switch of the `slots/` folder (7.98.5): the only way in. */
internal fun startSlots(net: CoreRouter) {
    net.answer(SlotsPlug.GIVE, "slots-switch.kt") { q -> GateInput(true, WaitingTasks.queuePositions(q.rows.filterIsInstance<QueueEntry>()).keys) }
    net.answer(SlotsPlug.READ, "slots-switch.kt") { q ->
        SlotAnswer(true, WaitingTasks.queuePositions(q.tasks), WaitingTasks.waitingCounts(q.tasks), WaitingTasks.waitingRoots(q.tasks).map { it.id })
    }
    net.answer(SlotsPlug.CHECK, "slots-switch.kt") { q -> Arrival.arrive(q.taskId, q.parentId, q.tasks, q.nowMs) }
    net.answer(SlotsPlug.SELECT, "slots-switch.kt") { q -> SlotChanges(true, FreeSlots.plan(q.tasks, q.only)) }
}
