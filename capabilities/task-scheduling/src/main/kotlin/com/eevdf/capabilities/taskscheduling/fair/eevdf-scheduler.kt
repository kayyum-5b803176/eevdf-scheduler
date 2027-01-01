package com.eevdf.capabilities.taskscheduling

/**
 * EEVDF (Earliest Eligible Virtual Deadline First) core.
 *
 * This is a faithful re-implementation of the reference `EEVDFScheduler`, with
 * the following deliberate changes — every one of them addresses a concrete
 * issue found in the original, in line with the "don't inherit known issues"
 * directive:
 *
 *   FIXED 1 — No in-place mutation.
 *     The reference `recalculate(tasks)` wrote `task.lag`, `task.eligibleTime`,
 *     `task.virtualDeadline` directly onto the (Room-entity) inputs. Here the
 *     pass is a pure function: inputs are read-only, results come back as new
 *     `SchedTask` copies. Callers decide what to persist.
 *
 *   FIXED 2 — Dead code removed.
 *     The original computed `avgVr + task.vruntime - avgVr` (== task.vruntime)
 *     and then immediately reassigned it; it also called `averageVruntime(...)`
 *     in `selectNext`/`getScheduleOrder` purely for a discarded side effect.
 *     Both are gone.
 *
 *   FIXED 3 — Single average computation per pass (performance).
 *     The reference recomputed the weighted average vruntime O(n) multiple
 *     times within one logical operation. Because performance is the top
 *     priority here, the average is computed exactly once per pass and reused.
 *
 * Algorithm (unchanged semantics):
 *   lag_i           = (avgVruntime − vruntime_i) · weight_i
 *   eligible        ⇔ lag_i ≥ 0  (vruntime_i ≤ avgVruntime)
 *   virtualDeadline = eligibleTime + sliceSeconds / weight
 *   first in line   = eligible task with smallest virtualDeadline (see OrderRule),
 *                     else the most-behind task (smallest vruntime).
 *
 * Nobody outside this folder can use it (7.98.8): they ask [FairPlug]. Coming and going is in [Placement], the numbers for the eye in [RelativeLag].
 */
internal object EevdfScheduler {

    fun totalWeight(tasks: List<SchedTask>): Double =
        tasks.filter { !it.isCompleted }.sumOf { it.weight }

    /** Weighted mean vruntime across active tasks. Returns 0.0 when empty. */
    fun averageVruntime(tasks: List<SchedTask>): Double {
        return average(tasks.filter { !it.isCompleted }.map { it.vruntime to it.weight })
    }

    /** The mean of [entries] (vruntime, weight), the heavier the more it counts. 0 when there is nothing to weigh. */
    fun average(entries: List<Pair<Double, Double>>): Double {
        val weights = entries.sumOf { it.second }
        return if (weights == 0.0) 0.0 else entries.sumOf { it.first * it.second } / weights
    }

    /** When a slice asked for now would be done, in virtual time. */
    fun virtualDeadline(vruntime: Double, sliceSeconds: Long, weight: Double): Double = vruntime + sliceSeconds.toDouble() / weight

    /**
     * Pure recalculation pass. Returns copies with refreshed lag / eligibleTime
     * / virtualDeadline. Completed tasks are returned unchanged. The weighted
     * average is computed once and reused for every task (FIXED 3).
     */
    fun recalculate(tasks: List<SchedTask>): List<SchedTask> {
        val avgVr = averageVruntime(tasks)
        return tasks.map { task ->
            if (task.isCompleted) return@map task
            val lag = (avgVr - task.vruntime) * task.weight
            // Eligible (lag ≥ 0) tasks key off their own vruntime; ineligible
            // tasks become eligible exactly when their vruntime reaches it — which
            // is also their own vruntime. So eligibleTime == vruntime either way.
            val eligibleTime = task.vruntime
            val virtualDeadline = virtualDeadline(eligibleTime, task.timeSliceSeconds, task.weight)
            task.copy(lag = lag, eligibleTime = eligibleTime, virtualDeadline = virtualDeadline)
        }
    }

    /**
     * vruntime increment after running [secondsRan]: Δ = secondsRan / weight.
     * Returns the new vruntime; caller persists.
     */
    fun advanceVruntime(task: SchedTask, secondsRan: Long): Double =
        if (task.weight > 0) task.vruntime + secondsRan.toDouble() / task.weight else task.vruntime

    // ── Hierarchical (cgroup) scheduling ─────────────────────────────────────

    /**
     * After [secondsRan] of actual CPU time on [task], return updated copies of
     * [task] **and every ancestor group** present in [allTasks] with their
     * vruntimes charged proportionally.  The caller should persist all returned
     * copies in a single `saveAll`.
     *
     * This mirrors Linux `update_curr` propagating through group scheduling
     * entities: every ancestor's vruntime is charged so the root-level EEVDF
     * contest (e.g. task-a vs task-b as a group) stays fair independently of
     * individual child ticks.
     *
     * Example: `b1` runs 1 s (weight 4).
     *   - `b1.vruntime` += 1 / 4 = 0.25  (charged in b's children runqueue)
     *   - `b.vruntime`  += 1 / weight_b   (charged in root runqueue)
     * Task-a's vruntime is untouched; the root-level EEVDF will switch back
     * to `a` only once `b`'s own vruntime catches up — not on every child tick.
     */
    fun advanceVruntimeHierarchical(
        task: SchedTask,
        secondsRan: Long,
        allTasks: List<SchedTask>,
    ): List<SchedTask> {
        val updates = mutableListOf<SchedTask>()
        updates += task.copy(vruntime = advanceVruntime(task, secondsRan))
        var parentId = task.parentId
        while (parentId != null) {
            val parent = allTasks.firstOrNull { it.id == parentId } ?: break
            updates += parent.copy(vruntime = advanceVruntime(parent, secondsRan))
            parentId = parent.parentId
        }
        return updates
    }
}
