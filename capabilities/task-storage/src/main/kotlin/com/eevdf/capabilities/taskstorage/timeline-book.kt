package com.eevdf.capabilities.taskstorage

import com.eevdf.capabilities.runhistory.RunLogEntry
import com.eevdf.capabilities.runhistory.TimelineRun
import com.eevdf.capabilities.taskstorage.scheduling.LoadAverage

/** The arithmetic of history and totals (7.73.0). Pure: the same presses and starting totals give the same numbers on every device. */
internal object TimelineBook {

    data class Totals(val seconds: Long, val runs: Int) {
        operator fun plus(o: Totals) = Totals(seconds + o.seconds, runs + o.runs)
        operator fun minus(o: Totals) = Totals(seconds - o.seconds, runs - o.runs)
    }

    private val NONE = Totals(0, 0)

    /** The load a task had when a run ended. */
    data class Load(val at: Long, val c: Double, val p: Double, val e: Double)

    /**
     * The history rows of the finished [runs] that ended after [beginAt], oldest first. A run already in [existing] keeps its groups, and
     * its load too while its end is unchanged.
     */
    fun rows(
        runs: List<Timeline.Run>, beginAt: Long, existing: Map<String, TimelineRun>, previous: TimelineRun?,
        groupsOf: (Press) -> List<String>, loadBefore: Map<String, Load>, targets: (String) -> Triple<Double, Double, Double>,
    ): List<TimelineRun> {
        val load = HashMap(loadBefore)
        var lastTask = previous?.taskId
        var lastEnd = previous?.endEpoch ?: 0L
        val out = ArrayList<TimelineRun>()
        for (run in runs) {
            val end = run.end ?: continue
            val seconds = (end - run.start) / 1000
            if (seconds < 1 || end <= beginAt) continue
            val switchedFrom = lastTask?.takeIf { run.start - lastEnd in 0..RunLogEntry.SWITCH_GAP_THRESHOLD_MS }
            lastTask = run.taskId
            lastEnd = end
            val old = existing[run.startedBy.id]
            val now = if (old != null && old.endEpoch == end) Load(end, old.loadSnapshotCognitive, old.loadSnapshotPhysical, old.loadSnapshotEmotional)
            else loadAfter(load[run.taskId], run.start, end, targets(run.taskId))
            load[run.taskId] = now
            out += TimelineRun(
                run.startedBy.id, run.taskId, run.start, end, seconds, switchedFrom, weekDay(run.start),
                old?.groups ?: groupsOf(run.startedBy).joinToString(" "), now.c, now.p, now.e,
            )
        }
        return out
    }

    /** The groups above [taskId]. A run started through a second placement ([doorTask] shown in [doorGroup]) goes on from there. */
    fun groups(taskId: String, doorTask: String?, doorGroup: String?, parentOf: Map<String, String?>): List<String> {
        val out = LinkedHashSet<String>()
        var at = taskId
        while (true) {
            val up = (if (doorTask != null && at == doorTask) doorGroup else parentOf[at]) ?: break
            if (up == taskId || !out.add(up)) break   // a loop in the data must not hang the app
            at = up
        }
        return out.toList()
    }

    /** What [rows] add up to, for each task and each group above it. */
    fun sums(rows: Collection<TimelineRun>): Map<String, Totals> {
        val out = HashMap<String, Totals>()
        for (row in rows) for (id in row.groupIds + row.taskId) out[id] = (out[id] ?: NONE) + Totals(row.durationSecs, 1)
        return out
    }

    /**
     * Every total from the ground up: the starting total ([bases]) plus all calculated runs. A task without a starting total keeps what
     * its current total has beyond the runs counted in it so far ([counted]); for a new task that is nothing.
     */
    fun all(current: Map<String, Totals>, bases: Map<String, Totals>, counted: Map<String, Totals>, now: Map<String, Totals>): Map<String, Totals> =
        current.mapValues { (id, total) -> (bases[id] ?: beyond(total, counted[id])) + (now[id] ?: NONE) }

    fun beyond(total: Totals, counted: Totals?): Totals = (total - (counted ?: NONE)).let { Totals(it.seconds.coerceAtLeast(0), it.runs.coerceAtLeast(0)) }

    /** Only the tasks whose runs changed: out with the old rows, in with the new. */
    fun changed(current: Map<String, Totals>, before: Map<String, Totals>, after: Map<String, Totals>): Map<String, Totals> =
        (before.keys + after.keys).mapNotNull { id ->
            current[id]?.let { id to beyond(it, before[id]) + (after[id] ?: NONE) }
        }.toMap()

    private fun loadAfter(before: Load?, start: Long, end: Long, target: Triple<Double, Double, Double>): Load {
        val (c, p, e) = target
        if (before == null) return Load(end, c, p, e)
        fun one(value: Double, goal: Double, tau: Double) =
            LoadAverage.step(LoadAverage.step(value, 0.0, (start - before.at) / 1000.0, tau), goal, (end - start) / 1000.0, tau)
        return Load(end, one(before.c, c, LoadAverage.TAU_COGNITIVE), one(before.p, p, LoadAverage.TAU_PHYSICAL), one(before.e, e, LoadAverage.TAU_EMOTIONAL))
    }

    /** 1 = Sunday … 7 = Saturday, in UTC, as the old history has it. */
    fun weekDay(at: Long): Int = ((Math.floorDiv(at, DAY) + 4) % 7).toInt() + 1

    private const val DAY = 86_400_000L
}
