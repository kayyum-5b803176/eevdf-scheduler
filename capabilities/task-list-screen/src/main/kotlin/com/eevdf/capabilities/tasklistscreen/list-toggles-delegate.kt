package com.eevdf.capabilities.tasklistscreen

import android.content.SharedPreferences
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData

/**
 * Owns every user-facing toggle that is persisted to [SharedPreferences].
 *
 * Domains covered:
 *  - Groups mode
 *  - Global Rotate mode (including the saved-state needed by Auto mode)
 *  - Allow Edit mode
 *  - Auto Scroll mode
 *  - Auto mode (saves / restores Global Rotate on toggle)
 *  - Last-selected tab
 *
 * Adding a new toggle:
 *  1. Add a private KEY_ constant.
 *  2. Add a private MutableLiveData + public LiveData pair.
 *  3. Add a toggle function.
 *  No other delegate or the ViewModel itself needs to change.
 */
internal class ListTogglesDelegate(private val prefs: SharedPreferences) {

    // ── Preference keys ───────────────────────────────────────────────────────

    private val KEY_GROUPS                    = "groups_enabled"
    private val KEY_GLOBAL_ROTATE             = "global_rotate_enabled"
    private val KEY_ALLOW_EDIT                = "allow_edit_enabled"
    private val KEY_AUTO_SCROLL               = "auto_scroll_enabled"
    private val KEY_NEXT_BUTTON_SHOWS_AUTO    = "next_button_shows_auto"
    private val KEY_LAST_TAB                  = "last_tab"
    private val KEY_SELECTED_TASK_ID          = "selected_timer_task_id"
    private val KEY_SELECTED_TASK_MEMBERSHIP_ID = "selected_timer_task_membership_id"
    private val KEY_SELECTED_TASK_SYMLINK_ID    = "selected_timer_task_symlink_id"
    private val KEY_CARD_MANUALLY_HIDDEN      = "timer_card_manually_hidden"
    private val KEY_QUEUE_LIST_STYLE          = "queue_list_style"
    private val KEY_SCHEDULE_LIST_STYLE       = "schedule_list_style"

    // ── Groups ────────────────────────────────────────────────────────────────

    private val _groupsEnabled = MutableLiveData<Boolean>(prefs.getBoolean(KEY_GROUPS, false))
    val groupsEnabled: LiveData<Boolean> = _groupsEnabled

    fun toggleGroupsEnabled() {
        val next = !(_groupsEnabled.value ?: false)
        prefs.edit().putBoolean(KEY_GROUPS, next).apply()
        _groupsEnabled.value = next
    }

    // ── Global Rotate ─────────────────────────────────────────────────────────
    //
    // ON: [SchedulerDelegate.rotateGlobal] — auto-depth-aware, jumps between
    // top-level entries (diving deeper when a level has nothing else to
    // rotate through, but only through what's actually visible/expanded on
    // screen right now).
    // OFF: [SchedulerDelegate.rotateSiblings] — stays at the current level.

    private val _globalRotateEnabled =
        MutableLiveData<Boolean>(prefs.getBoolean(KEY_GLOBAL_ROTATE, false))
    val globalRotateEnabled: LiveData<Boolean> = _globalRotateEnabled

    fun toggleGlobalRotate() {
        val next = !(_globalRotateEnabled.value ?: false)
        prefs.edit().putBoolean(KEY_GLOBAL_ROTATE, next).apply()
        _globalRotateEnabled.value = next
    }

    // ── Allow Edit ────────────────────────────────────────────────────────────

    private val _allowEditEnabled =
        MutableLiveData<Boolean>(prefs.getBoolean(KEY_ALLOW_EDIT, false))
    val allowEditEnabled: LiveData<Boolean> = _allowEditEnabled

    fun toggleAllowEdit() {
        val next = !(_allowEditEnabled.value ?: false)
        prefs.edit().putBoolean(KEY_ALLOW_EDIT, next).apply()
        _allowEditEnabled.value = next
    }

