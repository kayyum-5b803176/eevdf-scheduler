package com.eevdf.capabilities.tasklistscreen

import com.eevdf.capabilities.taskscheduling.FairPlug
import com.eevdf.capabilities.taskscheduling.RankQuestion
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.taskstorage.scheduling.toSched
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Node

/** Asks the fair box which group is behind (7.98.8). The one place of this screen that is connected to it. */
class FairAsker(net: CoreRouter) {
    private val line = net.port(Node("task-list-screen", "fair-asker.kt")).connect(FairPlug.RANK)

    /** The `RL` number of each group of one list ([children]: awake, with its hardlinks). None when the box does not answer. */
    fun ranks(children: List<Task>): Map<String, Int> = line.ask(RankQuestion(children.map { it.toSched() })).rank
}
