package com.eevdf.capabilities.addtaskscreen

import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import com.eevdf.capabilities.grouppicker.output.PickerDialog
import com.eevdf.capabilities.tasklinks.Refusal
import com.eevdf.capabilities.taskstorage.IdentityRules
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.taskstorage.SortHelper
import kotlinx.coroutines.launch

/**
 * Parent group of [AddTaskActivity]: the folder icon on the Task card opens the group picker; choosing a parent also sets
 * what the task inherits from it (load factor, time slice) while those are on Auto.
 */

internal fun AddTaskActivity.observeGroups() {
    if (!groupsEnabled) return
    viewModel.activeGroups.observe(this) { list ->
        groups = list.filter { it.id != existingTaskId }.sortedWith(SortHelper.taskNameComparator)
        refreshCards()
        openSheet?.refresh()
    }
}

/** The groups that are inside this one, or hold a hardlink of it, are left out (7.98.13). A new task may go anywhere. */
internal fun AddTaskActivity.pickParent() {
    val id = existingTaskId ?: return showParents(emptyMap())
    lifecycleScope.launch {
        val refused = repository.refusedGroups(id, groups.map { it.id }, moves = true)
        if (Refusal.NOT_KNOWN in refused.values) Toast.makeText(this@pickParent, "Hardlink box does not answer, try again", Toast.LENGTH_SHORT).show()
        else if (!supportFragmentManager.isStateSaved) showParents(refused)
    }
}

private fun AddTaskActivity.showParents(refused: Map<String, Refusal>) {
    val dialog = PickerDialog().apply {
        allGroups      = allowedParentGroups().filter { it.id !in refused }   // only the kinds this task's kind may sit in
        pathContext    = groups                  // every group, so a repeated name can be told apart by where it is
        currentGroupId = draft.parentId
        onGroupSelected = { chosen -> applyParentChoice(chosen) }
    }
    dialog.show(supportFragmentManager, "group_picker")
}

/**
 * The groups the picker offers: all of them while the task's kind is Undefined (or has no rule), otherwise only groups of a
 * kind it may sit in — a User is offered only groups of kind Group, a Thread only Processes, and so on
 * ([IdentityRules.canBeParent]). It follows the chosen kind, so changing the kind changes the list.
 */
internal fun AddTaskActivity.allowedParentGroups(): List<Task> =
    groups.filter { IdentityRules.canBeParent(draft.kind, IdentityRules.kindOf(it.identity)) }

/**
 * Called when the kind changes: if the group the task is in is no longer one its new kind may sit in, the task is moved
 * back to the root, exactly as if the person had picked "None" — with a note, since it changed on its own.
 */
internal fun AddTaskActivity.revalidateParentForKind() {
    val pid = draft.parentId ?: return
    val parent = groups.firstOrNull { it.id == pid } ?: return
    if (IdentityRules.canBeParent(draft.kind, IdentityRules.kindOf(parent.identity))) return
    applyParentChoice(null)
    Toast.makeText(this, "A ${draft.kind.label.lowercase()} can't sit in \"${parent.name}\" — moved to the root",
        Toast.LENGTH_SHORT).show()
}

/** Everything that follows from choosing [chosen] as the parent (null = root): the line, and the inherited defaults. */
internal fun AddTaskActivity.applyParentChoice(chosen: Task?) {
    draft.parentId = chosen?.id
    if (chosen != null) {
        // The load factor follows the parent while it is on Auto; a new task also takes the parent's time slice.
        if (!draft.loadManual) applyParentLoadFactor(chosen)
        if (draft.sliceInherited || existingTaskId == null) applyParentTimeSlice(chosen.timeSliceSeconds)
    } else {
        if (!draft.loadManual) resetLoadFactorToDefault()
        // Parent removed: the slice stays as it is (no silent zeroing) but is no longer inherited.
        draft.sliceInherited = false
    }
    refreshCards()
    openSheet?.refresh()
}

internal fun AddTaskActivity.populateGroupSection(task: Task) {
    if (groupsEnabled) draft.isGroup = task.isGroup
    draft.parentId = task.parentId
}
