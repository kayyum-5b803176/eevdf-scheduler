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
 */
object EevdfScheduler {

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
     * Linux `place_entity(ENQUEUE_INITIAL)` equivalent: place a brand-new task
     * at its siblings' average vruntime so it starts fair (lag = 0) instead of
     * starving the queue. Sibling scoping (same parentId) mirrors cgroup
     * run-queues. Returns the vruntime the new task should adopt.
     *
     * Pure: returns the value instead of mutating the task (reference mutated
     * `task.vruntime` directly).
     */
    fun initialVruntime(newTask: SchedTask, existing: List<SchedTask>): Double {
        val siblings = existing.filter { !it.isCompleted && it.parentId == newTask.parentId }
        return if (siblings.isEmpty()) 0.0 else averageVruntime(siblings)
    }

    // ── Sleep / wake placement (Linux place_entity for a woken task) ─────────

    /**
     * The lag a task carries into sleep — what Linux stores as `se->vlag` when
     * an entity is dequeued: `(avgVruntime − vruntime) · weight`, measured
     * against the task's awake siblings (the task itself is part of that pool
     * while it is still awake).
     *
     * Clamped to ±one time slice (`|lag| ≤ timeSliceSeconds`), the same idea as
     * Linux clamping vlag to a slice-sized limit: without it a task that
     * slept for months would wake up carrying an arbitrarily old credit or
     * debt and distort the queue.
     *
     * [awakeSiblings] must be the task's same-parent, non-completed, non-sleeping
     * siblings and may or may not include the task itself (it is added if
     * missing). Pure: returns the value, never mutates.
     */
    fun sleepLag(task: SchedTask, awakeSiblings: List<SchedTask>): Double {
        if (task.weight <= 0.0) return 0.0
        val pool = if (awakeSiblings.any { it.id == task.id }) awakeSiblings else awakeSiblings + task
        val lag = (averageVruntime(pool) - task.vruntime) * task.weight
        val limit = task.timeSliceSeconds.toDouble().coerceAtLeast(0.0)
        return lag.coerceIn(-limit, limit)
    }

    // ── Relative lag rank (display) ──────────────────────────────────────────

    /**
     * "Relative lag" (RL) numbers for the GROUPS of one sibling level: a
     * ranking, not a lag value. Meant for a person deciding by eye which group
     * needs attention, so the numbers are small integers, centred on 0, and
     * every group gets its own.
     *
     * The groups are ordered by how far behind their siblings they are — the
     * scheduler's own lag, `(avgVruntime − vruntime) · weight`, measured
     * against the whole fair-class pool (leaf tasks and groups together, as
     * `OrderRule` compares them) — and the most-behind group gets
     * the highest positive number. With `n` groups the range adapts to `n`:
     *
     * ```
     *   n = 5  →  +2  +1   0  −1  −2
     *   n = 4  →  +2  +1      −1  −2      (even: no 0, so the halves stay symmetric)
     *   n = 2  →  +1          −1
     *   n = 17 →  +8 … 0 … −8
     * ```
     *
     * Numbers are always distinct. Groups with equal lag are separated by the
     * scheduler's own preference — the earlier virtual deadline (what it would
     * pick first, so the one more worth attention) gets the higher number —
     * then by id, so the result is deterministic and does not flicker between
     * rebuilds or depend on input order.
     *
     * Because it is relative, the sign says "more or less behind than its
     * siblings", not "owed or in debt": the least-behind group of a pool that
     * is entirely ahead still reads negative, and vice versa.
     *
     * [siblingPool] must be the entities that actually compete at ONE level —
     * the same `parentId`, awake — computed fresh by the caller; never use the
     * stored [SchedTask.lag], which is recalculated against a flat pool of every
     * active task and is not sibling-relative. Completed and non-fair entries
     * are ignored. The running entity is deliberately NOT excluded: this is a
     * status readout, and the ranking should not reshuffle while something runs.
     *
     * Returns an empty map unless the level has at least 2 groups (a lone
     * group has nothing to be ranked against). Leaf tasks never get a number.
     * A non-positive weight counts as zero lag. Pure: never mutates its inputs.
     */
    fun relativeLagRanks(siblingPool: List<SchedTask>): Map<String, Int> {
        val pool = siblingPool.filter { !it.isCompleted && it.isFair }
        val groups = pool.filter { it.isGroup }
        val n = groups.size
        if (n < 2) return emptyMap()

        val avg = averageVruntime(pool)
        fun lagOf(t: SchedTask): Double {
            if (t.weight <= 0.0) return 0.0
            val lag = (avg - t.vruntime) * t.weight
            return if (lag.isNaN()) 0.0 else lag
        }
        fun deadlineOf(t: SchedTask): Double =
            if (t.weight > 0.0) t.vruntime + t.timeSliceSeconds.toDouble() / t.weight else t.vruntime

        // Most behind first; ties → earlier virtual deadline first, then id.
        val ordered = groups.sortedWith(
            compareByDescending<SchedTask> { lagOf(it) }
                .thenBy { deadlineOf(it) }
                .thenBy { it.id },
        )
        val half = n / 2
        val centre = (n - 1) / 2
        return ordered.withIndex().associate { (i, t) ->
            val number = when {
                n % 2 == 1 -> centre - i        // odd:  +centre … 0 … −centre
                i < half   -> half - i          // even: +half … +1
                else       -> half - i - 1      //       −1 … −half
            }
            t.id to number
        }
    }

    /**
     * Linux `place_entity()` for a task that is waking up: restore the lag it
     * slept with, so a task that was owed time stays slightly favoured and a
     * task that was in debt still has to wait — sleeping can neither erase
     * debt nor throw away credit.
     *
     * Linux re-inserts the entity and compensates for the average shifting
     * when the entity's own weight joins the pool:
     *
     * ```
     *   v = avg − (lag / w) · (W + w) / W
     * ```
     *
     * With `W` = total weight of [awakeSiblings] (the waking task NOT in it)
     * and `w` = the task's weight, this is exactly the vruntime that makes the
     * task's lag equal [savedLag] again once it is back in the pool, so
     * [recalculate] reproduces the saved lag instead of approximating it.
     *
     * No awake siblings → nothing to be fair against: same answer as a brand-new
     * task alone in its level ([initialVruntime] → 0.0).
     */
    fun wakeVruntime(task: SchedTask, savedLag: Double, awakeSiblings: List<SchedTask>): Double {
        val others = awakeSiblings.filter { it.id != task.id && !it.isCompleted }
        if (others.isEmpty()) return 0.0
        val avg = averageVruntime(others)
        val w = task.weight
        val totalOthers = totalWeight(others)
        if (w <= 0.0 || totalOthers <= 0.0) return avg
        return avg - (savedLag / w) * ((totalOthers + w) / totalOthers)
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
