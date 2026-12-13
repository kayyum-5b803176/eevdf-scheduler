package com.eevdf.capabilities.tasklistscreen.output

import android.view.View
import android.widget.LinearLayout
import androidx.recyclerview.widget.RecyclerView
import com.eevdf.capabilities.designsystem.output.LayoutTokenPrefs
import com.eevdf.capabilities.designsystem.output.TaskCardStyler

/**
 * UI-customization layout helpers for [TaskAdapter].
 *
 * Separated so that card-density and simple-mode changes (scale values, new
 * rows) can be made without touching the main adapter binding logic.
 *
 * Domain boundary: anything that adjusts *how big* or *how collapsed* a card
 * is lives here. What the card *shows* lives in BindHelpers.kt.
 */

/**
 * Scales the card's inner padding, outer margins, and row spacing to match
 * the live [LayoutTokenPrefs] settings. Font sizes are never changed by this
 * function specifically — text scale is a separate [com.eevdf.capabilities.designsystem.output.DesignTokens]
 * dimension, applied elsewhere once wired in.
 *
 * Reads [LayoutTokenPrefs.current] directly — the same live token source
 * `CardDensity` (the shared card-view components) and `DisplayScaleDelegate`
 * (the timer/alarm cards) already read — rather than taking a single shared
 * `scale: Int` parameter the way this function used to. That old shape
 * couldn't represent padding and margin moving independently, which they now
 * do (four separately-adjustable sliders, not one). This is the main task
 * list — the primary, most-viewed screen in the app — genuinely wired onto
 * the same design-token system the Layout demo page's "scale" tab controls,
 * not a separate isolated preview of it.
 *
 * `cardTopDp`/`cardBottomDp` are one symmetric [com.eevdf.capabilities.designsystem.output.DesignTokens.outerMarginDp]
 * value applied to both — not two independently-tuned numbers. `progressTopDp`
 * reuses the same margin value directly: the original hand-tuned table's
 * numbers for progress-bar top margin and card top margin were already
 * numerically identical, so this was never two things, just two names for
 * one value.
 */
internal fun applyCardScale(holder: TaskViewHolder, density: Float) {
    val tokens = LayoutTokenPrefs.current(holder.itemView.context)
    val contentPaddingDp = tokens.contentPaddingDp
    val cardMarginDp     = tokens.outerMarginDp
    val rowGapDp         = tokens.rowGapDp
    val btnGapDp         = tokens.buttonRowGapDp

    val px = { dp: Float -> (dp * density + 0.5f).toInt() }

    // Inner content padding
    val p = px(contentPaddingDp)
    holder.layoutCardContent.setPadding(p, p, p, p)
    val ctx = holder.itemView.context
    val endP = TaskCardStyler.endPaddingPx(ctx, p)
    holder.layoutCardContent.setPadding(p, p, endP, p)
    TaskCardStyler.alignEdges(holder.card, p, endP)   // a look's full-width strips take the same side padding

    // Card outer margin — symmetric on all sides (preserve depth marginStart set just before)
    val cardLp = holder.itemView.layoutParams as? RecyclerView.LayoutParams
    cardLp?.let {
        val gap = TaskCardStyler.gapPx(ctx)
        it.topMargin    = gap
        it.bottomMargin = gap
        it.marginEnd    = gap
        holder.itemView.layoutParams = it
    }

    // ProgressBar top margin (both default and notice segmented bar get the same spacing)
    (holder.progressBar.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
        lp.topMargin = px(cardMarginDp)
        holder.progressBar.layoutParams = lp
    }
    (holder.progressNotice.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
        lp.topMargin = px(cardMarginDp)
        holder.progressNotice.layoutParams = lp
    }

    // Row 2 (time info) top margin
    (holder.rowTimeInfo.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
        lp.topMargin = px(rowGapDp)
        holder.rowTimeInfo.layoutParams = lp
    }

    // Row 3 (EEVDF metrics) top margin
    (holder.rowEevdfMetrics.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
        lp.topMargin = px(rowGapDp)
        holder.rowEevdfMetrics.layoutParams = lp
    }

    // Row 4 (action buttons) top margin
    (holder.rowActionButtons.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
        lp.topMargin = px(btnGapDp)
        holder.rowActionButtons.layoutParams = lp
    }
}

/**
 * Applies horizontal gap between the action-row buttons that are currently
 * VISIBLE (Revert/ResetSlice/GroupToggle/Run/Complete/Delete — which of
 * these are visible varies by task state). A genuinely new capability, not
 * a fix: these buttons previously had no spacing mechanism between them at
 * all in the task card file (`assets/cards/task.card.yaml`; it was `item_task.xml`).
 *
 * Called SEPARATELY from [applyCardScale], and specifically AFTER button
 * visibility is finalized for this bind — `applyCardScale` runs earlier in
 * the bind sequence, before visibility is set for the current task, so
 * computing "which buttons are visible" there would read stale visibility
 * left over from whatever task this recycled ViewHolder held previously.
 *
 * The first VISIBLE button in the row gets no leading margin — this is a
 * gap BETWEEN buttons, not a gap before every button including the first.
 */
