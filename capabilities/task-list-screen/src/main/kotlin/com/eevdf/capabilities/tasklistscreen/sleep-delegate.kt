package com.eevdf.capabilities.tasklistscreen

import androidx.lifecycle.viewModelScope
import com.eevdf.capabilities.tasklinks.PathStart
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.taskstorage.TaskDisplayItem
import com.eevdf.capabilities.tasklistscreen.output.formatQuota
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Task sleep / wake: the moon button, the wake pass, and the Sleep-tab list.
 *
 * What counts as asleep is the sleep box's (task-scheduling), how a wake is saved is task-storage's (TaskRepository.sleepTask /
 * wakeExpired); this delegate only drives them from the UI.
 *
 * There is deliberately no alarm: a sleeping task is hidden while its stored
 * wake time is ahead, and the wake pass runs from the foreground 1 s tick and
 * on resume. Nothing runs while the app is closed, so nothing can have moved —
 * placing the task when the app next looks gives the same result as placing it
 * at the exact expiry.
 */
internal class SleepDelegate(private val vm: TaskViewModel) {

    private val waking = AtomicBoolean(false)

    /**
     * Moon button. Awake → sleep for the task's saved sleep time; already asleep
     * (the Sleep tab's moon) → wake it now.
     */
    fun toggleSleep(task: Task) = vm.viewModelScope.launch {
        if (task.isAsleep) {
            if (!vm.repository.wakeNow(task.id)) { vm._toastMessage.postValue(NOT_NOW); return@launch }
            afterChange()
            vm._toastMessage.postValue("\"${task.name}\" woke up")
            return@launch
        }
        val seconds = task.sleepDurationSeconds
        if (seconds <= 0L) {
            vm._toastMessage.postValue("Set a sleep time in Edit first")
            return@launch
        }

        // Sleeping a task (or a group) stops its timer first. A selected-but-paused
        // task is deselected too — a hidden task must not stay the current one.
        pauseIfHidden(vm.repository.getActiveTasksWithout(task.id))

        if (!vm.repository.sleepTask(task.id, vm.clock.nowEpochMillis() + seconds * 1_000L)) { vm._toastMessage.postValue(NOT_NOW); return@launch }
        afterChange()
        vm._toastMessage.postValue("\"${task.name}\" sleeping for ${formatQuota(seconds)}")
    }

    /**
     * Called from the 1 s foreground tick and on resume. Cheap: a pure in-memory
     * check of the observed task list; the database is only touched when
     * something is actually due. Guarded so passes never overlap.
     */
    fun tick() {
        val all = vm.activeTasksIncludingSleeping.value ?: return
        val held = vm.placed.heldBySleep(all, vm.allTaskMemberships.value.orEmpty()) ?: return     // no answer: the next look tries again
        if (!vm.sleepers.isAnyoneDue(all, held, vm.clock.nowEpochMillis())) return
        if (!waking.compareAndSet(false, true)) return
        vm.viewModelScope.launch {
            try {
                val woken = vm.repository.wakeExpired(vm.clock.nowEpochMillis())
                if (woken > 0) afterChange()
            } finally {
                waking.set(false)
            }
        }
    }

    /** Sleep-tab rows: every task whose own sleep is active (soonest wake first), groups followed by their contents. */
    fun buildSleepList(all: List<Task>): List<TaskDisplayItem> {
        val byParent = all.groupBy { it.parentId }
        fun counts(group: Task): Pair<Int, Int> {
            var groups = 0; var leaves = 0
            fun walk(id: String) {
                byParent[id].orEmpty().forEach { c ->
                    if (c.isGroup) { groups++; walk(c.id) } else leaves++
                }
            }
            walk(group.id)
            return groups to leaves
        }
        val out = mutableListOf<TaskDisplayItem>()
        fun emit(task: Task, depth: Int) {
            val (g, l) = if (task.isGroup) counts(task) else 0 to 0
            out += TaskDisplayItem(task, depth, childGroupCount = g, childTaskCount = l)
            if (task.isGroup) byParent[task.id].orEmpty().sortedBy { it.name.lowercase() }.forEach { emit(it, depth + 1) }
        }
        vm.sleepers.sleepers(all, vm.clock.nowEpochMillis()).forEach { emit(it, 0) }
        return out
    }

