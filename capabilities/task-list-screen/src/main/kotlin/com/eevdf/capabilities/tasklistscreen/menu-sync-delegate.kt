package com.eevdf.capabilities.tasklistscreen

import android.animation.ObjectAnimator
import android.content.res.ColorStateList
import android.view.Menu
import android.view.MenuItem
import android.view.View
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import com.eevdf.capabilities.designsystem.output.StatusActionView
import com.eevdf.capabilities.navigationroutes.AppRoutes
import com.eevdf.kernel.eventbus.SyncPhase
import com.eevdf.kernel.eventbus.SyncStatus
import com.eevdf.capabilities.tasklistscreen.R
import com.eevdf.capabilities.countdowntimer.TimerCardAction
import android.widget.Toast

/**
 * Owns the options menu — inflation, item-selection handling, the sync status
 * icon (color + spin animation), and the key1 "Schedule Next" status dot.
 *
 * The overflow menu is tab-aware: [syncTabVisibility] decides which items
 * show on which of the three tabs (Queue/Schedule share a base sequence plus
 * their own drill-down toggle; the third tab shows Clear Completed on
 * Completed and just Settings + Bus log on Sleep / Wait, so the 3-dot
 * button is never left with nothing in it) — see the comment above that
 * function for the full breakdown.
 */
internal class MenuSyncDelegate(private val activity: MainActivity) {

