package com.eevdf.capabilities.tasklistscreen

import com.eevdf.capabilities.taskscheduling.DeadlineAnswer
import com.eevdf.capabilities.taskscheduling.DeadlinePlug
import com.eevdf.capabilities.taskscheduling.DeadlineState
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Node

/** Asks the deadline box about a task (7.98.2). The one place of this screen that is connected to it, as [QuotaAsker] is to the quota. */
class DeadlineAsker(net: CoreRouter) {
    private val line = net.port(Node("task-list-screen", "deadline-asker.kt")).connect(DeadlinePlug.READ)

    fun of(task: Task, nowMs: Long): DeadlineAnswer = line.ask(task.deadlineQuestion(nowMs))
    fun isActive(task: Task, nowMs: Long) = of(task, nowMs).state == DeadlineState.ACTIVE

    /** Not known to be spent: a task must not vanish from the list because the box did not answer. */
    fun mayRun(task: Task, nowMs: Long) = task.isDlConfigured && of(task, nowMs).state != DeadlineState.SPENT
}
