package com.eevdf.capabilities.taskscheduling

/** A task comes into a group: does it get a slot at once, or where does it stand? */
internal object Arrival {

    /**
     * Would a child arriving in [parentId] be admitted at once? True when the
     * parent has no semaphore, or has a free slot and nobody queued ahead.
     * [excludeId] is the arriving task itself when it is already in [all].
     */
    fun admitsImmediately(parentId: String?, all: List<QueueEntry>, excludeId: String? = null): Boolean {
        val parent = parentId?.let { id -> all.firstOrNull { it.id == id } } ?: return true
        if (!parent.semaphoreEnabled) return true
        val members = SemaphoreRules.queueMembers(all, parent.id, excludeId)
        return members.count { it.semaphoreHeld } < SlotLimit.clamp(parent.semaphoreLimit) &&
            members.none { !it.semaphoreHeld }
    }

    private fun nextStamp(members: List<QueueEntry>, nowMs: Long): Long =
        maxOf(nowMs, (members.maxOfOrNull { it.semaphoreQueuedAt } ?: 0L) + 1L)

    /**
     * What a task gets when it ARRIVES in [parentId]: the back of the queue, and a free slot only when nobody waits ahead of it.
     * Nothing under a parent without a semaphore. [all] may hold the task itself; it does not count.
     */
    fun arrive(taskId: String, parentId: String?, all: List<QueueEntry>, nowMs: Long): SlotPlace {
        val parent = parentId?.let { id -> all.firstOrNull { it.id == id } }
        if (parent == null || !parent.semaphoreEnabled) return SlotPlace(true, held = false, queuedAt = 0L, waits = false)
        val members = SemaphoreRules.queueMembers(all, parent.id, excludeId = taskId)
        val held = admitsImmediately(parent.id, all, excludeId = taskId)
        return SlotPlace(true, held, nextStamp(members, nowMs), waits = !held)
    }
}