internal fun applyColumnGap(holder: TaskViewHolder, density: Float) {
    val tokens = LayoutTokenPrefs.current(holder.itemView.context)
    val gapPx = (tokens.columnGapDp * density + 0.5f).toInt()

    val buttonsInOrder = listOf(
        holder.btnRevert, holder.btnResetSlice, holder.btnGroupToggle,
        holder.btnRun, holder.btnComplete, holder.btnDelete,
    )
    // The moon button (btnSleep) is anchored to the left edge, separated from the
    // right-aligned group by a flexible spacer, so it is deliberately not part of
    // this left-to-right gap sequence — the first button AFTER the spacer must
    // still get no leading margin.
    var seenFirstVisible = false
    for (button in buttonsInOrder) {
        val lp = button.layoutParams as? LinearLayout.LayoutParams ?: continue
        if (button.visibility == View.VISIBLE) {
            lp.marginStart = if (seenFirstVisible) gapPx else 0
            seenFirstVisible = true
        } else {
            lp.marginStart = 0
        }
        button.layoutParams = lp
    }
}

/**
 * Hides (or restores) the stat rows when [compact] is true (window calibrate /
 * floating mode active).
 *
 * Collapses both stat rows as units so no child text leaks through:
 *   • Row 1 (rowTimeInfo)     — TRT | time remaining
 *   • Row 2 (rowEevdfMetrics) — VRT | VDL | RS | Runs
 *
 * On restore, individual child views are explicitly set to VISIBLE so a
 * holder recycled from a previous compact bind comes back clean.
 *
 * Selected / running cards are intentionally NOT exempted: in float mode the
 * card stays collapsed even when tapped — applySimpleMode() respects this
 * because it checks hideNonEssentialStats before restoring any rows.
 */
internal fun applyCompactMode(holder: TaskViewHolder, compact: Boolean) {
    if (compact) {
        // Collapse both stat rows entirely — row 1 hides tvTimeSlice AND
        // tvRemaining; row 2 hides VRT / VDL / RS / Runs.
        holder.rowTimeInfo.visibility     = View.GONE
        holder.rowEevdfMetrics.visibility = View.GONE
    } else {
        // Restore rows and ensure every child is visible (a holder previously
        // bound in compact mode may have stale GONE children).
        holder.rowTimeInfo.visibility     = View.VISIBLE
        holder.rowEevdfMetrics.visibility = View.VISIBLE
        holder.tvTimeSlice.visibility     = View.VISIBLE
        holder.tvVruntime.visibility      = View.VISIBLE
        holder.tvVdeadline.visibility     = View.VISIBLE
        holder.tvCpuShare.visibility      = View.VISIBLE
        holder.tvRunCount.visibility      = View.VISIBLE
    }
}

/**
 * Simple mode: when [simpleModeEnabled] is true and this card is NOT selected
 * ([isSelected] = false), collapse only the text stat rows:
 *   • Row 1 (rowTimeInfo)    — TRT / time slice
 *   • Row 2 (rowEevdfMetrics) — VRT / VDL / RS / Runs
 *
 * The progress bars (progressTask + progressQuota) are intentionally kept
 * VISIBLE on collapsed cards for two reasons:
 *   1. They provide useful at-a-glance status without reading any text.
 *   2. Keeping them present prevents a two-step resize flicker on close.
 *
 * When the card IS selected (running task or user-tapped), all stat rows are
 * restored. Must be called AFTER applyCompactMode() so compact-mode GONE
 * wins when both features are active at the same time.
 */
internal fun applySimpleMode(
    holder: TaskViewHolder,
    simpleModeEnabled: Boolean,
    isSelected: Boolean,
    hideNonEssentialStats: Boolean
) {
    if (!simpleModeEnabled) return   // feature off — nothing to do

    if (isSelected) {
        // Expand: restore stat rows (only when compact mode hasn't hidden them)
        if (!hideNonEssentialStats) {
            holder.rowTimeInfo.visibility     = View.VISIBLE
            holder.rowEevdfMetrics.visibility = View.VISIBLE
            holder.tvVruntime.visibility      = View.VISIBLE
            holder.tvVdeadline.visibility     = View.VISIBLE
            holder.tvCpuShare.visibility      = View.VISIBLE
            holder.tvRunCount.visibility      = View.VISIBLE
            holder.tvTimeSlice.visibility     = View.VISIBLE
        }
        // Progress bars are left as set by quota/task logic above — no touch needed
    } else {
        // Collapse: hide only the text stat rows.
        // Progress bars stay as-is so there is no height jump on close/open.
        holder.rowTimeInfo.visibility     = View.GONE
        holder.rowEevdfMetrics.visibility = View.GONE
    }
}
