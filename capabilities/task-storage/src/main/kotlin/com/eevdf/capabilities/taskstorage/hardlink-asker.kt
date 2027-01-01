package com.eevdf.capabilities.taskstorage

import com.eevdf.capabilities.tasklinks.HardlinkCheck
import com.eevdf.capabilities.tasklinks.HardlinkPlug
import com.eevdf.capabilities.tasklinks.HomeLoops
import com.eevdf.capabilities.tasklinks.Refusal
import com.eevdf.capabilities.tasklinks.TaskPlace
import com.eevdf.kernel.network.Port

/** Asks the hardlink box where a task may be (7.98.13). When it does not answer, everything is refused: a wrong place can hide a whole group. */
internal class HardlinkAsker(port: Port, private val dao: TaskDao, private val hardlinks: TaskMembershipDao) {
    private val check = port.connect(HardlinkPlug.CHECK)
    private val select = port.connect(HardlinkPlug.SELECT)

    /** One task of each loop of homes: it must go to the top list. Nobody when the box does not answer. */
    suspend fun loops(): List<String> = select.ask(HomeLoops(dao.getAllTasksForBackup().map { TaskPlace(it.id, it.parentId) })).tasks

    /** Which of [groups] the task may not go to. [moves]: its home goes there; otherwise it gets one more place. */
    suspend fun refused(taskId: String, groups: Collection<String>, moves: Boolean): Map<String, Refusal> {
        val homes = dao.getAllTasksForBackup().filter { !moves || it.id != taskId }.map { TaskPlace(it.id, it.parentId) }
        val answer = check.ask(HardlinkCheck(taskId, groups, homes + hardlinks.getAllSync().map { TaskPlace(it.taskId, it.groupId) }))
        return if (answer.known) answer.refused else groups.associateWith { Refusal.NOT_KNOWN }
    }
}
