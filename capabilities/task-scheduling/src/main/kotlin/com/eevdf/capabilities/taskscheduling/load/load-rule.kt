package com.eevdf.capabilities.taskscheduling

import kotlin.math.exp

/**
 * The load of a task: it climbs slowly towards the task's own effort while the task runs, and fades slowly while it rests. The only place of
 * this rule (7.96.1), and nobody outside this folder can use it (7.98.3): they ask [LoadPlug]. Each kind has its own pace: thinking is over within a day, the body needs a night, feelings two or three days.
 *
 * It climbs only for the time that was worked. The time before the start is rest, however long it was, and a task that never ran starts
 * at 0. Pure: "now" is always given.
 */
internal object LoadRule {

    private const val HOUR = 3_600.0
    private const val COGNITIVE_SECONDS = 6 * HOUR
    private const val PHYSICAL_SECONDS = 18 * HOUR
    private const val EMOTIONAL_SECONDS = 60 * HOUR

    /** [load] after resting until [nowMs]. */
    fun rested(load: Load, nowMs: Long): Load = towards(load, Effort.NONE, nowMs)

    /** The load at [nowMs] of a run that began at [startMs], after [before] (null: it never ran). Also for a run that is still going. */
    fun afterRun(before: Load?, startMs: Long, nowMs: Long, effort: Effort): Load =
        towards(before?.let { rested(it, startMs).copy(at = startMs) } ?: Load(startMs, Effort.NONE), effort, nowMs)

    /**
     * The load after each of [runs], oldest first. A stored one stays while everything before it stayed and a run can lead to it; from the first
     * other one on all are worked out anew, because each load goes on from the one before.
     */
    fun after(runs: List<LoadRun>, before: Load?, effort: Effort): List<Effort> {
        var load = before
        var anew = false
        return runs.map { run ->
            val kept = run.stored?.let { Load(run.end, it) }?.takeIf { !anew && isPossible(it, load, run.start) }
            if (kept == null) anew = true
            (kept ?: afterRun(load, run.start, run.end, effort)).also { load = it }.effort
        }
    }

    /** True when a run could have led to [load]: it is not more than the hardest work in that time would give. */
    fun isPossible(load: Load, before: Load?, startMs: Long): Boolean {
        val most = afterRun(before, startMs, load.at, Effort.even(100.0)).effort
        return load.effort.cognitive <= most.cognitive + SLACK && load.effort.physical <= most.physical + SLACK && load.effort.emotional <= most.emotional + SLACK
    }

    /** The one number that is shown, 0 to 100. */
    fun shown(effort: Effort): Double = ((effort.cognitive + effort.physical + effort.emotional) / 3.0).coerceIn(0.0, 100.0)

    private fun towards(load: Load, goal: Effort, nowMs: Long): Load {
        val seconds = (nowMs - load.at) / 1_000.0
        if (seconds <= 0.0) return load
        fun one(value: Double, end: Double, pace: Double) = exp(-seconds / pace).let { left -> value * left + end * (1.0 - left) }
        val (c, p, e) = load.effort
        return Load(nowMs, Effort(one(c, goal.cognitive, COGNITIVE_SECONDS), one(p, goal.physical, PHYSICAL_SECONDS), one(e, goal.emotional, EMOTIONAL_SECONDS)))
    }

    /** Runs are stored in whole seconds, so a stored load can be a hair off. */
    private const val SLACK = 0.05
}
