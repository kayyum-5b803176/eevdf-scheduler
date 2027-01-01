package com.eevdf.capabilities.taskstorage.scheduling

import com.eevdf.capabilities.tasklinks.Content
import com.eevdf.capabilities.tasklinks.ContentQuestion
import com.eevdf.capabilities.tasklinks.GroupPath
import com.eevdf.capabilities.tasklinks.Link
import com.eevdf.capabilities.tasklinks.PathQuestion
import com.eevdf.capabilities.tasklinks.PathStart
import com.eevdf.capabilities.tasklinks.Place
import com.eevdf.capabilities.tasklinks.PlacePlug
import com.eevdf.capabilities.tasklinks.PlaceTree
import com.eevdf.capabilities.tasklinks.ShownQuestion
import com.eevdf.capabilities.tasklinks.TaskHome
import com.eevdf.capabilities.taskstorage.LinkRow
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.taskstorage.TaskLink
import com.eevdf.capabilities.taskstorage.TaskMembership
import com.eevdf.capabilities.taskstorage.linkRows
import com.eevdf.kernel.network.Port

/** Marks the id of the entry that [PlacedTasks] makes for a place that is not the home, never a real Task.id. */
const val MEMBERSHIP_SYNTHETIC_PREFIX = "membership:"

internal fun List<Task>.homes(): List<TaskHome> = map { TaskHome(it.id, it.parentId) }

internal fun placeTree(homes: List<TaskHome>, links: List<LinkRow>) = PlaceTree(homes, links.map { Link(it.type, it.id, it.task, it.group) })

/**
 * Tasks and their places, for everyone who works with tasks: the place box answers in ids, here that becomes tasks (7.98.20). Nobody who uses it
 * has to know that there are hardlinks or symlinks; it only passes on the [LinkRow]s it was given (7.98.23).
 *
 * [port] is of the capability that asks. Ask once for a whole list, never for each row.
 */
class PlacedTasks(port: Port) {
    private val read = port.connect(PlacePlug.READ)
    private val path = port.connect(PlacePlug.PATH)
    private val shown = port.connect(PlacePlug.SHOWN)
    private val count = port.connect(PlacePlug.COUNT)

    /** The links of these tables in one list, for a list that is drawn from exactly them. */
    fun rows(hardlinks: List<TaskMembership>, symlinks: List<TaskLink>): List<LinkRow> = linkRows(hardlinks, symlinks)

    /** Where each of [tasks] is shown. Null: the box does not answer. */
    internal fun places(tasks: List<Task>, links: List<LinkRow>): List<Place>? = read.ask(placeTree(tasks.homes(), links)).takeIf { it.known }?.places

    /**
     * The groups above each of [starts], in the same order (7.98.21). Null: the box does not answer, so nothing that follows from it may be
     * stored.
     */
    fun above(tasks: List<Task>, links: List<LinkRow>, starts: List<PathStart>): List<GroupPath>? = aboveHomes(tasks.homes(), links, starts)

    /** The same when only the [homes] are known, not the tasks. */
    internal fun aboveHomes(homes: List<TaskHome>, links: List<LinkRow>, starts: List<PathStart>): List<GroupPath>? =
        path.ask(PathQuestion(placeTree(homes, links), starts)).takeIf { it.known }?.paths

    /** Who is hidden only because every group it is in is hidden, when the tasks [away] are (7.98.22). Null: the box does not answer. */
    fun held(tasks: List<Task>, links: List<LinkRow>, away: Set<String>): Set<String>? =
        if (away.isEmpty()) away else shown.ask(ShownQuestion(placeTree(tasks.homes(), links), away)).takeIf { it.known }?.held

    /** The same for the sleeping ones: who stays hidden at the end of its own sleep, until a group wakes. */
    fun heldBySleep(tasks: List<Task>, links: List<LinkRow>): Set<String>? =
        held(tasks, links, tasks.filter { it.isAsleep }.mapTo(HashSet()) { it.id })

    /** [inside] and every group that holds one of them, at any depth and through any place. */
    fun groupsHolding(tasks: List<Task>, links: List<LinkRow>, inside: Set<String>): Set<String> {
        val groups = places(tasks, links).orEmpty().filter { it.holds && it.group != null }.groupBy({ it.task }, { it.group!! })
        val out = HashSet(inside)
        val open = ArrayDeque(inside)
        while (open.isNotEmpty()) for (group in groups[open.removeLast()].orEmpty()) if (out.add(group)) open.add(group)
        return out
    }

    /**
     * [tasks], and one more entry for each other place that has its own VRT: the same task with the id `membership:<link id>`, the group it is
     * placed in, and the VRT of that place, the only number that a place has of its own. Who stores a result must write the VRT of such an entry to
     * the link and nothing else. When the box does not answer, each task is at its home only.
     */
    fun of(tasks: List<Task>, links: List<LinkRow>): List<Task> {
        val more = places(tasks, links)?.filter { it.link != null && it.ownVrt }
        if (more.isNullOrEmpty()) return tasks
        val task = tasks.associateBy { it.id }
        val row = links.associateBy { it.id }
        return tasks + more.mapNotNull { place ->
            val through = row[place.link] ?: return@mapNotNull null
            task[place.task]?.copy(id = MEMBERSHIP_SYNTHETIC_PREFIX + through.id, parentId = place.group, vruntime = through.vruntime)
        }
    }

    /**
     * How many groups and tasks are inside, by the task and the link it is seen through (7.98.24). [hidden]: what a link does not show, see
     * `DoorAcl.hiddenPlaces`. Empty when the box does not answer: then a card shows no number.
     */
    fun contents(tasks: List<Task>, links: List<LinkRow>, hidden: Map<String, Set<String>>): Map<PathStart, Content> =
        count.ask(ContentQuestion(placeTree(tasks.homes(), links), tasks.filter { it.isGroup }.mapTo(HashSet()) { it.id }, hidden)).inside

    /**
     * [shown] without the tasks that are only shown at another place, because their home group is hidden. Such a task has no neighbours at its
     * home now, so nothing may be worked out from them: no weight of a pinned share, no place in the order (7.98.22).
     */
    fun atHome(shown: List<Task>, links: List<LinkRow>): List<Task> {
        val here = shown.mapTo(HashSet()) { it.id }
        if (shown.all { it.parentId == null || it.parentId in here }) return shown
        val elsewhere = places(shown, links)?.mapNotNullTo(HashSet()) { place -> place.task.takeIf { place.link != null && place.holds } } ?: return shown
        return shown.filter { it.parentId == null || it.parentId in here || it.id !in elsewhere }
    }

    /** Which places are on screen, when only the tasks [active] of [all] are shown somewhere (7.98.22). */
    fun shownPlaces(active: List<Task>, all: List<Task>, links: List<LinkRow>) = ShownPlaces(this, active, all, links)
}
