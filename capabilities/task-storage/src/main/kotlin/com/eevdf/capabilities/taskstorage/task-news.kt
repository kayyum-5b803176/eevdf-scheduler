package com.eevdf.capabilities.taskstorage

import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Multicasts
import com.eevdf.kernel.network.Node
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The one place that tells the app that tasks were saved (7.78.6), as the bus v2 multicast [Multicasts.TASK_CHANGED]. Who listens is not
 * known here, and a save does not wait for them. One change that saves many tasks (sleepers that wake together) is told once.
 */
@Singleton
class TaskNews @Inject constructor(net: CoreRouter) {
    private val port = net.port(Node("task-storage", "task-news.kt"))

    fun saved(taskId: String) = saved(listOf(taskId))

    fun saved(taskIds: List<String>) {
        if (taskIds.isEmpty()) return
        port.multicast(Multicasts.TASK_CHANGED, Fields.of("task" to (taskIds.singleOrNull() ?: ""), "count" to taskIds.size))
    }
}
