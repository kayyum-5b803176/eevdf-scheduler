package com.eevdf.capabilities.linksscreen

import androidx.lifecycle.lifecycleScope
import com.eevdf.capabilities.designsystem.screens.PanelRow
import com.eevdf.capabilities.designsystem.screens.ScreenActivity
import com.eevdf.capabilities.designsystem.screens.ScreenHandle
import com.eevdf.capabilities.grouppicker.output.PickerDialog
import com.eevdf.capabilities.tasklinks.Refusal
import com.eevdf.capabilities.taskstorage.PickerDrill
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.taskstorage.TaskLink
import com.eevdf.capabilities.taskstorage.TaskRepository
import com.eevdf.capabilities.taskstorage.SortHelper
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
    private var allLinks: List<TaskLink> = emptyList()

    private var selectedTargetId: String? = null
    private var selectedHostId:   String? = null
    private var hardlink = false
    private var hideNew = false
    /** One tap at a time: a second one while the first is being saved does nothing. */
    private var creating = false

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
        if (creating) return
        creating = true
        lifecycleScope.launch {
            val refusal = if (hardlink) repository.createHardlink(targetId, hostId, newChildrenHidden = hideNew) else newSymlink(targetId, hostId)
            creating = false
            if (refusal != null) { screen.pick("host").error = said(refusal); return@launch }
            selectedTargetId = null
            selectedHostId   = null
            screen.pick("target").text = ""
            screen.pick("host").text = ""
            hideNew = false
            screen.toggle("hide-new").checked = false
        }
    }

    /** A symlink may be next to its target, but not inside it. */
    private suspend fun newSymlink(targetId: String, hostId: String): Refusal? {
        val refusal = repository.refusedGroups(targetId, listOf(hostId), moves = false)[hostId]
        if (refusal != null && refusal != Refusal.ALREADY_THERE) return refusal
        repository.createSymlink(targetId, hostId)
        return null
    }

    /** What the person reads when [refusal] is the answer. */
    private fun said(refusal: Refusal) = when (refusal) {
        Refusal.INSIDE_ITSELF -> "That would nest the group inside itself"
        Refusal.ALREADY_THERE -> "Already in this group"
        Refusal.NOT_KNOWN -> "Hardlink box does not answer, try again"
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
