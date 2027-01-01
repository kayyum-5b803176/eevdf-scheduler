package com.eevdf.capabilities.tasklistscreen.output

import com.eevdf.capabilities.taskscheduling.RealtimeState
import android.graphics.Color
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.eevdf.capabilities.designsystem.output.TaskCardStyler
import com.eevdf.capabilities.tasklistscreen.R
import com.eevdf.capabilities.tasklistscreen.matchesInstance
import com.eevdf.capabilities.taskscheduling.DeadlineState
import com.eevdf.capabilities.taskscheduling.QuotaState
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.taskstorage.TaskDisplayItem

/**
 * Per-card bind helpers for [TaskAdapter].
 *
 * Separated so priority/badge/quota rendering can be iterated independently
 * of the notice-segment or layout-scale logic. Domain:
 *   • [priorityColor]       — resolve priority tint from theme colors
 *   • [bindPriorityLabel]   — build the SpannableString with scheduler-class banner
 *   • [applyPillColor]      — tint a badge pill drawable
 *   • [TaskAdapter.setQuotaBarTopMargin] — adaptive gap between the two progress bars
 *   • [TaskAdapter.bindLiveValues]      — everything in a row that changes by the clock alone
 */

internal fun priorityColor(holder: TaskViewHolder, task: Task): Int =
    when (task.priority) {
        7    -> androidx.core.content.ContextCompat.getColor(holder.itemView.context, R.color.priority7)
        6    -> androidx.core.content.ContextCompat.getColor(holder.itemView.context, R.color.priority6)
        5    -> androidx.core.content.ContextCompat.getColor(holder.itemView.context, R.color.priority5)
        4    -> androidx.core.content.ContextCompat.getColor(holder.itemView.context, R.color.priority4)
        3    -> androidx.core.content.ContextCompat.getColor(holder.itemView.context, R.color.priority3)
        2    -> androidx.core.content.ContextCompat.getColor(holder.itemView.context, R.color.priority2)
        else -> androidx.core.content.ContextCompat.getColor(holder.itemView.context, R.color.priority1)
    }

