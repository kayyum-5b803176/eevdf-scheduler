package com.eevdf.capabilities.taskstorage

import kotlin.math.abs

/**
 * The one timeline, calculated from presses (7.71.0). Pure, so the same presses give the same runs on every device, in whatever order
 * they arrived.
 *
 * The rule: the last button pressed, on any device, is the truth.
 *  - START ends whatever ran before, on any device, and begins a run.
 *  - STOP ends the run of its own task. A STOP of a task that is not running changes nothing.
 *  - A run ends by itself when its slice is used up.
 */
object Timeline {

    /** [end] is null while the run is going on. [endedBy] is the press that ended it, or null when the slice ran out (or it still runs). */
    data class Run(val taskId: String, val start: Long, val end: Long?, val startedBy: Press, val endedBy: Press?)

    fun runs(presses: Collection<Press>, now: Long): List<Run> {
        val out = ArrayList<Run>()
        var current: Press? = null
        fun close(at: Long, by: Press?) {
            val start = current ?: return
            current = null
            val sliceEnd = if (start.limitMs > 0) start.at + start.limitMs else Long.MAX_VALUE
            when {
                sliceEnd <= at -> out += Run(start.taskId, start.at, sliceEnd, start, null)
                by == null -> out += Run(start.taskId, start.at, null, start, null)
                else -> out += Run(start.taskId, start.at, at, start, by)
            }
        }
        for (press in presses.sortedWith(ORDER)) when (press.action) {
            Press.START -> { close(press.at, press); current = press }
            Press.STOP -> if (current?.taskId == press.taskId) close(press.at, press)
        }
        close(now, null)
        return out
    }

    private val ORDER = compareBy<Press>({ it.at }, { it.place }, { it.number })

    // ── What a screen shows ───────────────────────────────────────────────────

    /** One run for showing. [end] is the time it ended, or now while it [running]. [endedOn]: the other place that ended it, if one did. */
    data class Part(
        val taskId: String, val task: String, val start: Long, val end: Long, val running: Boolean,
        val place: String, val device: String, val profile: Long, val endedOn: String?,
    )

    /** The runs that touch the asked time, oldest first, and when the very first press was made (null: none yet). */
    data class Answer(val parts: List<Part>, val firstPressAt: Long?)

    fun parts(runs: List<Run>, names: Map<String, String>, from: Long, to: Long, now: Long): List<Part> =
        runs.filter { it.start < to && (it.end ?: now) > from }.map { run ->
            Part(
                run.taskId, names[run.taskId] ?: "Deleted task", run.start, run.end ?: maxOf(now, run.start), run.end == null,
                run.startedBy.place, run.startedBy.device, run.startedBy.profile,
                run.endedBy?.takeIf { it.place != run.startedBy.place }?.device,
            )
        }

    // ── Comparison with the old history, until the timeline replaces it ───────

    data class SavedRun(val taskId: String, val start: Long, val seconds: Long)

    /** What the old history and the timeline say differently about the runs that started from [from] and ended by [until]. */
    fun differences(saved: List<SavedRun>, calculated: List<Run>, from: Long, until: Long): List<String> {
        val left = saved.filter { it.start >= from && it.start + it.seconds * 1000 <= until }.toMutableList()
        val out = ArrayList<String>()
        for (run in calculated) {
            val end = run.end ?: continue
            if (run.start < from || end > until) continue
            val seconds = (end - run.start) / 1000
            val twin = left.filter { it.taskId == run.taskId && abs(it.start - run.start) <= CLOSE_MS }.minByOrNull { abs(it.seconds - seconds) }
            if (twin != null) left.remove(twin)
            when {
                twin == null && seconds * 1000 >= CLOSE_MS -> out += "only in the timeline: ${run.taskId} at ${run.start}, $seconds s"
                twin != null && abs(twin.seconds - seconds) * 1000 > CLOSE_MS ->
                    out += "different length: ${run.taskId} at ${run.start}, history ${twin.seconds} s, timeline $seconds s"
            }
        }
        left.forEach { out += "only in the history: ${it.taskId} at ${it.start}, ${it.seconds} s" }
        return out
    }

    private const val CLOSE_MS = 2_000L
}
