package com.eevdf.capabilities.taskwake

import com.eevdf.capabilities.taskscheduling.RealtimeAnswer
import com.eevdf.capabilities.taskscheduling.RealtimeState
import com.eevdf.capabilities.taskscheduling.DeadlineAnswer
import com.eevdf.capabilities.taskstorage.Task

/**
 * Pure rules of the class END alert: a deadline task whose runtime budget is spent, or a realtime task whose
 * window closes, WHILE that task — or a task inside it, at any depth — is running. No Android, no clock of its
 * own, no database; the caller passes every fact in.
 *
 * Only what is running can end:
 *  • a deadline budget is used up by running, so it ends at `run start + the budget left when the run began`
 *    (run time is credited when the run stops, so the stored budget is still the one from the start). A budget that
 *    was already spent when the run began, or that would outlast the period, never ends during this run;
 *  • a realtime window ends at its closing instant, rounded as [ClassWakePlanner.nextCloseAfter] does so a look
 *    at that moment finds it closed.
 *
 * A class task that merely closes or is spent while nothing of it runs is NOT reported: [endsFor] starts from the
 * running task and walks up, so there is nothing to alert about and nothing to pause.
 */
internal object ClassEndRules {

    enum class Kind { DL_BUDGET_SPENT, RT_WINDOW_CLOSED }

    /** [taskId] is the DEADLINE / REALTIME task (or group) that ended, not the running leaf. */
    data class End(val taskId: String, val kind: Kind, val atMs: Long)

    /**
     * The upcoming ends of the run that began at [runStartMs]: one per deadline / realtime task on the path from
     * [runningTaskId] up to the root whose alert is on. [tasks] are the visible (awake, not finished) tasks. Earliest first.
     * [nextRtClose] is injectable so the arithmetic can be tested without a wall clock.
     */
    fun endsFor(
        tasks: List<Task>,
        runningTaskId: String?,
        runStartMs: Long,
        nowMs: Long,
        dlEnabled: Boolean,
        rtEnabled: Boolean,
        nextRtClose: (Task, Long) -> Long?,
        deadlineOf: (Task, Long) -> DeadlineAnswer,
        realtimeOf: (Task, Long) -> RealtimeAnswer,
    ): List<End> {
        if (runningTaskId == null || runStartMs <= 0L || (!dlEnabled && !rtEnabled)) return emptyList()
        val byId = tasks.associateBy { it.id }
        val out = ArrayList<End>()
        val seen = HashSet<String>()
        var x: Task? = byId[runningTaskId]
        while (x != null && seen.add(x.id)) {
            if (dlEnabled && x.schedulerClass == ClassWakeRules.DL && x.isDlConfigured) dlEnd(deadlineOf(x, runStartMs), runStartMs)?.let { out += End(x.id, Kind.DL_BUDGET_SPENT, it) }
            if (rtEnabled && x.schedulerClass == ClassWakeRules.RT && x.isRtConfigured && realtimeOf(x, nowMs).state == RealtimeState.OPEN) {
                nextRtClose(x, nowMs)?.let { at -> out += End(x.id, Kind.RT_WINDOW_CLOSED, onTheNextSecond(at, nowMs)) }
            }
            x = x.parentId?.let { byId[it] }
        }
        return out.sortedBy { it.atMs }
    }

    /** When a budget is used up if its task runs from [runStartMs] without stopping; null when it never is during this run. [deadline]: as it was at the start. */
    fun dlEnd(deadline: DeadlineAnswer, runStartMs: Long): Long? {
        val left = deadline.leftSeconds
        if (left <= 0L) return null                                     // already spent when the run began: nothing is "used up" now
        val spentAt = runStartMs + left * 1_000L
        val replenished = deadline.nextPeriodAt
        return if (replenished > 0L && spentAt >= replenished) null else spentAt     // null: the budget is replenished first
    }

    /** A closing is looked at a second past it, on the whole second, so the window is found closed. */
    private fun onTheNextSecond(atMs: Long, nowMs: Long): Long = maxOf(atMs - atMs % 1_000L + 1_000L, nowMs + 1L)

    /** The card's title for an end of [kind]. */
    fun titleText(kind: Kind): String = when (kind) {
        Kind.DL_BUDGET_SPENT -> "Deadline budget spent"
        Kind.RT_WINDOW_CLOSED -> "Realtime window closed"
    }

    /** The card's second line: what ended, and what is running. */
    fun subtitleText(kind: Kind, classTaskName: String, runningTaskName: String, runningIsClassTask: Boolean): String {
        val what = if (kind == Kind.DL_BUDGET_SPENT) "budget used up" else "window ended"
        return if (runningIsClassTask) "$what · \"$classTaskName\" is still running" else "$what · \"$runningTaskName\" is running"
    }
}
