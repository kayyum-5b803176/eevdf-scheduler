package com.eevdf.capabilities.taskscheduling

/**
 * A task as the rules for sleep and waiting slots see it. `Task` in `task-storage` is one, so nothing is copied. The rules only read;
 * `task-storage` writes what they answer.
 */
interface QueueEntry {
    val id: String
    val parentId: String?
    val createdAt: Long
    val isCompleted: Boolean

    /** When it wakes, epoch ms; 0 = it does not sleep. */
    val sleepUntilEpoch: Long
    val isAsleep: Boolean get() = sleepUntilEpoch > 0L

    /** On a group: only [semaphoreLimit] of its direct children take part at a time. */
    val semaphoreEnabled: Boolean
    val semaphoreLimit: Int

    /** On a child: it has one of the slots, and when it arrived (0 = it was there before the slots were switched on). */
    val semaphoreHeld: Boolean
    val semaphoreQueuedAt: Long
}
