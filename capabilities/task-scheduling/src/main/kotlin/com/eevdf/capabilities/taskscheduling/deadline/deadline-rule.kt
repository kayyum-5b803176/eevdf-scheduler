package com.eevdf.capabilities.taskscheduling

/**
 * The deadline budget: a task may run [budgetSeconds] in each period, first in line; then it waits for the next period with everybody
 * else. Periods follow each other from a start that the person can set. The only place of this rule (7.95.1), and nobody outside this folder can
 * use it (7.98.2): they ask [DeadlinePlug]. Pure: "now" is always given.
 *
 * A start of 0 means that no period was opened yet: the budget is full.
 */
internal object DeadlineRule {

    /** How long a period is: as long as the deadline when it was not set, as in Linux. */
    fun period(periodSeconds: Long, deadlineSeconds: Long): Long = if (periodSeconds > 0L) periodSeconds else deadlineSeconds

    /** True when the stored period is over (or none was opened), so the budget is full again whatever was used in it. */
    fun isNewPeriod(periodStart: Long, periodSeconds: Long, nowMs: Long): Boolean =
        periodStart == 0L || (nowMs - periodStart) / 1_000L >= periodSeconds

    /** What is left of the budget at [nowMs]; [usage] is the start of the stored period and what was used in it. */
    fun left(usage: Usage, periodSeconds: Long, budgetSeconds: Long, nowMs: Long): Long =
        if (isNewPeriod(usage.at, periodSeconds, nowMs)) budgetSeconds else (budgetSeconds - usage.seconds).coerceAtLeast(0L)

    /** Seconds until the stored period is over; 0 when it is, or when there is none. */
    fun untilNewPeriod(periodStart: Long, periodSeconds: Long, nowMs: Long): Long =
        if (periodStart == 0L) 0L else (periodSeconds - (nowMs - periodStart) / 1_000L).coerceAtLeast(0L)

    /**
     * The usage in the period of the last of [runs] (oldest first). A run belongs to the period it ended in. [Usage.at] is the start of
     * that period, or [periodStart] itself when nothing ran since.
     */
    fun after(runs: List<RunEnd>, periodStart: Long, periodSeconds: Long, budgetSeconds: Long): Usage {
        val last = runs.lastOrNull { it.endAt >= periodStart } ?: return Usage(periodStart, 0L)
        val period = periodSeconds.coerceAtLeast(1L) * 1_000L
        val start = rolled(periodStart, period, last.endAt)
        return Usage(start, runs.sumOf { if (it.endAt >= start) it.seconds else 0L }.coerceAtMost(budgetSeconds))
    }

    /**
     * Start of the period that [nowMs] falls in. Periods follow each other from [periodStart], also when the task does not run and the
     * stored start is an old one. No period opened yet: one opens now.
     */
    fun periodAt(periodStart: Long, periodSeconds: Long, nowMs: Long): Long = when {
        periodStart <= 0L || periodSeconds <= 0L -> nowMs
        nowMs < periodStart -> periodStart
        else -> rolled(periodStart, periodSeconds * 1_000L, nowMs)
    }

    /** The moment the task should be done in the period that [nowMs] falls in. */
    fun deadlineAt(periodStart: Long, periodSeconds: Long, deadlineSeconds: Long, nowMs: Long): Long =
        periodAt(periodStart, periodSeconds, nowMs) + deadlineSeconds * 1_000L

    /** The first start of a period after [nowMs]; null when none was opened yet. */
    fun nextPeriod(periodStart: Long, periodSeconds: Long, nowMs: Long): Long? =
        if (periodStart <= 0L || periodSeconds <= 0L) null else periodAt(periodStart, periodSeconds, nowMs) + periodSeconds * 1_000L

    private fun rolled(start: Long, periodMs: Long, at: Long) = start + (at - start) / periodMs * periodMs
}
