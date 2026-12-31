package com.eevdf.capabilities.addtaskscreen

import com.eevdf.capabilities.taskscheduling.SemaphoreRules
import com.eevdf.capabilities.taskstorage.Task

/**
 * Slots sheet (layers icon of the Limits card, groups only): at most N tasks inside the group run at once; the others wait.
 * While the icon is dimmed (not a group, or groups are disabled) the stored values are kept untouched on Save.
 */

internal fun AddTaskActivity.openSemaphoreSheet() = sheet {
    title("Slots")
    note("At most this many tasks inside the group run at once; the others wait for a slot.")
    switch("Limit running tasks", draft.semaphoreOn) { draft.semaphoreOn = it }
    if (draft.semaphoreOn) {
        field("Slots (${semaphoreRange()})", draft.semaphoreLimit, numeric = true,
            check = { TaskChecks.whole(it, SemaphoreRules.MIN_LIMIT, SemaphoreRules.MAX_LIMIT) }) { draft.semaphoreLimit = it }
    }
}

internal fun AddTaskActivity.populateSemaphoreSection(task: Task) {
    draft.semaphoreOn = task.semaphoreEnabled
    draft.semaphoreLimit = SemaphoreRules.clampLimit(task.semaphoreLimit).toString()
}

internal data class SemaphoreInput(val enabled: Boolean, val limit: Int)

/** What to save for the semaphore; null when it is on with an unusable number. */
internal fun AddTaskActivity.readSemaphore(): SemaphoreInput? {
    val stored = existingTask
    val storedLimit = SemaphoreRules.clampLimit(stored?.semaphoreLimit ?: SemaphoreRules.DEFAULT_LIMIT)
    if (!slotsAvailable()) return SemaphoreInput(stored?.semaphoreEnabled ?: false, storedLimit)

    val typed = draft.semaphoreLimit.trim().toIntOrNull()
    if (!draft.semaphoreOn) {
        return SemaphoreInput(false, typed?.takeIf { it in SemaphoreRules.MIN_LIMIT..SemaphoreRules.MAX_LIMIT } ?: storedLimit)
    }
    if (typed == null || typed !in SemaphoreRules.MIN_LIMIT..SemaphoreRules.MAX_LIMIT) return null
    return SemaphoreInput(true, typed)
}
