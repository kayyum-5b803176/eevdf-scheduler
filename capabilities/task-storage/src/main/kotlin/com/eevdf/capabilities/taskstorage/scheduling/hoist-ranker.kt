package com.eevdf.capabilities.taskstorage.scheduling

import com.eevdf.capabilities.tasklinks.Way
import com.eevdf.capabilities.taskstorage.DoorAcl
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.taskstorage.TaskMembership
import com.eevdf.capabilities.taskscheduling.DeadlineAnswer
import com.eevdf.capabilities.taskscheduling.DeadlineState
import com.eevdf.capabilities.taskscheduling.OrderRule
import com.eevdf.capabilities.taskscheduling.Standing
import com.eevdf.capabilities.taskscheduling.Tier

/**
 * Ranks an entry on the Schedule tab by the most urgent DL/RT thing in it OR beneath it, as deep as the hoist
 * level lets it look ([reachAt]). Pure: no Android, no preferences.
 *
 * An entry's [Rank] is the best of its own state and that of every descendant within reach. With no limit one
 * active deadline task makes its parent group tier [TIER_DL], which makes the grandparent tier [TIER_DL], and so
 * on; with a reach of 0 only the entry's own state counts. Each list then sorts its rows by [Rank].
 *
 *   tier 0  [TIER_DL]   a DL budget is active (own, or inside) — urgency = soonest remaining period, in seconds
 *   tier 1  [TIER_RT]   an RT window is open (own, or inside) — urgency = −priority (higher priority first)
 *   tier 2  [TIER_FAIR] nothing urgent — how these are ordered is [OrderRule]'s, see [order]
 *
 * Which descendants count: only real children and
 * hardlink placements, evaluated per path (a hardlink is a door), children hidden through the active door
 * ignored. Symlinks are pointers that never run from their host, so they never hoist it. Collapsed or expanded
 * makes no difference.
 *
 * @param effectiveTasks every real task plus one synthetic entry per hardlink placement
 *   ([PlacedTasks])
 * @param reachAt how many lists beneath a row may hoist it, by the depth of the list the row is in (0 = the top
 *   list); `Int.MAX_VALUE` for no limit. See `Hoist.reachAt`
 * @param deadlineOf the deadline box's answer for a task now
 * @param isRtOpen is its realtime window open now; from the realtime box
 */
class HoistRanker(
    effectiveTasks: List<Task>,
    memberships: List<TaskMembership>,
    private val acl: DoorAcl,
    private val reachAt: (listDepth: Int) -> Int,
    private val deadlineOf: (Task) -> DeadlineAnswer,
    private val isRtOpen: (Task) -> Boolean,
    private val maxDepth: Int = 64,
) {
    data class Rank(val tier: Int, val urgency: Double) : Comparable<Rank> {
        override fun compareTo(other: Rank): Int =
            if (tier != other.tier) tier.compareTo(other.tier) else urgency.compareTo(other.urgency)
    }

    private val byParent: Map<String?, List<Task>> = effectiveTasks.groupBy { it.parentId }
    private val membershipsById: Map<String, TaskMembership> = memberships.associateBy { it.id }
    private val byId: Map<String, Task> = effectiveTasks.associateBy { it.id }
    private val memo = HashMap<Triple<String, String?, Int>, Rank>()
    private val visiting = HashSet<Triple<String, String?, Int>>()

    /** Rank of [entry] (a real task or a hardlink placement) in the list at [listDepth], reached through [inheritedDoor]. */
    fun rank(entry: Task, inheritedDoor: String?, listDepth: Int): Rank = rank(entry, inheritedDoor, reachAt(listDepth), 0)

    /** One list in the app's order ([OrderRule]). [toTheEnd]: which fair entries go to the end, those over their quota when that is chosen. */
    fun order(entries: List<Task>, inheritedDoor: String?, listDepth: Int, toTheEnd: (Task) -> Boolean): List<Task> = OrderRule.order(entries) { entry ->
        val rank = rank(entry, inheritedDoor, listDepth)
        val tier = when {
            rank.tier == TIER_DL -> Tier.DEADLINE
            rank.tier == TIER_RT -> Tier.REALTIME
            toTheEnd(entry)      -> Tier.OVER_QUOTA
            else                 -> Tier.FAIR
        }
        Standing(tier, rank.urgency, entry.vruntime, entry.weight, entry.timeSliceSeconds)
    }

    /** The depth of the list that shows [groupId]'s children, 0 for the top list (null). A hardlink placement ([door]) counts from where it is. */
    fun listDepth(groupId: String?, door: String?): Int {
        var id = groupId
        val placements = Way.links(door).mapNotNullTo(ArrayList()) { membershipsById[it] }
        var depth = 0
        while (id != null && depth < maxDepth) {
            depth++
            val here = placements.indexOfFirst { it.taskId == id }
            if (here >= 0) { id = placements[here].groupId; placements.subList(0, here + 1).clear() } else id = byId[id]?.parentId
        }
        return depth
    }

    private fun rank(entry: Task, inheritedDoor: String?, reach: Int, depth: Int): Rank {
        val key = Triple(entry.id, inheritedDoor, reach)
        memo[key]?.let { return it }
        var best = own(entry)
        if (reach > 0 && entry.isGroup && depth < maxDepth && visiting.add(key)) {
            val membership = if (entry.id.startsWith(MEMBERSHIP_SYNTHETIC_PREFIX))
                membershipsById[entry.id.removePrefix(MEMBERSHIP_SYNTHETIC_PREFIX)] else null
            val realId = membership?.taskId ?: entry.id
            val door = membership?.id ?: inheritedDoor
            for (kid in acl.visibleChildren(byParent[realId].orEmpty(), door, realId)) {
                val r = rank(kid, door, if (reach == Int.MAX_VALUE) reach else reach - 1, depth + 1)
                if (r.tier < TIER_FAIR && r < best) best = r
            }
            visiting.remove(key)
        }
        memo[key] = best
        return best
    }

    /** The entry's own state only — what a leaf with no children would rank as. */
    private fun own(e: Task): Rank {
        val deadline = deadlineOf(e)
        return when {
            deadline.state == DeadlineState.ACTIVE -> Rank(TIER_DL, deadline.newPeriodInSeconds.toDouble())
            isRtOpen(e)                            -> Rank(TIER_RT, -e.rtPriority.toDouble())
            else                                   -> Rank(TIER_FAIR, e.virtualDeadline)
        }
    }

    companion object {
        const val TIER_DL = 0
        const val TIER_RT = 1
        const val TIER_FAIR = 2
    }
}
