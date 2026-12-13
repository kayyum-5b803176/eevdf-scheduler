package com.eevdf.capabilities.addtaskscreen

import com.eevdf.capabilities.taskstorage.Task

/** Sleep sheet (moon icon of the Timing card): off means no sleep; on needs a duration (1s–365d). */

internal fun AddTaskActivity.openSleepSheet() = sheet {
    title("Sleep")
    note("After its turn the task sleeps for this long before it can run again.")
    switch("Sleep after each turn", draft.sleepOn) { draft.sleepOn = it }
    if (draft.sleepOn) {
        field("Sleep for", draft.sleep, hint = "e.g. 30m, 2h, 1d4h",
            check = { TaskChecks.duration(it, required = true) },
            preview = { parseQuotaInput(it).takeIf { s -> s > 0L }?.let(::formatQuotaDuration) }) {
            draft.sleep = it
        }
    }
}

internal fun AddTaskActivity.populateSleepSection(task: Task) {
    if (task.sleepDurationSeconds <= 0L) return
    draft.sleepOn = true
    draft.sleep = formatQuotaDuration(task.sleepDurationSeconds)
}

/** Seconds to save: 0 when sleep is off; null when it is on without a usable duration. */
internal fun AddTaskActivity.readSleepSeconds(): Long? {
    if (!draft.sleepOn) return 0L
    return parseQuotaInput(draft.sleep).takeIf { it > 0L }
}
