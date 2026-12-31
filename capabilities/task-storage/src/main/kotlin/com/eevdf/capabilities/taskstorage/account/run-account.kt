package com.eevdf.capabilities.taskstorage

import android.util.Log
import androidx.room.withTransaction
import com.eevdf.capabilities.runhistory.TimelineRun
import com.eevdf.capabilities.taskscheduling.DeadlineRuns
import com.eevdf.capabilities.taskscheduling.DeadlineUse
import com.eevdf.capabilities.taskscheduling.Effort
import com.eevdf.capabilities.taskscheduling.Load
import com.eevdf.capabilities.taskscheduling.LoadAnswer
import com.eevdf.capabilities.taskscheduling.LoadQuestion
import com.eevdf.capabilities.taskscheduling.QuotaRuns
import com.eevdf.capabilities.taskscheduling.QuotaUse
import com.eevdf.capabilities.taskscheduling.RunEnd
import com.eevdf.kernel.network.Line

/**
 * Keeps the counted numbers of the tasks (7.95.0): total time and run count, used quota, used deadline budget, load. One job, one writer.
 *
 * The truth is the runs, which come from the Start and Stop presses ([TimelineLedger]); a number here is only their result. So it does not
 * matter who caused a change (a timer, a notice, the closed app, another device, the edit page, a restore), nobody has to report a run,
 * and a number that was damaged is put right the next time the table changes.
 *
 * How much a run uses up is not decided here: those rules are task-scheduling's (the quota box, the deadline box, the load box).
 *
 * All of it happens inside a save, and those come one after the other, so [settled] needs no lock.
 */
internal class RunAccount(
    private val db: TaskDatabase, private val quota: Line<QuotaRuns, QuotaUse>, private val deadline: Line<DeadlineRuns, DeadlineUse>,
    private val load: Line<LoadQuestion, LoadAnswer>,
) {

    private val dao = db.accountDao()

    /** The rows as they were left here. One that looks different has new settings, or somebody touched its numbers. */
    private val settled = HashMap<String, AccountRow>()

    fun watch() = dao.watch()

    /** Everything that follows from a look at the presses, in one save. */
    suspend fun write(work: FiguresWork) = db.withTransaction {
        for ((id, total) in work.totals) dao.setTotals(id, total.seconds, total.runs)
        settle(work.changed, work.everything)
        if (work.everything || work.changed.isNotEmpty()) settleLoads()
    }

    /** Works out every task whose row is not as it was left, and those of the [changed] runs. [everything]: all of them. */
    suspend fun settle(changed: Collection<TimelineRun> = emptyList(), everything: Boolean = false) = db.withTransaction {
        val touched = HashMap<String, TimelineRun>()   // the last changed run of each task and group
        for (run in changed.sortedBy { it.endEpoch }) for (id in run.groupIds + run.taskId) touched[id] = run
        val rows = dao.rows()
        for (row in rows) {
            if (everything || row.id in touched || settled[row.id] != row) {
                val now = settle(row, touched[row.id])
                if (now != null) settled[row.id] = now else settled.remove(row.id)
            }
        }
        settled.keys.retainAll(rows.mapTo(HashSet()) { it.id })
    }

    /** The load of a task is the one at the end of its last run. A task without a calculated run keeps what it has, and so does one whose load is not known. */
    private suspend fun settleLoads() = db.withTransaction {
        val stored = dao.storedLoads().associateBy { it.taskId }
        for (last in dao.lastLoads()) if (stored[last.taskId] != last && last.cognitive >= 0.0) {
            val end = load.ask(LoadQuestion(last.taskId, Load(last.endAt, Effort(last.cognitive, last.physical, last.emotional)), 0L, Effort.NONE, last.endAt))
            if (end.known) dao.setLoad(last.taskId, last.endAt, last.cognitive, last.physical, last.emotional, end.shown)
        }
    }

    /** The row with its right numbers, stored; null when a box did not answer: the stored use stays, and the next look asks again. */
    private suspend fun settle(row: AccountRow, lastChanged: TimelineRun?): AccountRow? {
        var known = true
        val runs = dao.runsOf(row.id).map { RunEnd(it.endAt, it.seconds) }
        var now = row
        if (row.quotaSeconds > 0) {
            val used = quota.ask(QuotaRuns(row.id, runs, row.quotaSeconds, row.quotaPeriodSeconds))
            known = used.known
            if (known) now = now.copy(quotaPeriodStartEpoch = used.at, quotaUsedSeconds = used.seconds)
            if (now != row) dao.setQuota(row.id, used.at, used.seconds)
        }
        val withQuota = now
        if (row.schedulerClass == "dl_sched_class" && row.dlRuntimeSeconds > 0 && row.dlDeadlineSeconds > 0) {
            // The first run after the budget was set opens the first period; until then it is full and has no period.
            val start = if (row.dlPeriodStartEpoch > 0) row.dlPeriodStartEpoch else lastChanged?.startEpoch ?: 0L
            val used = deadline.ask(DeadlineRuns(row.id, runs, row.dlRuntimeSeconds, row.dlDeadlineSeconds, row.dlPeriodSeconds, start))
            if (used.known) now = now.copy(dlPeriodStartEpoch = used.periodStart, dlRuntimeUsedSeconds = used.seconds) else known = false
            if (now != withQuota) dao.setDeadline(row.id, used.periodStart, used.seconds)
        }
        if (now != row) Log.i("Timeline", "account ${row.id}: quota ${row.quotaUsedSeconds} -> ${now.quotaUsedSeconds} s, budget ${row.dlRuntimeUsedSeconds} -> ${now.dlRuntimeUsedSeconds} s")
        return if (known) now else null
    }
}