    fun inflateMenu(menu: Menu): Boolean {
        activity.menuInflater.inflate(R.menu.main_menu, menu)
        activity.groupsMenuItem       = menu.findItem(R.id.action_toggle_groups)
        activity.groupsMenuItem?.isChecked = activity.viewModel.groupsEnabled.value ?: false
        activity.queueDrillMenuItem    = menu.findItem(R.id.action_toggle_queue_drill)
        activity.scheduleDrillMenuItem = menu.findItem(R.id.action_toggle_schedule_drill)
        activity.globalRotateMenuItem = menu.findItem(R.id.action_toggle_global_rotate)
        activity.globalRotateMenuItem?.isChecked = activity.viewModel.globalRotateEnabled.value ?: false
        activity.allowEditMenuItem    = menu.findItem(R.id.action_allow_edit)
        activity.allowEditMenuItem?.isChecked = activity.viewModel.allowEditEnabled.value ?: false
        activity.autoScrollMenuItem   = menu.findItem(R.id.action_auto_scroll)
        activity.autoScrollMenuItem?.isChecked = activity.viewModel.autoScrollEnabled.value ?: false
        activity.settingsMenuItem       = menu.findItem(R.id.action_settings)
        activity.busLogMenuItem       = menu.findItem(R.id.action_bus_log)
        activity.clearCompletedMenuItem = menu.findItem(R.id.action_clear_completed)
        syncTabVisibility()

        // ── Sync icon action view ─────────────────────────────────────────────
        menu.findItem(R.id.action_sync)?.let { item ->
            val syncView = StatusActionView(activity, R.drawable.ic_sync, "Sync status")
            item.actionView = syncView
            activity.syncDotView  = syncView.dot
            activity.syncIconView = syncView.icon
            syncView.setOnClickListener {
                // Tap sync icon → ask for a full sync now (Topics.SYNC_NOW_REQUESTED)
                activity.viewModel.requestSyncNow()
                Toast.makeText(activity, "Syncing…", Toast.LENGTH_SHORT).show()
            }
        }

        // Action view supports both tap and long-press; a plain MenuItem only fires tap.
        menu.findItem(R.id.action_schedule_next)?.let { item ->
            val view = StatusActionView(activity, R.drawable.outline_skip_next_24, "Schedule Next")
            item.actionView = view
            // Grab the status dot so timerCardAction observer can tint it.
            activity.schedNextDotView = view.dot

            // Tap — two cases:
            //   Case 1: any non-interrupt leaf task is visible in the current tab
            //           → jump to the first visible leaf (interrupt tasks skipped).
            //   Case 2: all tasks are under collapsed groups (no non-interrupt leaf
            //           visible) → select the assigned interrupt task instead.
            view.setOnClickListener {
                val list = if (activity.currentTab == 0) activity.viewModel.flatActiveTasks.value
                           else                 activity.viewModel.flatScheduleOrder.value
                val hasLeaves = list?.any {
                    !it.task.isGroup && !it.task.isCompleted && !it.task.isInterrupt
                } == true
                activity.haptic(view)
                if (hasLeaves) {
                    activity.viewModel.jumpToFirst(onQueueTab = activity.currentTab == 0)
                } else {
                    // No visible normal tasks — fall back to the active interrupt slot
                    activity.viewModel.jumpToInterrupt()
                }
            }
            // Hold → toggle timer card open/closed (UI only — timer state unchanged). The flag is
            // persisted by the ViewModel, which also tells the timer-card capability (an expired alarm
            // and a wake card are drawn regardless).
            //   • Alarm ringing → no-op (the expired card must stay visible)
            //   • Card shown + active task  → hide it; dot switches to colored state
            //   • Card hidden + active task → show it; dot reverts to grey
            //   • No active task            → no-op
            view.setOnLongClickListener {
                activity.haptic(view)
                val action = activity.viewModel.timerCardAction.value
                when {
                    action is TimerCardAction.Expired -> Unit   // can't hide a ringing alarm
                    activity.viewModel.currentTask.value == null -> Unit
                    else -> activity.viewModel.setCardManuallyHidden(!activity.isCardManuallyHidden)
                }
                updateScheduleNextDot()
                true
            }
        }
        // ── Overflow (3-dot) long-press: global group collapse / expand ───────
        // Deferred with toolbar.post so the overflow button is in the view tree.
        // Collapse if any non-interrupt leaf is visible; expand if all collapsed.
        // Interrupt-task ancestor groups are excluded from the toggle.
        activity.findViewById<Toolbar>(R.id.toolbar)?.post {
            val desc = activity.getString(androidx.appcompat.R.string.abc_action_menu_overflow_description)
            findViewByContentDesc(activity.findViewById(R.id.toolbar), desc)
                ?.setOnLongClickListener { v ->
                    activity.haptic(v)
                    val list = if (activity.currentTab == 0) activity.viewModel.flatActiveTasks.value
                               else                 activity.viewModel.flatScheduleOrder.value
                    val hasLeaves = list?.any {
                        !it.task.isGroup && !it.task.isCompleted && !it.task.isInterrupt
                    } == true
                    activity.viewModel.toggleAllGroupsGlobal(
                        onQueueTab       = activity.currentTab == 0,
                        hasVisibleLeaves = hasLeaves
                    )
                    true
                }
        }

        return true
    }

