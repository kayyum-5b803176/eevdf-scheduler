package com.eevdf.capabilities.taskstorage

import android.content.Context
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.util.AtomicFile
import android.util.Log
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.eevdf.capabilities.runhistory.TimelineRun
import com.eevdf.capabilities.taskstorage.scheduling.PlacedTasks
import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Multicasts
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.network.toSyncRemoteApplied
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * One press of Start or Stop (7.71.0). Only what the person did is saved; who ran when, and for how long, is calculated from the
 * presses of every device and profile ([Timeline]). A row is written once and never changed. It keeps its [taskId] after the task is
 * deleted: the time was still spent.
 *
 * Shared by sync and kept in backups like any other table. The end of a slice is not a press: it is [at] + [limitMs].
 */
@Entity(tableName = "presses", indices = [Index("at")])
data class Press(
    /** `place:number`. Two places can never make the same one. */
    @PrimaryKey val id: String,
    /** One device + profile. A random id, made once per installation. */
    val place: String,
    /** 1, 2, 3… within the place: a missing number means a press has not arrived yet. */
    val number: Long,
    /** Wall clock, epoch ms. */
    val at: Long,
    /** Milliseconds since this device started. Nobody can set this clock, so it shows when [at] was wrong. */
    val elapsed: Long,
    /** Which start of the device [elapsed] counts from. */
    val boot: Long,
    /** [START], [STOP], or [BEGIN]: from here on history and totals come from the presses. */
    val action: String,
    val taskId: String,
    /** START: the run ends by itself after this long. 0 for a STOP. */
    val limitMs: Long,
    /** The device's own name, to show to the person. */
    val device: String,
    /** The Android user number, to show to the person. */
    val profile: Long,
    /** START: the hardlinks the task was run through, the nearest first (`Way`, since 7.98.30; before that only the nearest), or empty. The groups on that way get the time. */
    @ColumnInfo(defaultValue = "") val door: String = "",
) {
    companion object {
        const val BEGIN = "BEGIN"
        const val START = "START"
        const val STOP = "STOP"
    }
}

/** The two clocks of one press. */
data class ClockTick(val place: String, val boot: Long, val elapsed: Long, val at: Long)

/** A task's id and name, without the rest of its row. */
data class TaskName(val id: String, val name: String)

