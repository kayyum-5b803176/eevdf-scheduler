package com.eevdf.capabilities.linksscreen

import androidx.lifecycle.lifecycleScope
import com.eevdf.capabilities.designsystem.screens.PanelRow
import com.eevdf.capabilities.designsystem.screens.ScreenActivity
import com.eevdf.capabilities.designsystem.screens.ScreenHandle
import com.eevdf.capabilities.grouppicker.output.PickerDialog
import com.eevdf.capabilities.taskstorage.PickerDrill
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.taskstorage.TaskLink
import com.eevdf.capabilities.taskstorage.TaskMembership
import com.eevdf.capabilities.taskstorage.TaskRepository
import com.eevdf.capabilities.taskstorage.logic.SortHelper
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Dedicated screen for creating and managing symlinks and hardlinks.
 *
 * Opened by holding [com.eevdf.capabilities.tasklistscreen.MainActivity]'s Add Task FAB
 * (a plain tap still opens [com.eevdf.capabilities.addtaskscreen.AddTaskActivity]
 * unchanged) — this feature deliberately does NOT touch Edit Task or its
 * Task Type section at all.
 *
 * Symlink  — pure pointer. No config of its own; always shows the target's
 *            live data; tapping it navigates to the target's real location
 *            instead of running anything from here (see [TaskViewHolder]).
 * Hardlink — an extra REAL placement of the same task in another group. All
 *            config is genuinely shared (same [Task] row everywhere); only
 *            the scheduling/runtime state is placement-specific (see
 *            [com.eevdf.capabilities.taskstorage.TaskMembership]).
 */
@AndroidEntryPoint
class LinksActivity : ScreenActivity() {

    @Inject lateinit var repository: TaskRepository

    /** The page is `assets/screens/links.screen.yaml`; this class binds its data and actions only. */
    override val screenName = "links"

    private lateinit var screen: ScreenHandle

    /** Every non-completed task/group — the source list for both pickers. */
    private var allTasksSnapshot: List<Task> = emptyList()
    private var allMembershipsSnapshot: List<TaskMembership> = emptyList()
    private var allLinks: List<TaskLink> = emptyList()

    private var selectedTargetId: String? = null
    private var selectedHostId:   String? = null
    private var hardlink = false
    private var hideNew = false

    override fun onScreen(screen: ScreenHandle) {
        this.screen = screen

        screen.choice("link-type").bind({ if (hardlink) HARDLINK else SYMLINK }) { picked ->
            hardlink = picked == HARDLINK
            showType()
        }
        screen.toggle("hide-new").bind({ hideNew }) { hideNew = it }
        showType()

        screen.pick("target").onTap { pickTarget() }
        screen.pick("host").onTap { pickHost() }
        screen.button("cancel").onClick { finish() }
        screen.button("create").onClick { createLink() }

        repository.activeTasks.observe(this) { tasks ->
            allTasksSnapshot = tasks
            showExisting()
        }
        repository.allTaskLinks.observe(this) { links ->
            allLinks = links
            showExisting()
        }
        repository.allTaskMemberships.observe(this) { memberships ->
            allMembershipsSnapshot = memberships
        }
    }

    private fun pickTarget() {
        val candidates = allTasksSnapshot.sortedWith(SortHelper.taskNameComparator)
        val byId       = allTasksSnapshot.associateBy { it.id }
        PickerDialog().apply {
            title          = "Select link target"
            showNoneOption = false
            allGroups      = candidates
            pathContext    = allTasksSnapshot
            currentGroupId = selectedTargetId
            onGroupSelected = { chosen ->
                selectedTargetId = chosen?.id
                screen.pick("target").text = chosen?.let { PickerDrill.label(it, candidates, byId) } ?: ""
                clearErrors()
            }
        }.show(supportFragmentManager, "link_target_picker")
    }

