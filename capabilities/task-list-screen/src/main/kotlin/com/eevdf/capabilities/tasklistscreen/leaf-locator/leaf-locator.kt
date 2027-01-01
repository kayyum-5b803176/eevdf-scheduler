package com.eevdf.capabilities.tasklistscreen.leaflocator

import androidx.lifecycle.Observer
import com.eevdf.capabilities.tasklistscreen.TaskInstanceRef
import com.eevdf.capabilities.tasklistscreen.TaskViewModel
import com.eevdf.capabilities.tasklistscreen.screensnapshot.SnapshotTab
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.taskstorage.TaskDisplayItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What [LeafLocator.locate] did. */
internal sealed class LocateResult {
    /**
     * [task] is now the selected task (not started) — or was already, and is left running as it was. The groups
     * opened for it stay open, and [snapshotId] is the screen snapshot to restore when they should close again.
     */
    data class Selected(val task: Task, val snapshotId: Long) : LocateResult()

    /** No leaf could be found; "can't find leaf" was shown and everything was left as it was. */
    object NoLeaf : LocateResult()

    /** The tab on screen has no groups to open (Completed); nothing was done. */
    object NoTab : LocateResult()
}

/**
 * Leaf locator: given a task — a leaf or a group — makes it visible and selects it.
 *
 *  1. It asks the screen snapshot to remember how the groups of the tab in use are open and closed.
 *  2. It opens only what the task needs to be on screen:
 *       a LEAF   every group above it;
 *       a GROUP  every group above it, the group itself, and every group below it, recursively.
 *     No other group is touched.
 *  3. It selects the task:
 *       a LEAF   the leaf itself, through the place (door) its row on this tab has;
 *       a GROUP  a leaf found in the tab's own outline —
 *                  Queue tab      the group's last remembered leaf (what Queue "continues where you left off"
 *                                 with); when there is none, the first leaf under the group;
 *                  Schedule tab   the first leaf under the group.
 *     Selecting is what tapping a row does: the running task is paused, nothing is started. When the task to
 *     select is already the current one it is NOT selected again — that would pause a running timer for nothing —
 *     and only the groups are opened.
 *  4. When there is nothing to select, it restores the snapshot, shows "can't find leaf" and does nothing else.
 *     Otherwise the groups stay open; putting them back is the caller's call, with the snapshot id.
 *
 * It only ever works on ONE tab, the one the user is on: groups open and close per tab, so the other tab is not
 * called at all. When the user later switches tabs, the next call works on that tab.
 *
 * The "first leaf under a group" is read from the list builder's own outline of that tab — the list the screen
 * is drawn from — not worked out again here. So it is the leaf the screen shows, it cannot drift from how the list
 * is ordered, and it does not need the screen to be open: the outline is built on demand from the same data.
 */
internal class LeafLocator(private val vm: TaskViewModel) {

    /** The tab the user is on: the last one selected (saved on every tab change). Null for Completed. */
    fun currentTab(): SnapshotTab? = LocateSessionRules.tabOfIndex(vm.getSavedTab())

    /** [locate] on the tab the user is on. */
    suspend fun locate(taskId: String): LocateResult {
        val tab = currentTab() ?: return LocateResult.NoTab
        return locate(taskId, tab)
    }

    /**
     * See the class comment. [taskId] is a leaf or a group; [tab] is the tab to open groups on and to look at.
     * [toast] false keeps "can't find leaf" from being shown, for a caller that asks on its own (a tab switch).
     */
    suspend fun locate(taskId: String, tab: SnapshotTab, toast: Boolean = true): LocateResult = withContext(Dispatchers.Main.immediate) {
        val tasks = vm.activeTasks.value ?: emptyList()
        // A task that is gone, finished, asleep or hidden has nothing to open: leave everything alone.
        val target = tasks.firstOrNull { it.id == taskId } ?: return@withContext noLeaf(toast)

        val snapshotId = vm.screenSnapshot.capture(tab)
        val byId = tasks.associateBy { it.id }
        val below = if (target.isGroup) vm.groupExpand.collectDescendantGroupIds(target.id, tasks) else emptyList()
        val toOpen = LeafPick.groupsToOpen(target.id, target.isGroup, vm.placed.shownPlaces(tasks, vm.activeTasksIncludingSleeping.value.orEmpty(), vm.allTaskMemberships.value.orEmpty()).groupsAbove(target.id), below)
        vm.groupExpand.setGroupsExpanded(tab, toOpen.filter { byId[it]?.isGroup == true }.associateWith { true })

        val pick = if (target.isGroup) pickLeafUnder(tab, target.id, tasks) else pickLeafItself(tab, target)
        if (pick == null) {
            vm.screenSnapshot.restore(snapshotId)
            return@withContext noLeaf(toast)
        }
        // Selecting pauses the running task, so the task that is already current is left exactly as it is.
        if (vm.currentTask.value?.id != pick.first.id) vm.setCurrentTask(pick.first, pick.second)
        LocateResult.Selected(pick.first, snapshotId)
    }

    private fun noLeaf(toast: Boolean): LocateResult {
        if (toast) vm._toastMessage.postValue(NO_LEAF_TEXT)
        return LocateResult.NoLeaf
    }

    /** A leaf is its own pick, through the place its row on this tab has (its own place when it has no row). */
    private fun pickLeafItself(tab: SnapshotTab, leaf: Task): Pair<Task, TaskInstanceRef> {
        val rows = freshOutline(tab)
        val index = LeafPick.rowIndexOfLeaf(rows.map { it.toOutlineRow() }, leaf.id)
        return if (index == null) leaf to TaskInstanceRef.real(leaf) else rows[index].let { it.task to TaskInstanceRef.of(it) }
    }

    /** The leaf to select under a group and the exact place (door) it is selected through, or null when there is none. */
    private fun pickLeafUnder(tab: SnapshotTab, groupId: String, tasks: List<Task>): Pair<Task, TaskInstanceRef>? {
        if (tab == SnapshotTab.QUEUE) {
            vm.lastRun.getLastRunLeaf(groupId, tasks)
                ?.takeIf { !it.isInterrupt && !it.isCompleted }
                ?.let { return it to TaskInstanceRef.real(it) }
        }
        val rows = freshOutline(tab)
        val index = LeafPick.firstLeafIndexUnder(rows.map { it.toOutlineRow() }, groupId) ?: return null
        val item = rows[index]
        return item.task to TaskInstanceRef.of(item)
    }

    /**
     * The tab's outline as the list builder builds it right now, with the open / closed state as it is now.
     * The outline is a MediatorLiveData that only rebuilds while something observes it (the screen does; a
     * process with no screen does not), so it is observed for this one read. It must run on the main thread.
     */
    private fun freshOutline(tab: SnapshotTab): List<TaskDisplayItem> {
        val live = if (tab == SnapshotTab.QUEUE) vm.listBuilder.flatActiveTasks else vm.listBuilder.flatScheduleOrder
        val hold = Observer<List<TaskDisplayItem>> { }
        live.observeForever(hold)
        try {
            return live.value ?: emptyList()
        } finally {
            live.removeObserver(hold)
        }
    }

    private fun TaskDisplayItem.toOutlineRow() = OutlineRow(
        taskId = task.id,
        depth = depth,
        isGroup = task.isGroup,
        canSelect = !task.isCompleted && !task.isInterrupt && !isFilterContextOnly,
        isLinkRow = isLinkRow,
    )

    companion object {
        const val NO_LEAF_TEXT = "can't find leaf"
    }
}
