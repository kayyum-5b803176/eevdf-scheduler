package com.eevdf.capabilities.taskscheduling

import com.eevdf.capabilities.logicgate.GateInput
import com.eevdf.kernel.network.CoreRouter

/** The switch of the `sleep/` folder (7.98.4): the only way in. */
internal fun startSleep(net: CoreRouter) {
    net.answer(SleepPlug.GIVE, "sleep-switch.kt") { q -> GateInput(true, SleepRules.away(q.rows.filterIsInstance<QueueEntry>(), emptySet())) }
    net.answer(SleepPlug.WAKE, "sleep-switch.kt", ::answerWake)
}

internal fun answerWake(q: WakeQuestion): WakeAnswer =
    if (q.tasks.none { it.isAsleep }) WakeAnswer(true, emptyList(), emptyList())
    else WakeAnswer(true, SleepRules.dueForWake(q.tasks, q.held, q.nowMs).map { it.id }, SleepRules.sleepRoots(q.tasks).map { it.id })
