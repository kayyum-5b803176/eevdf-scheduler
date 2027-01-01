package com.eevdf.capabilities.taskscheduling

import com.eevdf.kernel.network.CoreRouter

/** The switch of the `fair/` folder (7.97.0): the only way in. */
internal fun startFair(net: CoreRouter) {
    FairEndpoints(net).serve()
    net.answer(FairPlug.LAG, "fair-switch.kt") { q ->
        LagAnswer(true, EevdfScheduler.recalculate(q.tasks).associate { it.id to LagLine(it.lag, it.eligibleTime, it.virtualDeadline) })
    }
    net.answer(FairPlug.PLACE, "fair-switch.kt") { q ->
        PlaceAnswer(true, if (q.lag == null) Placement.initialVruntime(q.task, q.siblings) else Placement.wakeVruntime(q.task, q.lag, q.siblings))
    }
    net.answer(FairPlug.LEAVE, "fair-switch.kt") { q -> LeaveAnswer(true, Placement.sleepLag(q.task, q.siblings)) }
    net.answer(FairPlug.RANK, "fair-switch.kt") { q -> RankAnswer(true, RelativeLag.relativeLagRanks(q.tasks)) }
}
