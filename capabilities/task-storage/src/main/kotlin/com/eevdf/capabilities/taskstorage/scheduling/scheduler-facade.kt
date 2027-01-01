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

/** Prefix marking a synthetic id built by [EEVDFScheduler.withMemberships] — never a real Task.id. */
const val MEMBERSHIP_SYNTHETIC_PREFIX = "membership:"

/** The list that the boxes see, and the figures of the status bar. The rules themselves are in task-scheduling's boxes (7.98.8). */
object EEVDFScheduler {

    /**
     * Builds an "effective" task list for scheduling/share computation: every
     * real [tasks] entry, PLUS one synthetic [Task] copy per hardlink
     * placement in [memberships] — each a full stand-in for its real task,
     * with `id` swapped to a synthetic, prefixed value, `parentId` set to the
     * placement's [TaskMembership.groupId], and `vruntime` swapped for this
     * placement's own — the one thing that's genuinely placement-relative
     * (see [TaskMembership] doc comment).
     *
     * Deliberately does NOT touch `totalRunTime`/`runCount` — those are
     * shared, lifetime statistics that live on the real task and must read
     * the same everywhere; the `.copy()` below already carries them over
     * unmodified, which is exactly correct. Also does NOT touch
     * `eligibleTime`/`virtualDeadline`/`lag` — those are pure functions of
     * `vruntime` plus the (already-shared, already-correct) `weight`/
     * `timeSliceSeconds` on the copy, and get recomputed fresh internally by
     * the fair box before anything uses
     * them; whatever stale values ride along on the copy are discarded before
     * they could matter.
     *
     * This lets a hardlinked task compete as a genuine child in TWO (or more)
     * different parents' pools at once without any change to the pure EEVDF
     * core: the boxes only ever see a
     * flat `List<Task>` shaped by `parentId` — they cannot tell a synthetic
     * membership entry apart from a real one, which is exactly the point.
     *
     * Callers that persist results back must recognise
     * [MEMBERSHIP_SYNTHETIC_PREFIX] and write them onto the [TaskMembership]
     * row's `vruntime` (via `id.removePrefix(...)`), never onto a real [Task]
     * row and never onto any field but `vruntime` — see
     * [com.eevdf.capabilities.taskstorage.TaskRepository.creditMembershipRun].
     *
     * Scope note: if the hardlinked task is itself a GROUP, its real children
     * are still looked up by its REAL id elsewhere (list building) — this
     * function does not attempt to also give those grandchildren a synthetic
     * membership-relative identity. The group's own placement-specific weight
     * competes correctly; composing a full nested subtree through multiple
     * simultaneous parents is out of scope for v1.
     */
    fun withMemberships(tasks: List<Task>, memberships: List<TaskMembership>): List<Task> {
        if (memberships.isEmpty()) return tasks
        val byTaskId = tasks.associateBy { it.id }
        val synthetic = memberships.mapNotNull { m ->
            val real = byTaskId[m.taskId] ?: return@mapNotNull null
            real.copy(
                id       = MEMBERSHIP_SYNTHETIC_PREFIX + m.id,
                parentId = m.groupId,
                vruntime = m.vruntime,
            )
        }
        return tasks + synthetic
    }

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
