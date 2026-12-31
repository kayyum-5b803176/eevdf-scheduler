package com.eevdf.capabilities.taskstorage

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.eevdf.capabilities.taskscheduling.VrtMove
import kotlinx.coroutines.flow.Flow

/**
 * One move of a VRT that is not a run (7.97.0). Shared by sync. It says how far the VRT moved, not where it ended, so a run that arrives
 * late still counts. [place]: a task's id, or a hardlink's. [id] is the same on two devices for the same event, so it counts once.
 */
@Entity(tableName = "vrt_move", indices = [Index("place")])
data class VrtMoveRow(
    @PrimaryKey val id: String,
    val place: String,
    val at: Long,
    val shift: Double,
    /** The task's weight from here on. */
    val weight: Double,
    val reason: String,
) {
    fun move() = VrtMove(at, shift, weight, begins = reason == MoveReason.BEGIN.word)
}

/** Why a VRT moved. A new feature that moves one adds its reason here. */
enum class MoveReason {
    /** The place is new, or was there before moves were saved. */
    BEGIN,
    /** Woke up from sleep. */
    WAKE,
    /** Got a waiting slot. */
    SLOT,
    /** A hardlink became the task's home. */
    HOME,
    /** Another weight; the VRT stays. */
    WEIGHT;

    val word = name.lowercase()

    /** [event] tells two events of one place apart; it must not depend on the device. 0: there is only one, as for a new place. */
    fun id(place: String, event: Long) = if (event == 0L) "$word:$place" else "$word:$place:$event"
}

/** A place in a list as it is stored now. [task] is the task shown there. */
data class PlaceRow(val id: String, val task: String, val weight: Double, val vruntime: Double)

/** All moves of a place in short: enough to see that something changed. [weight] is the one of the last move. */
data class MovesRow(val place: String, val moves: Int, val shift: Double, val lastAt: Long, val weight: Double)

data class EndedRun(val taskId: String, val groups: String, val endAt: Long, val seconds: Long)

private const val PLACES = """
    SELECT id, id AS task, COALESCE(internalWeight, priority) AS weight, vruntime FROM tasks
    UNION ALL
    SELECT m.id AS id, m.taskId AS task, COALESCE(t.internalWeight, t.priority) AS weight, m.vruntime AS vruntime
    FROM task_memberships AS m JOIN tasks AS t ON t.id = m.taskId"""

/** The only door to the VRT of tasks and hardlinks and to the moves. For [VrtAccount] alone. */
@Dao
interface VrtDao {
    @Query(PLACES)
    fun watch(): Flow<List<PlaceRow>>

    @Query(PLACES)
    suspend fun places(): List<PlaceRow>

    /** SQLite takes `weight` from the row with the highest `at`. */
    @Query("SELECT place, COUNT(*) AS moves, TOTAL(shift) AS shift, MAX(at) AS lastAt, weight FROM vrt_move GROUP BY place")
    suspend fun moves(): List<MovesRow>

    @Query("SELECT * FROM vrt_move WHERE place IN (:places)")
    suspend fun movesOf(places: List<String>): List<VrtMoveRow>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(moves: List<VrtMoveRow>)

    /** The runs of a task, or of everything that was in a group when it ran. */
    @Query("""SELECT taskId, `groups`, endEpoch AS endAt, durationSecs AS seconds FROM timeline_run
              WHERE taskId = :id OR instr(' ' || `groups` || ' ', ' ' || :id || ' ') > 0""")
    suspend fun runsOf(id: String): List<EndedRun>

    @Query("SELECT taskId, `groups`, endEpoch AS endAt, durationSecs AS seconds FROM timeline_run")
    suspend fun allRuns(): List<EndedRun>

    @Query("UPDATE tasks SET vruntime = :vrt WHERE id = :id")
    suspend fun setTask(id: String, vrt: Double)

    @Query("UPDATE task_memberships SET vruntime = :vrt WHERE id = :id")
    suspend fun setHardlink(id: String, vrt: Double)

    /** Moves of places that are gone for a long time; a younger one may only be ahead of its task in the sync. */
    @Query("DELETE FROM vrt_move WHERE at < :before AND place NOT IN (SELECT id FROM tasks) AND place NOT IN (SELECT id FROM task_memberships)")
    suspend fun forgetGone(before: Long)
}
