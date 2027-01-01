package com.eevdf.capabilities.taskstorage

import com.eevdf.capabilities.tasklinks.PathStart
import com.eevdf.capabilities.tasklinks.TaskHome
import com.eevdf.capabilities.taskscheduling.Effort
import com.eevdf.capabilities.taskscheduling.Load
import com.eevdf.capabilities.taskscheduling.LoadPlug
import androidx.room.Entity
import androidx.room.withTransaction
import com.eevdf.capabilities.runhistory.TimelineRun
import com.eevdf.capabilities.taskstorage.scheduling.PlacedTasks
import com.eevdf.kernel.network.Port

/** A task's total at the shared beginning ([Press.BEGIN]); the runs since then are added to it. Shared by sync. */
@Entity(tableName = "total_base", primaryKeys = ["beginId", "taskId"])
data class TotalBase(val beginId: String, val taskId: String, val seconds: Long, val runs: Int)

/** A task's stored totals. */
data class TaskTotals(val id: String, val totalRunTime: Long, val runCount: Int)

/** A task's place in the tree. */
data class TaskParent(val id: String, val parentId: String?)

/**
 * The only writer of the history after 7.73.0, which is worked out from the presses. The numbers that follow from it are `account/`'s: [port] tells it.
 *
 * The beginning is one BEGIN press. When several devices made one before they met, the earliest counts everywhere; its starting totals
 * travel with it. Called by [PressResponder] only, one call at a time.
 */
internal class TimelineLedger(private val db: TaskDatabase, private val port: Port) {

    private val presses = db.pressDao()
    private val tasks = db.taskDao()
    private val loads = port.connect(LoadPlug.COUNT)
    private val placed = PlacedTasks(port)
    private val places = PlaceStore(db.taskMembershipDao(), db.taskLinkDao())

    /** The load or the place box did not answer the last time: the next look works out everything again. (The first look after a start always does.) */
    private var boxMissing = false

    /** What the last [refresh] was based on; a difference means an older press arrived, and everything is worked out again. */
    private var beginId: String? = null
    private var frozenAt = 0L
    private var frozenCount = -1L

    /** [ran]: the tasks and groups whose runs changed. [everything]: all was worked out again. [endsIn]: ms until the running slice is used up, or null. */
    class Result(val changedRuns: Int, val tasks: List<String>, val ran: Set<String>, val everything: Boolean, val endsIn: Long?)

    private var clock: SharedClock? = null
    private var clockState = ""

    private suspend fun newClock(): SharedClock {
        val homes = presses.homes().associate { it.place to it.device }
        val reference = presses.firstBegin()?.place?.let { homes[it] ?: it }
        return SharedClock(homes, presses.matches(), presses.ticks().map { SharedClock.Tick(it.place, it.boot, it.elapsed, it.at) }, reference)
    }

    /**
     * The presses that decide what ran from [from] on, in shared time, oldest START first. Null when they show a clock that was set by
     * hand and [clock], not made just now ([fresh]), does not know it yet.
     */
    private suspend fun pressesFrom(from: Long, clock: SharedClock, fresh: Boolean): Pair<Long, List<Press>>? {
        val far = 2 * clock.reach
        val since = presses.lastStartBefore(from - far) ?: (from - far)
        val found = presses.since(since - far)
        if (!fresh && found.any { it.action != Press.BEGIN && !clock.learn(it) }) return null
        val timed = found.map { if (it.action == Press.BEGIN) it else it.copy(at = clock.of(it)) }
        val first = timed.filter { it.action == Press.START && it.at < from }.maxOfOrNull { it.at } ?: from
        return first to timed.filter { it.at >= first }
    }

    /** The calculated runs that can touch the time from [from] on, and [now] in shared time. Reads only. */
    suspend fun runsFrom(from: Long, now: Long, here: String): Pair<List<Timeline.Run>, Long> {
        val known = clock ?: newClock()
        val used = pressesFrom(from, known, fresh = false)?.let { known to it } ?: newClock().let { it to pressesFrom(from, it, fresh = true)!! }
        val sharedNow = used.first.now(here, now)
        return Timeline.runs(used.second.second, sharedNow) to sharedNow
    }

