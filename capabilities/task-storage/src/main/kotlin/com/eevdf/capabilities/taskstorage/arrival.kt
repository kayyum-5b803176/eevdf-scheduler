package com.eevdf.capabilities.taskstorage

import com.eevdf.capabilities.taskstorage.scheduling.MEMBERSHIP_SYNTHETIC_PREFIX
import com.eevdf.capabilities.taskstorage.scheduling.PlacedTasks
import com.eevdf.kernel.network.Port

/** Where a task starts when it comes into a list: new, moved there, back from sleep, or not done any more. One rule for all: among those the list shows. */
internal class Arrival(
    private val dao: TaskDao, private val places: PlaceStore,
    private val placed: PlacedTasks, private val sleep: SleepAsker, private val fair: FairAsker, private val port: Port,
) {
    /** Where [task], new in its list, starts. The fair box does not answer: as the last of its list, so that it takes nothing from the [others]. */
    fun startAmong(task: Task, others: List<Task>): Double =
        fair.startOf(task, others) ?: others.filter { it.parentId == task.parentId }.maxOfOrNull { it.vruntime } ?: 0.0

    /** [pool] with the hardlinks that are placed in [groupId]; the top list has none. */
    suspend fun withLinks(pool: List<Task>, groupId: String?): List<Task> =
        if (groupId == null) pool else placed.of(pool, places.links().filter { it.group == groupId })

    /**
     * What the list [groupId] shows: its tasks that are not [hidden] or done, and its hardlinks. The same for who comes in, goes to sleep, wakes up or
     * gets a slot. In a hidden group, or when it is not known who is hidden: those that do not sleep themselves.
     */
    suspend fun listed(all: List<Task>, hidden: Set<String>?, groupId: String?): List<Task> {
        val shown = all.filter { !it.isCompleted && if (hidden == null || groupId in hidden) !it.isAsleep else it.id !in hidden }
        return withLinks(shown, groupId).filter { it.parentId == groupId }
    }

    /**
     * The saved [task] came into another group (7.98.14), or is not done any more (7.98.31): it starts there like a new one. [links]: at its other
     * places too, because while it was done all of them stood still. A sleeping one is placed when it wakes.
     */
    suspend fun place(task: Task, links: Boolean, event: Long) {
        if (task.isAsleep || task.isCompleted) return
        val active = dao.getActiveTasksSync()
        val saved = places.links()
        val hidden = sleep.hidden(active, saved)
        for (at in if (links) placed.of(listOf(task), saved) else listOf(task)) {
            val others = listed(active, hidden, at.parentId).filter { it.id != at.id }
            port.moveVrt(at.id.removePrefix(MEMBERSHIP_SYNTHETIC_PREFIX), startAmong(at, others), MoveReason.MOVE, event)
        }
    }
}