@Dao
interface PressDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(press: Press)

    @Query("SELECT MAX(number) FROM presses WHERE place = :place")
    suspend fun lastNumber(place: String): Long?

    @Query("SELECT * FROM presses WHERE at >= :from")
    suspend fun since(from: Long): List<Press>

    /** Every START ends what ran before, so nothing earlier than this one can matter at [from]. */
    @Query("SELECT MAX(at) FROM presses WHERE action = 'START' AND at < :from")
    suspend fun lastStartBefore(from: Long): Long?

    @Query("SELECT MIN(at) FROM presses")
    suspend fun firstPressAt(): Long?

    @Query("SELECT id, name FROM tasks")
    suspend fun taskNames(): List<TaskName>

    // ── For the shared clock (7.74.0) ──

    /** A BEGIN press may carry the start time of a run that was already going, so its two clocks do not belong together. */
    @Query("SELECT place, boot, elapsed, at FROM presses WHERE action != 'BEGIN'")
    suspend fun ticks(): List<ClockTick>

    @Query("SELECT * FROM clock_match")
    suspend fun matches(): List<ClockMatch>

    @Query("SELECT (SELECT COUNT(*) FROM clock_match) || ':' || (SELECT COALESCE(SUM(errorMs), 0) FROM clock_match) || ':' || (SELECT COUNT(*) FROM place_device)")
    suspend fun clockState(): String

    @Query("SELECT errorMs FROM clock_match WHERE id = :id")
    suspend fun matchError(id: String): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putMatch(match: ClockMatch)

    @Query("SELECT * FROM place_device")
    suspend fun homes(): List<PlaceDevice>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putHome(home: PlaceDevice)

    // ── For the ledger ──

    @Query("SELECT * FROM presses WHERE action = 'BEGIN' ORDER BY at, id LIMIT 1")
    suspend fun firstBegin(): Press?

    @Query("SELECT COUNT(*) FROM presses WHERE at < :at")
    suspend fun countBefore(at: Long): Long

    @Query("SELECT MIN(startTimeEpoch) FROM tasks WHERE isRunning = 1 AND startTimeEpoch > 0")
    suspend fun runningSince(): Long?

    @Query("SELECT id, parentId FROM tasks")
    suspend fun parents(): List<TaskParent>

    @Query("SELECT * FROM timeline_run")
    suspend fun runs(): List<TimelineRun>

    @Query("SELECT * FROM timeline_run WHERE startEpoch >= :from")
    suspend fun runsSince(from: Long): List<TimelineRun>

    @Query("SELECT * FROM timeline_run WHERE startEpoch < :before ORDER BY startEpoch DESC LIMIT 1")
    suspend fun lastRunBefore(before: Long): TimelineRun?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putRuns(rows: List<TimelineRun>)

    @Query("DELETE FROM timeline_run WHERE id IN (:ids)")
    suspend fun deleteRuns(ids: List<String>)

    @Query("SELECT * FROM total_base WHERE beginId = :beginId")
    suspend fun bases(beginId: String): List<TotalBase>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun putBases(rows: List<TotalBase>)

    /** A task that came by sync after its runs were already calculated here. */
    @Query("SELECT COUNT(*) FROM tasks WHERE runCount = 0 AND id IN (SELECT taskId FROM timeline_run)")
    suspend fun tasksMissingTotals(): Int

    @Query("""
        SELECT id, taskId, startEpoch, durationSecs FROM run_log AS r
        WHERE startEpoch + durationSecs * 1000 > :after AND EXISTS (
            SELECT 1 FROM presses AS p
            WHERE p.action = 'START' AND p.taskId = r.taskId AND p.at BETWEEN r.startEpoch - 2000 AND r.startEpoch + 2000)
    """)
    suspend fun oldRowsWithPress(after: Long): List<OldRow>

    @Query("DELETE FROM run_log WHERE id IN (:ids)")
    suspend fun deleteOldRows(ids: List<Long>)

    @Query("""
        SELECT startEpoch + durationSecs * 1000 AS endAt, loadSnapshotCognitive AS c, loadSnapshotPhysical AS p, loadSnapshotEmotional AS e
        FROM (SELECT taskId, startEpoch, durationSecs, loadSnapshotCognitive, loadSnapshotPhysical, loadSnapshotEmotional FROM run_log
              UNION ALL
              SELECT taskId, startEpoch, durationSecs, loadSnapshotCognitive, loadSnapshotPhysical, loadSnapshotEmotional FROM timeline_run)
        WHERE taskId = :taskId AND startEpoch < :before ORDER BY startEpoch DESC LIMIT 1
    """)
    suspend fun lastRowBefore(taskId: String, before: Long): LoadRow?
}

/**
 * Serves `task.press.create` (7.71.0): saves one press, numbered in the order it arrives, and brings history and the counted
 * numbers in line with it ([TimelineLedger], 7.73.0; the `account/` folder, 7.95.0). The reply comes after the press is saved; the figures follow in the same breath and can never fail it.
 *
 * The figures are also worked out when the app starts, when a slice runs out, and when sync or a restored backup brought presses.
 */
class PressResponder(private val appContext: Context, private val db: TaskDatabase, private val clock: Clock, @Suppress("UNUSED_PARAMETER") bus: EventBus, net: CoreRouter) {

    private val dao = db.pressDao()
    private val port = net.port(Node("task-storage", "press.kt"))
    private val ledger = TimelineLedger(db, port)
    private val order = OrderKeeper(db.taskDao(), PlaceStore(db.taskMembershipDao(), db.taskLinkDao()), PlacedTasks(port), SleepAsker(port), FairAsker(port))
    private val news = TaskNews(net)
    private val oneAtATime = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var sliceEnd: Job? = null