    /**
     * Brings history and totals in line with the presses. [begin] saves a BEGIN press at the given time (called only when there is none).
     * [here] is this place's id. [restored]: a backup was just restored.
     */
    suspend fun refresh(wallNow: Long, everything: Boolean, restored: Boolean, here: String, begin: suspend (Long) -> Press): Result = db.withTransaction {
        val first = presses.firstBegin()
        val start = first ?: begin(presses.runningSince() ?: wallNow)
        val parents = presses.parents().associate { it.id to it.parentId }

        // Old history rows of runs the presses know too (written by a device that was not updated yet): the calculated run replaces them.
        val doubled = presses.oldRowsWithPress(start.at)
        if (doubled.isNotEmpty()) presses.deleteOldRows(doubled.map { it.id })

        val state = presses.clockState()
        var full = everything || restored || boxMissing || clock == null || state != clockState || start.id != beginId || presses.countBefore(frozenAt) != frozenCount || presses.tasksMissingTotals() > 0
        if (full) clock = newClock()
        // A press that shows a clock was set by hand moves other presses too: then work everything out again.
        val (since, found) = (if (full) null else pressesFrom(maxOf(frozenAt, start.at), clock!!, fresh = false))
            ?: run { full = true; clock = newClock(); pressesFrom(start.at, clock!!, fresh = true)!! }
        clockState = state
        val now = clock!!.now(here, wallNow)
        val all = Timeline.runs(found, now)
        val before = if (full) presses.runs() else presses.runsSince(since)
        val existing = before.associateBy { it.id }
        val touched = all.map { it.taskId }.distinct()
        val previousLoad = touched.mapNotNull { id ->
            presses.lastRowBefore(id, since)?.takeIf { it.c >= 0.0 }?.let { id to Load(it.endAt, Effort(it.c, it.p, it.e)) }
        }.toMap()
        val sliders = db.taskLoadFactorDao()
        val targets = touched.associateWith { id -> TaskLoadFactor.effort(sliders.get(id), tasks.getTaskById(id)?.loadFactor ?: 0.0) }
        // A run that is stored already keeps its groups.
        val groups = groupsAbove(all.filter { it.startedBy.id !in existing }.map { it.startedBy.place() } + doubled.map { PathStart(it.taskId, null) }, parents)
        var noLoad = false
        val after = TimelineBook.rows(
            all, start.at, existing, previous = presses.lastRunBefore(since),
            groupsOf = { press -> groups.getValue(press.place()) },
            loadBefore = previousLoad, targets = { targets.getValue(it) },
            loadsOf = { runs -> loads.ask(runs).also { if (!it.known) noLoad = true } },
        )
        boxMissing = noLoad

        val keep = after.mapTo(HashSet()) { it.id }
        val gone = before.filter { it.id !in keep }
        val fresh = after.filter { existing[it.id] != it }
        gone.chunked(500).forEach { chunk -> presses.deleteRuns(chunk.map { it.id }) }
        if (fresh.isNotEmpty()) presses.putRuns(fresh)

        val current = tasks.getTotals().associate { it.id to TimelineBook.Totals(it.totalRunTime, it.runCount) }
        val target = if (full) {
            // Only right after the update do the totals here contain old rows; one that comes later from another device was never counted.
            val updated = if (before.isEmpty()) doubled else emptyList()
            val counted = TimelineBook.sums(before + updated.map { it.asRun(groups.getValue(PathStart(it.taskId, null))) })
            val bases = presses.bases(start.id).associate { it.taskId to TimelineBook.Totals(it.seconds, it.runs) }
            // Starting totals are saved by the device that began, or for tasks a backup brought back; any other device waits for them.
            if (first == null || restored || start.place == here) {
                val missing = current.keys.filter { it !in bases }.map { it to TimelineBook.beyond(current.getValue(it), counted[it]) }
                    .filter { (_, t) -> t.seconds > 0 || t.runs > 0 }
                if (missing.isNotEmpty()) presses.putBases(missing.map { (id, t) -> TotalBase(start.id, id, t.seconds, t.runs) })
            }
            TimelineBook.all(current, bases, counted, TimelineBook.sums(after))
        } else TimelineBook.changed(current, TimelineBook.sums(before), TimelineBook.sums(after))
        port.writeFigures(FiguresWork(target.filter { (id, total) -> current[id] != total }, gone + fresh, everything = full))

        beginId = start.id
        frozenAt = maxOf(start.at, now - WINDOW_MS)
        frozenCount = presses.countBefore(frozenAt)
        val open = all.lastOrNull()?.takeIf { it.end == null }?.startedBy
        val ran = (gone + fresh).flatMapTo(HashSet()) { it.groupIds + it.taskId }
        Result(gone.size + fresh.size, (gone + fresh).map { it.taskId }.distinct(), ran, full, open?.takeIf { it.limitMs > 0 }?.let { it.at + it.limitMs - now })
    }

    private fun Press.place() = PathStart(taskId, door.ifEmpty { null })

    /**
     * The groups that the runs started from [starts] count for. When the box does not answer, nothing of this look is stored: the presses are
     * saved, and the next look works out everything again.
     */
    private suspend fun groupsAbove(starts: List<PathStart>, parents: Map<String, String?>): Map<PathStart, List<String>> {
        val asked = starts.distinct()
        if (asked.isEmpty()) return emptyMap()
        val paths = placed.aboveHomes(parents.map { TaskHome(it.key, it.value) }, places.links(), asked)
        if (paths == null) { boxMissing = true; error("the place box does not answer") }
        return asked.indices.associate { asked[it] to paths[it].groups }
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
