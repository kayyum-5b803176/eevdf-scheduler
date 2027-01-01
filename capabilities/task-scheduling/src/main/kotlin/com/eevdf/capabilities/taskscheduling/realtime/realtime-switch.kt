package com.eevdf.capabilities.taskscheduling

import com.eevdf.kernel.network.CoreRouter

/** The switch of the `realtime/` folder (7.98.6): the only way in. */
internal fun startRealtime(net: CoreRouter) = net.answer(RealtimePlug.READ, "realtime-switch.kt", ::answerRealtime)

internal fun answerRealtime(q: RealtimeQuestion): RealtimeAnswer {
    val window = RtConfig(activeDaysMask = q.days, activationSecond = q.opensAtSecond.toInt(), sliceTimeoutSeconds = q.lengthSeconds)
    if (!window.isConfigured) return RealtimeAnswer(RealtimeState.NONE)
    val task = RtTask(q.task, null, isGroup = false, isCompleted = false, rt = window)
    val now = WallClock.at(q.nowMs)
    if (RtPolicy.isWindowActive(task, now.day, now.second, now.dayBefore)) {
        return RealtimeAnswer(RealtimeState.OPEN, closesInMs = window.secondsUntilClose(now.second) * 1_000L, opensInMs = 0L)
    }
    val seconds = RtPolicy.secondsUntilNextActivation(task, now.day, now.second, now.dayBefore)
    return RealtimeAnswer(RealtimeState.CLOSED, opensInMs = if (seconds == Long.MAX_VALUE) Long.MAX_VALUE else seconds * 1_000L)
}