    /** Is the place where [taskId] is selected (its home when it is not) hidden, when only [active] are shown somewhere? */
    fun isHiddenAmong(active: List<Task>, taskId: String): Boolean {
        val ref = vm.currentInstanceRef.value?.takeIf { it.taskId == taskId }
        if (ref?.symlinkId != null) return active.none { it.id == taskId }
        return !vm.placed.shownPlaces(active, vm.activeTasksIncludingSleeping.value.orEmpty(), vm.allTaskMemberships.value.orEmpty()).isShown(PathStart(taskId, ref?.membershipId))
    }

    /**
     * If the place that the current (or running) task was started from is not shown among [left], the tasks that stay, stops its timer and
     * deselects it, and waits until the pause is saved. Started from a group that stays, it goes on (7.98.22).
     */
    private suspend fun pauseIfHidden(left: List<Task>) {
        val current = vm.currentTask.value
        val running = vm.repository.getRunningTask()
        val hidden  = listOfNotNull(current?.id, running?.id).filterTo(HashSet()) { isHiddenAmong(left, it) }
        if (hidden.isNotEmpty()) {
            vm.pauseAndDeselect()
            awaitPauseSettled(hidden)
        }
    }

    /**
     * If the current (or running) task is [rootId] or anything inside it, stops its
     * timer and deselects it, and waits until the pause has been persisted. Call
     * this BEFORE a group semaphore starts to queue its children: a waiting task is
     * hidden at all its places, and a hidden task must not stay the current one. Does nothing when the current task is elsewhere.
     */
    suspend fun pauseSubtreeIfCurrent(rootId: String) {
        val awake   = vm.repository.getActiveTasksSync()
        val subtree = subtreeIds(rootId, awake)
        val current = vm.currentTask.value
        val running = vm.repository.getRunningTask()
        if ((current != null && current.id in subtree) || (running != null && running.id in subtree)) {
            vm.pauseAndDeselect()
            awaitPauseSettled(subtree)
        }
    }

    // ── internals ─────────────────────────────────────────────────────────────

    private fun subtreeIds(rootId: String, all: List<Task>): Set<String> {
        val byParent = all.groupBy { it.parentId }
        val ids = HashSet<String>().apply { add(rootId) }
        val queue = ArrayDeque(listOf(rootId))
        while (queue.isNotEmpty()) {
            byParent[queue.removeFirst()].orEmpty().forEach { if (ids.add(it.id)) queue.addLast(it.id) }
        }
        return ids
    }

    /**
     * pauseAndDeselect() persists the paused row and credits the session
     * asynchronously. Wait (bounded) until the database no longer reports a
     * running task inside the subtree before writing the sleep columns, so the
     * run's vruntime is in the lag we save and no late full-row write races it.
     */
    private suspend fun awaitPauseSettled(subtree: Set<String>) {
        repeat(30) {
            val r = vm.repository.getRunningTask()
            if (r == null || r.id !in subtree) return@repeat
            delay(50)
        }
        delay(200)
    }

    /** Pinned shares are a pool per level — re-derive them after a sleep/wake changes who is in it. */
    private suspend fun afterChange() {
        val tasks   = vm.repository.getActiveTasksSync()
        val changed = vm.shares.toSave(vm.placed.atHome(tasks, vm.allTaskMemberships.value.orEmpty()))
        if (changed.isNotEmpty()) vm.repository.updateBatch(changed)
        vm.refreshSchedule()
        // (No sync call here: sleepTask / wakeExpired publish task.saved, which
        // multi-device-sync listens to — see TaskRepository.)
    }

    private companion object {
        /** Only when the sleep box does not answer. */
        const val NOT_NOW = "Sleep does not answer, try again"
    }
}
