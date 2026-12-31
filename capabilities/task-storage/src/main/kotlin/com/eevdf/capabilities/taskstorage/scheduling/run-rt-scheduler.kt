package com.eevdf.capabilities.taskstorage.scheduling

import android.content.SharedPreferences
import com.eevdf.capabilities.taskstorage.Task
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Injectable, stateless wrapper over the [RtScheduler] `object` (SCHED_FIFO /
 * SCHED_RR realtime-window logic). Delegates 1:1; behavior is unchanged. RR
 * round-robin position is still persisted in the caller-supplied
 * [SharedPreferences], exactly as before — this class adds no state of its own.
 */
@Singleton
class RtSchedulerService @Inject constructor() {

    fun isRtWindowActive(task: Task, nowMs: Long): Boolean =
        RtScheduler.isRtWindowActive(task, nowMs)

    fun nextActivationMs(task: Task, nowMs: Long): Long =
        RtScheduler.nextActivationMs(task, nowMs)

    fun nextDeactivationMs(task: Task, nowMs: Long): Long =
        RtScheduler.nextDeactivationMs(task, nowMs)

    fun nextResortMs(tasks: List<Task>, nowMs: Long): Long =
        RtScheduler.nextResortMs(tasks, nowMs)

    fun pickRrTask(
        activeTasks: List<Task>,
        prefs: SharedPreferences,
        nowMs: Long,
    ): Task? = RtScheduler.pickRrTask(activeTasks, prefs, nowMs)

    fun advanceRrIndex(prefs: SharedPreferences, cohortSize: Int) =
        RtScheduler.advanceRrIndex(prefs, cohortSize)

    fun clearRrState(prefs: SharedPreferences) =
        RtScheduler.clearRrState(prefs)

    fun hasActiveRtDescendant(
        task: Task, allTasks: List<Task>, nowMs: Long,
    ): Boolean = RtScheduler.hasActiveRtDescendant(task, allTasks, nowMs)

    fun minRtUrgency(task: Task, allTasks: List<Task>): Long =
        RtScheduler.minRtUrgency(task, allTasks)
}
