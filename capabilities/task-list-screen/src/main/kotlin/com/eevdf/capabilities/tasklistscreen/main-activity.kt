package com.eevdf.capabilities.tasklistscreen

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.viewModels
import com.eevdf.capabilities.alarmringer.AlarmActivity
import com.eevdf.capabilities.designsystem.R as DesignSystemR
import com.eevdf.capabilities.navigationroutes.AppRoutes
import com.eevdf.capabilities.settingsstorage.state.AutoSwitchPrefs
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.eevdf.kernel.eventbus.TimerRunningState
import com.eevdf.kernel.eventbus.Topics
import com.eevdf.capabilities.settingsstorage.state.DisplayPrefs
import com.eevdf.capabilities.settingsstorage.state.HardwareKeyPrefs
import android.view.KeyEvent
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.cardview.widget.CardView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.eevdf.capabilities.tasklistscreen.R
import com.eevdf.capabilities.tasklistscreen.output.TaskAdapter
import com.eevdf.capabilities.taskstorage.IdentityKind
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.timercard.TimerCardController
import com.eevdf.capabilities.timercard.TimerCardView
import com.eevdf.kernel.eventbus.CardStrip
import com.eevdf.kernel.eventbus.StripState
import javax.inject.Inject
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.tabs.TabLayout
import com.eevdf.capabilities.settingsstorage.state.VibrationPrefs
import dagger.hilt.android.AndroidEntryPoint
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Composition root for the main task-list screen.
 *
 * Phase 10: this used to be a 1362-line, 54-function file — the single
 * heaviest shared-edit surface in the app. Four concerns were extracted into
 * their own delegates ([DisplayScaleDelegate], [TimerCardPublisher],
 * [MenuSyncDelegate], [ObserverDelegate]), following the exact composition
 * pattern [TaskViewModel] already used for its own 7. What's left here is
 * lifecycle glue, view lookup, and wiring — no behavior changed, every line
 * that remains or moved is the original.
 */
