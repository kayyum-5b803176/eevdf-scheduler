package com.eevdf.capabilities.taskstorage

import com.eevdf.capabilities.taskscheduling.SlotArrival
import com.eevdf.capabilities.taskscheduling.SlotChange
import com.eevdf.capabilities.taskscheduling.SlotPlace
import com.eevdf.capabilities.taskscheduling.SlotQuestion
import com.eevdf.capabilities.taskscheduling.SlotRound
import com.eevdf.capabilities.taskscheduling.SlotsPlug
import com.eevdf.kernel.network.Port

/** Asks the slots box (7.98.5). Null: it did not answer, and then no slot is given or taken. */
internal class SlotAsker(port: Port) {
    private val read = port.connect(SlotsPlug.READ)
    private val check = port.connect(SlotsPlug.CHECK)
    private val select = port.connect(SlotsPlug.SELECT)

    /** The tasks that wait for a slot. */
    fun waiting(all: List<Task>): Set<String>? = read.ask(SlotQuestion(all)).takeIf { it.known }?.place?.keys

    /** What [task] gets when it arrives in its group. */
    fun arrive(task: Task, all: List<Task>, nowMs: Long): SlotPlace? = check.ask(SlotArrival(task.id, task.parentId, all, nowMs)).takeIf { it.known }

    /** Who gets the free slots of the groups [only] (null: of all), and who loses one. */
    fun changes(all: List<Task>, only: Set<String>?): List<SlotChange>? = select.ask(SlotRound(all, only)).takeIf { it.known }?.changes
}