    fun handleItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_toggle_groups -> {
                activity.viewModel.toggleGroupsEnabled()
                item.isChecked = activity.viewModel.groupsEnabled.value ?: false
                syncTabVisibility()
                true
            }
            R.id.action_toggle_queue_drill -> {
                activity.viewModel.toggleQueueListStyle()
                item.isChecked = activity.viewModel.queueListStyle.value == TaskListStyle.DRILL_DOWN
                true
            }
            R.id.action_toggle_schedule_drill -> {
                activity.viewModel.toggleScheduleListStyle()
                item.isChecked = activity.viewModel.scheduleListStyle.value == TaskListStyle.DRILL_DOWN
                true
            }
            R.id.action_toggle_global_rotate -> {
                activity.viewModel.toggleGlobalRotate()
                item.isChecked = activity.viewModel.globalRotateEnabled.value ?: false
                true
            }
            R.id.action_allow_edit -> {
                activity.viewModel.toggleAllowEdit()
                item.isChecked = activity.viewModel.allowEditEnabled.value ?: false
                true
            }
            R.id.action_auto_scroll -> {
                activity.viewModel.toggleAutoScroll()
                item.isChecked = activity.viewModel.autoScrollEnabled.value ?: false
                true
            }
            R.id.action_clear_completed -> { activity.viewModel.clearCompleted(); true }
            R.id.action_settings -> {
                activity.startActivity(AppRoutes.settings(activity))
                true
            }
            R.id.action_timeline -> {
                activity.startActivity(AppRoutes.timeline(activity))
                true
            }
            R.id.action_bus_log -> {
                activity.startActivity(AppRoutes.busLog(activity))
                true
            }
            else -> false
        }
    }

    // ── Tab-aware overflow menu ───────────────────────────────────────────────
    //
    // Queue (tab 0) and Schedule (tab 1) share one base sequence — Settings,
    // Bus log, Timeline, Allow Edit, Auto Scroll, Enable Group, Global Rotate — with
    // each tab appending its own drill-down toggle after that sequence.
    //
    // The third tab shows less, depending on its mode:
    //   • Completed — only Clear Completed; none of the settings-ish toggles are
    //     relevant there.
    //   • Sleep / Wait — Settings and Bus log only. They are app-wide, not tied to
    //     any list, so they are always relevant; the list toggles stay hidden as on
    //     Completed, and Clear Completed is hidden (it would clear completed tasks
    //     the person cannot see).
    //
    // WHY Sleep / Wait must keep something: every overflow item is
    // showAsAction="never", and Android REMOVES the 3-dot button when no overflow item
    // is visible. Before 6.54.3 Sleep and Wait hid all of them, so the button vanished
    // (and with it its long-press "collapse / expand all groups" handler). Every tab
    // and mode now has at least one visible overflow item, so the button never goes.
    //
    // Sync and Schedule Next are pinned toolbar action icons, not overflow items, and
    // are unaffected by tab — they stay visible on every tab.
    //
    // Called from inflateMenu() (initial state), from MainActivity's
    // TabLayout.OnTabSelectedListener on every tab change, and from the completed-tab
    // mode observer when Completed / Sleep / Wait is switched, so the menu always
    // reflects whichever tab and mode is currently open.

    fun syncTabVisibility() {
        val onThirdTab  = activity.currentTab == 2
        val thirdMode   = activity.viewModel.completedTabMode.value ?: CompletedTabMode.COMPLETED
        val onCompleted = onThirdTab && thirdMode == CompletedTabMode.COMPLETED
        val groupsOn    = activity.viewModel.groupsEnabled.value ?: false

        // App-wide items: shown everywhere except Completed proper. This is what keeps the
        // overflow button alive on Sleep and Wait (see above).
        activity.settingsMenuItem?.isVisible      = !onCompleted
        activity.busLogMenuItem?.isVisible      = !onCompleted

        // List toggles: Queue / Schedule only — hidden on the whole third tab, whatever its mode.
        activity.allowEditMenuItem?.isVisible     = !onThirdTab
        activity.autoScrollMenuItem?.isVisible    = !onThirdTab
        activity.groupsMenuItem?.isVisible        = !onThirdTab
        activity.globalRotateMenuItem?.isVisible  = !onThirdTab

        // Per-tab drill-down toggle: each tab shows only its own, and only
        // when groups are enabled (same "no hierarchy to drill into
        // otherwise" gating as before this menu became tab-aware).
        activity.queueDrillMenuItem?.apply {
            isVisible = activity.currentTab == 0 && groupsOn
            isChecked = activity.viewModel.queueListStyle.value == TaskListStyle.DRILL_DOWN
        }
        activity.scheduleDrillMenuItem?.apply {
            isVisible = activity.currentTab == 1 && groupsOn
            isChecked = activity.viewModel.scheduleListStyle.value == TaskListStyle.DRILL_DOWN
        }

        // Clear Completed: the mirror image — only meaningful on Completed proper.
        // Hidden in Sleep and Wait modes: it would clear completed tasks the person cannot see.
        activity.clearCompletedMenuItem?.isVisible = onCompleted
    }

    // ── Key1 (Schedule Next) dot update ──────────────────────────────────────

    /**
     * Updates the key1 status dot to reflect timer state — but only when the
     * timer card is manually hidden.  While the card is open (visible) the dot
     * stays grey because the card itself already shows the full state; coloring
     * the dot too would be redundant and visually noisy.
     *
     * Call from:
     *  • timerCardAction observer  — timer state changed
     *  • key1 hold handler         — card visibility toggled
     */
    fun updateScheduleNextDot() {
        val dot = activity.schedNextDotView ?: return
        val grey = android.graphics.Color.parseColor("#9E9E9E")
        val color = if (activity.isCardManuallyHidden) {
            // Card is hidden — show actual timer state so user knows what's running.
            // Hidden (no task) and Unavailable have no meaningful colour → grey.
            // Expired never reaches here (the alarm forces the card visible).
            val action = activity.viewModel.timerCardAction.value
            when (action) {
                null,
                is TimerCardAction.Hidden,
                is TimerCardAction.Unavailable -> grey
                else -> ContextCompat.getColor(activity, action.colorRes)
            }
        } else {
            // Card is visible (or no task) — grey dot; card shows the state
            grey
        }
        dot.visibility = View.VISIBLE
        dot.backgroundTintList = ColorStateList.valueOf(color)
    }

    // ── View-tree helper ──────────────────────────────────────────────────────

    /**
     * Recursively walks [root]'s view tree and returns the first child whose
     * [android.view.View.contentDescription] exactly matches [desc], or null.
     * Used to locate the overflow (3-dot) button by its AppCompat content-
     * description, which is the only stable cross-version identifier.
     */
    private fun findViewByContentDesc(
        root: android.view.ViewGroup,
        desc: String
    ): android.view.View? {
        for (i in 0 until root.childCount) {
            val child = root.getChildAt(i)
            if (child.contentDescription?.toString() == desc) return child
            if (child is android.view.ViewGroup) {
                val found = findViewByContentDesc(child, desc)
                if (found != null) return found
            }
        }
        return null
    }

    // ── Sync icon update ──────────────────────────────────────────────────────

    /**
     * Updates the sync status dot color and the sync icon spin animation
     * from the current [SyncStatus] (`Topics.SYNC_STATUS_CHANGED`).
     *
     *   DISABLED / IDLE  → gray dot,  no spin
     *   SYNCING          → amber dot, spin animation
     *   OK               → green dot, no spin; orange while no other device has confirmed the newest changes
     *   ERROR            → red dot,   no spin
     */
    fun updateSyncIcon(state: SyncStatus) {
        val dot  = activity.syncDotView  ?: return
        val icon = activity.syncIconView ?: return

        val color = when (state.phase) {
            SyncPhase.OK      -> if (state.waiting) android.graphics.Color.parseColor("#FF9800") // amber
                                 else android.graphics.Color.parseColor("#4CAF50") // green
            SyncPhase.ERROR   -> android.graphics.Color.parseColor("#F44336") // red
            SyncPhase.SYNCING -> android.graphics.Color.parseColor("#FF9800") // amber
            else              -> android.graphics.Color.parseColor("#9E9E9E") // gray
        }
        dot.backgroundTintList = ColorStateList.valueOf(color)

        // Spin animation while syncing
        if (state.phase == SyncPhase.SYNCING) {
            if (activity.syncSpinAnim?.isRunning != true) {
                activity.syncSpinAnim = ObjectAnimator.ofFloat(icon, "rotation", 0f, 360f).apply {
                    duration    = 1000
                    repeatCount = ObjectAnimator.INFINITE
                    start()
                }
            }
        } else {
            activity.syncSpinAnim?.cancel()
            activity.syncSpinAnim = null
            icon.rotation = 0f
        }

        dot.contentDescription =
            when {
                state.phase == SyncPhase.ERROR -> "Sync error: ${state.message ?: "unknown"}"
                state.waiting -> "Waiting for another device"
                else -> null
            }
    }
}
