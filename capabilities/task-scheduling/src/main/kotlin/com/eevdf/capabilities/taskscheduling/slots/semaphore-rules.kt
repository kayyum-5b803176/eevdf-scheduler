package com.eevdf.capabilities.taskscheduling

/**
 * Pure rules for the group semaphore — no Android, no clock, no database. Nobody outside this folder can use them (7.98.5): they ask [SlotsPlug].
 * This file says what everything else in the folder builds on: who has a slot, who waits, and in which order. One file for each job:
 * [WaitingTasks] shows who waits, [Arrival] receives a task, [FreeSlots] gives the free slots away.
 *
 * A group with [QueueEntry.semaphoreEnabled] is a counting semaphore with
 * [QueueEntry.semaphoreLimit] slots. Its DIRECT children (leaf or group, a child group
 * costs exactly one slot whatever it contains) either HOLD a slot or WAIT:
 *
 *   • holder  — [QueueEntry.semaphoreHeld] is true. Visible and scheduled as normal.
 *   • waiter  — under an enabled semaphore, not held, not asleep, not completed.
 *               Hidden like a sleeping task: no list row, no scheduling, no share
 *               of the sibling average (the sleep box puts both together).
 *
 * Like `sem_wait` / `sem_post`:
 *   • A holder keeps its slot until its state changes — it is slept, marked done,
 *     deleted or moved to another group. Pause, a finished timer, a scheduler
 *     class change… do not release anything.
 *   • A release hands the slot to the OLDEST waiter (FIFO by arrival).
 *   • A child ARRIVES — and joins the back of the queue — when it is created in
 *     the group, moved into it, woken from sleep or un-done. A woken child does
 *     not get its old slot back.
 *   • Lowering the limit never evicts: holders keep their slots until they leave.
 *     Raising it admits waiters immediately.
 *   • No priority, no class, no override: realtime and deadline children queue
 *     exactly like everyone else, as a kernel semaphore does.
 *
 * Why the holder is STORED ([QueueEntry.semaphoreHeld]) instead of derived as "the
 * first N by priority": a derived set would let a newly arrived child with a
 * better deadline bump a running one, which breaks "a holder persists until its
 * state changes".
 *
 * [QueueEntry.semaphoreQueuedAt] is the arrival stamp (a strictly increasing number per
 * group, seeded from the wall clock). 0 means "never stamped": a child that was
 * already in the group when the semaphore was switched on; those rank by
 * creation time, so the oldest N become the first holders.
 *
 * Only REAL children are governed. Symlinks and hardlink placements hosted in the
 * group are not tasks of this group and never take a slot.
 */
internal object SemaphoreRules {

    private fun rank(t: QueueEntry): Long = if (t.semaphoreQueuedAt > 0L) t.semaphoreQueuedAt else t.createdAt

    /** Oldest arrival first; ties broken by creation time then id so the order is deterministic. */
    val queueOrder = Comparator<QueueEntry> { a, b ->
        val r = rank(a).compareTo(rank(b))
        if (r != 0) r else {
            val c = a.createdAt.compareTo(b.createdAt)
            if (c != 0) c else a.id.compareTo(b.id)
        }
    }

    /** True when [task] is waiting for a slot of [parent]'s semaphore. */
    fun isWaiting(task: QueueEntry, parent: QueueEntry?): Boolean =
        parent != null && parent.semaphoreEnabled &&
            !task.isCompleted && !task.isAsleep && !task.semaphoreHeld

    /** Children that count towards [groupId]'s semaphore: real, not completed, not asleep. */
    fun queueMembers(all: List<QueueEntry>, groupId: String, excludeId: String? = null): List<QueueEntry> =
        all.filter { it.parentId == groupId && it.id != excludeId && !it.isCompleted && !it.isAsleep }
}
