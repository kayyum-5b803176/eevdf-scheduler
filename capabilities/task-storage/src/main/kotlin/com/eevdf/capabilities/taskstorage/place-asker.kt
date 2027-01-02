package com.eevdf.capabilities.taskstorage

import com.eevdf.capabilities.tasklinks.HomeLoops
import com.eevdf.capabilities.tasklinks.PlaceCheck
import com.eevdf.capabilities.tasklinks.PlacePlug
import com.eevdf.capabilities.tasklinks.Refusal
import com.eevdf.capabilities.taskstorage.scheduling.homes
import com.eevdf.capabilities.taskstorage.scheduling.placeTree
import com.eevdf.kernel.network.Port

/** Asks the place box where a task may be (7.98.13). When it does not answer, everything is refused: a wrong place can hide a whole group. */
internal class PlaceAsker(port: Port, private val dao: TaskDao, private val store: PlaceStore) {
    private val check = port.connect(PlacePlug.CHECK)
    private val select = port.connect(PlacePlug.SELECT)

    /** One task of each loop of homes: it must go to the top list. Nobody when the box does not answer. */
    suspend fun loops(): List<String> = select.ask(HomeLoops(dao.getAllTasksForBackup().homes())).tasks

    /**
     * The links that may not be there (7.98.32): the task is in that group already, or the group is inside it. The homes stay, and of the links
     * the older one, so every device finds the same. Nobody when the box does not answer.
     */
    suspend fun surplus(): List<LinkRow> {
        val homes = dao.getAllTasksForBackup().homes()
        val stay = ArrayList<LinkRow>()
        val out = ArrayList<LinkRow>()
        for (link in store.placements()) {
            val answer = check.ask(PlaceCheck(link.task, listOf(link.group), moves = false, placeTree(homes, stay)))
            if (!answer.known) return emptyList()
            if (answer.refused.isEmpty()) stay += link else out += link
        }
        return out
    }

    /** Which of [groups] the task may not go to. [moves]: its home goes there; otherwise it gets one more place. */
    suspend fun refused(taskId: String, groups: Collection<String>, moves: Boolean): Map<String, Refusal> {
        val answer = check.ask(PlaceCheck(taskId, groups, moves, placeTree(dao.getAllTasksForBackup().homes(), store.links())))
        return if (answer.known) answer.refused else groups.associateWith { Refusal.NOT_KNOWN }
    }
}
