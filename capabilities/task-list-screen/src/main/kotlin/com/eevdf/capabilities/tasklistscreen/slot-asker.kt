package com.eevdf.capabilities.tasklistscreen

import com.eevdf.capabilities.taskscheduling.SlotAnswer
import com.eevdf.capabilities.taskscheduling.SlotArrival
import com.eevdf.capabilities.taskscheduling.SlotQuestion
import com.eevdf.capabilities.taskscheduling.SlotsPlug
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Node

/** Asks the slots box who waits (7.98.5). The one place of this screen that is connected to it. */
class SlotAsker(net: CoreRouter) {
    private val port = net.port(Node("task-list-screen", "slot-asker.kt"))
    private val read = port.connect(SlotsPlug.READ)
    private val check = port.connect(SlotsPlug.CHECK)

    fun of(all: List<Task>): SlotAnswer = read.ask(SlotQuestion(all))

    /** Would [taskId] have to wait when it is saved into [parentId]? */
    fun wouldWait(taskId: String, parentId: String, all: List<Task>, nowMs: Long): Boolean = check.ask(SlotArrival(taskId, parentId, all, nowMs)).waits
}
