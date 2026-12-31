package com.eevdf.capabilities.taskstorage

import com.eevdf.capabilities.runhistory.RunLogEntry
import com.eevdf.capabilities.runhistory.TimelineRun
import com.eevdf.capabilities.taskscheduling.Effort
import com.eevdf.capabilities.taskscheduling.Load
import com.eevdf.capabilities.taskscheduling.LoadRule

/** The arithmetic of history and totals (7.73.0). Pure: the same presses and starting totals give the same numbers on every device. */
internal object TimelineBook {

    data class Totals(val seconds: Long, val runs: Int) {
        operator fun plus(o: Totals) = Totals(seconds + o.seconds, runs + o.runs)
        operator fun minus(o: Totals) = Totals(seconds - o.seconds, runs - o.runs)
    }

    private val NONE = Totals(0, 0)

    /**
     * The history rows of the finished [runs] that ended after [beginAt], oldest first. A run already in [existing] keeps its groups, and
     * its load too (the sliders may have been moved since) while nothing before it changed and it is one that a run can lead to
     * ([LoadRule.isPossible]). A run that came late from another device changes the load of all later runs of its task.
     */
    fun rows(
        runs: List<Timeline.Run>, beginAt: Long, existing: Map<String, TimelineRun>, previous: TimelineRun?,
        groupsOf: (Press) -> List<String>, loadBefore: Map<String, Load>, targets: (String) -> Effort,
    ): List<TimelineRun> {
        val load = HashMap(loadBefore)
        val runBefore = HashMap<String, String?>()   // the run before each known one, of the same task
        existing.values.groupBy { it.taskId }.values.forEach { rows -> rows.sortedBy { it.startEpoch }.fold(null as String?) { last, row -> runBefore[row.id] = last; row.id } }
        val lastOf = HashMap<String, String>()
        val anew = HashSet<String>()                 // tasks whose load is worked out anew from here on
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
            val kept = old?.takeIf { run.taskId !in anew && it.startEpoch == run.start && it.endEpoch == end && runBefore[it.id] == lastOf[run.taskId] }
                ?.load()?.takeIf { LoadRule.isPossible(it, load[run.taskId], run.start) }
            if (kept == null) anew += run.taskId
            lastOf[run.taskId] = run.startedBy.id
            val now = kept ?: LoadRule.afterRun(load[run.taskId], run.start, end, targets(run.taskId))
            load[run.taskId] = now
            out += TimelineRun(
                run.startedBy.id, run.taskId, run.start, end, seconds, switchedFrom, weekDay(run.start),
                old?.groups ?: groupsOf(run.startedBy).joinToString(" "), now.effort.cognitive, now.effort.physical, now.effort.emotional,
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

    /** The load at the end of this run. */
    fun TimelineRun.load() = Load(endEpoch, Effort(loadSnapshotCognitive, loadSnapshotPhysical, loadSnapshotEmotional))

    /** 1 = Sunday … 7 = Saturday, in UTC, as the old history has it. */
    fun weekDay(at: Long): Int = ((Math.floorDiv(at, DAY) + 4) % 7).toInt() + 1

    private const val DAY = 86_400_000L
}
