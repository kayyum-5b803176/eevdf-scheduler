package com.eevdf.capabilities.taskscheduling

import android.util.Log
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Port
import com.eevdf.kernel.network.Reply
import com.eevdf.kernel.network.Socket

/** What others may ask about fair time (EEVDF) at once (7.98.8). This is the only file of the `fair/` folder that they may use. */
object FairPlug {
    /** How far each task is behind or ahead, and its virtual deadline. For who stores them. */
    val LAG = Socket<LagQuestion, LagAnswer>(Address("task-scheduling", "fair", "lag.count"), ifBroken = LagAnswer(false, emptyMap()))

    /** Where a task starts that is new or wakes up. */
    val PLACE = Socket<PlaceQuestion, PlaceAnswer>(Address("task-scheduling", "fair", "place.read"), ifBroken = PlaceAnswer(false, 0.0))

    /** The lag that a task takes along when it goes to sleep. */
    val LEAVE = Socket<LeaveQuestion, LeaveAnswer>(Address("task-scheduling", "fair", "lag.read"), ifBroken = LeaveAnswer(false, 0.0))

    /** The small number that shows which group of a list needs attention most. */
    val RANK = Socket<RankQuestion, RankAnswer>(Address("task-scheduling", "fair", "rank.read"), ifBroken = RankAnswer(false, emptyMap()))
}

class LagQuestion(val tasks: List<SchedTask>) {
    override fun toString() = "${tasks.size} tasks"
}

class LagLine(val lag: Double, val eligibleTime: Double, val virtualDeadline: Double)

/** Not [known]: the box did not answer, so nothing may be stored. */
class LagAnswer(val known: Boolean, val line: Map<String, LagLine>) {
    override fun toString() = if (known) "${line.size} lines" else "unknown"
}

/** [task] comes into the list of [siblings], which are awake. [lag]: what it took along when it left; null for a new task. */
class PlaceQuestion(val task: SchedTask, val siblings: List<SchedTask>, val lag: Double?) {
    override fun toString() = "${task.id} among ${siblings.size}" + if (lag == null) ", new" else ", lag ${"%.2f".format(lag)}"
}

class PlaceAnswer(val known: Boolean, val vruntime: Double) {
    override fun toString() = if (known) "VRT ${"%.3f".format(vruntime)}" else "unknown"
}

/** [siblings]: awake, with or without the [task] itself. */
class LeaveQuestion(val task: SchedTask, val siblings: List<SchedTask>) {
    override fun toString() = "${task.id} among ${siblings.size}"
}

class LeaveAnswer(val known: Boolean, val lag: Double) {
    override fun toString() = if (known) "lag ${"%.2f".format(lag)}" else "unknown"
}

/** [tasks]: one list, awake, with its hardlinks. */
class RankQuestion(val tasks: List<SchedTask>) {
    override fun toString() = "${tasks.size} tasks"
}

/** [rank]: by group, the most behind has the highest number. Empty when there are fewer than two groups. */
class RankAnswer(val known: Boolean, val rank: Map<String, Int>) {
    override fun toString() = if (known) "${rank.size} groups" else "unknown"
}

/** What others may ask of the folder as packets (7.97.0). One packet carries the whole job, never one number. */
object FairCalls {
    /** [VrtQuestion] → [VrtAnswer] */
    val VRT = Address("task-scheduling", "fair", "vrt.read")
    const val TIMEOUT_MS = 5_000L
}

/**
 * One move of a place's VRT that is not a run: a new task, a wake, a slot, a hardlink, another weight. [weight] counts from here on. The
 * one that [begins] is where the place got its first VRT; a run that ended before it does not count.
 */
data class VrtMove(val at: Long, val shift: Double, val weight: Double, val begins: Boolean = false)

/** One place in a list, with everything its VRT follows from. */
class VrtPlace(val id: String, val runs: List<RunEnd>, val moves: List<VrtMove>)

class VrtQuestion(val places: List<VrtPlace>) { override fun toString() = "${places.size} places" }

/** The VRT of each place that has one. */
class VrtAnswer(val vrt: Map<String, Double>) { override fun toString() = "${vrt.size} VRTs" }

/** The VRT of each of [places]. Null when the packet does not get through: the sender changes nothing then. */
suspend fun Port.askVrt(places: List<VrtPlace>): Map<String, Double>? {
    val reply = call<VrtQuestion, VrtAnswer>(FairCalls.VRT, VrtQuestion(places), FairCalls.TIMEOUT_MS)
    if (reply !is Reply.Ok<*>) Log.w("Scheduler", "${FairCalls.VRT} did not get through: $reply")
    return reply.orNull()?.vrt
}
