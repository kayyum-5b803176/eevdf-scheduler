package com.eevdf.capabilities.taskstorage.scheduling

import com.eevdf.capabilities.tasklinks.GroupPath
import com.eevdf.capabilities.tasklinks.PathStart
import com.eevdf.capabilities.tasklinks.TaskPlace
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.taskstorage.TaskMembership

/**
 * Which places of a task are on screen when some of its groups are hidden (7.98.22). [active]: the tasks that are shown somewhere; [all]: the
 * hidden ones too, without the finished ones. The ways up are the hardlink box's; when it does not answer, every place counts as shown.
 */
class ShownPlaces internal constructor(private val placed: PlacedTasks, active: List<Task>, all: List<Task>, private val hardlinks: List<TaskMembership>) {
    private val homes = active.map { TaskPlace(it.id, it.parentId) }
    private val here = active.mapTo(HashSet()) { it.id }
    private val hidden = all.mapTo(HashSet()) { it.id } - here

    fun isShown(place: PathStart): Boolean {
        if (place.task !in here) return false
        val path = placed.above(homes, hardlinks, listOf(place))?.single() ?: return true
        return shows(path, hardlinks.find { it.id == place.hardlink })
    }

    /** [place] when it is shown, else the home, else the oldest hardlink that shows the task; [place] when there is none. */
    fun shownOr(place: PathStart): PathStart {
        if (place.task !in here || isShown(place)) return place
        val home = PathStart(place.task, null)
        if (isShown(home)) return home
        val doors = hardlinks.sortedWith(compareBy({ it.createdAt }, { it.id }))
        val paths = placed.above(homes, hardlinks, doors.map { PathStart(place.task, it.id) }) ?: return place
        val door = doors.indices.firstOrNull { paths[it].through && shows(paths[it], doors[it]) } ?: return place
        return PathStart(place.task, doors[door].id)
    }

    /** The groups to open so that [taskId] is on screen: those above its home, or above a hardlink when the home is hidden. */
    fun groupsAbove(taskId: String): List<String> {
        val out = LinkedHashSet<String>()
        val seen = HashSet<String>()
        var at = taskId
        while (true) {
            val place = shownOr(PathStart(at, null))
            val groups = placed.above(homes, hardlinks, listOf(place))?.single()?.groups ?: break
            // Above the group of a hardlink the way may go through one more hardlink.
            val door = hardlinks.find { it.id == place.hardlink }?.groupId
            out += if (door == null) groups else groups.subList(0, groups.indexOf(door) + 1)
            if (door == null || !seen.add(door)) break
            at = door
        }
        return out.toList()
    }

    /** Through a hardlink: its group is shown somewhere. Else no group on the way up by the homes is hidden. */
    private fun shows(path: GroupPath, door: TaskMembership?): Boolean = if (door != null && path.through) door.groupId in here else path.toTop || path.groups.last() !in hidden
}
