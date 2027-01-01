package com.eevdf.capabilities.tasklistscreen

import com.eevdf.capabilities.taskscheduling.SleepPlug
import com.eevdf.capabilities.taskscheduling.WakeQuestion
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Node

/** Asks the sleep box who wakes and who sleeps (7.98.4). The one place of this screen that is connected to it. */
class SleepAsker(net: CoreRouter) {
    private val line = net.port(Node("task-list-screen", "sleep-asker.kt")).connect(SleepPlug.WAKE)

    /** Must anyone wake now? [held]: those that stay hidden until a group wakes. */
    fun isAnyoneDue(all: List<Task>, held: Set<String>, nowMs: Long): Boolean = line.ask(WakeQuestion(all, held, nowMs)).due.isNotEmpty()

    /** The tasks of the Sleep tab, soonest first. */
    fun sleepers(all: List<Task>, nowMs: Long): List<Task> {
        val ids = line.ask(WakeQuestion(all, emptySet(), nowMs)).sleepers
        return if (ids.isEmpty()) emptyList() else all.associateBy { it.id }.let { byId -> ids.mapNotNull { byId[it] } }
    }
}
