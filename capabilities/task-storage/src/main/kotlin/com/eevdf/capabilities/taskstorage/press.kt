package com.eevdf.capabilities.taskstorage

import android.content.Context
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.util.AtomicFile
import android.util.Log
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.eevdf.capabilities.runhistory.RunLogDao
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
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
    /** [START] or [STOP]. */
    val action: String,
    val taskId: String,
    /** START: the run ends by itself after this long. 0 for a STOP. */
    val limitMs: Long,
    /** The device's own name, to show to the person. */
    val device: String,
    /** The Android user number, to show to the person. */
    val profile: Long,
) {
    companion object {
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

    @Query("SELECT MIN(at) FROM presses WHERE place = :place")
    suspend fun firstAt(place: String): Long?
}

/**
 * Serves `task-storage/press` (7.71.0): saves one press, numbered in the order it arrives. The reply comes after the row is saved.
 *
 * Until B2b (7.73.0) the old history stays the one the app shows. After each press the calculated runs are compared with it, and a difference
 * is written to Logcat, tag `Timeline`. The comparison can never fail a press.
 */
class PressResponder(private val appContext: Context, private val dao: PressDao, private val runs: RunLogDao, net: CoreRouter) {

    private val oneAtATime = Mutex()
    private val alreadyLogged = HashSet<String>()

    init {
        net.serve(PRESS, "press.kt", EndpointHandler<Fields, Unit> { fields ->
            withContext(Dispatchers.IO) { oneAtATime.withLock { save(fields) } }
        })
        // The calculated timeline between two times (7.72.0). Read only.
        net.serve(TIMELINE, "press.kt", EndpointHandler<Fields, Timeline.Answer> { asked ->
            withContext(Dispatchers.IO) { timeline(asked.long("from"), asked.long("to"), asked.long("now")) }
        })
    }

    private suspend fun timeline(from: Long, to: Long, now: Long): Timeline.Answer {
        // Up to now, not only up to [to]: the press that ended the last run of the day may be tomorrow's.
        val presses = dao.between(dao.lastStartBefore(from) ?: from, maxOf(to, now) + 1)
        val names = dao.taskNames().associate { it.id to it.name }
        return Timeline.Answer(Timeline.parts(Timeline.runs(presses, now), names, from, to, now), dao.firstPressAt())
    }

    private suspend fun save(fields: Fields) {
        val (place, last) = readPlace()
        // The file outlives a restore of an older backup, so a number is never used twice.
        val number = maxOf(last, dao.lastNumber(place) ?: 0L) + 1
        val press = Press(
            id = "$place:$number", place = place, number = number,
            at = fields.long("at"), elapsed = fields.long("elapsed"),
            boot = Settings.Global.getInt(appContext.contentResolver, Settings.Global.BOOT_COUNT, 0).toLong(),
            action = fields.string("action"), taskId = fields.string("taskId"), limitMs = fields.long("limitMs"),
            device = Settings.Global.getString(appContext.contentResolver, Settings.Global.DEVICE_NAME) ?: Build.MODEL,
            profile = (Process.myUid() / UIDS_PER_USER).toLong(),
        )
        dao.insert(press)
        writePlace(place, number)
        try { compare(press) } catch (e: Exception) { Log.w(TAG, "comparison failed", e) }
    }

    private suspend fun compare(press: Press) {
        val from = maxOf(press.at - COMPARE_MS, dao.firstAt(press.place) ?: return)
        val calculated = Timeline.runs(dao.since(press.at - COMPARE_MS - MARGIN_MS), press.at)
        val saved = runs.getEntriesInRange(from, press.at).map { Timeline.SavedRun(it.taskId, it.startEpoch, it.durationSecs) }
        val differences = Timeline.differences(saved, calculated, from, press.at - SETTLED_MS)
        if (alreadyLogged.size > 500) alreadyLogged.clear()
        differences.filter { alreadyLogged.add(it) }.forEach { Log.w(TAG, it) }
        Log.i(TAG, "press ${press.number} ${press.action}: ${differences.size} differences in the last 48 h")
    }

    // ── This place's id and last number. In no-backup storage: a copy on another device must not become the same place. ──

    private fun placeFile() = AtomicFile(File(appContext.noBackupFilesDir, "place"))

    private fun readPlace(): Pair<String, Long> {
        val lines = try { placeFile().readFully().toString(Charsets.UTF_8).lines() } catch (e: java.io.IOException) { emptyList() }
        val place = lines.getOrNull(0)?.takeIf { it.isNotBlank() }
        return if (place == null) UUID.randomUUID().toString().take(PLACE_LENGTH) to 0L else place to (lines.getOrNull(1)?.toLongOrNull() ?: 0L)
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
        const val COMPARE_MS = 48 * 3_600_000L
        const val MARGIN_MS = 24 * 3_600_000L
        const val SETTLED_MS = 60_000L   // the old history is saved a moment after the press
        val PRESS = Address("task-storage", "press")
        val TIMELINE = Address("task-storage", "timeline")
    }
}