@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    private companion object {
        /** How dark the scrim behind the open speed dial is (0 = clear, 1 = black). */
        private const val SPEED_DIAL_SCRIM_ALPHA = 0.32f

        const val CAPABILITY_ID = "task-list-screen"
    }


    internal val viewModel: TaskViewModel by viewModels()

    internal lateinit var recyclerView:        RecyclerView
    internal lateinit var activeAdapter:       TaskAdapter
    internal lateinit var scheduleAdapter:     TaskAdapter
    internal lateinit var completedAdapter:    TaskAdapter
    /** Auto Scroll: frames the running task's parent chain and boxes the list in while it runs. */
    internal val scrollRange = ScrollRangeDelegate(this)
    private lateinit var tabLayout:           TabLayout
    internal lateinit var fabAdd:              FloatingActionButton
    internal lateinit var fabQuickAction:      FloatingActionButton

    // Speed dial opened by fabAdd: a dimming scrim and four action rows, top to bottom
    // Links · Fork · Clone · Task (see section_main_speed_dial.xml).
    private lateinit var speedDialScrim:   View
    private lateinit var speedDial:        View
    private lateinit var speedDialRows:    List<View>
    private lateinit var speedDialBackCallback: androidx.activity.OnBackPressedCallback
    /** True while the speed dial is open. */
    internal var speedDialOpen = false
        private set
    /** The card above the list — drawn by the timer-card capability from specs published on the bus. */
    internal lateinit var cardTimer:           TimerCardView
    @Inject lateinit var timerCardController:  TimerCardController
    internal lateinit var tvStats:             TextView
    internal lateinit var tvFairness:          TextView
    private lateinit var tvScheduleRank:      TextView
    private lateinit var emptyView:           LinearLayout
    private lateinit var tvEmptyTitle:        TextView
    private lateinit var breadcrumbBar:       LinearLayout
    private lateinit var tvBreadcrumbPath:    TextView
    private lateinit var drillBackCallback:   androidx.activity.OnBackPressedCallback

    // ── UI Customization: card content containers for height scaling ───────────

    // ── Float-mode banner hiding ───────────────────────────────────────────────
    internal lateinit var mainToolbar:  Toolbar
    internal lateinit var statsBar:     LinearLayout

    /** True while the activity is in a floating or PiP window — compact stats hidden. */
    internal var isCompactModeActive: Boolean = false

    // ── Sync icon views (set in onCreateOptionsMenu after action view inflates) ──
    internal var syncDotView:  View?  = null
    internal var syncIconView: android.widget.ImageView? = null
    internal var syncSpinAnim: android.animation.ObjectAnimator? = null

    // ── Key1 (Schedule Next) status dot — set in onCreateOptionsMenu ──────────
    internal var schedNextDotView: View? = null

    /** True when the user manually hid the timer card via hold on key1 (persisted by the ViewModel,
     *  which also tells the timer-card capability). Selecting a task clears it. */
    internal val isCardManuallyHidden: Boolean get() = viewModel.getCardManuallyHidden()

    internal var currentTab = 0
    private val prefs by lazy { getSharedPreferences("eevdf_prefs", MODE_PRIVATE) }

    // ── Delegates (Phase 10) — constructed in onCreate right after setupViews(),
    // since all four need views that only exist once that call has run. ────────
    internal lateinit var displayScaleDelegate: DisplayScaleDelegate
    /** Describes the card above the list to the timer-card capability and carries out its buttons. */
    internal lateinit var timerCardPublisher:   TimerCardPublisher
    internal lateinit var menuSyncDelegate:     MenuSyncDelegate
    internal lateinit var observerDelegate:     ObserverDelegate

    // ── Quota real-time ticker ─────────────────────────────────────────────────
    // Fires every second while the activity is resumed. Sends a lightweight
    // PAYLOAD_QUOTA_TICK to visible items only — no full rebind, no flicker.
    private val quotaTickHandler  = android.os.Handler(android.os.Looper.getMainLooper())
    private val quotaTickRunnable = object : Runnable {
        override fun run() {
            viewModel.wakeExpiredSleepers()   // sleeping tasks whose time passed come back (no alarm — see SleepDelegate)
            tickQuotaOnVisibleItems()
            refreshPhaseStatusBar()
            quotaTickHandler.postDelayed(this, 1_000L)
        }
    }

    // Load average ticker — foreground-only, every 60 s.  Re-publishes scheduler
    // stats so the "load: X.XX" figure in the stats bar decays live while the app
    // is visible.  The per-task EWMA is read lazily (integrated from the last
    // persisted update), so no DB writes happen here and nothing runs in the
    // background — exactly the requested behaviour.
    private val loadTickHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val loadTickRunnable = object : Runnable {
        override fun run() {
            viewModel.refreshSchedule()
            loadTickHandler.postDelayed(this, 60_000L)
        }
    }

    /** Convenience: fire haptic feedback on [v] if enabled in prefs. */
    internal fun haptic(v: View) {
        if (!prefs.getBoolean(VibrationPrefs.KEY_HAPTIC, VibrationPrefs.DEFAULT_HAPTIC)) return
        v.performHapticFeedback(
            android.view.HapticFeedbackConstants.VIRTUAL_KEY,
            @Suppress("DEPRECATION")
            android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING
        )
    }
    internal var groupsMenuItem:       MenuItem? = null
    internal var queueDrillMenuItem:    MenuItem? = null
    internal var scheduleDrillMenuItem: MenuItem? = null
    internal var globalRotateMenuItem: MenuItem? = null
    internal var allowEditMenuItem:    MenuItem? = null
    internal var autoScrollMenuItem:   MenuItem? = null
    internal var settingsMenuItem:      MenuItem? = null
    internal var eventLogMenuItem:      MenuItem? = null
    internal var clearCompletedMenuItem: MenuItem? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        setupToolbar()
        setupViews()

        // Delegates need views — construct them here, after setupViews(), before
        // anything below (setupObservers etc.) that calls into them.
        displayScaleDelegate = DisplayScaleDelegate(this)
        timerCardPublisher   = TimerCardPublisher(this)
        menuSyncDelegate     = MenuSyncDelegate(this)
        observerDelegate     = ObserverDelegate(this)

        // The persisted last-selected task is re-seated by the ViewModel's startup recovery; whether
        // its card actually shows is gated by the manual-hide flag, which the publisher hands to the
        // timer-card capability as soon as it starts (see TimerCardPublisher.start).
        setupAdapters()
        setupRecyclerView()
        setupTabs()
        // Which tasks have an armed wake (their icon blinks) — published by task-wake.
        // The wake table by task id: the Wake mode of the third tab shows each armed task's due time.
        viewModel.wakes.observe(this) { wakes ->
            completedAdapter.wakeInfo = wakes.associateBy { it.taskId }
        }
        viewModel.wakeArmedIds.observe(this) { ids ->
            activeAdapter.wakeArmedIds   = ids
            scheduleAdapter.wakeArmedIds = ids
        }

        // Drill-down back: pop one frame on system/gesture back before falling
        // through to leaving the Activity. Enabled state is kept in sync by
        // refreshDrillBackCallback(), called from both drill-state changes and
        // tab switches (see setupTabs()'s onTabSelected).
        drillBackCallback = object : androidx.activity.OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                val onQueueTab = currentTab == 0
                if (viewModel.drillBack(onQueueTab)) updateBreadcrumb() else isEnabled = false
            }
        }
        onBackPressedDispatcher.addCallback(this, drillBackCallback)
        // Registered after the drill-back one, so it is asked first: Back closes an open speed dial
        // before anything else.
        speedDialBackCallback = object : androidx.activity.OnBackPressedCallback(false) {
            override fun handleOnBackPressed() { setSpeedDialOpen(false) }
        }
        onBackPressedDispatcher.addCallback(this, speedDialBackCallback)
        viewModel.queueDrillState.observe(this)    { refreshDrillBackCallback() }
        viewModel.scheduleDrillState.observe(this) { refreshDrillBackCallback() }

        observerDelegate.setupObservers()
        // Restore last active tab using a one-shot observer so the tab is
        // selected only AFTER the target adapter has received its first data
        // from Room (which is async — the value is never ready synchronously).
        val savedTab = viewModel.getSavedTab()
        if (savedTab == 0) {
            // Queue is default — nothing to do
        } else {
            // Switch to the saved tab only after DiffUtil has actually painted
            // the items into scheduleAdapter. Using AdapterDataObserver is the
            // only reliable hook that fires AFTER ListAdapter's async DiffUtil
            // completes and items are visible — a LiveData observer fires too
            // early (before DiffUtil finishes).
            scheduleAdapter.registerAdapterDataObserver(
                object : RecyclerView.AdapterDataObserver() {
                    override fun onItemRangeInserted(positionStart: Int, itemCount: Int) {
                        if (itemCount > 0) {
                            tabLayout.getTabAt(savedTab)?.select()
                            scheduleAdapter.unregisterAdapterDataObserver(this)
                        }
                    }
                }
            )
        }
        // The card draws itself from the bus; this hooks it to the controller and starts describing it.
        cardTimer.bind(timerCardController, this)
        timerCardPublisher.start()
        // The wake's two ways in (armed icon, select request) — own id, removed only on destroy.
        WakeLinks(this).start()

        viewModel.refreshSchedule()

        // Hardware-key "stop and start": AlarmActivity (shown over lock screen)
        // routed a restart request here.  Run it once the VM has settled.
        maybeHandleRestartAfterExpire(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        maybeHandleRestartAfterExpire(intent)
    }

    private fun maybeHandleRestartAfterExpire(intent: Intent?) {
        if (intent?.getBooleanExtra(
                AlarmActivity.EXTRA_RESTART_AFTER_EXPIRE, false
            ) == true
        ) {
            val taskName = intent.getStringExtra(
                AlarmActivity.EXTRA_TASK_NAME
            )
            // Clear the flag so a config change / re-create won't replay it.
            intent.removeExtra(
                AlarmActivity.EXTRA_RESTART_AFTER_EXPIRE
            )
            // Small delay lets the VM finish any startup alarm-state reconciliation
            // before we ask it to restart; the VM falls back to a DB lookup by name
            // if its in-memory restore-task is gone.
            cardTimer.postDelayed({ viewModel.restartAfterExpire(taskName) }, 120L)
        }
    }

    override fun onStart() {
        super.onStart()
        // Hover bubble: wire tap callback while Activity is visible.
        // Cleared in onStop() so BubbleAccessibilityService falls back to its own DB
        // path when the Activity is in the background — avoiding stale ViewModel
        // state and inactive LiveData observers causing wrong colour + no-op taps.
        // Was: assigning a global callback that had to be nulled out in
        // onDestroy or the Activity leaked. Now a bus subscription, torn down
        // by capability id instead of by remembering to null a field.
        viewModel.bus.subscribe(Topics.BUBBLE_TAPPED, CAPABILITY_ID) {
            viewModel.handleBubbleTap()
        }
        // Replaces the old alarmStopReceiver (a raw BroadcastReceiver for the
        // local ACTION_STOP_ALARM intent) -- alarm-ringer publishes
        // Topics.ALARM_STOPPED on the bus instead (see AlarmStopReceiver's
        // KDoc). Torn down by the same unsubscribeAll(CAPABILITY_ID) call in
        // onStop() below, alongside BUBBLE_TAPPED -- no separate lifecycle
        // to manage.
        viewModel.bus.subscribe(Topics.ALARM_STOPPED, CAPABILITY_ID) {
            viewModel.stopAlarmSound()
        }
        // Call events: re-made on EVERY start, because onStop() below removes all of CAPABILITY_ID's subscriptions.
        observerDelegate.subscribeCallEvents()
        // Publish the timer snapshot immediately so the bubble dot
        // colour is correct if the service is already running (e.g. screen rotation
        // or returning from another app).
        val action = viewModel.timerCardAction.value
        val running = action is com.eevdf.capabilities.countdowntimer.TimerCardAction.Pause ||
            action is com.eevdf.capabilities.countdowntimer.TimerCardAction.Cancel
        val callSlot = AutoSwitchPrefs.getCallSlot(this)
        val callTask = when (callSlot) {
            "B"  -> viewModel.interruptTaskB.value
            else -> viewModel.interruptTask.value
        }
        val callTaskRunning = running &&
            callSlot != null && callTask != null &&
            viewModel.currentTask.value?.id == callTask.id
        lifecycleScope.launch {
            viewModel.timerState.setAndPublish(
                viewModel.bus,
                Topics.TIMER_RUNNING_CHANGED,
                TimerRunningState(
                    anyTimerRunning = running,
                    callTaskRunning = callTaskRunning,
                    timerRunning = running,
                ),
                "task-list-screen",
            )
        }
    }

    override fun onStop() {
        super.onStop()
        // Drop this capability's subscriptions — Activity is no longer visible.
        // call-autoswitch falls back to its direct DB path (see its manifest).
        //
        // This removes EVERY subscription under CAPABILITY_ID, so nothing that must outlive a stop may be
        // registered under it: the ViewModel uses its own per-instance id ([TaskViewModel.subscriberId]) and
        // the wake links their own ([WakeLinks]). Only what onStart() registers again belongs here.
        viewModel.bus.unsubscribeAll(CAPABILITY_ID)
    }

    /**
     * Hardware-key handling for timer-expire actions.
     *
     * Only acts while a timer-expiry alarm is ringing (requirement #4); at any
     * other time the keys keep their normal system behaviour (volume change /
     * default handling).  The pressed key is mapped to its configured action via
     * [HardwareKeyPrefs]; an unbound key (NONE) is ignored and passed through.
     *
     * Note: KEYCODE_POWER is included for completeness, but on virtually all
     * Android builds the system consumes the power key before it reaches an
     * Activity's onKeyDown while the screen is on, so Volume Up / Volume Down are
     * the dependable bindings.
     */
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (viewModel.isAlarmActive()) {
            val keyId = when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP   -> HardwareKeyPrefs.KEY_VOLUME_UP
                KeyEvent.KEYCODE_VOLUME_DOWN -> HardwareKeyPrefs.KEY_VOLUME_DOWN
                KeyEvent.KEYCODE_POWER       -> HardwareKeyPrefs.KEY_POWER
                else                         -> null
            }
            if (keyId != null) {
                when (HardwareKeyPrefs.actionForKey(this, keyId)) {
                    HardwareKeyPrefs.ACTION_STOP -> {
                        viewModel.stopAlarmSound()
                        return true   // consume — suppress volume change while ringing
                    }
                    HardwareKeyPrefs.ACTION_RESTART -> {
                        viewModel.restartAfterExpire()
                        return true
                    }
                    else -> { /* NONE — fall through to default handling */ }
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onResume() {
        super.onResume()
        quotaTickHandler.post(quotaTickRunnable)
        loadTickHandler.postDelayed(loadTickRunnable, 60_000L)
        // Reconcile ViewModel with DB in case CallSwitchService switched tasks
        // while the app was backgrounded or the process was dead.
        viewModel.syncFromDb()
        // Re-read UI customization prefs every time we come back to the activity
        // (user may have changed them in DisplaySettingsActivity and pressed Back)
        displayScaleDelegate.applyDisplayPrefs()
    }
    override fun onPause()  {
        super.onPause()
        quotaTickHandler.removeCallbacks(quotaTickRunnable)
        loadTickHandler.removeCallbacks(loadTickRunnable)
    }

    // ── Window / configuration change callbacks ───────────────────────────────

    /**
     * Fired when the user resizes a freeform / floating window.
     * Because we declare screenSize|smallestScreenSize in android:configChanges
     * (see AndroidManifest), the activity is NOT recreated — this callback fires
     * instead, letting us react to width changes immediately.
     */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (DisplayPrefs.isAutoAdjustEnabled(this)) {
            displayScaleDelegate.applyDisplayPrefs()
        }
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean) {
        super.onMultiWindowModeChanged(isInMultiWindowMode)
        if (DisplayPrefs.isAutoAdjustEnabled(this)) {
            displayScaleDelegate.applyDisplayPrefs()
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode)
        if (DisplayPrefs.isAutoAdjustEnabled(this)) {
            displayScaleDelegate.applyDisplayPrefs()
        }
    }

    /**
     * RecyclerView. Only tasks with quota enabled need a redraw — the adapter's
     * partial-bind handler skips all other views untouched.
     */
    /**
     * Recomputes and redraws the timer card's shared phase-status bar — the
     * ONE strip that quota-exhaustion and notification delay/wait both
     * report through (see phase-status-bar.kt). Called on every quota tick
     * (quota decays continuously with time) and whenever the notice phase
     * or the currently-selected task changes.
     */
    internal fun refreshPhaseStatusBar() {
        val states = mutableListOf<PhaseStatusState>()
        val ref   = viewModel.currentInstanceRef.value
        val nowMs = viewModel.clock.nowEpochMillis()

        // Searches the FULL tree from root, collapse-independent — see
        // findAncestorChain's KDoc for why reading from the rendered
        // (collapse-pruned) display list was the wrong source.
        val chain = ref?.let {
            findAncestorChain(
                it,
                viewModel.activeTasks.value ?: emptyList(),
                viewModel.allTaskLinks.value ?: emptyList(),
                viewModel.allTaskMemberships.value ?: emptyList(),
            )
        } ?: emptyList()

        if (chain.isNotEmpty() && isQuotaChainExhausted(chain, nowMs)) {
            states.add(PhaseStatusState.QUOTA)
        }
        when (viewModel.noticePhase.value) {
            is NoticePhase.Delay -> states.add(PhaseStatusState.DELAY)
            is NoticePhase.Wait  -> states.add(PhaseStatusState.WAIT)
            else -> {}
        }

        // Blink gate needs the FINAL states list (must be exactly [QUOTA],
        // nothing else mixed in) — computed only now that it's complete.
        val blink = if (chain.isNotEmpty()) quotaBlinkSegment(states, chain, nowMs) else null
        // The strip is DRAWN by the timer-card capability; what it shows is decided here.
        timerCardPublisher.setStrip(CardStrip(
            states       = states.map { StripState.valueOf(it.name) },
            blinkSegment = blink?.segmentIndex ?: -1,
            blinkFast    = blink?.fast ?: false,
        ))
    }

    private fun tickQuotaOnVisibleItems() {
        val lm      = recyclerView.layoutManager as? LinearLayoutManager ?: return
        val adapter = when (currentTab) {
            0    -> activeAdapter
            1    -> scheduleAdapter
            else -> completedAdapter
        }
        val first = lm.findFirstVisibleItemPosition()
        val last  = lm.findLastVisibleItemPosition()
        if (first == RecyclerView.NO_POSITION || last < first) return
        for (i in first..last) {
            adapter.notifyItemChanged(i, TaskAdapter.PAYLOAD_QUOTA_TICK)
        }
    }

    private fun setupToolbar() {
        val toolbar = findViewById<Toolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        mainToolbar = toolbar
        statsBar    = findViewById(R.id.statsBar)
        // Hold the stats bar → open the Task Statistics page
        statsBar.setOnLongClickListener {
            startActivity(com.eevdf.capabilities.navigationroutes.AppRoutes.stats(this))
            true
        }
        supportActionBar?.title = applicationInfo.loadLabel(packageManager).toString()   // = app_name, resolved at runtime (the library cannot see :app resources)
    }

    private fun setupViews() {
        recyclerView      = findViewById(R.id.recyclerView)
        tabLayout         = findViewById(R.id.tabLayout)
        fabAdd            = findViewById(R.id.fabAdd)
        fabQuickAction    = findViewById(R.id.fabQuickAction)
        speedDialScrim    = findViewById(R.id.speedDialScrim)
        speedDial         = findViewById(R.id.speedDial)
        speedDialRows     = listOf(R.id.rowSpeedDialLinks, R.id.rowSpeedDialFork,
                                   R.id.rowSpeedDialClone, R.id.rowSpeedDialTask).map { findViewById<View>(it) }
        cardTimer         = findViewById(R.id.cardTimer)
        tvStats           = findViewById(R.id.tvStats)
        tvFairness        = findViewById(R.id.tvFairness)
        tvScheduleRank    = findViewById(R.id.tvScheduleRank)
        emptyView         = findViewById(R.id.emptyView)
        tvEmptyTitle      = findViewById(R.id.tvEmptyTitle)
        breadcrumbBar     = findViewById(R.id.breadcrumbBar)
        tvBreadcrumbPath  = findViewById(R.id.tvBreadcrumbPath)
        breadcrumbBar.setOnClickListener {
            haptic(it)
            val onQueueTab = currentTab == 0
            if (viewModel.drillBack(onQueueTab)) updateBreadcrumb()
        }

        // Tap the add button: open / close the speed dial (Links · Fork · Clone · Task). Holding it does
        // nothing — Links used to live behind a long-press and is now the first action of the dial.
        fabAdd.setOnClickListener {
            haptic(it)
            setSpeedDialOpen(!speedDialOpen)
        }
        speedDialScrim.setOnClickListener { setSpeedDialOpen(false) }

        // A row and its round button both trigger the action (the label is part of the row).
        fun bindSpeedDialAction(rowId: Int, buttonId: Int, action: () -> Unit) {
            val click = View.OnClickListener { haptic(it); action() }
            findViewById<View>(rowId).setOnClickListener(click)
            findViewById<View>(buttonId).setOnClickListener(click)
        }
        bindSpeedDialAction(R.id.rowSpeedDialLinks, R.id.fabSpeedDialLinks) {
            setSpeedDialOpen(false, animated = false)       // closed already when the person comes back
            startActivity(AppRoutes.links(this))
        }
        bindSpeedDialAction(R.id.rowSpeedDialTask, R.id.fabSpeedDialTask) {
            setSpeedDialOpen(false, animated = false)
            startActivity(Intent().setClassName(this, AppRoutes.ADD_TASK))
        }
        // Fork opens the Fork page (copy a task or group into the same group), like Links opens its page.
        bindSpeedDialAction(R.id.rowSpeedDialFork, R.id.fabSpeedDialFork) {
            setSpeedDialOpen(false, animated = false)
            startActivity(AppRoutes.fork(this))
        }
        // Clone is shown but not wired yet.
        bindSpeedDialAction(R.id.rowSpeedDialClone, R.id.fabSpeedDialClone) {
            Toast.makeText(this, "Clone isn't available yet", Toast.LENGTH_SHORT).show()
        }

        // Quick Action: jump to the active INT task (A or B) then start timer.
        // A small post-delay lets the ViewModel settle currentTask before startTimer
        // is called — without it, startTimer() may see currentTask==null and no-op.
        fabQuickAction.setOnClickListener {
            haptic(it)
            viewModel.jumpToInterrupt()
            fabQuickAction.postDelayed({ viewModel.startTimer() }, 80L)
        }
    }

    /**
     * Opens / closes the speed dial above the add button.
     *
     * Open: the main button turns 45° (the + becomes a ✕), the scrim dims the list, and the four rows
     * rise into place, the bottom one (Task, nearest the button) first. Close is the reverse. While it
     * is open the Quick Action button is hidden — it sits exactly where the dial opens — and Back closes
     * the dial. [animated] = false snaps it shut (used when leaving for another screen, and when the add
     * button is hidden by the display settings, so nothing is left half-open).
     */
    internal fun setSpeedDialOpen(open: Boolean, animated: Boolean = true) {
        if (open == speedDialOpen) return
        speedDialOpen = open
        if (::speedDialBackCallback.isInitialized) speedDialBackCallback.isEnabled = open

        // The Quick Action button is hidden by alpha, not visibility: the display settings own its visibility.
        fabQuickAction.alpha       = if (open) 0f else 1f
        fabQuickAction.isClickable = !open

        val dur  = if (animated) 160L else 0L
        val rise = 24f * resources.displayMetrics.density
        fabAdd.animate().cancel()
        fabAdd.animate().rotation(if (open) 45f else 0f).setDuration(dur).start()

        speedDialScrim.animate().cancel()
        speedDial.animate().cancel()
        if (open) {
            speedDialScrim.alpha = 0f
            speedDialScrim.visibility = View.VISIBLE
            speedDialScrim.animate().alpha(SPEED_DIAL_SCRIM_ALPHA).setDuration(dur).start()
            speedDial.alpha = 1f
            speedDial.visibility = View.VISIBLE
            speedDialRows.forEachIndexed { i, row ->
                row.animate().cancel()
                row.alpha = 0f
                row.translationY = rise
                // Rows are listed top to bottom; the last one (Task) appears first.
                row.animate().alpha(1f).translationY(0f)
                    .setStartDelay(if (animated) (speedDialRows.lastIndex - i) * 30L else 0L)
                    .setDuration(dur).start()
            }
        } else {
            speedDialScrim.animate().alpha(0f).setDuration(dur).withEndAction {
                if (!speedDialOpen) speedDialScrim.visibility = View.GONE
            }.start()
            speedDial.animate().alpha(0f).setDuration(dur).withEndAction {
                if (!speedDialOpen) speedDial.visibility = View.GONE
            }.start()
        }
    }

    private fun makeAdapter(showRank: Boolean = false, scheduleTab: Boolean = false) = TaskAdapter(
        onTaskClick          = { /* tap does nothing — use long-press to edit */ },
        onTaskLongClick      = { if (viewModel.allowEditEnabled.value == true) showTaskDetail(it)
        else Toast.makeText(this, "Enable \"Allow Edit\" from the menu", Toast.LENGTH_SHORT).show() },
        // Hardlink rows pass their placement id so the edit screen can show the ACL tab.
        onMembershipLongClick = { item ->
            if (viewModel.allowEditEnabled.value == true) showTaskDetail(item.task, item.membershipId)
            else Toast.makeText(this, "Enable \"Allow Edit\" from the menu", Toast.LENGTH_SHORT).show()
        },
        onDeleteClick        = { confirmDelete(it) },
        onCompleteClick      = { viewModel.markCompleted(it) },
        onRunClick           = { item ->
            // TaskInstanceRef.of(item) already builds the correct door
            // centrally (own membership, or the inherited one, or a
            // symlink) — no need to re-derive or branch on it here; doing
            // that manually at each call site was exactly how this drifted
            // out of sync with the type's own logic before.
            viewModel.setCurrentTask(item.task, TaskInstanceRef.of(item))
        },
        onGroupToggle        = { item ->
            val task  = item.task
            val style = if (scheduleTab) viewModel.scheduleListStyle.value else viewModel.queueListStyle.value
            if (!scheduleTab && viewModel.queueKindFilter.value != null) {
                // Identity filter on: the Queue shows every match with the groups above it, all open —
                // there is nothing to collapse (it would hide a match) and no level to drill into (a
                // drill frame pushed now would be invisible). A group tap does nothing here.
            } else if (style == TaskListStyle.DRILL_DOWN) {
                // A hardlinked group opens a fresh door (its own membership);
                // a plain real subgroup just carries the CURRENT door forward
                // unchanged, so leaves further down stay credited correctly
                // no matter how many real levels deep they are inside it.
                val arrivedVia = if (item.membershipId != null) ArrivedVia.HARDLINK else ArrivedVia.REAL
                val door       = item.membershipId ?: item.entryMembershipId
                viewModel.drillInto(onQueueTab = !scheduleTab, groupId = task.id, arrivedVia = arrivedVia, doorMembershipId = door)
                updateBreadcrumb()
            } else if (scheduleTab) viewModel.toggleScheduleGroupExpanded(task)
            else viewModel.toggleQueueGroupExpanded(task)
        },
        onGroupToggleDeep    = { if (scheduleTab) viewModel.deepToggleScheduleGroupExpanded(it)
                                 else viewModel.deepToggleQueueGroupExpanded(it) },
        onResetSliceClick    = { viewModel.resetSlice(it) },
        onSleepClick         = { viewModel.toggleSleep(it) },
        // The wake icon only publishes a request; task-wake owns everything that follows.
        onWakeClick          = { viewModel.requestWakeEdit(it.id) },
        onWakeLongClick      = { viewModel.requestWakeState(it.id) },
        showScheduleRank     = showRank,
        expandStateProvider  = { id -> if (scheduleTab) viewModel.getScheduleExpanded(id)
                                        else viewModel.getQueueExpanded(id) },
        onSymlinkNavigate    = { item ->
            val style = if (scheduleTab) viewModel.scheduleListStyle.value else viewModel.queueListStyle.value
            if (style == TaskListStyle.DRILL_DOWN) {
                val target = item.task
                val frameGroupId = if (target.isGroup) target.id else target.parentId
                val highlightId  = if (target.isGroup) null else target.id
                viewModel.drillInto(onQueueTab = !scheduleTab, groupId = frameGroupId,
                    arrivedVia = ArrivedVia.SYMLINK, highlightTaskId = highlightId)
                updateBreadcrumb()
            } else {
                navigateToRealLocation(item.task, scheduleTab)
            }
        },
        onMembershipRunClick = { item -> viewModel.setCurrentTaskAsMembership(item.task, item.membershipId!!) },
        onSymlinkDelete      = { item -> viewModel.deleteSymlink(item.symlinkId!!) },
        onMembershipDelete   = { item -> viewModel.deleteHardlink(item.membershipId!!) }
    )

    /**
     * Symlink tap target: expands every real ancestor group of [task] (in
     * whichever tab it was tapped from) and scrolls to it if currently
     * visible in that tab's flat list — the "jump to the real location"
     * behavior a symlink is supposed to have. If the task isn't visible in
     * this tab at all (e.g. hidden by settings), falls back to opening its
     * Edit Task screen so the user still lands somewhere meaningful.
     */
    private fun navigateToRealLocation(task: Task, scheduleTab: Boolean) {
        var parentId = task.parentId
        while (parentId != null) {
            val parent = (viewModel.activeTasks.value ?: emptyList()).find { it.id == parentId } ?: break
            if (scheduleTab) { if (!viewModel.getScheduleExpanded(parent.id)) viewModel.toggleScheduleGroupExpanded(parent) }
            else             { if (!viewModel.getQueueExpanded(parent.id))    viewModel.toggleQueueGroupExpanded(parent) }
            parentId = parent.parentId
        }
        val list = if (scheduleTab) viewModel.flatScheduleOrder.value else viewModel.flatActiveTasks.value
        val index = list?.indexOfFirst { it.task.id == task.id && it.symlinkId == null && it.membershipId == null } ?: -1
        if (index >= 0) {
            scrollRange.release()   // an explicit "go there" must not be pushed back into the Auto Scroll box
            recyclerView.post { (recyclerView.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(index, 0) }
        } else {
            showTaskDetail(task)
        }
    }

    private fun setupAdapters() {
        activeAdapter   = makeAdapter()
        scheduleAdapter = makeAdapter(showRank = true, scheduleTab = true)
        completedAdapter = TaskAdapter(
            onTaskClick      = { /* tap does nothing */ },
            onTaskLongClick  = { if (viewModel.allowEditEnabled.value == true) showTaskDetail(it)
            else Toast.makeText(this, "Enable \"Allow Edit\" from the menu", Toast.LENGTH_SHORT).show() },
            onDeleteClick    = { confirmDelete(it) },
            onCompleteClick  = { viewModel.markCompleted(it) },   // Wait view: mark a waiting task done
            onRunClick       = {},
            onGroupToggle    = {},
            onRevertClick    = { viewModel.revertTask(it) },
            onSleepClick     = { viewModel.toggleSleep(it) },   // Sleep view: wake now
            isCompletedTab   = true
        )
    }

    private fun setupRecyclerView() {
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = activeAdapter
        recyclerView.addOnScrollListener(scrollRange.walls)   // the Auto Scroll walls — see ScrollRangeDelegate
    }

    private fun setupTabs() {
        tabLayout.addTab(tabLayout.newTab().setText("Queue"))
        tabLayout.addTab(tabLayout.newTab().setText("Schedule"))
        tabLayout.addTab(tabLayout.newTab().setText("Completed"))

        tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                currentTab = tab.position
                viewModel.activeTab = tab.position
                viewModel.saveTab(tab.position)
                recyclerView.adapter = when (tab.position) {
                    0    -> activeAdapter
                    1    -> scheduleAdapter
                    else -> completedAdapter
                }
                updateEmptyView()
                updateScheduleRankBadge()
                updateBreadcrumb()
                refreshDrillBackCallback()
                menuSyncDelegate.syncTabVisibility()
            }
            override fun onTabUnselected(tab: TabLayout.Tab) {}
            // Tapping the Schedule tab again while already on it opens the
            // class-filter popup — no new control added to the layout, per
            // the existing tab itself being the anchor. The Queue tab does the
            // same with the identity kinds, the Completed tab with its modes.
            override fun onTabReselected(tab: TabLayout.Tab) {
                if (tab.position == 0) showQueueKindFilterMenu(tab)
                if (tab.position == 1) showScheduleClassFilterMenu(tab)
                if (tab.position == 2) showCompletedTabModeMenu(tab)
            }
        })

        // Third tab: label + content follow the chosen mode (Completed / Sleep / Wait).
        viewModel.completedTabMode.observe(this) { mode ->
            tabLayout.getTabAt(2)?.text = mode.label
            completedAdapter.isSleepView = mode == CompletedTabMode.SLEEP
            completedAdapter.isWaitView  = mode == CompletedTabMode.WAIT
            completedAdapter.isWakeView  = mode == CompletedTabMode.WAKE
            menuSyncDelegate.syncTabVisibility()
            updateEmptyView()
        }

        // Queue tab: the label mirrors the picked identity kind ("Queue" when none), and the
        // things that assume a drill-down list (breadcrumb, back press) step aside while the
        // strict flat list is showing.
        viewModel.queueKindFilter.observe(this) {
            updateQueueTabLabel()
            updateBreadcrumb()
            if (::drillBackCallback.isInitialized) refreshDrillBackCallback()
            updateEmptyView()
        }

        viewModel.scheduleClassFilter.observe(this) {
            updateScheduleTabLabel()
            updateScheduleTabBadge()
        }
        viewModel.listBuilder.scheduleClassCounts.observe(this) { updateScheduleTabBadge() }
    }

    /**
     * The real on-screen [View] for one [TabLayout.Tab] — `TabLayout.Tab`
     * itself carries no public accessor for its view, so this reaches into
     * the TabLayout's internal strip (its one child, a horizontal
     * ViewGroup of per-tab views) the same way Material's own code does
     * internally. Falls back to the whole [tabLayout] if that shape ever
     * changes, so a popup still opens rather than crashing.
     */
    private fun tabView(tab: TabLayout.Tab): View {
        val strip = tabLayout.getChildAt(0) as? ViewGroup ?: return tabLayout
        return strip.getChildAt(tab.position) ?: tabLayout
    }

    /**
     * The one way every tab's pop-up menu (Queue identity kinds, Schedule classes, Completed modes) is
     * shown: a list exactly as wide as the tapped tab, dropping straight down from it with its left and
     * right edges aligned to the tab's. A plain PopupMenu cannot be given a width, so this is a
     * ListPopupWindow anchored to the tab view and sized to its measured width. Labels are centred, one
     * line, ellipsized, so a long label can never widen the menu.
     *
     * [dots] (optional, one per row) adds a narrow STATUS column on the left — the Schedule menu's
     * active-count dots — separate from the labels, as wide as the dot only. The label cell stays exactly
     * the tab's width: the window is made wider by the column and shifted left by the same amount, so the
     * column sticks out on the tab's left. Dot and label share one row view, so they always line up. The
     * dots are display-only; a tap anywhere on a row picks it.
     *
     * [onPick] gets the tapped row's position; the menu closes itself.
     */
    private fun showTabMenu(
        tab: TabLayout.Tab,
        labels: List<String>,
        dots: List<android.graphics.drawable.Drawable>? = null,
        onPick: (position: Int) -> Unit,
    ) {
        val anchor     = tabView(tab)
        val withStatus = dots != null
        // Width of the status column + its hairline; 0 when the menu has none.
        val statusPx   = if (withStatus)
            resources.getDimensionPixelSize(DesignSystemR.dimen.app_spacing_xl) +
                resources.getDimensionPixelSize(DesignSystemR.dimen.app_divider)
        else 0
        val adapter = object : android.widget.ArrayAdapter<String>(
            this,
            if (withStatus) R.layout.item_tab_menu_status else R.layout.item_tab_menu,
            R.id.tvTabMenuLabel,
            labels,
        ) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val row = super.getView(position, convertView, parent)
                dots?.let { row.findViewById<android.widget.ImageView>(R.id.ivTabMenuDot).setImageDrawable(it[position]) }
                return row
            }
        }
        val popup = androidx.appcompat.widget.ListPopupWindow(this)
        popup.anchorView       = anchor
        popup.width            = anchor.width + statusPx   // label cell = the tapped tab's own width
        popup.horizontalOffset = -statusPx                 // …and the status column hangs off its left
        popup.isModal          = true                      // tapping outside closes it
        popup.setAdapter(adapter)
        popup.setOnItemClickListener { _, _, position, _ ->
            onPick(position)
            popup.dismiss()
        }
        popup.show()
    }

    /**
     * Pop-up menu for the Schedule tab, shown by [showTabMenu]: exactly as wide as the
     * tapped tab and dropping straight down from it (anchored on the tab itself — not the
     * whole tab bar, which would always start flush-left). Lets the person narrow the tab
     * to one scheduler class.
     * Selecting a class never changes any task's own class or how "next" is
     * picked (see [ScheduleClassFilter]'s KDoc) — purely which pre-existing
     * rows show.
     *
     * Deadline/Realtime rows always carry a plain colored-dot icon reporting
     * how many of that class are ACTIVE right now — white/blank at 0 (rather
     * than no icon at all) so every row's dot occupies the exact same space
     * and nothing shifts depending on count; blue at 1, green at 2, red at
     * 3+. Colors are design-system tokens (colors.xml), not hardcoded, so
     * they follow the app's palette/theme. Schedule/Fair always get the same
     * blank/white dot too — they have no active-count concept of their own,
     * this just keeps all four rows' icon slot and label starting position
     * identical rather than relying on Android's icon-less-row reservation.
     */
    private fun showScheduleClassFilterMenu(tab: TabLayout.Tab) {
        val counts  = viewModel.listBuilder.scheduleClassCounts.value ?: emptyMap()
        val filters = ScheduleClassFilter.values()
        // One status dot per row, shown in the menu's separate status column (see showTabMenu); every
        // row has one (blank at 0, and always for Schedule / Fair) so the column is the same on every row.
        val dots = filters.map { f ->
            classFilterDot(when (f) {
                ScheduleClassFilter.DEADLINE, ScheduleClassFilter.REALTIME ->
                    when (counts[f] ?: 0) {
                        0    -> DesignSystemR.color.classFilterDotBlank
                        1    -> DesignSystemR.color.classFilterDotOneActive
                        2    -> DesignSystemR.color.classFilterDotTwoActive
                        else -> DesignSystemR.color.classFilterDotThreeOrMoreActive
                    }
                else -> DesignSystemR.color.classFilterDotBlank
            })
        }
        showTabMenu(tab, filters.map { it.label }, dots) { position ->
            viewModel.setScheduleClassFilter(filters[position])
        }
    }

    /**
     * Tapping the already-selected Queue tab opens a menu of the identity kinds (see
     * identity-queue-filter.kt). Picking one narrows the Queue to tasks of exactly that kind;
     * picking the kind that is already selected clears it, since there is no "All" row. The tab's
     * own label shows the current choice, so the rows carry no radio marks. Shown by [showTabMenu],
     * so it is exactly as wide as the Queue tab. View-only: it never changes any task.
     */
    private fun showQueueKindFilterMenu(tab: TabLayout.Tab) {
        val kinds = IdentityKind.values()
        showTabMenu(tab, kinds.map { it.label }) { position ->
            viewModel.toggleQueueKindFilter(kinds[position])
        }
    }

    /** The Queue tab's own label mirrors whichever identity kind is selected ("Queue" when none). */
    private fun updateQueueTabLabel() {
        tabLayout.getTabAt(0)?.text = viewModel.queueKindFilter.value?.label ?: "Queue"
    }

    /**
     * Tapping the already-selected third tab opens a pop-up — shown by [showTabMenu], like
     * the Queue and Schedule menus, so exactly as wide as the tab — to switch between
     * finished tasks, sleeping ones and ones waiting for a semaphore slot. The tab's label renames itself to the choice (see the observer in
     * [setupTabs]). View-only: it never changes any task.
     */
    private fun showCompletedTabModeMenu(tab: TabLayout.Tab) {
        val modes = CompletedTabMode.values()
        showTabMenu(tab, modes.map { it.label }) { position ->
            viewModel.setCompletedTabMode(modes[position])
        }
    }

    /** A small solid circle for [showScheduleClassFilterMenu]'s per-row status dot. */
    private fun classFilterDot(colorRes: Int): android.graphics.drawable.Drawable {
        val sizePx = (10 * resources.displayMetrics.density).toInt()
        return android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.OVAL
            setColor(ContextCompat.getColor(this@MainActivity, colorRes))
            setSize(sizePx, sizePx)
            setBounds(0, 0, sizePx, sizePx)
        }
    }

    /** The Schedule tab's own label mirrors whichever class is currently selected. */
    private fun updateScheduleTabLabel() {
        val tab    = tabLayout.getTabAt(1) ?: return
        val filter = viewModel.scheduleClassFilter.value ?: ScheduleClassFilter.SCHEDULE
        tab.text = filter.label
    }

    /**
     * M3 badge on the Schedule tab (see https://m3.material.io/components/badges/overview) —
     * number only, no icon. Counts only tasks ACTIVE right now (DL budget
     * live / RT window open — see [ListBuilderDelegate.classCounts]), summed
     * across every class MORE urgent than the one currently selected and not
     * visible in this tab (e.g. on Realtime, shows the active-Deadline
     * count; hidden entirely on Schedule or on Deadline, since nothing is
     * more urgent than either).
     */
    private fun updateScheduleTabBadge() {
        val tab    = tabLayout.getTabAt(1) ?: return
        val filter = viewModel.scheduleClassFilter.value ?: ScheduleClassFilter.SCHEDULE
        val counts = viewModel.listBuilder.scheduleClassCounts.value ?: emptyMap()
        val moreUrgentCount = ScheduleClassFilter.URGENCY_ORDER
            .takeWhile { it != filter }
            .sumOf { counts[it] ?: 0 }
        if (filter == ScheduleClassFilter.SCHEDULE || moreUrgentCount <= 0) {
            tab.removeBadge()
        } else {
            tab.orCreateBadge.apply {
                number    = moreUrgentCount
                isVisible = true
            }
        }
    }

    internal fun updateScheduleRankBadge() {
        val runningId = viewModel.currentTask.value?.id
        // Read rank from the list that matches the active tab — Queue tab uses
        // its own name-sorted order, Schedule tab uses EEVDF order. Completed
        // tab has no meaningful rank so the badge is hidden.
        val list = when (currentTab) {
            0    -> viewModel.flatActiveTasks.value
            1    -> viewModel.flatScheduleOrder.value
            else -> null
        }
        val number = if (runningId != null) {
            list?.find { it.task.id == runningId }?.queueNumber
        } else null
        if (!number.isNullOrEmpty()) {
            tvScheduleRank.text       = "#$number"
            tvScheduleRank.visibility = View.VISIBLE
        } else {
            tvScheduleRank.visibility = View.GONE
        }
    }

    internal fun updateEmptyView() {
        // Uses the DISPLAY list (respects drill-down), not the full tree — an
        // empty drill level must show "No tasks yet" even when other groups
        // elsewhere in the tree have content.
        val isEmpty = when (currentTab) {
            0    -> viewModel.listBuilder.queueDisplayList.value?.isEmpty() ?: true
            1    -> viewModel.listBuilder.scheduleDisplayList.value?.isEmpty() ?: true
            else -> viewModel.listBuilder.completedTabDisplayList.value?.isEmpty() ?: true
        }
        val kindFilter = if (currentTab == 0) viewModel.queueKindFilter.value else null
        tvEmptyTitle.text = if (kindFilter != null) "No ${kindFilter.label.lowercase()} tasks" else "No tasks yet"
        emptyView.visibility    = if (isEmpty) View.VISIBLE else View.GONE
        recyclerView.visibility = if (isEmpty) View.GONE   else View.VISIBLE
    }

    /**
     * Shows/hides the breadcrumb bar and builds its path text for whichever
     * tab is active. Hidden on the Completed tab (no hierarchy there), when
     * the active tab's style is FLAT_OUTLINE, or when its drill stack is empty
     * (sitting at Home — nothing to show "back" from).
     */
    internal fun updateBreadcrumb() {
        val onQueueTab = currentTab == 0
        val style = if (onQueueTab) viewModel.queueListStyle.value else viewModel.scheduleListStyle.value
        val drill = if (onQueueTab) viewModel.queueDrillState.value else viewModel.scheduleDrillState.value
        val stack = drill?.stack ?: emptyList()
        // While an identity filter is on, the Queue is a flat list: there is no level to name.
        val identityFiltered = onQueueTab && viewModel.queueKindFilter.value != null
        if (currentTab == 2 || identityFiltered || style != TaskListStyle.DRILL_DOWN || stack.isEmpty()) {
            breadcrumbBar.visibility = View.GONE
            return
        }
        val tasksById = (viewModel.activeTasks.value ?: emptyList()).associateBy { it.id }
        val segments = mutableListOf("Home")
        stack.forEach { frame ->
            val name = frame.groupId?.let { tasksById[it]?.name } ?: "Home"
            val sep  = when (frame.arrivedVia) {
                ArrivedVia.SYMLINK  -> " \u21E2 "   // dashed-style arrow: pure pointer hop
                ArrivedVia.HARDLINK -> " \u21D2 "   // double arrow: real extra-placement hop
                ArrivedVia.REAL     -> " \u203A "   // plain chevron: ordinary real parent-child hop
            }
            segments.add(sep)
            segments.add(name)
        }
        tvBreadcrumbPath.text = segments.joinToString("")
        breadcrumbBar.visibility = View.VISIBLE
    }

    /** Keeps the system/gesture back callback's enabled state in sync with
     *  whether the CURRENT tab has a drill frame to pop. Called on drill-state
     *  changes and on every tab switch (a tab change alone can flip this even
     *  when neither drill LiveData fired). */
    private fun refreshDrillBackCallback() {
        val onQueueTab = currentTab == 0
        val drill = if (onQueueTab) viewModel.queueDrillState.value else viewModel.scheduleDrillState.value
        val identityFiltered = onQueueTab && viewModel.queueKindFilter.value != null
        drillBackCallback.isEnabled = currentTab != 2 && !identityFiltered && (drill?.canGoBack == true)
    }

    private fun showTaskDetail(task: Task, membershipId: String? = null) {
        startActivity(Intent().setClassName(this, AppRoutes.ADD_TASK).apply {
            putExtra("task_id", task.id)
            // Only when launched from a hardlink row: AddTaskActivity shows the ACL tab.
            if (membershipId != null) putExtra("membership_id", membershipId)
        })
    }

    private fun confirmDelete(task: Task) {
        val msg = if (task.isGroup)
            "Delete group \"${task.name}\" and all its tasks?"
        else
            "Delete \"${task.name}\"?"
        MaterialAlertDialogBuilder(this)
            .setTitle("Delete")
            .setMessage(msg)
            .setPositiveButton("Delete") { _, _ -> viewModel.deleteTask(task) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean = menuSyncDelegate.inflateMenu(menu)

    override fun onOptionsItemSelected(item: MenuItem): Boolean =
        if (menuSyncDelegate.handleItemSelected(item)) true else super.onOptionsItemSelected(item)
}
