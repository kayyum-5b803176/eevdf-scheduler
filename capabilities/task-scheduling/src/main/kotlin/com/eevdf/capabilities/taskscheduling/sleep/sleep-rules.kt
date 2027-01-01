package com.eevdf.capabilities.taskscheduling

/**
 * Pure rules for task sleep / wake — no Android, no clock, no database. Nobody outside this folder can use them (7.98.4): they ask [SleepPlug].
 *
 * A group's sleep hides what is in it without ever writing to the children, so each child keeps its own sleep state separate from the group's (a
 * child's own timer is never shortened or extended by the group sleeping). Who is hidden with a group is not worked out here: a task can be
 * in several groups, so the hardlink box answers it (7.98.22).
 *
 * "Asleep" is the DATABASE state (`sleepUntilEpoch > 0`), not a comparison with
 * the clock: the wake pass ([dueForWake] → TaskRepository.wakeExpired) is what
 * flips it back, and doing that as an explicit step is what lets the task be
 * re-placed in its queue exactly once at the moment it comes back.
 */
internal object SleepRules {

    /** Who is hidden at all its places for a reason of its own: asleep, or [waiting] for a slot (from the slots box). A waiting task behaves exactly like a sleeping one; only its way back differs. */
    fun away(all: List<QueueEntry>, waiting: Set<String>): Set<String> =
        all.filter { it.isAsleep || it.id in waiting }.mapTo(HashSet()) { it.id }

    /**
     * Tasks whose own sleep has run out and that can wake NOW: their wake time is
     * ≤ [nowMs] AND it is not [held] by sleeping groups. A task whose own timer expired
     * while its group still sleeps stays pending and is picked up on the pass
     * after the group wakes (callers loop until this is empty).
     *
     * Ordered shallowest first, then earliest wake time, so a parent is always
     * placed before its children.
     */
    fun <T : QueueEntry> dueForWake(all: List<T>, held: Set<String>, nowMs: Long): List<T> {
        val sleeping = all.filter { it.isAsleep && it.sleepUntilEpoch <= nowMs }
        if (sleeping.isEmpty()) return emptyList()
        val byId = all.associateBy { it.id }
        fun depth(task: QueueEntry): Int {
            var d = 0
            var p: QueueEntry? = task.parentId?.let { byId[it] }
            while (p != null && d < 10_000) { d++; p = p.parentId?.let { byId[it] } }
            return d
        }
        return sleeping.filter { it.id !in held }
            .sortedWith(compareBy<T>({ depth(it) }, { it.sleepUntilEpoch }))
    }

    /**
     * Roots of the Sleep tab: every task whose OWN sleep is active and that has no
     * asleep ancestor (a child under a sleeping group is reached through its
     * group, not listed twice). Soonest wake first.
     */
    fun <T : QueueEntry> sleepRoots(all: List<T>): List<T> {
        val byId = all.associateBy { it.id }
        return all.filter { it.isAsleep && !ancestorAsleep(it, byId) }.sortedBy { it.sleepUntilEpoch }
    }

    private fun ancestorAsleep(task: QueueEntry, byId: Map<String, QueueEntry>): Boolean {
        var p: QueueEntry? = task.parentId?.let { byId[it] }
        var guard = 0
        while (p != null && guard++ < 10_000) {
            if (p.isAsleep) return true
            p = p.parentId?.let { byId[it] }
        }
        return false
    }
}
