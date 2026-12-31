package com.eevdf.capabilities.taskscheduling

/** Who waits: how many in a group, at which place, and the rows of the Wait tab. */
internal object WaitingTasks {

    /** Number of waiting DIRECT children per group id (only groups with a semaphore, only counts above 0). */
    fun waitingCounts(all: List<QueueEntry>): Map<String, Int> {
        if (all.none { it.semaphoreEnabled }) return emptyMap()
        val byId = all.associateBy { it.id }
        val out = HashMap<String, Int>()
        for (t in all) {
            val pid = t.parentId ?: continue
            if (SemaphoreRules.isWaiting(t, byId[pid])) out[pid] = (out[pid] ?: 0) + 1
        }
        return out
    }

    /** 1-based queue position of every waiting child inside its own parent's queue. */
    fun queuePositions(all: List<QueueEntry>): Map<String, Int> {
        if (all.none { it.semaphoreEnabled }) return emptyMap()
        val byId = all.associateBy { it.id }
        val out = HashMap<String, Int>()
        all.filter { SemaphoreRules.isWaiting(it, it.parentId?.let { id -> byId[id] }) }
            .groupBy { it.parentId }
            .values
            .forEach { queue -> queue.sortedWith(SemaphoreRules.queueOrder).forEachIndexed { i, t -> out[t.id] = i + 1 } }
        return out
    }

    /**
     * Roots of the Wait list: every task that is itself waiting and has no hidden
     * ancestor (a waiting group's contents are reached through the group, like the
     * Sleep tab). Oldest arrival first.
     */
    fun <T : QueueEntry> waitingRoots(all: List<T>): List<T> {
        if (all.none { it.semaphoreEnabled }) return emptyList()
        val byId = all.associateBy { it.id }
        fun parentOf(t: QueueEntry): QueueEntry? = t.parentId?.let { byId[it] }
        fun hidden(t: QueueEntry): Boolean = t.isAsleep || SemaphoreRules.isWaiting(t, parentOf(t))
        fun hiddenAncestor(t: QueueEntry): Boolean {
            var p = parentOf(t)
            var guard = 0
            while (p != null && guard++ < 10_000) {
                if (hidden(p)) return true
                p = parentOf(p)
            }
            return false
        }
        return all.filter { SemaphoreRules.isWaiting(it, parentOf(it)) && !hiddenAncestor(it) }.sortedWith(SemaphoreRules.queueOrder)
    }
}
