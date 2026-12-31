package com.eevdf.capabilities.taskscheduling

/** Gives the free slots to those who wait, and takes back the ones that nobody needs. */
internal object FreeSlots {

    /**
     * The slot changes that bring the stored state back to the rules' invariant:
     *
     *   1. Clean-up — a child that cannot hold or queue (its parent has no
     *      semaphore, or it is asleep) loses any stale held flag / stamp.
     *   2. Admission — every enabled group with free slots admits its oldest
     *      waiters, never evicting anyone when the limit was lowered.
     *
     * [only] limits the work to those group ids (null = every group). [all] is the
     * non-completed pool WITH sleeping and waiting tasks. Pure: nothing is written.
     */
    fun plan(all: List<QueueEntry>, only: Set<String>? = null): List<SlotChange> {
        val anyConfigured = all.any { it.semaphoreEnabled }
        val anyStale      = all.any { it.semaphoreHeld || it.semaphoreQueuedAt != 0L }
        if (!anyConfigured && !anyStale) return emptyList()

        val byId = all.associateBy { it.id }
        val out  = ArrayList<SlotChange>()

        // 1. Clean-up
        for (t in all) {
            if (t.isCompleted || (!t.semaphoreHeld && t.semaphoreQueuedAt == 0L)) continue
            val pid = t.parentId
            if (only != null && (pid == null || pid !in only)) continue
            val parent = pid?.let { byId[it] }
            if (parent?.semaphoreEnabled != true || t.isAsleep) out += SlotChange(t.id, false, 0L, false)
        }

        // 2. Admission
        for (g in all) {
            if (!g.semaphoreEnabled || (only != null && g.id !in only)) continue
            val members = SemaphoreRules.queueMembers(all, g.id)
            val free = SlotLimit.clamp(g.semaphoreLimit) - members.count { it.semaphoreHeld }
            if (free <= 0) continue
            members.filter { !it.semaphoreHeld }
                .sortedWith(SemaphoreRules.queueOrder)
                .take(free)
                .forEach { w -> out += SlotChange(w.id, true, w.semaphoreQueuedAt, fromQueue = w.semaphoreQueuedAt > 0L) }
        }
        return out
    }
}
