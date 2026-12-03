package com.eevdf.capabilities.taskwake

import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.taskstorage.scheduling.RtScheduler
import com.eevdf.kernel.eventbus.ClassWakeCause

/**
 * Works out WHEN a deadline or realtime task is going to become runnable, so one AlarmManager entry can
 * wake the device for it (see [ClassWakeScheduler]). Nothing here is stored: the tasks are the source of
 * truth and the plan is recomputed from them whenever they change.
 *
 * Three kinds of transition are planned:
 *  • RT_WINDOW_OPENED  — the next time a realtime task's activation window opens (closing is not a wake);
 *  • DL_PERIOD_STARTED — the next deadline-period boundary of a deadline task whose accounting has started;
 *  • SLEEP_EXPIRED     — when a sleeping deadline/realtime task, or a sleeping group holding one, wakes.
 *    This one only sets the alarm's time: the wake itself is done by the repository, which then announces
 *    the tasks it made runnable on the bus, so the planner never announces it.
 *
 * Completed tasks never transition. A task that is itself asleep, or sits under a sleeping group, has no
 * RT / DL transition until it wakes: it is hidden, so it could not preempt anything anyway.
 */
internal object ClassWakePlanner {

    data class Transition(val atMs: Long, val taskId: String, val cause: ClassWakeCause)

    /**
     * Each task's NEXT transition strictly after [afterMs], earliest first. [tasks] must include sleeping
     * tasks (`TaskRepository.getNotCompletedTasksSync`). [nextRtOpen] is injectable so the arithmetic can be
     * tested without a wall clock.
     */
    fun transitionsAfter(
        tasks: List<Task>,
        afterMs: Long,
        nextRtOpen: (Task, Long) -> Long? = ::nextRtOpenAfter,
    ): List<Transition> {
        val live = tasks.filter { !it.isCompleted }
        val byParent = live.groupBy { it.parentId }
        val byId = live.associateBy { it.id }
        val out = ArrayList<Transition>()
        for (t in live) {
            if (t.isAsleep) {
                if (t.sleepUntilEpoch > afterMs && holdsClassTask(t, byParent)) {
                    out += Transition(t.sleepUntilEpoch, t.id, ClassWakeCause.SLEEP_EXPIRED)
                }
                continue
            }
            if (t.isGroup || hasAsleepAncestor(t, byId)) continue        // hidden until its group wakes; that wake is planned above
            when (t.schedulerClass) {
                ClassWakeRules.RT ->
                    if (t.isRtConfigured) nextRtOpen(t, afterMs)?.let { out += Transition(onTheSecond(it, afterMs), t.id, ClassWakeCause.RT_WINDOW_OPENED) }
                ClassWakeRules.DL ->
                    if (t.isDlConfigured) {
                        ClassWakeRules.nextDlBoundary(t.dlPeriodStartEpoch, t.dlEffectivePeriodSeconds, afterMs)
                            ?.let { out += Transition(it, t.id, ClassWakeCause.DL_PERIOD_STARTED) }
                    }
            }
        }
        return out.sortedBy { it.atMs }
    }

    /** The instant the next alarm should fire, or null when nothing is going to transition. */
    fun nextAlarmAt(
        tasks: List<Task>,
        nowMs: Long,
        nextRtOpen: (Task, Long) -> Long? = ::nextRtOpenAfter,
    ): Long? = transitionsAfter(tasks, nowMs, nextRtOpen).firstOrNull()?.atMs

    /**
     * The transitions that an alarm planned for [targetMs] stands for, fired at [nowMs]: everything whose time
     * falls in [targetMs, nowMs]. A late alarm (Doze, a slow ROM) so still reports each one, in order.
     */
    fun due(
        tasks: List<Task>,
        targetMs: Long,
        nowMs: Long,
        nextRtOpen: (Task, Long) -> Long? = ::nextRtOpenAfter,
    ): List<Transition> =
        transitionsAfter(tasks, targetMs - 1L, nextRtOpen).filter { it.atMs <= nowMs }

    /**
     * A window opens on a whole second of the wall clock, but [RtScheduler] counts whole seconds from "now", so
     * its answer lands up to 999 ms after the real opening. Planned like that, the alarm would fire late and the
     * lookup made 1 ms before its target would already find the window open and report nothing. Rounding down
     * to the second gives the real opening — kept only if it is still after [afterMs].
     */
    private fun onTheSecond(atMs: Long, afterMs: Long): Long {
        val floored = atMs - atMs % 1_000L
        return if (floored > afterMs) floored else atMs
    }

    private fun hasAsleepAncestor(t: Task, byId: Map<String, Task>): Boolean {
        val seen = HashSet<String>()
        var p = t.parentId?.let { byId[it] }
        while (p != null && seen.add(p.id)) {
            if (p.isAsleep) return true
            p = p.parentId?.let { byId[it] }
        }
        return false
    }

    /** True when [t], or anything under it, is a deadline / realtime leaf — a sleeping group is worth an alarm only then. */
    private fun holdsClassTask(t: Task, byParent: Map<String?, List<Task>>): Boolean {
        val seen = HashSet<String>()
        fun walk(x: Task): Boolean {
            if (!seen.add(x.id)) return false
            if (!x.isGroup && ClassWakeRules.isClassWakeClass(x.schedulerClass)) return true
            return byParent[x.id].orEmpty().any { walk(it) }
        }
        return walk(t)
    }

    /**
     * When [task]'s realtime window next OPENS after [afterMs]. While the window is open that is the first
     * opening after it closes, so an open window is not reported as a fresh transition.
     */
    fun nextRtOpenAfter(task: Task, afterMs: Long): Long? {
        val from = if (RtScheduler.isRtWindowActive(task, afterMs)) {
            afterMs + RtScheduler.nextDeactivationMs(task, afterMs) + 1_000L
        } else {
            afterMs
        }
        val wait = RtScheduler.nextActivationMs(task, from)
        return if (wait == Long.MAX_VALUE || wait < 0L) null else from + wait
    }
}
