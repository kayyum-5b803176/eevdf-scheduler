package com.eevdf.capabilities.taskstorage

import com.eevdf.capabilities.taskstorage.scheduling.PlacedTasks

/**
 * The three columns of `tasks` that are a CACHE of what the EEVDF scheduler
 * works out from the others (`lag`, `eligibleTime`, `virtualDeadline`).
 *
 * Used as a Room "partial entity" so they can be rewritten without touching
 * any other column of the row — see [TaskDao.updateScheduleCache]. Multi-user
 * sync deliberately does not share these columns (they would otherwise be
 * rewritten on every pause for every task); each user recomputes its own after
 * a sync via [OrderKeeper].
 */
data class ScheduleCache(
    val id: String,
    val lag: Double,
    val eligibleTime: Double,
    val virtualDeadline: Double,
)

/**
 * Recomputes the three columns and stores the ones that changed: only those, all in ONE save. The only way they are written (7.78.1): one
 * full-row save per task told the lists "tasks changed" once for every task, about a second of work after each Stop with 341 tasks.
 */
internal class OrderKeeper(private val dao: TaskDao, private val hardlinks: TaskMembershipDao, private val placed: PlacedTasks, private val sleep: SleepAsker, private val fair: FairAsker) {

    /** All tasks that are awake and not finished. A sleeping one is not in the pool and would skew the average, so nothing is stored when it is not known who sleeps. */
    suspend fun settle(): Int = sleep.awake(dao.getActiveTasksSync(), hardlinks.getAllSync())?.let { settle(it) } ?: 0

    /** The columns of those of [shown] whose home is shown, in the objects too. Returns how many changed. */
    suspend fun settle(shown: List<Task>): Int {
        val tasks = placed.atHome(shown, hardlinks.getAllSync())
        val before = tasks.associate { it.id to Triple(it.lag, it.eligibleTime, it.virtualDeadline) }
        if (!fair.recalculate(tasks)) return 0
        val changed = tasks
            .filter { before[it.id] != Triple(it.lag, it.eligibleTime, it.virtualDeadline) }
            .map { ScheduleCache(it.id, it.lag, it.eligibleTime, it.virtualDeadline) }
        if (changed.isNotEmpty()) dao.updateScheduleCache(changed)
        return changed.size
    }
}
