package com.eevdf.capabilities.addtaskscreen

import com.eevdf.capabilities.designsystem.entities.SkeletonIcon
import com.eevdf.capabilities.designsystem.output.FormSheet
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.taskstorage.scheduling.RtScheduler
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Scheduler class card: a switch (off = the normal EEVDF class), a hamburger that opens the class list, and a settings
 * icon that opens the settings of the chosen class — Deadline (runtime, deadline, period, RT Sync), Realtime (priority,
 * policy, active days, activation time, slice timeout). Both icons are dimmed while the switch is off.
 */

// Ordered by Linux priority: highest → lowest
internal val schedulerClassValues = listOf(
    "stop_sched_class",
    "dl_sched_class",
    "rt_sched_class",
    "fair_sched_class",
    "idle_sched_class"
)
internal val schedulerClassLabels = listOf(
    "Stop — CPU migration / kernel",
    "Deadline EDF (SCHED_DEADLINE)",
    "Realtime — FIFO / RR",
    "Normal EEVDF — default",
    "Idle — lowest priority"
)
internal val schedulerClassShort = listOf("Stop", "Deadline", "Realtime", "Normal", "Idle")
internal val schedulerClassDescriptions = listOf(
    "Kernel-internal class for CPU stop and migration tasks. Not intended for user tasks.",
    "Earliest Deadline First. Set the runtime and deadline with the settings icon.",
    "Fixed-priority realtime scheduling (SCHED_FIFO or SCHED_RR). Set the priority and times with the settings icon.",
    "Normal CFS / EEVDF scheduling. Default for all user tasks.",
    "Runs only when no other work exists. Lowest possible CPU priority (SCHED_IDLE)."
)

private val RT_POLICIES = listOf("RR — Round Robin", "FIFO — First In First Out")
private val RT_DAY_NAMES = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
private val RT_DAY_FLAGS = listOf(
    RtScheduler.DAY_SUN, RtScheduler.DAY_MON, RtScheduler.DAY_TUE, RtScheduler.DAY_WED,
    RtScheduler.DAY_THU, RtScheduler.DAY_FRI, RtScheduler.DAY_SAT,
)

private val RT_SYNC_FMT = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

internal fun formatRtSyncTimestamp(epochMs: Long): String = RT_SYNC_FMT.format(Date(epochMs))

private fun classIndex(value: String) = schedulerClassValues.indexOf(value).let { if (it < 0) schedulerClassValues.indexOf("fair_sched_class") else it }

internal fun AddTaskActivity.bindSchedulerCard() {
    schedulerCard = screen.toggle("scheduler")
    schedulerCard.bind({ draft.schedulerOn }, { draft.schedulerOn = it; showSchedulerLine() })
    schedulerCard.onMenu { openClassSheet() }
    schedulerCard.onIcon(SkeletonIcon.SETTINGS) { openClassSettingsSheet() }
}

/** The card's line: `enabled · Realtime`. */
internal fun AddTaskActivity.showSchedulerLine() {
    schedulerCard.detail = if (draft.schedulerOn) schedulerClassShort[classIndex(draft.schedulerClass)] else null
}

internal fun AddTaskActivity.openClassSheet() = sheet {
    title("Scheduler class")
    radios(schedulerClassLabels, schedulerClassLabels[classIndex(draft.schedulerClass)]) {
        draft.schedulerClass = schedulerClassValues[schedulerClassLabels.indexOf(it).coerceAtLeast(0)]
    }
    hairline()
    note(schedulerClassDescriptions[classIndex(draft.schedulerClass)])
    if (draft.schedulerClass == "stop_sched_class") {
        note("Warning: the Stop class is for the kernel. A user task here can starve everything else.")
    }
}

internal fun AddTaskActivity.openClassSettingsSheet() = sheet {
    val activity = this@openClassSettingsSheet
    val cls = draft.schedulerClass
    title(schedulerClassShort[classIndex(cls)])
    when (cls) {
        "dl_sched_class"   -> deadlineRows(activity)
        "rt_sched_class"   -> realtimeRows(activity)
        "stop_sched_class" -> note("Warning: the Stop class is for the kernel. It has no settings.")
        else               -> note("This class has no settings.")
    }
}

