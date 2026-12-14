package com.eevdf.capabilities.tasklistscreen

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.eevdf.capabilities.settingsstorage.contract.DisplayPrefs
import com.eevdf.capabilities.settingsstorage.contract.CalibrateProfile
import com.eevdf.capabilities.settingsstorage.contract.QuickActionPrefs
import com.eevdf.capabilities.designsystem.output.DesignTokens
import com.eevdf.capabilities.designsystem.output.TaskCardStyler
import com.eevdf.capabilities.designsystem.output.TimerFaceStyler
import com.eevdf.capabilities.designsystem.output.LayoutTokenPrefs
import com.eevdf.capabilities.designsystem.R as DesignSystemR

/**
 * Reads Display-settings prefs and card-scale/compact-mode/FAB-visibility rules,
 * pushing them onto the three task adapters and the fixed timer/alarm cards.
 *
 * Extracted from MainActivity (Phase 10) — pure view-mutation logic that owned
 * no state of its own beyond [MainActivity.isCompactModeActive], which stays on
 * the activity since [MainActivity.applyFabVisibility]'s equivalent here reads
 * it via the activity reference, same as every other delegate in this app reads
 * its owner. No behavior changed — every line is the original, moved as-is.
 */
internal class DisplayScaleDelegate(private val activity: MainActivity) {

    /**
     * Reads padding scale (from [LayoutTokenPrefs], not [DisplayPrefs] — the
     * old "Card Height" preference was consolidated into the layout-token
     * system, one padding scale instead of two that happened to agree) and
     * auto-adjust preference, pushing them to all three adapters and the
     * fixed timer / alarm cards.
     *
     * Called on `onResume` so changes made in DisplaySettingsActivity are picked
     * up immediately when the user navigates back.
     *
     * Simple-mode note: when simple mode is enabled the RecyclerView item animator
     * is set to null.  In simple mode `setRunningTask` uses notifyItemChanged on
     * two cards (old running → collapse rows, new running → expand rows), and the
     * DefaultItemAnimator runs a ~250 ms crossfade on each change.  That animation
     * delays both the row-visibility update AND the auto-scroll jump, causing the
     * visual stutter reported by the user.  Removing the animator makes every card
     * change and every scroll instant.  When simple mode is off the animator is
     * restored so normal-mode list updates keep their default feel.
     */
    fun applyDisplayPrefs() {
        val scale      = LayoutTokenPrefs.getPaddingScale(activity)
        val autoAdj    = DisplayPrefs.isAutoAdjustEnabled(activity)
        val simpleMode = DisplayPrefs.isSimpleModeEnabled(activity)
        val unitFormat = DisplayPrefs.isUnitFormatEnabled(activity)

        activity.activeAdapter.setSimpleMode(simpleMode)
        activity.scheduleAdapter.setSimpleMode(simpleMode)
        activity.completedAdapter.setSimpleMode(simpleMode)

        activity.activeAdapter.setUnitFormat(unitFormat)
        activity.scheduleAdapter.setUnitFormat(unitFormat)
        activity.completedAdapter.setUnitFormat(unitFormat)

        // Simple mode: kill the item animator so notifyItemChanged-driven row
        // visibility changes and auto-scroll jumps are both instantaneous.
        // Non-simple mode: restore a fresh DefaultItemAnimator so normal
        // add/remove/change animations work as expected.
        activity.recyclerView.itemAnimator = if (simpleMode) null
                                    else            androidx.recyclerview.widget.DefaultItemAnimator()

        updateCompactMode(scale, autoAdj)
    }

    /**
     * Detects whether the activity is currently running in a floating or
     * picture-in-picture window and updates [MainActivity.isCompactModeActive]
     * accordingly.
     *
     * Floating detection strategy (API 26+):
     *  • PiP mode         → definitive compact trigger
     *  • Multi-window     → compact trigger (covers freeform floating windows,
     *                        split-screen, and any other windowed mode).
     *                        resources.configuration.screenWidthDp reflects the
     *                        real window width, not the physical screen — used
     *                        for logging / future threshold tuning if needed.
     *
     * When auto-adjust is disabled, compact mode is always off regardless of
     * the window state.
     */
    fun updateCompactMode(scale: Int, autoAdjust: Boolean) {
        val density   = activity.resources.displayMetrics.density
        val widthDp   = activity.resources.configuration.screenWidthDp
        val heightDp  = activity.resources.configuration.screenHeightDp
        val inPip     = activity.isInPictureInPictureMode
        val inMulti   = activity.isInMultiWindowMode

        val matched   = DisplayPrefs.matchProfile(activity, widthDp, heightDp)
        val shouldBeCompact = autoAdjust && when (matched) {
            null -> inPip || inMulti
            else -> DisplayPrefs.isCompactProfile(matched)
        }

        activity.isCompactModeActive = shouldBeCompact

        activity.activeAdapter.setCompactMode(shouldBeCompact)
        activity.scheduleAdapter.setCompactMode(shouldBeCompact)
        activity.completedAdapter.setCompactMode(shouldBeCompact)

        // ── Float-mode banner hiding ──────────────────────────────────────────
        // When the window matches the FLOAT calibration profile, hide:
        //   • Banner 1 — toolbar (app name + all menu icons)
        //   • Banner 2 — statsBar (task status statistics)
        // The TabLayout row stays visible so the user can switch tabs.
        // Both banners are restored for any other profile or when auto-adjust
        // is off, so normal / mini / uncalibrated modes are unaffected.
        val isFloatProfile = autoAdjust && matched == CalibrateProfile.MINI
        val bannerVis = if (isFloatProfile) View.GONE else View.VISIBLE
        activity.mainToolbar.visibility = bannerVis
        activity.statsBar.visibility    = bannerVis

        // ── FAB hiding on float / mini profiles ───────────────────────────────
        // When auto-adjust is on and the window matches FLOAT or MINI, both FABs
        // are hidden — the window is too small for them to be useful and they
        // overlap content in compact mode.  NORMAL profile and uncalibrated
        // windows always show the FABs (subject to their own pref gates).
        val isCompactProfile = autoAdjust && matched != null &&
            DisplayPrefs.isCompactProfile(matched)
        applyFabVisibility(isCompactProfile)

        // Scale the fixed card (timer, alarm and wake faces) to match task cards
        applyCardScaleToView(activity.cardTimer.timerContent, scale, density)
        applyCardScaleToView(activity.cardTimer.alarmContent, scale, density)
        applyCardScaleToView(activity.cardTimer.wakeContent, scale, density)
        applyTimerCardGap()
    }

