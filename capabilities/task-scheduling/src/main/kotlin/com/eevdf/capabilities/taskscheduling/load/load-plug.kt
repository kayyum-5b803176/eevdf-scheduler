package com.eevdf.capabilities.taskscheduling

import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Socket

/** What others may ask about the load of a task (7.98.3), and the only file of the `load/` folder that they may use. */
object LoadPlug {
    /** The load at one moment. */
    val READ = Socket<LoadQuestion, LoadAnswer>(Address("task-scheduling", "load", "load.read"), ifBroken = LoadAnswer(false, Effort.NONE, 0.0))

    /** The load after each of many runs of one task. For who stores it. */
    val COUNT = Socket<LoadRuns, LoadUse>(Address("task-scheduling", "load", "load.count"), ifBroken = LoadUse(false, emptyList()))
}

/** Three numbers from 0 to 100, one for each kind of effort. */
data class Effort(val cognitive: Double, val physical: Double, val emotional: Double) {
    override fun toString() = "%.1f/%.1f/%.1f".format(cognitive, physical, emotional)

    companion object {
        val NONE = Effort(0.0, 0.0, 0.0)
        fun even(all: Double) = Effort(all, all, all)
    }
}

/** The load a task had at [at] (epoch ms). */
data class Load(val at: Long, val effort: Effort)

/** [before]: the load that is stored, null when it never ran. [runningSince] 0: it rests; else it climbs towards [effort] since then. */
class LoadQuestion(val task: String, val before: Load?, val runningSince: Long, val effort: Effort, val nowMs: Long) {
    override fun toString() = "$task: ${before?.effort ?: "never ran"}" + if (runningSince == 0L) "" else ", runs ${(nowMs - runningSince) / 1_000L} s"
}

/** [shown]: the one number for the screen, 0 to 100. Not [known]: the box did not answer. */
class LoadAnswer(val known: Boolean, val effort: Effort, val shown: Double) {
    override fun toString() = if (known) "%.2f".format(shown) else "unknown"
}

/** [stored]: what was worked out for this run before, if nothing about it changed. It stays, also when the sliders were moved since. */
class LoadRun(val start: Long, val end: Long, val stored: Effort?)

/** [runs]: oldest first. [before]: the load before the first one, null when it never ran. */
class LoadRuns(val task: String, val before: Load?, val runs: List<LoadRun>, val effort: Effort) {
    override fun toString() = "$task: ${runs.size} runs, effort $effort"
}

/** [after]: the load at the end of each run. Not [known]: the box did not answer, so nothing may be stored as a real load. */
class LoadUse(val known: Boolean, val after: List<Effort>) {
    override fun toString() = if (known) "${after.lastOrNull() ?: "no runs"}" else "unknown"
}