private fun FormSheet.Form.deadlineRows(activity: AddTaskActivity) {
    val draft = activity.draft
    note("Earliest Deadline First: the task gets the runtime in every period, finished before the deadline.")
    val preview: (String) -> String? = { parseQuotaInput(it).takeIf { s -> s > 0L }?.let(::formatQuotaDuration) }
    field("Runtime", draft.dlRuntime, hint = "e.g. 10m", check = { TaskChecks.duration(it, required = true) }, preview = preview) { draft.dlRuntime = it }
    field("Deadline", draft.dlDeadline, hint = "e.g. 30m", check = { TaskChecks.duration(it, required = true) }, preview = preview) { draft.dlDeadline = it }
    field("Period (empty = deadline)", draft.dlPeriod, hint = "e.g. 1h", check = { TaskChecks.duration(it, required = false) }, preview = preview) { draft.dlPeriod = it }
    hairline()
    if (activity.pendingDlPeriodStartEpoch != 0L) line("Period start", formatRtSyncTimestamp(activity.pendingDlPeriodStartEpoch))
    button("RT Sync — start the period now") { activity.confirmRtSync() }
}

private fun FormSheet.Form.realtimeRows(activity: AddTaskActivity) {
    val draft = activity.draft
    slider("Priority", 1, 99, draft.rtPriority) { draft.rtPriority = it }
    label("Policy")
    radios(RT_POLICIES, if (draft.rtPolicy == "FIFO") RT_POLICIES[1] else RT_POLICIES[0]) {
        draft.rtPolicy = if (it.startsWith("FIFO")) "FIFO" else "RR"
    }
    label("Active days")
    chips(RT_DAY_NAMES, RT_DAY_NAMES.filterIndexed { i, _ -> draft.rtDays and RT_DAY_FLAGS[i] != 0 }.toSet()) { day, on ->
        val flag = RT_DAY_FLAGS[RT_DAY_NAMES.indexOf(day)]
        draft.rtDays = if (on) draft.rtDays or flag else draft.rtDays and flag.inv()
    }
    field("Activation time", draft.rtActivation, hint = "HH:MM:SS, e.g. 07:30:00", check = TaskChecks::activation) { draft.rtActivation = it }
    field("Slice timeout", draft.rtTimeout, hint = "e.g. 30m, 2h",
        check = { TaskChecks.duration(it, required = false) },
        preview = { parseQuotaInput(it).takeIf { s -> s > 0L }?.let(::formatQuotaDuration) }) { draft.rtTimeout = it }
}

/**
 * RT Sync captures the device time as the start of the Deadline period. If a period start is already set, asks first:
 * syncing overwrites it and resets the SCHED_DEADLINE period clock.
 */
internal fun AddTaskActivity.confirmRtSync() {
    if (pendingDlPeriodStartEpoch == 0L) { applyRtSync(); return }
    MaterialAlertDialogBuilder(this)
        .setTitle("Reset period start?")
        .setMessage(
            "A period start is already set:\n" +
            "${formatRtSyncTimestamp(pendingDlPeriodStartEpoch)}\n\n" +
            "Syncing now will overwrite it with the current device time " +
            "and reset the SCHED_DEADLINE period clock. Continue?"
        )
        .setPositiveButton("Sync now") { _, _ -> applyRtSync() }
        .setNegativeButton("Cancel", null)
        .show()
}

private fun AddTaskActivity.applyRtSync() {
    pendingDlPeriodStartEpoch = clock.nowEpochMillis()
    openSheet?.refresh()
    form?.sync?.invoke()
}

internal fun AddTaskActivity.populateSchedulerSection(task: Task) {
    if (!task.isSchedulerClassOverridden) return
    draft.schedulerOn = true
    draft.schedulerClass = task.schedulerClass
    if (form == null) schedulerCard.checked = true   // the isolated page shows it from the draft
    if (task.schedulerClass == "dl_sched_class") {
        if (task.dlRuntimeSeconds  > 0L) draft.dlRuntime  = formatQuotaDuration(task.dlRuntimeSeconds)
        if (task.dlDeadlineSeconds > 0L) draft.dlDeadline = formatQuotaDuration(task.dlDeadlineSeconds)
        if (task.dlPeriodSeconds   > 0L) draft.dlPeriod   = formatQuotaDuration(task.dlPeriodSeconds)
        // Restore the existing period start so the person can see the anchor and the overwrite warning fires correctly.
        if (task.dlPeriodStartEpoch > 0L) pendingDlPeriodStartEpoch = task.dlPeriodStartEpoch
    }
    if (task.schedulerClass == "rt_sched_class") {
        draft.rtPriority = task.rtPriority
        draft.rtPolicy = if (task.rtPolicy == "FIFO") "FIFO" else "RR"
        draft.rtDays = task.rtActiveDays
        draft.rtActivation = formatActivation(task.rtActivationHour, task.rtActivationMinute, task.rtActivationSecond)
        if (task.rtSliceTimeoutSeconds > 0L) draft.rtTimeout = formatQuotaDuration(task.rtSliceTimeoutSeconds)
    }
}
