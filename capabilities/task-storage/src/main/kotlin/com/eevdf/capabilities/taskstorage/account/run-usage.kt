package com.eevdf.capabilities.taskstorage

/**
 * The arithmetic of a used quota and a used deadline budget (7.95.0). Pure: the same runs give the same numbers on every device, however
 * often it is worked out. Nothing here is added to an old number, so nothing can be counted twice or forgotten.
 */
internal object RunUsage {

    /** A finished run: when it ended, epoch ms, and how long it was. */
    data class Ended(val endAt: Long, val seconds: Long)

    /** [seconds] used, as it was at [at] (epoch ms). [at] is 0 when nothing ran. */
    data class Used(val at: Long, val seconds: Long)

    /**
     * The quota used after the last of [runs] (oldest first): each run adds its time, and in between the budget comes back at
     * [quotaSeconds] per [periodSeconds]. What is left of it later is `Task.currentQuotaUsed`, which goes on with the same rate.
     */
    fun quota(runs: List<Ended>, quotaSeconds: Long, periodSeconds: Long): Used {
        var at = 0L
        var used = 0L
        for (run in runs) {
            if (at != 0L) used = (used - (run.endAt - at) / 1000 * quotaSeconds / periodSeconds.coerceAtLeast(1)).coerceAtLeast(0)
            used += run.seconds
            at = run.endAt
        }
        return Used(at, used)
    }

    /**
     * The deadline budget used in the period of the last run. Periods follow each other from [periodStart] on; a run belongs to the one it
     * ended in. [Used.at] is the start of that period, or [periodStart] itself when nothing ran since.
     */
    fun deadline(runs: List<Ended>, periodStart: Long, periodSeconds: Long, budgetSeconds: Long): Used {
        val last = runs.lastOrNull { it.endAt >= periodStart } ?: return Used(periodStart, 0)
        val period = periodSeconds.coerceAtLeast(1) * 1000
        val start = periodStart + (last.endAt - periodStart) / period * period
        return Used(start, runs.sumOf { if (it.endAt >= start) it.seconds else 0L }.coerceAtMost(budgetSeconds))
    }
}