    // ── Auto Scroll ───────────────────────────────────────────────────────────

    private val _autoScrollEnabled =
        MutableLiveData<Boolean>(prefs.getBoolean(KEY_AUTO_SCROLL, false))
    val autoScrollEnabled: LiveData<Boolean> = _autoScrollEnabled

    fun toggleAutoScroll() {
        val next = !(_autoScrollEnabled.value ?: false)
        prefs.edit().putBoolean(KEY_AUTO_SCROLL, next).apply()
        _autoScrollEnabled.value = next
    }

    // ── Next/Auto button arm state ───────────────────────────────────────────
    //
    // Purely which label the Next/Auto button currently shows — NOT a
    // scheduling mode. Previously ("Auto mode") this was a persistent
    // background flag that auto-advanced to a new task the instant a timer
    // expired, and had a side effect on Global Rotate (forced it off, restored
    // it when Auto mode turned off again). Both removed: Auto is now a
    // manual, one-shot action, triggered only by tapping the button while
    // armed to "Auto" (see SchedulerDelegate.triggerAutoJump) — never
    // automatically on timer expiry. Global Rotate is now a fully independent
    // preference, same as any other toggle in this class.

    private val _nextButtonShowsAuto =
        MutableLiveData<Boolean>(prefs.getBoolean(KEY_NEXT_BUTTON_SHOWS_AUTO, false))
    val nextButtonShowsAuto: LiveData<Boolean> = _nextButtonShowsAuto

    /** Hold gesture on the Next/Auto button — flips which label is armed for
     * the next tap. No side effects, no persistence of scheduling behavior,
     * just which action a tap will perform next. */
    fun toggleNextButtonMode() {
        val next = !(_nextButtonShowsAuto.value ?: false)
        prefs.edit().putBoolean(KEY_NEXT_BUTTON_SHOWS_AUTO, next).apply()
        _nextButtonShowsAuto.value = next
    }

    // ── Tab persistence ───────────────────────────────────────────────────────

    fun saveTab(tab: Int) { prefs.edit().putInt(KEY_LAST_TAB, tab).apply() }
    fun getSavedTab(): Int = prefs.getInt(KEY_LAST_TAB, 0)

    // ── Timer-card persistence (selected task + manual-hide state) ────────────
    //
    //  The merged timer card must survive both reboot and app re-open, restoring:
    //   • WHICH task was last selected (so the card reopens on the same task), and
    //   • WHETHER the user had manually closed it (so a closed card stays closed).
    //
    //  The full placement (task id + which hardlink/symlink, if any) is stored
    //  now, not just the task id — see TaskInstanceRef's KDoc. The live Task
    //  row is re-read from the DB on startup so any state change (paused /
    //  reset / completed) is reflected. A null id means "no task selected";
    //  the card stays hidden. Additive: an old prefs value with only the task
    //  id saved (from before this) just means "no membership/symlink," which
    //  is the correct, safe default — no migration needed.

    /** Persisted placement of the last task seated on the timer card, or null if none. */
    fun saveSelectedTaskId(ref: TaskInstanceRef?) {
        prefs.edit().apply {
            if (ref == null) {
                remove(KEY_SELECTED_TASK_ID)
                remove(KEY_SELECTED_TASK_MEMBERSHIP_ID)
                remove(KEY_SELECTED_TASK_SYMLINK_ID)
            } else {
                putString(KEY_SELECTED_TASK_ID, ref.taskId)
                if (ref.membershipId == null) remove(KEY_SELECTED_TASK_MEMBERSHIP_ID)
                else                          putString(KEY_SELECTED_TASK_MEMBERSHIP_ID, ref.membershipId)
                if (ref.symlinkId == null) remove(KEY_SELECTED_TASK_SYMLINK_ID)
                else                       putString(KEY_SELECTED_TASK_SYMLINK_ID, ref.symlinkId)
            }
        }.apply()
    }

    fun getSavedSelectedTaskId(): String? = prefs.getString(KEY_SELECTED_TASK_ID, null)

