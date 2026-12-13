package com.eevdf.capabilities.addtaskscreen

import com.eevdf.capabilities.designsystem.entities.SkeletonIcon
import com.eevdf.capabilities.taskstorage.Task

/**
 * Timing card of [AddTaskActivity] (clock, moon and repeat icons) and the run cycle sheet behind the repeat icon:
 * the task profile, for Notice its start delay / wait / repeat count, and the resume type (global, for every profile).
 */

internal fun AddTaskActivity.bindTimingCard() {
    timingCard = screen.menu("timing")
    timingCard.icon(SkeletonIcon.CLOCK) { openTimeSliceSheet() }
    timingCard.icon(SkeletonIcon.MOON) { openSleepSheet() }
    timingCard.icon(SkeletonIcon.REPEAT) { openRunCycleSheet() }
}

/** `slice 25m · sleep 30m · notice`. */
internal fun AddTaskActivity.showTimingLine() {
    val parts = ArrayList<String>()
    parts += "slice " + sliceText(draft.slice) + if (draft.sliceInherited) " (auto)" else ""
    val sleep = parseQuotaInput(draft.sleep)
    parts += if (draft.sleepOn && sleep > 0L) "sleep ${formatQuotaDuration(sleep)}" else "no sleep"
    if (draft.taskType != "DEFAULT") parts += taskTypeLabel(draft.taskType).lowercase()
    timingCard.metric = parts.joinToString(" · ")
}

internal fun AddTaskActivity.openRunCycleSheet() = sheet {
    title("Run cycle")
    label("Task profile")
    radios(taskTypeLabels, taskTypeLabel(draft.taskType)) { draft.taskType = taskTypeValue(it) }
    if (draft.taskType == "NOTIFICATION") {
        note("Notice: wait the start delay, ring, then repeat after each wait.")
        field("Start delay (mm-ss)", draft.delay, hint = "01-30", check = TaskChecks::delay,
            preview = { formatDelaySecs(parseDelayInput(it)) }) { draft.delay = it }
        field("Wait between repeats (mm-ss)", draft.rest, hint = "00-30", check = TaskChecks::delay,
            preview = { formatDelaySecs(parseDelayInput(it)) }) { draft.rest = it }
        field("Repeat count (0–12)", draft.repeat, hint = "0", numeric = true,
            check = { if (it.isBlank()) null else TaskChecks.whole(it, 0, 12) }) { draft.repeat = it }
    }
    hairline()
    label("Resume type")
    note("Middle continues where the timer stopped. Initial starts the slice again.")
    radios(resumeTypeLabels, resumeTypeLabels[resumeTypeValues.indexOf(draft.resume).coerceAtLeast(0)]) {
        draft.resume = resumeTypeValues.getOrElse(resumeTypeLabels.indexOf(it)) { "MIDDLE" }
    }
}

internal fun AddTaskActivity.populateRunCycleSection(task: Task) {
    draft.taskType = task.taskType
    draft.resume = task.resumeType
    if (task.taskType != "NOTIFICATION") return
    draft.delay = task.notificationDelaySeconds.takeIf { it != 0L }?.let { "%02d-%02d".format(it / 60, it % 60) }.orEmpty()
    draft.rest = task.notificationRestSeconds.takeIf { it != 0L }?.let { "%02d-%02d".format(it / 60, it % 60) }.orEmpty()
    draft.repeat = task.notificationRepeatCount.takeIf { it != 0 }?.toString().orEmpty()
}
