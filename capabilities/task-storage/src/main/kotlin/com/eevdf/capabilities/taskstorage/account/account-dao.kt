package com.eevdf.capabilities.taskstorage

import androidx.room.Dao
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** What the used numbers of a task are worked out from, and the numbers as they are stored now. */
data class AccountRow(
    val id: String,
    val quotaSeconds: Long, val quotaPeriodSeconds: Long, val quotaPeriodStartEpoch: Long, val quotaUsedSeconds: Long,
    val schedulerClass: String, val dlRuntimeSeconds: Long, val dlDeadlineSeconds: Long, val dlPeriodSeconds: Long,
    val dlPeriodStartEpoch: Long, val dlRuntimeUsedSeconds: Long,
)

private const val ROWS = """
    SELECT id, quotaSeconds, quotaPeriodSeconds, quotaPeriodStartEpoch, quotaUsedSeconds, schedulerClass, dlRuntimeSeconds,
           dlDeadlineSeconds, dlPeriodSeconds, dlPeriodStartEpoch, dlRuntimeUsedSeconds
    FROM tasks WHERE quotaSeconds > 0 OR (schedulerClass = 'dl_sched_class' AND dlRuntimeSeconds > 0 AND dlDeadlineSeconds > 0)"""

/**
 * The only door to the counted numbers of a task: total time, run count, used quota, used deadline budget. For [RunAccount] alone; the
 * architecture check stops the build when anyone else writes them, and every other write of a task's row leaves them as they are
 * ([TaskDao.update]).
 */
@Dao
interface AccountDao {

    /** Every task with a quota or a deadline budget, again whenever anything in the table changes, whoever changed it. */
    @Query(ROWS)
    fun watch(): Flow<List<AccountRow>>

    @Query(ROWS)
    suspend fun rows(): List<AccountRow>

    /**
     * The finished runs of a task, oldest first; for a group, those of everything in it. The calculated runs say which groups they belong
     * to. The history from before the shared beginning does not, so the tree as it is now decides.
     */
    @Query("""
        WITH RECURSIVE below(id) AS (SELECT :id UNION SELECT t.id FROM tasks AS t JOIN below ON t.parentId = below.id)
        SELECT endEpoch AS endAt, durationSecs AS seconds FROM timeline_run
        WHERE taskId = :id OR instr(' ' || `groups` || ' ', ' ' || :id || ' ') > 0
        UNION ALL
        SELECT startEpoch + durationSecs * 1000 AS endAt, durationSecs AS seconds FROM run_log
        WHERE taskId IN (SELECT id FROM below)
          AND startEpoch + durationSecs * 1000 <= (SELECT MIN(at) FROM presses WHERE action = 'BEGIN')
        ORDER BY endAt
    """)
    suspend fun runsOf(id: String): List<EndedRow>

    @Query("UPDATE tasks SET quotaPeriodStartEpoch = :at, quotaUsedSeconds = :seconds WHERE id = :id")
    suspend fun setQuota(id: String, at: Long, seconds: Long)

    @Query("UPDATE tasks SET dlPeriodStartEpoch = :start, dlRuntimeUsedSeconds = :seconds WHERE id = :id")
    suspend fun setDeadline(id: String, start: Long, seconds: Long)

    @Query("UPDATE tasks SET totalRunTime = :seconds, runCount = :runs WHERE id = :id")
    suspend fun setTotals(id: String, seconds: Long, runs: Int)
}

data class EndedRow(val endAt: Long, val seconds: Long)
