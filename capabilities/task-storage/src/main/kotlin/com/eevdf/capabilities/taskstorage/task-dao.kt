package com.eevdf.capabilities.taskstorage

import androidx.lifecycle.LiveData
import androidx.room.*
import com.eevdf.capabilities.taskstorage.Task

private const val COUNTED = "id, totalRunTime, runCount, quotaPeriodStartEpoch, quotaUsedSeconds, dlPeriodStartEpoch, dlRuntimeUsedSeconds, " +
    "vruntime, eligibleTime, virtualDeadline, lag, loadAverage, loadLastUpdateEpoch, loadAvgCognitive, loadLastUpdateCognitive, loadAvgPhysical, loadLastUpdatePhysical, loadAvgEmotional, loadLastUpdateEmotional"

@Dao
abstract class TaskDao {
    // An abstract class rather than an interface so [update] / [updateAll] can be real, transactional
    // methods: every full-row write goes through them, and they are what keep a task's identity safe
    // (see update). Room generates the implementation either way; callers are unaffected.

    @Query("SELECT * FROM tasks ORDER BY virtualDeadline ASC, priority DESC")
    abstract fun getAllTasks(): LiveData<List<Task>>

    @Query("SELECT * FROM tasks WHERE isCompleted = 0 ORDER BY virtualDeadline ASC")
    abstract fun getActiveTasks(): LiveData<List<Task>>

    @Query("SELECT * FROM tasks WHERE isCompleted = 1 ORDER BY createdAt DESC")
    abstract fun getCompletedTasks(): LiveData<List<Task>>

    /** Suspend/sync variant of [getCompletedTasks] — used by
     *  TaskRepository.clearCompleted() to run per-task deleteOrPromote instead
     *  of a single bulk DELETE, so a completed task with a surviving hardlink
     *  placement elsewhere is promoted rather than destroyed outright. */
    @Query("SELECT * FROM tasks WHERE isCompleted = 1")
    abstract suspend fun getCompletedTasksSync(): List<Task>

    @Query("SELECT * FROM tasks WHERE id = :id")
    abstract suspend fun getTaskById(id: String): Task?

    /** First non-completed task matching the given name — used as a restart
     *  fallback when the in-memory expired task is gone (e.g. process death). */
    @Query("SELECT * FROM tasks WHERE isCompleted = 0 AND name = :name LIMIT 1")
    abstract suspend fun getActiveTaskByName(name: String): Task?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insert(task: Task)

    /**
     * The raw full-row write, for [update] only — do NOT call this directly: it would write the
     * caller's identity as it is. (Room needs it to be a plain abstract member of the DAO.)
     */
    @Update
    abstract suspend fun updateRow(task: Task)

    /** The raw batch write, for [updateAll] only — do NOT call this directly (see [updateRow]). */
    @Update
    abstract suspend fun updateAllRows(tasks: List<Task>)

    /**
     * Full-row update of [task] — that can NEVER change its identity.
     *
     * Many callers write a whole row from an in-memory copy that may be old: the run timer keeps
     * its own copy of the running task, the interrupt assignment copies the edited task, the
     * schedule refresh reads rows and writes them back a moment later. Before this guard any of
     * them could put a task's PREVIOUS identity back right after the person changed it, which is
     * why an identity "would not stick" on some tasks and groups however often it was changed.
     *
     * So the identity stored in the database is read and kept here, in the same transaction as the
     * write (and stamped onto [task], so the caller's own object is current too). The identity is
     * changed only by the dedicated column writes — [setIdentity], and an insert.
     *
     * The counted numbers are kept the same way (totals 7.73.0, used quota and deadline budget 7.95.0, load 7.96.1, VRT 7.97.0): only the `account/` folder writes them, and [OrderKeeper] what follows from the VRT, so
     * neither an old copy of the row nor a new feature can change them. The start of the deadline period is the person's to set too
     * (Sync on the edit page), and that is always later than the stored one: a new period, with nothing used yet.
     */
    @Transaction
    open suspend fun update(task: Task) {
        getIdentityOf(task.id)?.let { task.identity = it }
        getCountedOf(task.id)?.keepIn(task)
        updateRow(task)
    }

    /** Batch-updates multiple tasks in a single transaction — used for weight sync. Identity kept, as in [update]. */
    @Transaction
    open suspend fun updateAll(tasks: List<Task>) {
        if (tasks.isEmpty()) return
        val stored = getIdentityRows().associate { it.id to it.identity }
        val counted = getCounted().associateBy { it.id }
        tasks.forEach { t ->
            stored[t.id]?.let { t.identity = it }
            counted[t.id]?.keepIn(t)
        }
        updateAllRows(tasks)
    }

