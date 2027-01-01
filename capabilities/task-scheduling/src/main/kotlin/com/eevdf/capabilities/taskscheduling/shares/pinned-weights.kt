package com.eevdf.capabilities.taskscheduling

import kotlin.math.abs

/** The weight that gives a pinned task its share, back-calculated from the others in its list. */
internal object PinnedWeights {

    private const val MAX_INTERNAL_WEIGHT = 9_999.0

    /** What the siblings of [excludeId] under [parentId] have pinned already. */
    fun otherPinnedTotal(tasks: List<SchedTask>, excludeId: String?, parentId: String?): Double =
        tasks.filter { !it.isCompleted && it.pinnedShare != null && it.id != excludeId && it.parentId == parentId }
            .sumOf { it.pinnedShare!! }

    /** Back-calculate the internal weight that yields [targetShare]% within the sibling float pool. */
    fun pinnedWeight(
        targetShare: Double,
        parentId: String?,
        excludeId: String?,
        allTasks: List<SchedTask>,
        fallbackWeight: Double,
    ): Double {
        val siblings = allTasks.filter { !it.isCompleted && it.id != excludeId && it.parentId == parentId }
        val siblingPinned = siblings.filter { it.pinnedShare != null }.sumOf { it.pinnedShare!! }
        val floatPool = (100.0 - siblingPinned).coerceAtLeast(0.0)
        val otherFloatWeight = siblings.filter { it.pinnedShare == null }.sumOf { it.weight }
        val denominator = floatPool - targetShare
        return when {
            denominator <= 0.0 -> MAX_INTERNAL_WEIGHT
            otherFloatWeight == 0.0 -> fallbackWeight
            else -> (targetShare * otherFloatWeight) / denominator
        }
    }

    /** Returns copies of pinned tasks whose internal weight materially changed. */
    fun syncPinnedWeights(allTasks: List<SchedTask>): List<SchedTask> {
        val active = allTasks.filter { !it.isCompleted }
        return active.filter { it.pinnedShare != null }.mapNotNull { t ->
            val w = pinnedWeight(t.pinnedShare!!, t.parentId, t.id, active, t.priority.toDouble())
            if (t.internalWeight == null || abs(t.internalWeight - w) > 1e-9) t.copy(internalWeight = w) else null
        }
    }
}
