package com.eevdf.capabilities.tasklistscreen

import com.eevdf.capabilities.tasklinks.PathStart
import com.eevdf.capabilities.tasklinks.TaskPlace
import com.eevdf.capabilities.taskscheduling.QuotaState
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.taskstorage.TaskLink
import com.eevdf.capabilities.taskstorage.TaskMembership
import com.eevdf.capabilities.taskstorage.scheduling.PlacedTasks

/**
 * A state the timer card's phase-status bar can show. Fixed priority order —
 * this is also the order used to build the ping-pong segment pattern (QUOTA
 * outermost, WAIT innermost when all three are active at once).
 *
 * Which of these is active, and how badly quota is exceeded, is decided HERE; the strip itself
 * (the 7 segments, their colours, the ping-pong and the blinking) is drawn by the timer-card
 * capability from a `CardStrip` — see `MainActivity.refreshPhaseStatusBar`.
 */
internal enum class PhaseStatusState { QUOTA, DELAY, WAIT }

/**
 * The tasks from the top list down to [ref] itself, the groups by the path of this place, whatever is collapsed on the screen. Which groups
 * those are is the hardlink box's answer (7.98.21).
 *
 * Empty when [ref] leads nowhere now (its task or link was deleted, a group above it is hidden) or the box does not answer: a quiet "not
 * exceeded" rather than a guess.
 */
internal fun findAncestorChain(
    ref: TaskInstanceRef, allTasks: List<Task>, links: List<TaskLink>, memberships: List<TaskMembership>, placed: PlacedTasks,
): List<Task> {
    val active = allTasks.filter { !it.isCompleted }
    val byId   = active.associateBy { it.id }
    val task   = byId[ref.taskId] ?: return emptyList()
    // A symlink is shown in its host group, so the way up begins there.
    val host   = ref.symlinkId?.let { id -> links.find { it.id == id && it.targetTaskId == ref.taskId }?.hostGroupId ?: return emptyList() }
    val path   = placed.above(active.map { TaskPlace(it.id, it.parentId) }, memberships, listOf(PathStart(host ?: ref.taskId, ref.membershipId)))?.single()
    if (path == null || !path.toTop || (ref.membershipId != null && host == null && !path.through)) return emptyList()
    return path.groups.reversed().plus(listOfNotNull(host)).map { byId[it] ?: return emptyList() } + task
}

/**
 * True when any task in [chain] (already resolved root-to-self — see
 * [findAncestorChain]) has its own quota exhausted.
 */
internal fun isQuotaChainExhausted(chain: List<Task>, nowMs: Long, quota: QuotaAsker): Boolean = chain.any { quota.isOver(it, nowMs) }

/**
 * How many multiples over quota [task] currently is, at [nowMs]. 0 when
 * quota is disabled or not exceeded — only a genuinely exceeded task
 * contributes anything to the blink-severity comparison.
 */
private fun quotaOverageRatio(task: Task, nowMs: Long, quota: QuotaAsker): Double {
    val answer = quota.of(task, nowMs)
    return if (answer.state == QuotaState.OVER) answer.usedSeconds.toDouble() / task.quotaSeconds else 0.0
}

/**
 * Which segment (0-based) should blink for quota overage, and how fast, or
 * null when nothing should blink.
 *
 * Two independent questions, checked in this order — do not swap them:
 *
 *  1. THE GATE: blinking only makes sense when the bar has nothing else to
 *     say — [activeStates] must be EXACTLY `[QUOTA]`, no DELAY/WAIT mixed
 *     in. This is a property of what the SELECTED card is showing right
 *     now, checked first, regardless of how bad any ancestor's overage is.
 *  2. THE SEVERITY: only once the gate passes, take the WORST overage found
 *     anywhere in [chain] (already resolved root-to-self — see
 *     [findAncestorChain]) — not the first one found (unlike
 *     [isQuotaChainExhausted], which only needs a yes/no answer, this needs
 *     the actual worst number, so a distant ancestor at 8x correctly
 *     outweighs the selected task's own 2x). Each doubling of overage
 *     advances the blink one segment further: 1x → segment 0, 2x → 1,
 *     4x → 2, ... up to segment 6 at 64x. Beyond that, segment 6 has its
 *     own adjustable range instead of a fixed doubling: it blinks at the
 *     normal rate from 64x up to 128x, then switches to a faster blink at
 *     128x and beyond — "off the end of the scale" reads as faster, not as
 *     "stuck," the same way a Geiger counter clicks faster rather than
 *     just staying lit once it's pegged.
 */
internal data class QuotaBlink(val segmentIndex: Int, val fast: Boolean)

internal fun quotaBlinkSegment(
    activeStates: List<PhaseStatusState>, chain: List<Task>, nowMs: Long, quota: QuotaAsker,
): QuotaBlink? {
    if (activeStates != listOf(PhaseStatusState.QUOTA)) return null   // the gate

    val worstRatio = chain.maxOfOrNull { quotaOverageRatio(it, nowMs, quota) } ?: 0.0
    if (worstRatio < 1.0) return null   // nothing in the chain is actually exceeded

    val level = kotlin.math.floor(kotlin.math.ln(worstRatio) / kotlin.math.ln(2.0)).toInt()
    val fast  = worstRatio >= FAST_BLINK_THRESHOLD_RATIO
    return QuotaBlink(level.coerceIn(0, SEGMENT_COUNT - 1), fast)
}

/** Overage at or beyond this ratio switches the last segment to a faster blink. */
private const val FAST_BLINK_THRESHOLD_RATIO = 128.0

/** Fixed segment count of the strip the card draws — never grows, even for a future 4th state. */
private const val SEGMENT_COUNT = 7
