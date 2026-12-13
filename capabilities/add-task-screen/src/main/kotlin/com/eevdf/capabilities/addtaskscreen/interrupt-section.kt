package com.eevdf.capabilities.addtaskscreen

import com.eevdf.capabilities.designsystem.output.FormSheet
import com.eevdf.capabilities.taskstorage.Task

/**
 * Interrupt rows of the type sheet: a switch, and while it is on the slot (INT-A or INT-B). Only one task holds a slot; if
 * another task has the chosen one a line names it (saving takes the slot over).
 */

private val interruptSlotLabels = listOf("INT-A", "INT-B")

internal fun FormSheet.Form.interruptRows(activity: AddTaskActivity) {
    val draft = activity.draft
    switch("Interrupt task", draft.interrupt) { draft.interrupt = it }
    if (!draft.interrupt) return
    radios(interruptSlotLabels, if (draft.interruptSlotB) "INT-B" else "INT-A") { draft.interruptSlotB = it == "INT-B" }
    activity.interruptConflict()?.let { note("Slot taken by: \"${it.name}\"") }
}

/** The task that holds the chosen slot, when it is not this one. */
internal fun AddTaskActivity.interruptConflict(): Task? {
    if (!draft.interrupt) return null
    val slotKey     = if (draft.interruptSlotB) "B" else "A"
    val holder      = if (draft.interruptSlotB) viewModel.interruptTaskB.value else viewModel.interruptTask.value
    val editingSlot = existingTask?.isInterrupt == true && existingTask?.interruptSlot == slotKey
    return if (holder != null && holder.id != existingTaskId && !editingSlot) holder else null
}

internal fun AddTaskActivity.populateInterruptSection(task: Task) {
    if (!task.isInterrupt) return
    draft.interrupt = true
    draft.interruptSlotB = task.interruptSlot == "B"
}
