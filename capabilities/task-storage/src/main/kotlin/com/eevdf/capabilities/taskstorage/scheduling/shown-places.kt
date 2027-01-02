package com.eevdf.capabilities.taskstorage.scheduling

import com.eevdf.capabilities.tasklinks.GroupPath
import com.eevdf.capabilities.tasklinks.PathStart
import com.eevdf.capabilities.tasklinks.Way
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

    /** Nothing that leads to [place] is hidden. What is left in a finished group is in no list, but nobody hid it. */
    fun isShown(place: PathStart): Boolean = place.task in here && (above(listOf(place))?.single()?.let { onScreen(it) || (!it.through && it.groups.last() !in hidden) } ?: true)

    /** [place] when it is on screen, else the home, else the oldest other place that is; [place] when there is none. An arrow is not a place to be at. */
    fun shownOr(place: PathStart): PathStart = wholeWay(nearestShown(place))

    /**
     * [place] with every link up to the top list, as its row on screen has it: where a group above it is only shown through a hardlink, that one
     * belongs to the way too (7.98.30).
     */
    private fun wholeWay(place: PathStart): PathStart {
        if (place.link == null) return place
        val path = above(listOf(place))?.single() ?: return place
        if (!path.through || path.toTop && path.groups.all { it in here }) return place
        val group = path.groups.getOrNull(path.toLink - 1) ?: return place
        return PathStart(place.task, Way.of(Way.links(place.link) + way(group).mapNotNull { it.link }))
    }

    private fun nearestShown(place: PathStart): PathStart {
        if (place.task !in here) return place
        val home = PathStart(place.task, null)
        val own = above(listOf(place, home)) ?: return place
        if (onScreen(own[0])) return place
        if (onScreen(own[1])) return home
        val made = links.associate { it.id to it.createdAt }
        val others = placed.places(active, links).orEmpty().filter { it.link != null && it.holds }
            .sortedWith(compareBy({ made[it.link] ?: Long.MAX_VALUE }, { it.link })).map { PathStart(place.task, it.link) }
        val paths = above(others) ?: return place
        return others.indices.firstOrNull { paths[it].through && onScreen(paths[it]) }?.let { others[it] } ?: place
    }

    /**
     * The rows that lead to [taskId], itself first and the group in the top list last: each with the link that it is shown by, null for its home.
     * By the homes, or through another place where the home is hidden.
     */
    fun way(taskId: String): List<PathStart> {
        val out = ArrayList<PathStart>()
        var at = taskId
        while (true) {
            val place = nearestShown(PathStart(at, null))
            val path = above(listOf(place))?.single() ?: break
            val rows = listOf(at) + path.groups
            if (!path.through) { rows.mapTo(out) { PathStart(it, null) }; break }
            // Up to the task that the link shows; in its group it goes on, maybe through one more link.
            val shownBy = maxOf(path.toLink - 1, 0)
            rows.take(shownBy).mapTo(out) { PathStart(it, null) }
            out += PathStart(rows[shownBy], place.link)
            at = rows.getOrNull(shownBy + 1) ?: break
            if (out.any { it.task == at }) break
        }
        return out.ifEmpty { listOf(PathStart(taskId, null)) }
    }

    /** The groups to open so that [taskId] is on screen. */
    fun groupsAbove(taskId: String): List<String> = way(taskId).drop(1).map { it.task }

    /** The rows that lead to all of [taskIds], by the ids that [PlacedTasks.of] gives them. */
    fun rowsTo(taskIds: Collection<String>): Set<String> {
        val out = HashSet<String>()
        val homes = taskIds.map { PathStart(it, null) }
        val paths = above(homes)                                   // one question for all whose home is shown
        homes.forEachIndexed { n, home ->
            if (paths != null && onScreen(paths[n])) { out += home.task; out += paths[n].groups }
            else way(home.task).mapTo(out) { if (it.link == null) it.task else MEMBERSHIP_SYNTHETIC_PREFIX + it.link }
        }
        return out
    }

    private fun above(starts: List<PathStart>) = placed.above(active, links, starts)

    /** Through a link: every group up to that of the link is shown, and that one is shown somewhere. By the homes: the way ends in the top list. */
    private fun onScreen(path: GroupPath): Boolean = if (path.through) path.groups.take(path.toLink).all { it in here } else path.toTop
}
