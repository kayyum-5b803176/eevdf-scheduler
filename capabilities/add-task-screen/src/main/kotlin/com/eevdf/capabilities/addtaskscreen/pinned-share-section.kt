package com.eevdf.capabilities.addtaskscreen

import com.eevdf.capabilities.tasklistscreen.pinning
import com.eevdf.capabilities.taskstorage.Task

/**
 * Pinned share sheet (percent icon of the Limits card): a target percentage of the siblings' time. An empty field means no
 * pin. A valid share locks the priority slider: the weight is worked out from the share ([TaskDraft.autoWeight]) and the
 * Priority card shows it with "(auto)".
 *
 * Rules: 0.01–99.99, and the siblings' pinned total plus this one may not pass 100 (Save refuses otherwise).
 */

internal fun AddTaskActivity.openShareSheet() = sheet {
    title("Pinned share")
    note("Keeps the task at a fixed percentage of its siblings' time. Leave it empty to follow priority.")
    field("Share (%)", draft.share, hint = "e.g. 12.5", numeric = true,
        check = { TaskChecks.share(it, otherPinned()) },
        preview = { TaskChecks.shareWarning(it, otherPinned()) ?: it.trim().toDoubleOrNull()?.let { v -> "${"%.2f".format(v)}% of its siblings" } }) {
        draft.share = it
        recalcWeightFromPinned()
    }
}

/** What the task's siblings already pin. */
internal fun AddTaskActivity.otherPinned(): Double {
    val parentId: String? = if (groupsEnabled) draft.parentId else null
    return viewModel.pinning(0.0, parentId, existingTaskId, fallback = 0.0).pinnedByOthers
}

internal fun AddTaskActivity.recalcWeightFromPinned() {
    val value = draft.share.trim().toDoubleOrNull()
    draft.autoWeight = if (value != null && value in 0.01..99.99) calcInternalWeight(value) else null
    showPriorityLine()
}

/** When the shares box does not answer the weight stays as it is; the next save of any task works it out. */
internal fun AddTaskActivity.calcInternalWeight(targetShare: Double): Double? {
    val parentId: String? = if (groupsEnabled) draft.parentId else null
    val answer = viewModel.pinning(targetShare, parentId, existingTaskId, fallback = draft.priority.toDouble())
    return if (answer.known) answer.weight else draft.autoWeight
}

internal fun AddTaskActivity.populatePinnedShareSection(task: Task) {
    draft.autoWeight = if (task.pinnedShare != null) task.internalWeight else null
    task.pinnedShare?.let { draft.share = "%.2f".format(it) }
}