    @Query("SELECT $COUNTED FROM tasks WHERE id = :id")
    abstract suspend fun getCountedOf(id: String): TaskCounted?

    @Query("SELECT $COUNTED FROM tasks")
    abstract suspend fun getCounted(): List<TaskCounted>

    @Query("SELECT id, totalRunTime, runCount FROM tasks")
    abstract suspend fun getTotals(): List<TaskTotals>

    @Delete
    abstract suspend fun delete(task: Task)

    @Query("DELETE FROM tasks WHERE isCompleted = 1")
    abstract suspend fun clearCompleted()

    @Query("UPDATE tasks SET isRunning = 0")
    abstract suspend fun stopAllRunning()

    @Query("SELECT * FROM tasks WHERE isCompleted = 0")
    abstract suspend fun getActiveTasksSync(): List<Task>

    /**
     * Rewrites ONLY the scheduler's cached columns, for every item in one
     * transaction (Room wraps a list update in one). A partial entity, so no
     * other column is touched and a concurrent edit of the same row is not
     * overwritten with a stale copy, which a full-row [update] would do.
     */
    @Update(entity = Task::class)
    abstract suspend fun updateScheduleCache(items: List<ScheduleCache>)

    /** All non-completed tasks whose parent is the given id (or root if null). */
    @Query("SELECT * FROM tasks WHERE isCompleted = 0 AND parentId IS :parentId")
    abstract suspend fun getChildrenOf(parentId: String?): List<Task>

    /** As [getChildrenOf], the finished ones too: what goes when the group is deleted. */
    @Query("SELECT * FROM tasks WHERE parentId = :parentId")
    abstract suspend fun getAllChildrenOf(parentId: String): List<Task>

    /** All group tasks (containers) that are not completed. */
    @Query("SELECT * FROM tasks WHERE isGroup = 1 AND isCompleted = 0 ORDER BY name ASC")
    abstract fun getActiveGroups(): LiveData<List<Task>>

    /** Returns the task/group flagged as interrupt for slot A, or null if none assigned. */
    @Query("SELECT * FROM tasks WHERE isInterrupt = 1 AND interruptSlot = 'A' AND isCompleted = 0 LIMIT 1")
    abstract suspend fun getInterruptTask(): Task?

    /** Returns the task/group flagged as interrupt for slot B, or null if none assigned. */
    @Query("SELECT * FROM tasks WHERE isInterrupt = 1 AND interruptSlot = 'B' AND isCompleted = 0 LIMIT 1")
    abstract suspend fun getInterruptTaskB(): Task?

    /** Returns the task/group flagged as interrupt, or null if none assigned. */
    @Query("SELECT * FROM tasks WHERE isInterrupt = 1 AND isCompleted = 0 LIMIT 1")
    abstract suspend fun getAnyInterruptTask(): Task?

    /** Returns the task currently running with a live epoch anchor, or null.
     *  startTimeEpoch > 0 is the canonical "timer is active" signal — isRunning
     *  alone is insufficient because a crash could leave isRunning=1 with
     *  startTimeEpoch=0 (migration step 4 cleans existing data; this guards future). */
    @Query("SELECT * FROM tasks WHERE isRunning = 1 AND startTimeEpoch > 0 LIMIT 1")
    abstract suspend fun getRunningTask(): Task?

    /** Clears the interrupt flag on all tasks (used before setting a new one). */
    @Query("UPDATE tasks SET isInterrupt = 0")
    abstract suspend fun clearAllInterrupts()

    /** Clears the interrupt flag only on tasks in the given slot. */
    @Query("UPDATE tasks SET isInterrupt = 0 WHERE interruptSlot = :slot")
    abstract suspend fun clearInterruptsForSlot(slot: String)

    // ── Sleep / wake ──────────────────────────────────────────────────────────
    //
    // Column-targeted writes on purpose: sleeping a task must never rewrite the
    // rest of the row from a possibly-stale in-memory copy (the running timer
    // keeps its own copy), and a wake must never resurrect old values.

    /** Puts [id] to sleep until [untilEpochMs], remembering the [lag] it slept with. */
    @Query("UPDATE tasks SET sleepUntilEpoch = :untilEpochMs, sleepLag = :lag WHERE id = :id")
    abstract suspend fun setSleep(id: String, untilEpochMs: Long, lag: Double)

    /** Wakes [id]: clears the sleep state. Where it stands in line is the account's ([moveVrt]). */
    @Query("UPDATE tasks SET sleepUntilEpoch = 0, sleepLag = 0.0 WHERE id = :id")
    abstract suspend fun wake(id: String)

