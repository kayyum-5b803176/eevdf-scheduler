package com.eevdf.capabilities.taskscheduling

/**
 * CPU-share allocation. Ported from the reference `EEVDFScheduler` share methods onto the pure [SchedTask] model. Nobody outside this folder
 * can use it (7.98.7): they ask [SharesPlug].
 *
 * Logic kept verbatim in spirit (it is correct and non-trivial): pinned tasks get exactly their %, the remainder is split among floaters
 * proportional to weight, scoped per cgroup level.
 */
internal object CpuShares {

    /** Map of task.id → CPU share (0.0–100.0). Hierarchical when [groupsEnabled]. */
    fun computeShares(tasks: List<SchedTask>, groupsEnabled: Boolean = false): Map<String, Double> {
        if (!groupsEnabled) return sharesAtLevel(tasks.filter { !it.isCompleted })
        val result = mutableMapOf<String, Double>()
        fun level(parentId: String?) {
            val levelTasks = tasks.filter { !it.isCompleted && it.parentId == parentId }
            if (levelTasks.isEmpty()) return
            result.putAll(sharesAtLevel(levelTasks))
            levelTasks.filter { it.isGroup }.forEach { level(it.id) }
        }
        level(null)
        return result
    }

    private fun sharesAtLevel(levelTasks: List<SchedTask>): Map<String, Double> {
        val pinnedTotal = levelTasks.filter { it.pinnedShare != null }.sumOf { it.pinnedShare!! }
        val floatPool = (100.0 - pinnedTotal).coerceAtLeast(0.0)
        val floatWeight = levelTasks.filter { it.pinnedShare == null }.sumOf { it.weight }.coerceAtLeast(1.0)
        return levelTasks.associate { t ->
            t.id to (t.pinnedShare ?: ((t.weight / floatWeight) * floatPool))
        }
    }
}
