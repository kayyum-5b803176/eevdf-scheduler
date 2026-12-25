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
import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.Topics
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields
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
    /** START: the second placement the task was run through, or empty. Its groups get the time. */
    @ColumnInfo(defaultValue = "") val door: String = "",
) {
    companion object {
        const val BEGIN = "BEGIN"
        const val START = "START"
        const val STOP = "STOP"
    }
}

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

    @Query("SELECT * FROM presses WHERE at >= :from AND at < :to")
    suspend fun between(from: Long, to: Long): List<Press>

    /** Every START ends what ran before, so nothing earlier than this one can matter at [from]. */
    @Query("SELECT MAX(at) FROM presses WHERE action = 'START' AND at < :from")
    suspend fun lastStartBefore(from: Long): Long?

    @Query("SELECT MIN(at) FROM presses")
    suspend fun firstPressAt(): Long?

    @Query("SELECT id, name FROM tasks")
    suspend fun taskNames(): List<TaskName>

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
 * Serves `task-storage/press` (7.71.0): saves one press, numbered in the order it arrives, and brings history and totals in line with it
 * ([TimelineLedger], 7.73.0). The reply comes after the press is saved; the figures follow in the same breath and can never fail it.
 *
 * The figures are also worked out when the app starts, when a slice runs out, and when sync or a restored backup brought presses.
 */
class PressResponder(private val appContext: Context, private val db: TaskDatabase, private val clock: Clock, bus: EventBus, net: CoreRouter) {

    private val dao = db.pressDao()
    private val ledger = TimelineLedger(db)
    private val oneAtATime = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var sliceEnd: Job? = null

    init {
        net.serve(PRESS, "press.kt", EndpointHandler<Fields, Unit> { fields ->
            withContext(Dispatchers.IO) { oneAtATime.withLock { save(fields) } }
            later(everything = false, why = "press")
        })
        // The calculated timeline between two times (7.72.0). Read only.
        net.serve(TIMELINE, "press.kt", EndpointHandler<Fields, Timeline.Answer> { asked ->
            withContext(Dispatchers.IO) { timeline(asked.long("from"), asked.long("to"), asked.long("now")) }
        })
        bus.subscribe(Topics.SYNC_REMOTE_APPLIED, "task-storage") { event ->
            val restored = event.source == "restore"
            if (restored || event.tables.any { it in SHARED }) later(everything = "total_base" in event.tables, why = event.source, restored = restored)
        }
        later(everything = true, why = "start")
    }

    /** On its own: a long calculation must not hold up whoever told us. */
    private fun later(everything: Boolean, why: String, restored: Boolean = false) {
        scope.launch { oneAtATime.withLock { refresh(everything, why, restored) } }
    }

    private suspend fun refresh(everything: Boolean, why: String, restored: Boolean) {
        try {
            val here = readPlace().first
            val now = clock.nowEpochMillis()
            val done = ledger.refresh(now, everything, restored, mine = { it.place == here }) { at ->
                add(Press.BEGIN, "", 0, at, SystemClock.elapsedRealtime(), "")
            }
            Log.i(TAG, "$why: ${done.changedRuns} runs changed")
            sliceEnd?.cancel()
            sliceEnd = done.nextEnd?.let { end ->
                scope.launch { delay((end - now).coerceAtLeast(0) + 500); later(everything = false, why = "slice end") }
            }
        } catch (e: Exception) {
            Log.e(TAG, "history could not be worked out ($why); the presses are saved and the next one tries again", e)
        }
    }

    private suspend fun timeline(from: Long, to: Long, now: Long): Timeline.Answer {
        // Up to now, not only up to [to]: the press that ended the last run of the day may be tomorrow's.
        val presses = dao.between(dao.lastStartBefore(from) ?: from, maxOf(to, now) + 1)
        val names = dao.taskNames().associate { it.id to it.name }
        return Timeline.Answer(Timeline.parts(Timeline.runs(presses, now), names, from, to, now), dao.firstPressAt())
    }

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
            boot = Settings.Global.getInt(resolver, Settings.Global.BOOT_COUNT, 0).toLong(),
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
        val SHARED = setOf("presses", "total_base", "tasks", "run_log")
        val PRESS = Address("task-storage", "press")
        val TIMELINE = Address("task-storage", "timeline")
    }
}
