package com.eevdf.capabilities.tasklistscreen

import com.eevdf.capabilities.taskscheduling.QuotaAnswer
import com.eevdf.capabilities.taskscheduling.QuotaPlug
import com.eevdf.capabilities.taskscheduling.QuotaState
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Node

/** Asks the quota box about a task (7.98.1). The one place of this screen that is connected to it: the rows, the lists and the status bar ask here. */
class QuotaAsker(net: CoreRouter) {
    private val line = net.port(Node("task-list-screen", "quota-asker.kt")).connect(QuotaPlug.READ)

    fun of(task: Task, nowMs: Long): QuotaAnswer = line.ask(task.quotaQuestion(nowMs))
    fun isOver(task: Task, nowMs: Long) = of(task, nowMs).state == QuotaState.OVER
    fun isNearly(task: Task, nowMs: Long) = of(task, nowMs).state == QuotaState.NEARLY

    /** Until it is no longer over its quota; null when it is not, or never is. */
    fun backInMs(task: Task, nowMs: Long): Long? = of(task, nowMs).backInMs.takeIf { it > 0L }
}