    init {
        startAccount(db, net, clock)   // first: the figures of every look at the presses go there
        net.serve(PRESS, "press.kt", EndpointHandler<Fields, Unit> { fields ->
            withContext(Dispatchers.IO) { oneAtATime.withLock { save(fields) } }
            later(everything = false, why = "press")
        })
        // multi-device-sync tells which device this is, and how two devices' clocks compared when they met (7.74.0).
        net.serve(CLOCK_MATCH, "press.kt", EndpointHandler<Fields, Unit> { fields ->
            val changed = withContext(Dispatchers.IO) { oneAtATime.withLock { saveClock(fields) } }
            if (changed) later(everything = false, why = "clocks")
        })
        // The calculated timeline between two times (7.72.0). Read only.
        net.serve(TIMELINE, "press.kt", EndpointHandler<Fields, Timeline.Answer> { asked ->
            withContext(Dispatchers.IO) { timeline(asked.long("from"), asked.long("to"), asked.long("now")) }
        })
        // Another device's rows or a backup were merged (bus v2 since 7.80.2). After a report that was lost, everything is worked out again.
        net.serve(MERGED, "press.kt", EndpointHandler<Fields, Unit> { fields ->
            val event = fields.toSyncRemoteApplied()
            val restored = event.source == "restore"
            val lost = fields.missedCopies > 0
            if (restored || lost || event.tables.any { it in SHARED }) later(everything = lost || "total_base" in event.tables, why = event.source, restored = restored)
        })
        net.subscribe(Multicasts.MERGED_DATA_CHANGED, MERGED)
        later(everything = true, why = "start")
        // Answers when every press so far is counted (7.97.0): whoever needs the fairness number of a task that just stopped asks first.
        net.serve(COUNTED, "press.kt", EndpointHandler<Fields, Unit> { _ -> oneAtATime.withLock { refresh(everything = false, why = "asked", restored = false) } })
        // The VRTs changed: lag and virtual deadlines follow.
        net.serve(AccountCalls.ORDER, "press.kt", EndpointHandler<Fields, Unit> { _ -> withContext(Dispatchers.IO) { order.settle() }; Unit })
    }

    /** On its own: a long calculation must not hold up whoever told us. */
    private fun later(everything: Boolean, why: String, restored: Boolean = false) {
        scope.launch { oneAtATime.withLock { refresh(everything, why, restored) } }
    }

    private suspend fun refresh(everything: Boolean, why: String, restored: Boolean) {
        try {
            val here = readPlace().first
            val now = clock.nowEpochMillis()
            val done = ledger.refresh(now, everything, restored, here) { at ->
                add(Press.BEGIN, "", 0, at, SystemClock.elapsedRealtime(), "")
            }
            Log.i(TAG, "$why: ${done.changedRuns} runs changed")
            if (done.everything || done.changedRuns > 0) port.writeVrt(done.ran, done.everything)
            if (done.changedRuns > 0) news.saved(done.tasks)   // the numbers of these tasks followed
            sliceEnd?.cancel()
            sliceEnd = done.endsIn?.let { left ->
                scope.launch { delay(left.coerceAtLeast(0) + 500); later(everything = false, why = "slice end") }
            }
        } catch (e: Exception) {
            Log.e(TAG, "history could not be worked out ($why); the presses are saved and the next one tries again", e)
        }
    }

    private suspend fun timeline(from: Long, to: Long, now: Long): Timeline.Answer {
        val (runs, sharedNow) = oneAtATime.withLock { ledger.runsFrom(from, now, readPlace().first) }
        val names = dao.taskNames().associate { it.id to it.name }
        return Timeline.Answer(Timeline.parts(runs, names, from, to, sharedNow), dao.firstPressAt())
    }

