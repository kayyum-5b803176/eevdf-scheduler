package com.eevdf.capabilities.taskscheduling

import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Socket

/** What others may ask about sleeping tasks (7.98.4), and the only file of the `sleep/` folder that they may use. */
object SleepPlug {
    /** Who is away: asleep, or waiting for a slot. What is hidden with a group is the hardlink box's answer (`link.shown.read`). */
    val SLEEP = Socket<SleepQuestion, SleepAnswer>(Address("task-scheduling", "sleep", "sleep.read"), ifBroken = SleepAnswer(false, emptySet()))

    /** Who must wake now, and who still sleeps. */
    val WAKE = Socket<WakeQuestion, WakeAnswer>(Address("task-scheduling", "sleep", "wake.read"), ifBroken = WakeAnswer(false, emptyList(), emptyList()))
}

/** [tasks]: all that are not finished, the sleeping and the waiting ones too. */
class SleepQuestion(val tasks: List<QueueEntry>) {
    override fun toString() = "${tasks.size} tasks"
}

/** [away]: asleep or waiting for a slot, itself. Not [known]: the box did not answer, so nothing may be stored that follows from it. */
class SleepAnswer(val known: Boolean, val away: Set<String>) {
    override fun toString() = if (known) "${away.size} away" else "unknown"
}

/** [held]: the tasks that stay hidden when they wake, because their groups sleep. They wake after their group. */
class WakeQuestion(val tasks: List<QueueEntry>, val held: Set<String>, val nowMs: Long) {
    override fun toString() = "${tasks.size} tasks"
}

/** [due]: must wake now, groups before what is in them. [sleepers]: every task that sleeps by itself and not in a sleeping group, soonest first. */
class WakeAnswer(val known: Boolean, val due: List<String>, val sleepers: List<String>) {
    override fun toString() = if (known) "${due.size} wake, ${sleepers.size} sleep" else "unknown"
}
