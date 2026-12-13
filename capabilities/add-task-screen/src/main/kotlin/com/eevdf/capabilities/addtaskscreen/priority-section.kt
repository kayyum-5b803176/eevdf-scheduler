package com.eevdf.capabilities.addtaskscreen

import com.eevdf.capabilities.taskstorage.Task

/**
 * Priority card: a slider 1–7. While a pinned share is set the weight is worked out from it, the slider is locked and the
 * line shows the weight with "(auto)".
 */

internal fun priorityName(p: Int): String = when (p) {
    7    -> "Critical"
    6    -> "High"
    5    -> "Above Average"
    4    -> "Medium"
    3    -> "Below Average"
    2    -> "Low"
    else -> "Minimal"
}

internal fun AddTaskActivity.bindPriority() {
    priorityCard = screen.slider("priority")
    priorityCard.bind({ draft.priority }, { draft.priority = it }) { value ->
        draft.autoWeight?.let { "%.2f (auto)".format(it) } ?: "$value · ${priorityName(value)}"
    }
}

internal fun AddTaskActivity.showPriorityLine() {
    priorityCard.enabled = draft.autoWeight == null
    priorityCard.refresh()
}

internal fun AddTaskActivity.populatePrioritySection(task: Task) {
    draft.priority = task.priority.coerceIn(1, 7)
    priorityCard.move(draft.priority)
}