    /** One measurement per pair of devices for every [MATCH_EVERY_MS]; the most exact one stays. True when something new was saved. */
    private suspend fun saveClock(fields: Fields): Boolean {
        val home = PlaceDevice(readPlace().first, fields.string("device"))
        val moved = home !in dao.homes()
        if (moved) dao.putHome(home)
        if (fields.stringOr("b", "").isEmpty()) return moved
        val a = fields.string("device"); val b = fields.string("b"); val aAt = fields.long("aAt")
        val match = ClockMatch(
            listOf(a, b).sorted().joinToString(":") + ":" + aAt / MATCH_EVERY_MS,
            a, bootNumber(), fields.long("aElapsed"), aAt, b, fields.long("bBoot"), fields.long("bElapsed"), fields.long("bAt"), fields.long("errorMs"),
        )
        val known = dao.matchError(match.id)
        if (match.errorMs > MATCH_WORST_MS || (known != null && known <= match.errorMs)) return moved
        dao.putMatch(match)
        Log.i(TAG, "clocks compared with $b: ${match.bAt - match.aAt} ms apart, exact to ${match.errorMs} ms")
        return true
    }

    private fun bootNumber(): Long = Settings.Global.getInt(appContext.contentResolver, Settings.Global.BOOT_COUNT, 0).toLong()

    private suspend fun save(fields: Fields) {
        val press = add(
            fields.string("action"), fields.string("taskId"), fields.long("limitMs"), fields.long("at"), fields.long("elapsed"),
            fields.stringOr("door", ""),
        )
        Log.i(TAG, "press ${press.number} ${press.action}")
    }

    private suspend fun add(action: String, taskId: String, limitMs: Long, at: Long, elapsed: Long, door: String): Press {
        val (place, last) = readPlace()
        // The file outlives a restore of an older backup, so a number is never used twice.
        val number = maxOf(last, dao.lastNumber(place) ?: 0L) + 1
        val resolver = appContext.contentResolver
        val press = Press(
            id = "$place:$number", place = place, number = number, at = at, elapsed = elapsed,
            boot = bootNumber(),
            action = action, taskId = taskId, limitMs = limitMs,
            device = Settings.Global.getString(resolver, Settings.Global.DEVICE_NAME) ?: Build.MODEL,
            profile = (Process.myUid() / UIDS_PER_USER).toLong(), door = door,
        )
        dao.insert(press)
        writePlace(place, number)
        return press
    }

    // ── This place's id and last number. In no-backup storage: a copy on another device must not become the same place. ──

    private fun placeFile() = AtomicFile(File(appContext.noBackupFilesDir, "place"))

    private fun readPlace(): Pair<String, Long> {
        val lines = try { placeFile().readFully().toString(Charsets.UTF_8).lines() } catch (e: java.io.IOException) { emptyList() }
        val place = lines.getOrNull(0)?.takeIf { it.isNotBlank() }
        return if (place == null) (UUID.randomUUID().toString().take(PLACE_LENGTH) to 0L).also { writePlace(it.first, 0L) } else place to (lines.getOrNull(1)?.toLongOrNull() ?: 0L)
    }

    private fun writePlace(place: String, number: Long) {
        val file = placeFile()
        val out = file.startWrite()
        try { out.write("$place\n$number".toByteArray()); file.finishWrite(out) } catch (e: Exception) { file.failWrite(out); throw e }
    }

    private companion object {
        const val TAG = "Timeline"
        const val UIDS_PER_USER = 100_000
        const val PLACE_LENGTH = 13
        /** Tables whose arrival can change history or totals. */
        val SHARED = setOf("clock_match", "place_device", "presses", "total_base", "tasks", "run_log", "vrt_move")
        val PRESS = Address("task-storage", "press.create")
        val COUNTED = Address("task-storage", "press.wait")
        val TIMELINE = Address("task-storage", "timeline.read")
        val MERGED = Address("task-storage", "merged-data.changed")
        val CLOCK_MATCH = Address("task-storage", "clock-match.write")
        const val MATCH_EVERY_MS = 6 * 3_600_000L
        const val MATCH_WORST_MS = 2_000L
    }
}
