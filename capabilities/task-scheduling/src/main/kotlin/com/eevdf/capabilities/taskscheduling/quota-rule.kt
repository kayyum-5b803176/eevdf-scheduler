package com.eevdf.capabilities.taskscheduling

/** A finished run: when it ended, epoch ms, and how long it was. */
data class RunEnd(val endAt: Long, val seconds: Long)

/** [seconds] used, as it was at [at] (epoch ms). [at] is 0 when nothing ran. */
data class Usage(val at: Long, val seconds: Long)

/**
 * The quota: a task may use [quotaSeconds] per [periodSeconds], and what it used comes back evenly over the period. The only place of this
 * rule (7.95.1); the screen, the lists and the account all ask here. Pure: "now" is always given.
 */
object QuotaRule {

    /** What is still used at [nowMs] of a [usage] stored earlier. */
    fun used(usage: Usage, quotaSeconds: Long, periodSeconds: Long, nowMs: Long): Long {
        if (quotaSeconds <= 0L || usage.at == 0L) return usage.seconds.coerceAtLeast(0L)
        val back = (nowMs - usage.at) / 1_000L * quotaSeconds / periodSeconds.coerceAtLeast(1L)
        return (usage.seconds - back).coerceAtLeast(0L)
    }

    /**
     * The usage after the last of [runs] (oldest first), from the ground up. Nothing is added to an old number, so nothing can be counted
     * twice or forgotten, and every device gets the same.
     */
    fun after(runs: List<RunEnd>, quotaSeconds: Long, periodSeconds: Long): Usage =
        runs.fold(Usage(0L, 0L)) { before, run -> Usage(run.endAt, used(before, quotaSeconds, periodSeconds, run.endAt) + run.seconds) }

    fun isOver(used: Long, quotaSeconds: Long): Boolean = quotaSeconds > 0L && used >= quotaSeconds

    /** From 80 % on, until it is over. */
    fun isNearly(used: Long, quotaSeconds: Long): Boolean = quotaSeconds > 0L && used >= (quotaSeconds * 0.8).toLong() && used < quotaSeconds

    /** -1 without a quota. */
    fun left(used: Long, quotaSeconds: Long): Long = if (quotaSeconds <= 0L) -1L else (quotaSeconds - used).coerceAtLeast(0L)

    fun beyond(used: Long, quotaSeconds: Long): Long = if (quotaSeconds <= 0L) 0L else (used - quotaSeconds).coerceAtLeast(0L)
}
