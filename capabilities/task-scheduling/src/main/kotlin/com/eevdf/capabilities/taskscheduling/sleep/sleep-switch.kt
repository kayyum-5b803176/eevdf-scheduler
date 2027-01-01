package com.eevdf.capabilities.taskscheduling

import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Node

/** The switch of the `sleep/` folder (7.98.4): the only way in. */
internal fun startSleep(net: CoreRouter) {
    val slots = net.port(Node("task-scheduling", "sleep", "sleep-switch.kt")).connect(SlotsPlug.READ)
    net.answer(SleepPlug.SLEEP, "sleep-switch.kt") { q ->
        val waiting = if (q.tasks.none { it.semaphoreEnabled }) NOBODY_WAITS else slots.ask(SlotQuestion(q.tasks))
        if (waiting.known) SleepAnswer(true, SleepRules.away(q.tasks, waiting.place.keys)) else SleepAnswer(false, emptySet())
    }
    net.answer(SleepPlug.WAKE, "sleep-switch.kt", ::answerWake)
}

private val NOBODY_WAITS = SlotAnswer(true, emptyMap(), emptyMap(), emptyList())

internal fun answerWake(q: WakeQuestion): WakeAnswer =
    if (q.tasks.none { it.isAsleep }) WakeAnswer(true, emptyList(), emptyList())
    else WakeAnswer(true, SleepRules.dueForWake(q.tasks, q.held, q.nowMs).map { it.id }, SleepRules.sleepRoots(q.tasks).map { it.id })
