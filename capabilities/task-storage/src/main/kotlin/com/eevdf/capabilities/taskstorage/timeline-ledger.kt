package com.eevdf.capabilities.taskstorage

import androidx.room.Entity
import androidx.room.withTransaction
import com.eevdf.capabilities.runhistory.TimelineRun

/** A task's total at the shared beginning ([Press.BEGIN]); the runs since then are added to it. Shared by sync. */
@Entity(tableName = "total_base", primaryKeys = ["beginId", "taskId"])
data class TotalBase(val beginId: String, val taskId: String, val seconds: Long, val runs: Int)

/** A task's stored totals. */
data class TaskTotals(val id: String, val totalRunTime: Long, val runCount: Int)

/** A task's place in the tree. */
data class TaskParent(val id: String, val parentId: String?)

/**
 * The only writer of the history after 7.73.0 and of every total: both are worked out from the presses.
 *
 * The beginning is one BEGIN press. When several devices made one before they met, the earliest counts everywhere; its starting totals
 * travel with it. Called by [PressResponder] only, one call at a time.
 */
internal class TimelineLedger(private val db: TaskDatabase) {

    private val presses = db.pressDao()
    private val tasks = db.taskDao()

    /** What the last [refresh] was based on; a difference means an older press arrived, and everything is worked out again. */
    private var beginId: String? = null
    private var frozenAt = 0L
    private var frozenCount = -1L

    class Result(val changedRuns: Int, val nextEnd: Long?)

    /**
     * Brings history and totals in line with the presses. [begin] saves a BEGIN press at the given time (called only when there is none).
     * [mine] says whether a BEGIN press was made here. [restored]: a backup was just restored.
     */
    suspend fun refresh(now: Long, everything: Boolean, restored: Boolean, mine: (Press) -> Boolean, begin: suspend (Long) -> Press): Result = db.withTransaction {
        val first = presses.firstBegin()
        val start = first ?: begin(presses.runningSince() ?: now)
        val parents = presses.parents().associate { it.id to it.parentId }

        // Old history rows of runs the presses know too (written by a device that was not updated yet): the calculated run replaces them.
        val doubled = presses.oldRowsWithPress(start.at)
        if (doubled.isNotEmpty()) presses.deleteOldRows(doubled.map { it.id })

        val full = everything || restored || start.id != beginId || presses.countBefore(frozenAt) != frozenCount || presses.tasksMissingTotals() > 0
        val from = if (full) start.at else maxOf(frozenAt, start.at)
        val since = presses.lastStartBefore(from) ?: from
        val all = Timeline.runs(presses.since(since), now)
        val before = if (full) presses.runs() else presses.runsSince(since)
        val existing = before.associateBy { it.id }
        val touched = all.map { it.taskId }.distinct()
        val previousLoad = touched.mapNotNull { id ->
            presses.lastRowBefore(id, since)?.let { id to TimelineBook.Load(it.endAt, it.c, it.p, it.e) }
        }.toMap()
        val sliders = db.taskLoadFactorDao()
        val targets = touched.associateWith { id ->
            val own = sliders.get(id)
            val same = if (own == null) tasks.getTaskById(id)?.loadFactor ?: 0.0 else 0.0
            if (own == null) Triple(same, same, same)
            else Triple(TaskLoadFactor.dimensionPercent(own.cognitive), TaskLoadFactor.dimensionPercent(own.physical), TaskLoadFactor.dimensionPercent(own.emotional))
        }
        val doors = all.map { it.startedBy.door }.filter { it.isNotEmpty() }.distinct().associateWith { db.taskMembershipDao().getById(it) }
        val after = TimelineBook.rows(
            all, start.at, existing, previous = presses.lastRunBefore(since),
            groupsOf = { press -> doors[press.door].let { TimelineBook.groups(press.taskId, it?.taskId, it?.groupId, parents) } },
            loadBefore = previousLoad, targets = { targets.getValue(it) },
        )

        val keep = after.mapTo(HashSet()) { it.id }
        val gone = before.filter { it.id !in keep }
        val fresh = after.filter { existing[it.id] != it }
        gone.chunked(500).forEach { chunk -> presses.deleteRuns(chunk.map { it.id }) }
        if (fresh.isNotEmpty()) presses.putRuns(fresh)

        val current = tasks.getTotals().associate { it.id to TimelineBook.Totals(it.totalRunTime, it.runCount) }
        val target = if (full) {
            // Only right after the update do the totals here contain old rows; one that comes later from another device was never counted.
            val updated = if (before.isEmpty()) doubled else emptyList()
            val counted = TimelineBook.sums(before + updated.map { it.asRun(TimelineBook.groups(it.taskId, null, null, parents)) })
            val bases = presses.bases(start.id).associate { it.taskId to TimelineBook.Totals(it.seconds, it.runs) }
            // Starting totals are saved by the device that began, or for tasks a backup brought back; any other device waits for them.
            if (first == null || restored || mine(start)) {
                val missing = current.keys.filter { it !in bases }.map { it to TimelineBook.beyond(current.getValue(it), counted[it]) }
                    .filter { (_, t) -> t.seconds > 0 || t.runs > 0 }
                if (missing.isNotEmpty()) presses.putBases(missing.map { (id, t) -> TotalBase(start.id, id, t.seconds, t.runs) })
            }
            TimelineBook.all(current, bases, counted, TimelineBook.sums(after))
        } else TimelineBook.changed(current, TimelineBook.sums(before), TimelineBook.sums(after))
        for ((id, total) in target) if (current[id] != total) tasks.setTotals(id, total.seconds, total.runs)

        beginId = start.id
        frozenAt = maxOf(start.at, now - WINDOW_MS)
        frozenCount = presses.countBefore(frozenAt)
        val open = all.lastOrNull()?.takeIf { it.end == null }?.startedBy
        Result(gone.size + fresh.size, open?.takeIf { it.limitMs > 0 }?.let { it.at + it.limitMs })
    }

    private companion object { const val WINDOW_MS = 48 * 3_600_000L }
}

/** An old history row that a press covers too. */
data class OldRow(val id: Long, val taskId: String, val startEpoch: Long, val durationSecs: Long) {
    internal fun asRun(groups: List<String>) = TimelineRun(
        "old:$id", taskId, startEpoch, startEpoch + durationSecs * 1000, durationSecs, null, 0, groups.joinToString(" "), 0.0, 0.0, 0.0,
    )
}

/** The load at the end of a task's last run. */
data class LoadRow(val endAt: Long, val c: Double, val p: Double, val e: Double)