internal fun bindPriorityLabel(tv: TextView, task: Task, pColor: Int) {
    val priorityPart = if (task.internalWeight != null)
        "Priority: ${"%.2f".format(task.weight)}"
    else
        "Priority: ${task.priority}"

    val banner = when (task.schedulerClass) {
        "dl_sched_class"   -> "DL"
        "rt_sched_class"   -> "RT"
        "stop_sched_class" -> "STOP"
        "idle_sched_class" -> "IDLE"
        else               -> null
    }
    val bannerColor = when (task.schedulerClass) {
        "dl_sched_class"   -> androidx.core.content.ContextCompat.getColor(tv.context, R.color.bannerDl)
        "rt_sched_class"   -> androidx.core.content.ContextCompat.getColor(tv.context, R.color.bannerRt)
        "stop_sched_class" -> androidx.core.content.ContextCompat.getColor(tv.context, R.color.bannerStop)
        "idle_sched_class" -> androidx.core.content.ContextCompat.getColor(tv.context, R.color.bannerIdle)
        else               -> pColor
    }

    if (banner != null) {
        val full = SpannableString("$banner  $priorityPart")
        full.setSpan(ForegroundColorSpan(bannerColor), 0, banner.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        full.setSpan(StyleSpan(Typeface.BOLD),         0, banner.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        tv.text = full
    } else {
        tv.text = priorityPart
    }
    tv.setTextColor(pColor)
}

internal fun applyPillColor(tv: TextView, context: android.content.Context, @androidx.annotation.ColorRes colorRes: Int) {
    val color = androidx.core.content.ContextCompat.getColor(context, colorRes)
    val bg = tv.background?.mutate()
        ?: androidx.core.content.ContextCompat
            .getDrawable(context, R.drawable.bg_dl_badge)
            ?.mutate()
    (bg as? android.graphics.drawable.GradientDrawable)?.setColor(color)
    tv.background = bg
}

/**
 * Adjusts the gap between the task-progress bar and the quota bar based on
 * the live [com.eevdf.capabilities.designsystem.output.LayoutTokenPrefs] margin scale and whether
 * both bars are currently visible.
 *
 * Found and fixed while wiring the main task list onto the real design-token
 * system: this function read `TaskAdapter.cardHeightScale`, a property
 * removed in that same change — a fourth independent scale-to-dp table that
 * existed alongside the three [com.eevdf.capabilities.designsystem.output.DesignTokens]'s own class
 * doc already describes consolidating, undiscovered until this specific
 * function stopped compiling. [com.eevdf.capabilities.designsystem.output.DesignTokens.rowGapDp]
 * (tighter, both bars visible) and [com.eevdf.capabilities.designsystem.output.DesignTokens.buttonRowGapDp]
 * (looser, single bar) are the closest existing token concepts — reused
 * rather than adding a fifth table, per this file's own "numbers may shift
 * to fit the shared scale" precedent.
 */
internal fun TaskAdapter.setQuotaBarTopMargin(holder: TaskViewHolder, bothBarsVisible: Boolean) {
    val lp    = holder.progressQuota.layoutParams as? LinearLayout.LayoutParams ?: return
    val density = holder.progressQuota.context.resources.displayMetrics.density
    val tokens = com.eevdf.capabilities.designsystem.output.LayoutTokenPrefs.current(holder.progressQuota.context)
    val gapDp = if (bothBarsVisible) tokens.rowGapDp else tokens.buttonRowGapDp
    lp.topMargin = (gapDp * density + 0.5f).toInt()
    holder.progressQuota.layoutParams = lp
}

/**
 * The one place that writes what changes in a row by the clock alone: quota text and bar, DL badge, RT badge and the card's color.
 * Called by the full bind and, once a second, by [TaskAdapter.refreshTimes] (which skips the rest, so nothing flickers). Each had its
 * own copy up to 7.94.5, with different rules, and the row jumped between the two.
 *
 * The quota text and bar are always the task's OWN quota, as it is at [nowMs]. A group above it that is over its quota shows in the
 * color of the card only: "-0s" on a task that has time left would be wrong.
 */
internal fun TaskAdapter.bindLiveValues(holder: TaskViewHolder, item: TaskDisplayItem, nowMs: Long) {
    val task = item.task

    val quota            = this.quota.of(task, nowMs)
    val ownQuotaExceeded = quota.state == QuotaState.OVER
    val ownQuotaWarning  = quota.state == QuotaState.NEARLY
    val isRunning        = item.matchesInstance(runningInstance)
    val budget           = deadline.of(task, nowMs)
    val isDlActive       = budget.state == DeadlineState.ACTIVE

    if (task.quotaSeconds > 0L) {
        holder.tvQuotaRemaining.visibility = View.VISIBLE
        holder.progressQuota.visibility    = View.VISIBLE

        holder.tvQuotaRemaining.text = when {
            quota.state == QuotaState.UNKNOWN -> "quota ?"      // the quota box did not answer: no number is better than a wrong one
            ownQuotaExceeded -> "-${formatQuota(quota.beyondSeconds)}"
            else             -> "+${formatQuota(quota.leftSeconds)}"
        }
        holder.tvQuotaRemaining.setTextColor(
            androidx.core.content.ContextCompat.getColor(
                holder.itemView.context,
                when {
                    ownQuotaExceeded -> R.color.quotaTextExceeded
                    ownQuotaWarning  -> R.color.quotaTextWarning
                    else             -> R.color.quotaTextNormal
                }
            )
        )
        holder.progressQuota.progress = quota.percent
        holder.progressQuota.progressTintList =
            android.content.res.ColorStateList.valueOf(
                androidx.core.content.ContextCompat.getColor(
                    holder.itemView.context,
                    when {
                        ownQuotaExceeded -> R.color.quotaBarExceeded
                        ownQuotaWarning  -> R.color.quotaBarWarning
                        else             -> R.color.quotaBarNormal
                    }
                )
            )
        setQuotaBarTopMargin(
            holder,
            bothBarsVisible = holder.progressBar.visibility == View.VISIBLE
                    || holder.progressNotice.visibility == View.VISIBLE
        )
    } else {
        holder.tvQuotaRemaining.visibility = View.GONE
        holder.progressQuota.visibility    = View.GONE
    }

    // ── DL badge live refresh ──────────────────────────────────────────────
    if (task.isDlConfigured) {
        holder.tvDlStatus.visibility = View.VISIBLE
        holder.tvDlStatus.text = when {
            budget.state == DeadlineState.UNKNOWN -> "DL ?"      // the deadline box did not answer
            isDlActive                            -> formatDlDuration(budget.leftSeconds)
            budget.newPeriodInSeconds > 0         -> formatDlDuration(budget.newPeriodInSeconds)
            else                                  -> "done"
        }
        applyPillColor(
            holder.tvDlStatus, holder.itemView.context,
            if (isDlActive) R.color.pillDlActive else R.color.pillInactive
        )
    } else if (item.isDlHoistedByDescendant) {
        holder.tvDlStatus.visibility = View.VISIBLE
        holder.tvDlStatus.text = "DL ↑"
        applyPillColor(holder.tvDlStatus, holder.itemView.context, R.color.pillDlHoisted)
    } else {
        holder.tvDlStatus.visibility = View.GONE
    }

    // ── RT badge live refresh ──────────────────────────────────────────────
    val window = realtime.of(task, nowMs)
    val isRtActive = window.state == RealtimeState.OPEN
    if (task.isRtConfigured) {
        holder.tvRtStatus.visibility = View.VISIBLE
        if (isRtActive) {
            val secsLeft = window.closesInMs / 1_000L
            holder.tvRtStatus.text = "RT · ${formatDlDuration(secsLeft)}"
            applyPillColor(holder.tvRtStatus, holder.itemView.context, R.color.pillRtActive)
        } else {
            val secsUntil = window.opensInMs / 1_000L
            holder.tvRtStatus.text = when {
                window.state == RealtimeState.UNKNOWN -> "RT ?"      // the realtime box did not answer
                secsUntil < Long.MAX_VALUE / 1_000L   -> "RT in ${formatDlDuration(secsUntil)}"
                else                                  -> "RT · off"
            }
            applyPillColor(holder.tvRtStatus, holder.itemView.context, R.color.pillInactive)
        }
    } else if (item.isRtHoistedByDescendant) {
        holder.tvRtStatus.visibility = View.VISIBLE
        holder.tvRtStatus.text = "RT ↑"
        applyPillColor(holder.tvRtStatus, holder.itemView.context, R.color.pillRtHoisted)
    } else {
        holder.tvRtStatus.visibility = View.GONE
    }

    val cardQuotaExceeded = item.effectiveQuotaExceeded || ownQuotaExceeded
    val cardQuotaWarning  = item.effectiveQuotaWarning  || ownQuotaWarning

    TaskCardStyler.paint(
        holder.card,
        when {
            isRunning  -> 12f
            isDlActive -> 8f
            isRtActive -> 7f
            else       -> 4f
        },
        when {
            isRunning         -> R.color.cardStateRunning
            item.isJumpHighlighted -> R.color.cardStateJumpHighlight
            isDlActive        -> R.color.cardStateDl
            isRtActive        -> R.color.cardStateRt
            cardQuotaExceeded -> R.color.cardStateQuotaExceeded
            cardQuotaWarning  -> R.color.cardStateQuotaWarning
            task.isGroup      -> R.color.cardStateGroup
            else              -> null
        },
    )
}