    /** The placement the saved selection was viewed through, or null if none was saved. */
    fun getSavedSelectedInstanceRef(): TaskInstanceRef? {
        val taskId = getSavedSelectedTaskId() ?: return null
        return TaskInstanceRef(
            taskId = taskId,
            symlinkId = prefs.getString(KEY_SELECTED_TASK_SYMLINK_ID, null),
            membershipId = prefs.getString(KEY_SELECTED_TASK_MEMBERSHIP_ID, null),
        )
    }

    /** Persisted manual-hide flag — true when the user closed the card by hand. */
    fun saveCardManuallyHidden(hidden: Boolean) {
        prefs.edit().putBoolean(KEY_CARD_MANUALLY_HIDDEN, hidden).apply()
    }

    fun getSavedCardManuallyHidden(): Boolean =
        prefs.getBoolean(KEY_CARD_MANUALLY_HIDDEN, false)

    // ── Per-tab list style (flat outline vs drill-down) ─────────────────────
    //
    // Independent per tab by design — e.g. Schedule flat (see full ranking at
    // a glance) while Queue is drill-down (browse one group at a time). Only
    // meaningful when groups are enabled; the menu items that expose these are
    // hidden otherwise (see MenuSyncDelegate).

    private fun readStyle(key: String) =
        runCatching { TaskListStyle.valueOf(prefs.getString(key, null) ?: "") }
            .getOrDefault(TaskListStyle.FLAT_OUTLINE)

    private val _queueListStyle = MutableLiveData(readStyle(KEY_QUEUE_LIST_STYLE))
    val queueListStyle: LiveData<TaskListStyle> = _queueListStyle

    private val _scheduleListStyle = MutableLiveData(readStyle(KEY_SCHEDULE_LIST_STYLE))
    val scheduleListStyle: LiveData<TaskListStyle> = _scheduleListStyle

    fun toggleQueueListStyle() {
        val next = if (_queueListStyle.value == TaskListStyle.FLAT_OUTLINE)
            TaskListStyle.DRILL_DOWN else TaskListStyle.FLAT_OUTLINE
        prefs.edit().putString(KEY_QUEUE_LIST_STYLE, next.name).apply()
        _queueListStyle.value = next
    }

    fun toggleScheduleListStyle() {
        val next = if (_scheduleListStyle.value == TaskListStyle.FLAT_OUTLINE)
            TaskListStyle.DRILL_DOWN else TaskListStyle.FLAT_OUTLINE
        prefs.edit().putString(KEY_SCHEDULE_LIST_STYLE, next.name).apply()
        _scheduleListStyle.value = next
    }

    // ── Changed from outside (7.77.0) ─────────────────────────────────────────
    //
    // Sync can bring one of these from another device while the page is open. Android calls the listener on the main thread and holds it
    // weakly, so it is kept here. A change made here finds the value already set and does nothing.

    private val fromOutside = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        fun <T> follow(live: MutableLiveData<T>, value: T) { if (live.value != value) live.value = value }
        when (key) {
            KEY_GROUPS -> follow(_groupsEnabled, prefs.getBoolean(KEY_GROUPS, false))
            KEY_GLOBAL_ROTATE -> follow(_globalRotateEnabled, prefs.getBoolean(KEY_GLOBAL_ROTATE, false))
            KEY_ALLOW_EDIT -> follow(_allowEditEnabled, prefs.getBoolean(KEY_ALLOW_EDIT, false))
            KEY_AUTO_SCROLL -> follow(_autoScrollEnabled, prefs.getBoolean(KEY_AUTO_SCROLL, false))
            KEY_QUEUE_LIST_STYLE -> follow(_queueListStyle, readStyle(KEY_QUEUE_LIST_STYLE))
            KEY_SCHEDULE_LIST_STYLE -> follow(_scheduleListStyle, readStyle(KEY_SCHEDULE_LIST_STYLE))
        }
    }

    init { prefs.registerOnSharedPreferenceChangeListener(fromOutside) }
}