    // ── Semaphore ─────────────────────────────────────────────────────────────
    //
    // Column-targeted for the same reason as sleep: a slot change must never
    // rewrite the rest of the row from a possibly-stale in-memory copy.

    /** Sets [id]'s slot state: held or waiting, with its arrival stamp (0 = none). */
    @Query("UPDATE tasks SET semaphoreHeld = :held, semaphoreQueuedAt = :queuedAt WHERE id = :id")
    abstract suspend fun setSemaphoreSlot(id: String, held: Boolean, queuedAt: Long)

    /** Forgets every slot of [parentId]'s children — the semaphore was switched off. */
    @Query("UPDATE tasks SET semaphoreHeld = 0, semaphoreQueuedAt = 0 WHERE parentId = :parentId")
    abstract suspend fun resetSemaphoreChildren(parentId: String)

    // ── Backup / Restore ──────────────────────────────────────────────────────

    /** Returns every task (active + completed) for full backup. */
    @Query("SELECT * FROM tasks ORDER BY createdAt ASC")
    abstract suspend fun getAllTasksForBackup(): List<Task>

    /** All tasks for stats — every row, no filter. */
    @Query("SELECT * FROM tasks ORDER BY totalRunTime DESC")
    abstract suspend fun getAllTasksForStats(): List<Task>

    /** Delete everything — used before restoring a backup. */
    @Query("DELETE FROM tasks")
    abstract suspend fun deleteAllTasks()

    // ── Identity (kind:id) — see IdentityRules ───────────────────────────────

    /** The identity stored for [id], or null if there is no such task. */
    @Query("SELECT identity FROM tasks WHERE id = :id")
    abstract suspend fun getIdentityOf(id: String): String?

    /** Every task's stored identity except [excludeId]'s own — the "taken" set for allocation. */
    @Query("SELECT identity FROM tasks WHERE id != :excludeId")
    abstract suspend fun getIdentitiesExcept(excludeId: String): List<String>

    /** Every task's identity, oldest first — the order [IdentityRules.repair] needs. */
    @Query("SELECT id, identity FROM tasks ORDER BY createdAt ASC, rowid ASC")
    abstract suspend fun getIdentityRows(): List<IdentityRow>

    /**
     * Rewrites ONLY the identity column. A column-targeted write, so a concurrent
     * edit of the same row is never overwritten with a stale full-row copy.
     */
    @Query("UPDATE tasks SET identity = :identity WHERE id = :id")
    abstract suspend fun setIdentity(id: String, identity: String)
}

/** The counted numbers of a task as they are stored. */
data class TaskCounted(
    val id: String, val totalRunTime: Long, val runCount: Int, val quotaPeriodStartEpoch: Long, val quotaUsedSeconds: Long,
    val dlPeriodStartEpoch: Long, val dlRuntimeUsedSeconds: Long,
    val vruntime: Double, val eligibleTime: Double, val virtualDeadline: Double, val lag: Double,
    val loadAverage: Double, val loadLastUpdateEpoch: Long, val loadAvgCognitive: Double, val loadLastUpdateCognitive: Long,
    val loadAvgPhysical: Double, val loadLastUpdatePhysical: Long, val loadAvgEmotional: Double, val loadLastUpdateEmotional: Long,
) {
    /** Puts them into [task], which is about to be written. */
    internal fun keepIn(task: Task) {
        task.totalRunTime = totalRunTime
        task.runCount = runCount
        task.quotaPeriodStartEpoch = quotaPeriodStartEpoch
        task.quotaUsedSeconds = quotaUsedSeconds
        task.vruntime = vruntime
        task.eligibleTime = eligibleTime
        task.virtualDeadline = virtualDeadline
        task.lag = lag
        task.loadAverage = loadAverage
        task.loadLastUpdateEpoch = loadLastUpdateEpoch
        task.loadAvgCognitive = loadAvgCognitive
        task.loadLastUpdateCognitive = loadLastUpdateCognitive
        task.loadAvgPhysical = loadAvgPhysical
        task.loadLastUpdatePhysical = loadLastUpdatePhysical
        task.loadAvgEmotional = loadAvgEmotional
        task.loadLastUpdateEmotional = loadLastUpdateEmotional
        val newPeriod = task.dlPeriodStartEpoch > dlPeriodStartEpoch
        if (!newPeriod) task.dlPeriodStartEpoch = dlPeriodStartEpoch
        task.dlRuntimeUsedSeconds = if (newPeriod) 0L else dlRuntimeUsedSeconds
    }
}
