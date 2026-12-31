package com.eevdf.capabilities.taskscheduling

/**
 * SCHED_DEADLINE budget. Ported from the reference `Task` DL getters; the only
 * change is that "now" is an explicit parameter instead of a hidden
 * `System.currentTimeMillis()` read (which made the budget non-deterministic).
 */
data class DlBudget(
    val runtimeSeconds: Long = 0L,
    val deadlineSeconds: Long = 0L,
    val periodSeconds: Long = 0L,
    val periodStartEpochSeconds: Long = 0L,
    val runtimeUsedSeconds: Long = 0L,
) {
    val isConfigured: Boolean get() = runtimeSeconds > 0L && deadlineSeconds > 0L

    /** period defaults to deadline when unset, matching Linux sched_period default. */
    val effectivePeriodSeconds: Long get() = if (periodSeconds > 0L) periodSeconds else deadlineSeconds

    /** The rule is [DeadlineRule]'s. */
    fun isBudgetActiveAt(nowEpochSeconds: Long): Boolean = isConfigured &&
        DeadlineRule.left(Usage(periodStartEpochSeconds * 1_000L, runtimeUsedSeconds), effectivePeriodSeconds, runtimeSeconds, nowEpochSeconds * 1_000L) > 0L
}