    private fun pickHost() {
        val candidates = allTasksSnapshot.filter { it.isGroup }.sortedWith(SortHelper.taskNameComparator)
        val byId       = allTasksSnapshot.associateBy { it.id }
        PickerDialog().apply {
            title          = "Place inside"
            showNoneOption = false
            allGroups      = candidates
            pathContext    = allTasksSnapshot
            currentGroupId = selectedHostId
            onGroupSelected = { chosen ->
                selectedHostId = chosen?.id
                screen.pick("host").text = chosen?.let { PickerDrill.label(it, candidates, byId) } ?: ""
                clearErrors()
            }
        }.show(supportFragmentManager, "link_host_picker")
    }

    /** The default-visibility switch only means something for a hardlink. */
    private fun showType() = screen.visible("hide-new", hardlink)

    private fun clearErrors() {
        screen.pick("target").error = null
        screen.pick("host").error = null
    }

    private fun createLink() {
        clearErrors()
        val targetId = selectedTargetId
        val hostId   = selectedHostId
        if (targetId == null || hostId == null) {
            if (targetId == null) screen.pick("target").error = "Pick a link target"
            if (hostId == null) screen.pick("host").error = "Pick a group to place it inside"
            return
        }
        if (targetId == hostId) {
            screen.pick("host").error = "A link can't target the group it would live inside"
            return
        }
        if (wouldCreateCycle(targetId, hostId)) {
            screen.pick("host").error = "That would nest the group inside itself"
            return
        }

        if (hardlink) {
            val hide = hideNew
            lifecycleScope.launch { repository.createHardlink(targetId, hostId, newChildrenHidden = hide) }
        } else {
            lifecycleScope.launch { repository.createSymlink(targetId, hostId) }
        }
        selectedTargetId = null
        selectedHostId   = null
        screen.pick("target").text = ""
        screen.pick("host").text = ""
        hideNew = false
        screen.toggle("hide-new").checked = false
    }

    /**
     * True when placing [targetId] inside [hostId] would nest a group inside
     * its own subtree — i.e. [targetId] is [hostId] itself or a real ancestor
     * of it. Catches the direct case via the real `parentId` chain; a cycle
     * built purely out of chained symlinks/hardlinks is not detected here —
     * acceptable v1 scope, called out in the PR notes.
     */
    /**
     * True when placing [targetId] inside [hostId] would create a cycle.
     *
     * A hardlink adds a REAL extra parent edge (targetId's task now also
     * lives under hostId) — on top of every task's existing real parentId
     * edges AND every hardlink membership edge already in the graph. This
     * creates a cycle exactly when [hostId] is already reachable by walking
     * DOWN from [targetId] through EITHER kind of edge: if it is, the new
     * edge would make [targetId] its own descendant. Checking only the real
     * parentId chain (as a tree-only implementation would) misses cycles
     * built through an existing hardlink — this walks both.
     *
     * [ListBuilderDelegate]'s tree recursion also carries an independent
     * depth-limit guard as defense in depth, in case a cycle ever gets into
     * the data some other way (e.g. a future bug) — this check is the
     * primary prevention, that one is the safety net.
     */
    private fun wouldCreateCycle(targetId: String, hostId: String): Boolean {
        if (targetId == hostId) return true
        val visited = mutableSetOf<String>()
        val stack = ArrayDeque<String>().apply { add(targetId) }
        while (stack.isNotEmpty()) {
            val current = stack.removeLast()
            if (!visited.add(current)) continue
            if (current == hostId) return true
            allTasksSnapshot.filter { it.parentId == current }.forEach { stack.add(it.id) }
            allMembershipsSnapshot.filter { it.groupId == current }.forEach { stack.add(it.taskId) }
        }
        return false
    }

    /** The Existing tab: every link, with a button to delete it. */
    private fun showExisting() {
        val byId = allTasksSnapshot.associateBy { it.id }
        screen.panel("existing").rows(allLinks.map { link ->
            PanelRow(
                title = byId[link.targetTaskId]?.name ?: "(deleted task)",
                subtitle = "→ ${byId[link.hostGroupId]?.name ?: "(deleted group)"}",
            ) { lifecycleScope.launch { repository.deleteSymlink(link.id) } }
        }, "No links yet.")
    }

    private companion object {
        const val SYMLINK = "Symlink"
        const val HARDLINK = "Hardlink"
    }
}
