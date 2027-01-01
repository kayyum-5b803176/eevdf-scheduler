package com.eevdf.capabilities.taskstorage.scheduling

import com.eevdf.capabilities.taskscheduling.SchedTask
import com.eevdf.capabilities.taskscheduling.Effort
import com.eevdf.capabilities.taskscheduling.FairnessAnswer
import com.eevdf.capabilities.taskscheduling.FairnessQuestion
import com.eevdf.capabilities.taskscheduling.LoadAnswer
import com.eevdf.capabilities.taskscheduling.LoadQuestion
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.taskstorage.TaskMembership

/** The task as the boxes of task-scheduling see it. */
fun Task.toSched(): SchedTask = SchedTask(
    id = id, parentId = parentId, isGroup = isGroup, isCompleted = isCompleted,
    isRunning = isRunning, priority = priority, internalWeight = internalWeight,
    pinnedShare = pinnedShare, timeSliceSeconds = timeSliceSeconds, vruntime = vruntime,
    eligibleTime = eligibleTime, virtualDeadline = virtualDeadline, lag = lag,
    totalRunTime = totalRunTime, runCount = runCount, schedulerClass = schedulerClass,
)

data class SchedulerStats(
    val totalTasks: Int,
    val activeTasks: Int,
    val completedTasks: Int,
    /** 1 when all had the same; null when the shares box did not answer. */
    val fairnessScore: Double?,
    /** The load of all tasks together; null when the load box did not answer. */
    val systemLoad: Double?,
)

/** The list that the boxes see, and the figures of the status bar. The rules themselves are in task-scheduling's boxes (7.98.8). */
object EEVDFScheduler {

    /**
     * @param nowMs Sampled once by the caller (kernel rule 1) and passed in
     * explicitly — not read here, so a stats snapshot never disagrees with
     * whatever "now" the caller's own decision was based on.
     * @param loadOf the load box's answer.
     * @param fairnessOf the shares box's answer.
     */
    fun getStats(
        tasks: List<Task>,
        groupsEnabled: Boolean = false,
        runningId: String? = null,
        runningEffort: Effort? = null,
        nowMs: Long,
        loadOf: (LoadQuestion) -> LoadAnswer,
        fairnessOf: (FairnessQuestion) -> FairnessAnswer,
    ): SchedulerStats {
        val active = tasks.filter { !it.isCompleted }
        val completed = tasks.filter { it.isCompleted }
        // The load of all tasks together, as it is now.
        val loads = tasks.map { loadOf(it.loadQuestion(nowMs, if (it.id == runningId) runningEffort ?: Effort.even(it.loadFactor) else null)) }
        val load = if (loads.all { it.known }) loads.sumOf { it.shown } else null
        return SchedulerStats(
            totalTasks = tasks.size,
            activeTasks = if (groupsEnabled) countReachableLeaves(active) else active.size,
            completedTasks = completed.size,
            fairnessScore = fairnessOf(FairnessQuestion(tasks.map { it.toSched() }, groupsEnabled)).let { if (it.known) it.score else null },
            systemLoad = load,
        )
    }

    private fun countReachableLeaves(active: List<Task>): Int {
        val map = active.associateBy { it.id }
        fun chainAllGroups(t: Task): Boolean {
            val p = t.parentId ?: return true
            val parent = map[p] ?: return true
            return parent.isGroup && chainAllGroups(parent)
        }
        return active.count { !it.isGroup && chainAllGroups(it) }
    }
}
