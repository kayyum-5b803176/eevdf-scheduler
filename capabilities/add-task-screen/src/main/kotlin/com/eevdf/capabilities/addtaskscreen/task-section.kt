package com.eevdf.capabilities.addtaskscreen

import com.eevdf.capabilities.designsystem.entities.SkeletonIcon
import com.eevdf.capabilities.taskstorage.IdentityRules
import com.eevdf.capabilities.taskstorage.Task

/**
 * The Task card: the name field, a line of state, and four icons — description, parent group, identity, type.
 * The sheets behind the icons are in their own files (group-section, identity-section, type-section).
 */

internal fun AddTaskActivity.bindTaskCard() {
    taskCard = screen.menu("task")
    taskCard.entry.onChange { draft.name = it; taskCard.entry.error = null }
    taskCard.icon(SkeletonIcon.DESCRIPTION) { openDescriptionSheet() }
    if (groupsEnabled) taskCard.icon(SkeletonIcon.FOLDER) { pickParent() }
    taskCard.icon(SkeletonIcon.PERSON) { openIdentitySheet() }
    taskCard.icon(SkeletonIcon.TUNE) { openTypeSheet() }
}

/** `process:101 · in Work · group · INT-A` — one short line. */
internal fun AddTaskActivity.showTaskLine() {
    val id = identityPreviewId
    val parts = ArrayList<String>()
    parts += if (id != null) IdentityRules.format(draft.kind, id) else draft.kind.key
    if (groupsEnabled) {
        val parent = draft.parentId?.let { pid -> groups.firstOrNull { it.id == pid }?.name }
        parts += if (parent != null) "in $parent" else "root level"
        if (draft.isGroup) parts += "group"
    }
    if (draft.interrupt) parts += if (draft.interruptSlotB) "INT-B" else "INT-A"
    taskCard.metric = parts.joinToString(" · ")
}

internal fun AddTaskActivity.populateTaskSection(task: Task) {
    draft.name = task.name
    draft.description = task.description
    taskCard.entry.set(task.name)
}

internal fun AddTaskActivity.openDescriptionSheet() = sheet {
    title("Description")
    note("A note for yourself about what the task is for.")
    field("Description", draft.description, multiline = true) { draft.description = it }
}
