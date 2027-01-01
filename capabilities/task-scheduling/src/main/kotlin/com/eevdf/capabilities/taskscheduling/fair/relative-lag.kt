package com.eevdf.capabilities.taskscheduling

/** The numbers that show a person which group is behind. */
internal object RelativeLag {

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

        val avg = EevdfScheduler.averageVruntime(pool)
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
}