    /**
     * The timer card's outer margin follows the same density rule as the task cards
     * ([TaskCardStyler.gapPx]: half the outer margin on each side), so the card sits
     * one margin away from its neighbours and from the screen edges. The layout file
     * only holds a starting value.
     */
    private fun applyTimerCardGap() {
        val gap = TaskCardStyler.gapPx(activity)
        val lp = activity.cardTimer.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        lp.topMargin = gap
        lp.bottomMargin = gap
        lp.marginStart = gap
        lp.marginEnd = gap
        activity.cardTimer.layoutParams = lp
    }

    /**
     * Scales the padding of a card content [LinearLayout] to match [scale].
     * Delegates to [DesignTokens.paddingDpFor] — the canonical table, shared
     * with [com.eevdf.capabilities.tasklistscreen.output.applyCardScale] (task rows). See
     * [DesignTokens]'s class doc for why this consolidation shifted this
     * card's own padding slightly from its prior independent table.
     */
    fun applyCardScaleToView(layout: LinearLayout, scale: Int, density: Float) {
        val paddingDp = DesignTokens.paddingDpFor(scale)
        val p = (paddingDp * density + 0.5f).toInt()
        layout.setPadding(p, p, p, p)
        TimerFaceStyler.alignEdges(layout, p)   // the Bootstrap timer face's strips reach the card's edges
    }

    /**
     * Controls visibility of both FABs in one place so they always stay in sync.
     *
     * Rules:
     *  • fabAdd — visible when Allow Edit is enabled AND not in a compact
     *    (FLOAT / MINI) calibration profile.
     *  • fabQuickAction — visible when Quick Action pref is on AND not in a
     *    compact profile. Independent of Allow Edit.
     *
     * [suppressForCompactProfile] is true when auto-adjust is on and the current
     * window matches a FLOAT or MINI calibration profile — both FABs are hidden
     * in that case regardless of other prefs, because the window is too small.
     *
     * Called from [updateCompactMode] (which runs inside [applyDisplayPrefs] on
     * every onResume and every relevant configuration / window change).
     */
    fun applyFabVisibility(suppressForCompactProfile: Boolean) {
        val editEnabled  = activity.viewModel.allowEditEnabled.value ?: false
        val quickEnabled = QuickActionPrefs.isQuickActionEnabled(activity)

        activity.fabAdd.visibility =
            if (!suppressForCompactProfile && editEnabled) View.VISIBLE else View.GONE
        // The speed dial hangs off the add button: when that is hidden (Allow Edit off, compact
        // window) it must not stay open on its own.
        if (activity.fabAdd.visibility != View.VISIBLE) activity.setSpeedDialOpen(false, animated = false)

        activity.fabQuickAction.visibility =
            if (!suppressForCompactProfile && quickEnabled) View.VISIBLE else View.GONE

        // Quick Action sits on the add button's row, to its left, so the two never overlap and the speed dial
        // (which opens above the add button) has the column to itself. With no add button it takes that corner.
        val res = activity.resources
        val addVisible = activity.fabAdd.visibility == View.VISIBLE
        val quickVisible = activity.fabQuickAction.visibility == View.VISIBLE
        val cornerPx = res.getDimensionPixelSize(DesignSystemR.dimen.app_card_padding_md)
        val sidePx = res.getDimensionPixelSize(DesignSystemR.dimen.app_fab_size) +
            res.getDimensionPixelSize(DesignSystemR.dimen.app_fab_gap)
        (activity.fabQuickAction.layoutParams as ViewGroup.MarginLayoutParams).let { lp ->
            val end = cornerPx + if (addVisible) sidePx else 0
            if (lp.marginEnd != end) {
                lp.marginEnd = end
                activity.fabQuickAction.layoutParams = lp
            }
        }

        // Keep RecyclerView bottom padding in sync with the VISIBLE buttons so the last card can always scroll clear
        // of them. They share one row now, so the room is the same for one button or two.
        val fabPadPx = if (addVisible || quickVisible) res.getDimensionPixelSize(DesignSystemR.dimen.app_fab_clearance) else 0
        activity.recyclerView.setPadding(
            activity.recyclerView.paddingLeft,
            activity.recyclerView.paddingTop,
            activity.recyclerView.paddingRight,
            fabPadPx
        )
    }
}
