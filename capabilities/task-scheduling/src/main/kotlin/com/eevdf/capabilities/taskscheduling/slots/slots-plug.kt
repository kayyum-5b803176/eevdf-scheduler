package com.eevdf.capabilities.taskscheduling

import com.eevdf.capabilities.logicgate.GatePlug
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Socket

/** What others may ask about the waiting slots of a group (7.98.5), and the only file of the `slots/` folder that they may use. */
object SlotsPlug {
    /** Its reason why tasks are hidden: they wait for a slot. */
    val GIVE = GatePlug.input(Address("task-scheduling", "slots", "slot.give"))

    /** Who waits for a slot. */
    val READ = Socket<SlotQuestion, SlotAnswer>(Address("task-scheduling", "slots", "slot.read"), ifBroken = SlotAnswer(false, emptyMap(), emptyMap(), emptyList()))

    /** Does a task that arrives in a group get a slot at once? */
    val CHECK = Socket<SlotArrival, SlotPlace>(Address("task-scheduling", "slots", "slot.check"), ifBroken = SlotPlace(false, held = false, queuedAt = 0L, waits = false))

    /** Chooses who gets the free slots, and who loses one. */
    val SELECT = Socket<SlotRound, SlotChanges>(Address("task-scheduling", "slots", "slot.select"), ifBroken = SlotChanges(false, emptyList()))
}

/** How many slots a group can have. */
object SlotLimit {
    const val MIN = 1
    const val MAX = 64
    const val DEFAULT = 4

    fun clamp(n: Int): Int = n.coerceIn(MIN, MAX)
}

/** [tasks]: all that are not finished, the sleeping and the waiting ones too. */
class SlotQuestion(val tasks: List<QueueEntry>) {
    override fun toString() = "${tasks.size} tasks"
}

/**
 * [place]: each task that waits, and its place in the queue of its group, from 1. [waiting]: how many wait in each group. [roots]: the ones that wait
 * and are in no hidden group, oldest first. Not [known]: the box did not answer.
 */
class SlotAnswer(val known: Boolean, val place: Map<String, Int>, val waiting: Map<String, Int>, val roots: List<String>) {
    override fun toString() = if (known) "${place.size} wait" else "unknown"
}

/** [taskId] comes into [parentId]: new, moved, woken up or not finished any more. [tasks] may hold it already; it does not count. */
class SlotArrival(val taskId: String, val parentId: String?, val tasks: List<QueueEntry>, val nowMs: Long) {
    override fun toString() = "$taskId into $parentId"
}

/** What to save for the task that arrived. [waits]: it is hidden until it gets a slot. */
class SlotPlace(val known: Boolean, val held: Boolean, val queuedAt: Long, val waits: Boolean) {
    override fun toString() = if (!known) "unknown" else if (waits) "waits" else if (held) "has a slot" else "needs none"
}

/** [only]: look at these groups; null: at all. */
class SlotRound(val tasks: List<QueueEntry>, val only: Set<String>?) {
    override fun toString() = "${tasks.size} tasks, ${only?.size ?: "all"} groups"
}

class SlotChanges(val known: Boolean, val changes: List<SlotChange>) {
    override fun toString() = if (known) "${changes.size} changes" else "unknown"
}

/** What to save for one task. [fromQueue]: it really waited, so it gets a new place in the order, like one that just arrived. */
data class SlotChange(val id: String, val held: Boolean, val queuedAt: Long, val fromQueue: Boolean)
