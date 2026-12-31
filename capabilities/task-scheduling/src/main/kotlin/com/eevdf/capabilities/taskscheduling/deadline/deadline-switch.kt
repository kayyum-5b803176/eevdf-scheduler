package com.eevdf.capabilities.taskscheduling

import com.eevdf.kernel.network.CoreRouter

/** The switch of the `deadline/` folder (7.98.2): the only way in. */
internal fun startDeadline(net: CoreRouter) {
    net.answer(DeadlinePlug.READ, "deadline-switch.kt", ::answerDeadline)
    net.answer(DeadlinePlug.COUNT, "deadline-switch.kt", ::countDeadline)
}

internal fun answerDeadline(q: DeadlineQuestion): DeadlineAnswer {
    val period = DeadlineRule.period(q.periodSeconds, q.deadlineSeconds)
    val deadlineAt = DeadlineRule.deadlineAt(q.periodStart, period, q.deadlineSeconds, q.nowMs)
    if (q.budgetSeconds <= 0L || q.deadlineSeconds <= 0L) return DeadlineAnswer(DeadlineState.NONE, deadlineAt = deadlineAt)
    val left = DeadlineRule.left(Usage(q.periodStart, q.usedSeconds), period, q.budgetSeconds, q.nowMs)
    return DeadlineAnswer(
        state = if (left > 0L) DeadlineState.ACTIVE else DeadlineState.SPENT,
        leftSeconds = left,
        newPeriodInSeconds = DeadlineRule.untilNewPeriod(q.periodStart, period, q.nowMs),
        deadlineAt = deadlineAt,
        nextPeriodAt = DeadlineRule.nextPeriod(q.periodStart, period, q.nowMs) ?: 0L,
    )
}

internal fun countDeadline(q: DeadlineRuns): DeadlineUse {
    if (q.periodStart == 0L) return DeadlineUse(true, 0L, 0L)
    val used = DeadlineRule.after(q.runs, q.periodStart, DeadlineRule.period(q.periodSeconds, q.deadlineSeconds), q.budgetSeconds)
    return DeadlineUse(true, used.at, used.seconds)
}
