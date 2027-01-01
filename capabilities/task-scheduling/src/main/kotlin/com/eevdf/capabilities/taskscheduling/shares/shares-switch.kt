package com.eevdf.capabilities.taskscheduling

import com.eevdf.kernel.network.CoreRouter

/** The switch of the `shares/` folder (7.98.7): the only way in. */
internal fun startShares(net: CoreRouter) {
    net.answer(SharesPlug.SHARE, "shares-switch.kt") { q -> ShareAnswer(true, CpuShares.computeShares(q.tasks, q.grouped)) }
    net.answer(SharesPlug.WEIGHT, "shares-switch.kt") { q ->
        WeightAnswer(
            known = true,
            weight = PinnedWeights.pinnedWeight(q.share, q.parentId, q.taskId, q.tasks, q.fallback),
            pinnedByOthers = PinnedWeights.otherPinnedTotal(q.tasks, q.taskId, q.parentId),
        )
    }
    net.answer(SharesPlug.WEIGHTS, "shares-switch.kt") { q -> WeightsAnswer(true, PinnedWeights.syncPinnedWeights(q.tasks).associate { it.id to it.weight }) }
    net.answer(SharesPlug.FAIRNESS, "shares-switch.kt") { q -> FairnessAnswer(true, if (q.grouped) Fairness.grouped(q.tasks) else Fairness.fairness(q.tasks)) }
}
