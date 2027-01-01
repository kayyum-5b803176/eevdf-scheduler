package com.eevdf.capabilities.taskstorage.scheduling

import com.eevdf.capabilities.tasklinks.GroupPath
import com.eevdf.capabilities.tasklinks.Hardlink
import com.eevdf.capabilities.tasklinks.HardlinkPlug
import com.eevdf.capabilities.tasklinks.HardlinkTree
import com.eevdf.capabilities.tasklinks.PathQuestion
import com.eevdf.capabilities.tasklinks.PathStart
import com.eevdf.capabilities.tasklinks.TaskPlace
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.taskstorage.TaskMembership
import com.eevdf.kernel.network.Port

/** Marks the id of a hardlink's entry made by [PlacedTasks], never a real Task.id. */
const val MEMBERSHIP_SYNTHETIC_PREFIX = "membership:"

/**
 * A list with every task at each of its places (7.98.20). Where a task is shown is answered by the hardlink box; here that answer becomes
 * tasks, so that the boxes, which only see a list shaped by `parentId`, need not know what a hardlink is.
 *
 * [port] is of the capability that asks. Ask once for a whole list, never for each row.
 */
class PlacedTasks(port: Port) {
    private val line = port.connect(HardlinkPlug.READ)
    private val path = port.connect(HardlinkPlug.PATH)

    /**
     * The groups above each of [starts], in the same order (7.98.21). [homes]: every task and its home. Null: the box does not answer, so nothing
     * that follows from it may be stored.
     */
    fun above(homes: List<TaskPlace>, hardlinks: List<TaskMembership>, starts: List<PathStart>): List<GroupPath>? =
        path.ask(PathQuestion(homes, hardlinks.map { it.place() }, starts)).takeIf { it.known }?.paths

    private fun TaskMembership.place() = Hardlink(id, taskId, groupId)

    /**
     * [tasks], and one more entry for each of their [hardlinks]: the same task with the id `membership:<hardlink id>`, the group it is placed
     * in, and the VRT of that place, the only number that a place has of its own. Who stores a result must write the VRT of such an entry to
     * the hardlink and nothing else. When the box does not answer, each task is at its home only.
     */
    fun of(tasks: List<Task>, hardlinks: List<TaskMembership>): List<Task> {
        if (hardlinks.isEmpty()) return tasks
        val answer = line.ask(HardlinkTree(tasks.map { TaskPlace(it.id, it.parentId) }, hardlinks.map { it.place() }))
        if (!answer.known) return tasks
        val task = tasks.associateBy { it.id }
        val link = hardlinks.associateBy { it.id }
        return answer.places.mapNotNull { place ->
            val real = task[place.task] ?: return@mapNotNull null
            val through = place.hardlink?.let { link[it] ?: return@mapNotNull null } ?: return@mapNotNull real
            real.copy(id = MEMBERSHIP_SYNTHETIC_PREFIX + through.id, parentId = place.group, vruntime = through.vruntime)
        }
    }
}
