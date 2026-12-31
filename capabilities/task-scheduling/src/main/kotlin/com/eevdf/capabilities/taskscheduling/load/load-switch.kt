package com.eevdf.capabilities.taskscheduling

import com.eevdf.kernel.network.CoreRouter

/** The switch of the `load/` folder (7.98.3): the only way in. */
internal fun startLoad(net: CoreRouter) {
    net.answer(LoadPlug.READ, "load-switch.kt", ::answerLoad)
    net.answer(LoadPlug.COUNT, "load-switch.kt", ::countLoad)
}

internal fun answerLoad(q: LoadQuestion): LoadAnswer {
    val effort = when {
        q.runningSince > 0L -> LoadRule.afterRun(q.before, q.runningSince, q.nowMs, q.effort).effort
        q.before != null    -> LoadRule.rested(q.before, q.nowMs).effort
        else                -> Effort.NONE
    }
    return LoadAnswer(true, effort, LoadRule.shown(effort))
}

internal fun countLoad(q: LoadRuns): LoadUse = LoadUse(true, LoadRule.after(q.runs, q.before, q.effort))
