package com.eevdf.capabilities.taskscheduling

/**
 * Pure rules for task sleep / wake — no Android, no clock, no database.
 *
 * A task is EFFECTIVELY asleep when its own [QueueEntry.sleepUntilEpoch] is set OR any
 * ancestor group's is. A group's sleep hides its whole subtree without ever
 * writing to the children, so each child keeps its own sleep state separate
 * from the group's (a child's own timer is never shortened or extended by the
 * group sleeping).
 *
 * "Asleep" is the DATABASE state (`sleepUntilEpoch > 0`), not a comparison with
 * the clock: the wake pass ([dueForWake] → TaskRepository.wakeExpired) is what
 * flips it back, and doing that as an explicit step is what lets the task be
 * re-placed in its queue exactly once at the moment it comes back.
 */
object SleepRules {

    /** Ids of every task that is effectively asleep (own sleep or an asleep ancestor). */
    fun asleepIds(all: List<QueueEntry>): Set<String> {
        if (all.none { it.isAsleep }) return emptySet()
        val byId = all.associateBy { it.id }
        val memo = HashMap<String, Boolean>(all.size)
        fun asleep(task: QueueEntry, visiting: MutableSet<String>): Boolean {
            memo[task.id]?.let { return it }
            if (!visiting.add(task.id)) return false          // defensive: parent cycle
            val result = task.isAsleep ||
                (task.parentId?.let { byId[it] }?.let { asleep(it, visiting) } ?: false)
            visiting.remove(task.id)
            memo[task.id] = result
            return result
        }
        return all.filter { asleep(it, mutableSetOf()) }.mapTo(HashSet()) { it.id }
    }

    /**
     * Ids of every task that is HIDDEN from lists and scheduling: effectively
     * asleep (see [asleepIds]) OR waiting for a group-semaphore slot (see
     * [SemaphoreRules]) — itself or through any hidden ancestor. A waiting task
     * behaves exactly like a sleeping one; only its way back differs.
     */
    fun hiddenIds(all: List<QueueEntry>): Set<String> {
        if (all.none { it.isAsleep || it.semaphoreEnabled }) return emptySet()
        val byId = all.associateBy { it.id }
        val memo = HashMap<String, Boolean>(all.size)
        fun hidden(task: QueueEntry, visiting: MutableSet<String>): Boolean {
            memo[task.id]?.let { return it }
            if (!visiting.add(task.id)) return false          // defensive: parent cycle
            val parent = task.parentId?.let { byId[it] }
            val result = task.isAsleep ||
                SemaphoreRules.isWaiting(task, parent) ||
                (parent?.let { hidden(it, visiting) } ?: false)
            visiting.remove(task.id)
            memo[task.id] = result
            return result
        }
        return all.filter { hidden(it, mutableSetOf()) }.mapTo(HashSet()) { it.id }
    }

    /**
     * [all] without anything hidden — asleep OR waiting for a semaphore slot
     * ([hiddenIds]). What every list/scheduler consumer sees.
     */
    fun <T : QueueEntry> awake(all: List<T>): List<T> {
        val hidden = hiddenIds(all)
        return if (hidden.isEmpty()) all else all.filter { it.id !in hidden }
    }

    /**
     * Tasks whose own sleep has run out and that can wake NOW: their wake time is
     * ≤ [nowMs] AND no ancestor is still asleep. A task whose own timer expired
     * while its group still sleeps stays pending and is picked up on the pass
     * after the group wakes (callers loop until this is empty).
     *
     * Ordered shallowest first, then earliest wake time, so a parent is always
     * placed before its children.
     */
    fun <T : QueueEntry> dueForWake(all: List<T>, nowMs: Long): List<T> {
        val sleeping = all.filter { it.isAsleep && it.sleepUntilEpoch <= nowMs }
        if (sleeping.isEmpty()) return emptyList()
        val byId = all.associateBy { it.id }
        fun ancestorAsleep(task: QueueEntry): Boolean {
            var p: QueueEntry? = task.parentId?.let { byId[it] }
            var guard = 0
            while (p != null && guard++ < 10_000) {
                if (p.isAsleep) return true
                p = p.parentId?.let { byId[it] }
            }
            return false
        }
        fun depth(task: QueueEntry): Int {
            var d = 0
            var p: QueueEntry? = task.parentId?.let { byId[it] }
            while (p != null && d < 10_000) { d++; p = p.parentId?.let { byId[it] } }
            return d
        }
        return sleeping.filter { !ancestorAsleep(it) }
            .sortedWith(compareBy<T>({ depth(it) }, { it.sleepUntilEpoch }))
    }

    /**
     * Roots of the Sleep tab: every task whose OWN sleep is active and that has no
     * asleep ancestor (a child under a sleeping group is reached through its
     * group, not listed twice). Soonest wake first.
     */
    fun <T : QueueEntry> sleepRoots(all: List<T>): List<T> {
        val byId = all.associateBy { it.id }
        fun ancestorAsleep(task: QueueEntry): Boolean {
            var p: QueueEntry? = task.parentId?.let { byId[it] }
            var guard = 0
            while (p != null && guard++ < 10_000) {
                if (p.isAsleep) return true
                p = p.parentId?.let { byId[it] }
            }
            return false
        }
        return all.filter { it.isAsleep && !ancestorAsleep(it) }.sortedBy { it.sleepUntilEpoch }
    }
}
