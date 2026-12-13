package com.eevdf.capabilities.addtaskscreen

import com.eevdf.capabilities.taskstorage.Task

/**
 * Time slice sheet (clock icon of the Timing card).
 *
 * Inheritance rules (unchanged):
 *   • New task under a parent → the slice is the parent's, Auto on.
 *   • Parent changes while Auto is on → the slice follows the new parent.
 *   • Parent removed while Auto is on → Auto goes off, the value stays (no silent zeroing).
 *   • Auto switched off → the person types their own; the slice is then theirs.
 *   • Existing task with timeSliceInherited → opens with Auto on.
 * The time slice has no default: Save asks for one.
 */

internal fun AddTaskActivity.openTimeSliceSheet() = sheet {
    val parent = draft.parentId?.let { pid -> groups.firstOrNull { it.id == pid } }
    title("Time slice")
    note("How long one turn of the task lasts. Required.")
    if (parent != null || draft.sliceInherited) {
        switch("Auto (same as parent group)", draft.sliceInherited, enabled = parent != null) { on ->
            if (on && parent != null) {
                applyParentTimeSlice(parent.timeSliceSeconds)
            } else {
                draft.sliceInherited = false
            }
        }
    }
    if (draft.sliceInherited) {
        line("Time slice", sliceText(draft.slice))
        note("Switch Auto off to set your own.")
    } else {
        field("Time slice", draft.slice, hint = "e.g. 25m, 1h30m",
            check = { TaskChecks.duration(it, required = true) },
            preview = { parseQuotaInput(it).takeIf { s -> s > 0L }?.let(::formatQuotaDuration) }) {
            draft.slice = it
        }
    }
}

/** The slice as the cards show it, "not set" while empty or unreadable. */
internal fun sliceText(text: String): String =
    parseQuotaInput(text).takeIf { it > 0L }?.let(::formatQuotaDuration) ?: "not set"

internal fun AddTaskActivity.applyParentTimeSlice(seconds: Long) {
    draft.sliceInherited = true
    draft.slice = if (seconds > 0L) formatQuotaDuration(seconds) else ""
}

internal fun AddTaskActivity.populateTimeSliceSection(task: Task) {
    draft.slice = if (task.timeSliceSeconds > 0L) formatQuotaDuration(task.timeSliceSeconds) else ""
    draft.sliceInherited = task.timeSliceInherited
}
