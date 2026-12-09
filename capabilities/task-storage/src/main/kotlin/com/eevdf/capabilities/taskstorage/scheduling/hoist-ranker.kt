package com.eevdf.capabilities.taskstorage.scheduling

import com.eevdf.capabilities.taskstorage.DoorAcl
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.taskstorage.TaskMembership

/**
 * Ranks an entry on the Schedule tab by the most urgent DL/RT thing in it OR beneath it — the "root" hoist
 * level. Pure: no Android, no preferences; the caller decides whether to use it (see `HoistLevel`).
 *
 * An entry's [Rank] is the best of its own state and every descendant's, so one active deadline task makes
 * its parent group tier [TIER_DL], which makes the grandparent tier [TIER_DL], and so on to the root. Each
 * level then sorts its children by [Rank] and every ancestor of the active task lands at position 1 of its
 * own sibling list.
 *
 *   tier 0  [TIER_DL]   a DL budget is active (own, or inside) — urgency = soonest remaining period, in seconds
 *   tier 1  [TIER_RT]   an RT window is open (own, or inside) — urgency = −priority (higher priority first)
 *   tier 2  [TIER_FAIR] nothing urgent — urgency = the entry's OWN virtual deadline (EEVDF, unchanged)
 *
 * Which descendants count mirrors `EEVDFScheduler.hasActiveDlDescendant` / the picker: only real children and
 * hardlink placements, evaluated per path (a hardlink is a door), children hidden through the active door
 * ignored. Symlinks are pointers that never run from their host, so they never hoist it. Collapsed or expanded
 * makes no difference.
 *
 * @param effectiveTasks every real task plus one synthetic entry per hardlink placement
 *   (`EEVDFScheduler.withMemberships`)
 * @param nowMs sampled once by the caller (kernel rule 1)
 */
class HoistRanker(
    effectiveTasks: List<Task>,
    memberships: List<TaskMembership>,
    private val acl: DoorAcl,
    private val nowMs: Long,
    private val maxDepth: Int = 64,
) {
    data class Rank(val tier: Int, val urgency: Double) : Comparable<Rank> {
        override fun compareTo(other: Rank): Int =
            if (tier != other.tier) tier.compareTo(other.tier) else urgency.compareTo(other.urgency)
    }

    private val byParent: Map<String?, List<Task>> = effectiveTasks.groupBy { it.parentId }
    private val membershipsById: Map<String, TaskMembership> = memberships.associateBy { it.id }
    private val memo = HashMap<Pair<String, String?>, Rank>()
    private val visiting = HashSet<Pair<String, String?>>()

    /** Rank of [entry] (a real task or a hardlink placement) reached through [inheritedDoor]. */
    fun rank(entry: Task, inheritedDoor: String?): Rank = rank(entry, inheritedDoor, 0)

    private fun rank(entry: Task, inheritedDoor: String?, depth: Int): Rank {
        val key = entry.id to inheritedDoor
        memo[key]?.let { return it }
        var best = own(entry)
        if (entry.isGroup && depth < maxDepth && visiting.add(key)) {
            val membership = if (entry.id.startsWith(MEMBERSHIP_SYNTHETIC_PREFIX))
                membershipsById[entry.id.removePrefix(MEMBERSHIP_SYNTHETIC_PREFIX)] else null
            val realId = membership?.taskId ?: entry.id
            val door = membership?.id ?: inheritedDoor
            for (kid in acl.visibleChildren(byParent[realId].orEmpty(), door, realId)) {
                val r = rank(kid, door, depth + 1)
                if (r.tier < TIER_FAIR && r < best) best = r
            }
            visiting.remove(key)
        }
        memo[key] = best
        return best
    }

    /** The entry's own state only — what a leaf with no children would rank as. */
    private fun own(e: Task): Rank = when {
        e.isDlBudgetActive(nowMs)                -> Rank(TIER_DL, e.dlPeriodRemainingSeconds(nowMs).toDouble())
        RtScheduler.isRtWindowActive(e, nowMs)   -> Rank(TIER_RT, -e.rtPriority.toDouble())
        else                                     -> Rank(TIER_FAIR, e.virtualDeadline)
    }

    companion object {
        const val TIER_DL = 0
        const val TIER_RT = 1
        const val TIER_FAIR = 2
    }
}
