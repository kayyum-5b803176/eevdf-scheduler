package com.eevdf.capabilities.taskscheduling

import com.eevdf.kernel.network.CoreRouter

/** The switch of the `quota/` folder (7.98.0): the only way in. */
internal fun startQuota(net: CoreRouter) {
    net.answer(QuotaPlug.READ, "quota-switch.kt", ::answerQuota)
    net.answer(QuotaPlug.COUNT, "quota-switch.kt") { q -> QuotaRule.after(q.runs, q.limitSeconds, q.periodSeconds).let { QuotaUse(true, it.at, it.seconds) } }
}

internal fun answerQuota(q: QuotaQuestion): QuotaAnswer {
    if (q.limitSeconds <= 0L) return QuotaAnswer(QuotaState.NONE)
    val stored = Usage(q.usedAt, q.usedSeconds)
    val used = QuotaRule.used(stored, q.limitSeconds, q.periodSeconds, q.nowMs)
    val over = QuotaRule.isOver(used, q.limitSeconds)
    val beyond = QuotaRule.beyond(used, q.limitSeconds)
    return QuotaAnswer(
        state = if (over) QuotaState.OVER else if (QuotaRule.isNearly(used, q.limitSeconds)) QuotaState.NEARLY else QuotaState.NORMAL,
        usedSeconds = used,
        leftSeconds = QuotaRule.left(used, q.limitSeconds),
        beyondSeconds = beyond,
        percent = ((if (over) beyond else used) * 100L / q.limitSeconds).toInt().coerceIn(0, 100),
        backInMs = QuotaRule.backInMs(stored, q.limitSeconds, q.periodSeconds, q.nowMs) ?: 0L,
    )
}
