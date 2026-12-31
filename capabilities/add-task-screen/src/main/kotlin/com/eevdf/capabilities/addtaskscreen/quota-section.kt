package com.eevdf.capabilities.addtaskscreen

import com.eevdf.capabilities.designsystem.entities.SkeletonIcon
import com.eevdf.capabilities.taskscheduling.SemaphoreRules
import com.eevdf.capabilities.taskstorage.Task

/**
 * Limits card: three icons — quota (hourglass), pinned share (percent), semaphore slots (layers, for groups). The three
 * sheets are in this file, pinned-share-section.kt and semaphore-section.kt. Duration parsing/formatting is in task-input.kt.
 *
 * Quota: an empty quota means no quota. The period starts at 1d. Quota may not exceed the period.
 */

internal fun AddTaskActivity.bindLimitsCard() {
    limitsCard = screen.menu("limits")
    limitsCard.icon(SkeletonIcon.HOURGLASS) { openQuotaSheet() }
    limitsCard.icon(SkeletonIcon.PERCENT) { openShareSheet() }
    slotsIcon = limitsCard.icon(SkeletonIcon.LAYERS) { openSemaphoreSheet() }
}

/** `quota 2h/1d · share 12.50% · 3 slots`, or `no limits`. */
internal fun AddTaskActivity.showLimitsLine() {
    val parts = ArrayList<String>()
    val q = parseQuotaInput(draft.quota)
    if (q > 0L) parts += "quota ${formatQuotaDuration(q)}/${formatQuotaDuration(parseQuotaInput(draft.period).coerceAtLeast(1L))}"
    draft.share.trim().toDoubleOrNull()?.let { parts += "share ${"%.2f".format(it)}%" }
    if (slotsAvailable() && draft.semaphoreOn) parts += "${draft.semaphoreLimit} slots"
    limitsCard.metric = if (parts.isEmpty()) "no limits" else parts.joinToString(" · ")
    slotsIcon.enabled = slotsAvailable()
}

/** Slots exist for groups only (and only while groups are enabled). */
internal fun AddTaskActivity.slotsAvailable(): Boolean = groupsEnabled && draft.isGroup

internal fun AddTaskActivity.openQuotaSheet() = sheet {
    title("Quota")
    note("At most this much run time in each period. Leave the quota empty for no quota.")
    field("Quota", draft.quota, hint = "e.g. 30m, 2h, 1d",
        check = { TaskChecks.duration(it, required = false) ?: TaskChecks.quota(it, draft.period) },
        preview = { parseQuotaInput(it).takeIf { s -> s > 0L }?.let(::formatQuotaDuration) }) { draft.quota = it }
    field("Period", draft.period, hint = "e.g. 1d, 7d",
        check = { TaskChecks.duration(it, required = true) ?: TaskChecks.quota(draft.quota, it) },
        preview = { parseQuotaInput(it).takeIf { s -> s > 0L }?.let(::formatQuotaDuration) }) { draft.period = it }
}

internal fun AddTaskActivity.populateQuotaSection(task: Task) {
    if (task.quotaSeconds <= 0L) return
    draft.quota = formatQuotaDuration(task.quotaSeconds)
    draft.period = formatQuotaDuration(task.quotaPeriodSeconds)
}

/** Quota and period to save: (0, 86400) when there is no quota; null when what is typed is not acceptable. */
internal fun AddTaskActivity.readQuota(): Pair<Long, Long>? {
    if (draft.quota.isBlank()) return 0L to 86400L
    if (TaskChecks.quota(draft.quota, draft.period) != null) return null
    return parseQuotaInput(draft.quota) to parseQuotaInput(draft.period)
}

internal fun semaphoreRange() = "${SemaphoreRules.MIN_LIMIT} to ${SemaphoreRules.MAX_LIMIT}"
