package com.eevdf.capabilities.taskstorage.scheduling

import com.eevdf.capabilities.tasklinks.GroupPath
import com.eevdf.capabilities.tasklinks.PathStart
import com.eevdf.capabilities.taskstorage.LinkRow
import com.eevdf.capabilities.taskstorage.Task

/**
 * Which places of a task are on screen when some of its groups are hidden (7.98.22). [active]: the tasks that are shown somewhere; [all]: the
 * hidden ones too, without the finished ones. The places and the ways up are the place box's; when it does not answer, every place counts as
 * shown.
 */
class ShownPlaces internal constructor(private val placed: PlacedTasks, private val active: List<Task>, all: List<Task>, private val links: List<LinkRow>) {
    private val here = active.mapTo(HashSet()) { it.id }
    private val hidden = all.mapTo(HashSet()) { it.id } - here

    fun isShown(place: PathStart): Boolean = place.task in here && (above(listOf(place))?.single()?.let(::shows) ?: true)

    /** [place] when it is shown, else the home, else the oldest other place that is; [place] when there is none. An arrow is not a place to be at. */
    fun shownOr(place: PathStart): PathStart {
        if (place.task !in here || isShown(place)) return place
        val home = PathStart(place.task, null)
        if (isShown(home)) return home
        val made = links.associate { it.id to it.createdAt }
        val others = placed.places(active, links).orEmpty().filter { it.link != null && it.holds }
            .sortedWith(compareBy({ made[it.link] ?: Long.MAX_VALUE }, { it.link })).map { PathStart(place.task, it.link) }
        val paths = above(others) ?: return place
        return others.indices.firstOrNull { paths[it].through && shows(paths[it]) }?.let { others[it] } ?: place
    }

    /** The groups to open so that [taskId] is on screen: those above its home, or above another place when the home is hidden. */
    fun groupsAbove(taskId: String): List<String> {
        val out = LinkedHashSet<String>()
        var at = taskId
        while (true) {
            val path = above(listOf(shownOr(PathStart(at, null))))?.single() ?: break
            if (!path.through) { out += path.groups; break }
            // Above the group of a link the way may go through one more link.
            val groups = path.groups.take(path.toLink)
            if (!out.addAll(groups)) break
            at = groups.last()
        }
        return out.toList()
    }

    private fun above(starts: List<PathStart>) = placed.above(active, links, starts)

    /** Through a link: every group up to that of the link is shown, and that one is shown somewhere. By the homes: no group on the way up is hidden. */
    private fun shows(path: GroupPath): Boolean = if (path.through) path.groups.take(path.toLink).all { it in here } else path.toTop || path.groups.last() !in hidden
}
