package com.eevdf.capabilities.tasklistscreen

import com.eevdf.capabilities.taskscheduling.RealtimeAnswer
import com.eevdf.capabilities.taskscheduling.RealtimePlug
import com.eevdf.capabilities.taskscheduling.RealtimeState
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Node

/** Asks the realtime box about a task's window (7.98.6). The one place of this screen that is connected to it. */
class RealtimeAsker(net: CoreRouter) {
    private val line = net.port(Node("task-list-screen", "realtime-asker.kt")).connect(RealtimePlug.READ)

    fun of(task: Task, nowMs: Long): RealtimeAnswer = line.ask(task.realtimeQuestion(nowMs))
    fun isOpen(task: Task, nowMs: Long) = of(task, nowMs).state == RealtimeState.OPEN

    /** Not known to be closed: a task must not vanish from the list because the box did not answer. */
    fun mayRun(task: Task, nowMs: Long) = task.isRtConfigured && of(task, nowMs).state != RealtimeState.CLOSED

    /** Until the window opens or closes, whichever is next; [Long.MAX_VALUE] for never. */
    fun changesInMs(task: Task, nowMs: Long): Long = of(task, nowMs).let { if (it.state == RealtimeState.OPEN) it.closesInMs else it.opensInMs }
}
