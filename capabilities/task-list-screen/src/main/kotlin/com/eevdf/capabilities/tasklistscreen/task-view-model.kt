package com.eevdf.capabilities.tasklistscreen

import com.eevdf.capabilities.taskstorage.logic.SortHelper
import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.eventbus.CallState
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.LatestValue
import com.eevdf.kernel.eventbus.TimerRunningState
import com.eevdf.kernel.eventbus.Topics
import android.app.Application
import android.content.SharedPreferences
import android.os.CountDownTimer
import androidx.lifecycle.*
import com.eevdf.capabilities.taskstorage.TaskDatabase
import com.eevdf.capabilities.taskstorage.TaskRepository
import com.eevdf.capabilities.taskstorage.IdentityKind
import com.eevdf.capabilities.taskstorage.IdentityPoolFullException
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.taskstorage.TaskLoadFactor
import com.eevdf.capabilities.taskstorage.TaskWake
import com.eevdf.capabilities.taskstorage.TaskWakeDao
import com.eevdf.capabilities.settingsstorage.state.AppPreferences
import com.eevdf.capabilities.runhistory.RunSession
import com.eevdf.capabilities.countdowntimer.TimerCardAction
import com.eevdf.capabilities.countdowntimer.NextButtonState
import com.eevdf.capabilities.taskstorage.TaskDisplayItem
import com.eevdf.capabilities.taskstorage.scheduling.SchedulerStats
import com.eevdf.capabilities.countdowntimer.TimerEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import com.eevdf.kernel.eventbus.SyncStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import com.eevdf.kernel.contracts.AlarmRingingQuery

/**
 * Root coordinator ViewModel.
 *
 * ── Responsibility split ──────────────────────────────────────────────────────
 *
 *  This class owns:
 *   • Shared mutable state (LiveData) that crosses domain boundaries.
 *   • The TimerEngine integration (tick / expire observers).
 *   • Core timer lifecycle: startTimer / pauseTimer / resetTimer / onTimerFinished.
 *   • CRUD operations and pinned-weight sync.
 *   • Overrun counter + alarm dismissal.
 *   • App-kill / startup recovery (init{}).
 *   • Public API facade — thin delegation to domain delegates.
 *
 *  Each domain lives in its own file:
 *   • [ListTogglesDelegate]    — settings toggles + tab persistence
 *   • [GroupExpandDelegate] — per-tab group expand / collapse state
 *   • [InterruptDelegate]   — INT-A / INT-B slot logic
 *   • [CallSwitchDelegate]  — phone-call auto-switch
 *   • [NoticeStateMachine]  — NOTIFICATION task phase state machine
 *   • [SchedulerDelegate]   — rotation, auto-next, schedule-next
 *   • [ListBuilderDelegate] — flat Queue / Schedule list construction
 *   • [SortHelper]          — shared number-extraction sort utility
 *   • [TaskCrudDelegate]    — add / update / delete / revert / complete a task
 *   • [AlarmOverrunDelegate] — overrun counter + restart-after-expire
 *   • [BubbleTapDelegate]   — hover-bubble tap during a call
 *   • [StartupRecoveryDelegate] — app-kill / startup recovery (called from init{})
 *   • [TimerLifecycleDelegate] — start / pause / reset / skip / select / expiry
 *
 * ── Adding a feature to a domain ─────────────────────────────────────────────
 *
 *  Edit only the relevant delegate file.  Expose the new public method here
 *  as a one-liner facade if the UI needs to call it.
 */
@HiltViewModel
class TaskViewModel @Inject constructor(
    application: Application,
    @AppPreferences internal val prefs: SharedPreferences,
    internal val repository: TaskRepository,
    /**
     * Alarm + overlay are reached through contracts, not through the alarm and
     * autoswitch feature classes. `internal` so the delegates in this package
     * (notice state machine, call-switch) can use them without re-injecting.
     */
    /** The one sanctioned query exception — see AlarmRingingQuery's KDoc. */
    internal val alarmQuery: AlarmRingingQuery,
    /** Kernel event bus — the only channel to other capabilities (rule 3). */
    internal val bus: EventBus,
    /** Single source of "now" (kernel rule 1) — never `System.currentTimeMillis()` inline. */
    internal val clock: Clock,
    /** The wake table, read-only here: the third tab's Wake mode lists the armed ones. task-wake owns every write. */
    internal val wakeDao: TaskWakeDao,
) : AndroidViewModel(application) {

    // ── Shared preferences (internal so delegates can access prefs directly) ──
    //
    // Injected from PlatformModule (@AppPreferences → "eevdf_prefs"); previously
    // built inline via application.getSharedPreferences(...).

    /**
     * The id every subscription THIS ViewModel makes is registered under — unique per instance, and NOT
     * [CAPABILITY_ID]. Two reasons, both bugs this used to have:
     *  • MainActivity.onStop() calls `bus.unsubscribeAll(CAPABILITY_ID)`; a ViewModel subscription under
     *    that id vanished the first time the screen stopped and was never put back.
     *  • The app runs TWO TaskViewModel instances (the main screen's and the Add screen's). With one
     *    shared id, clearing the Add screen's removed the main screen's subscriptions as well.
     * Removed in [onCleared], and only this instance's.
     */
    private val subscriberId = "$CAPABILITY_ID.vm.${java.util.UUID.randomUUID()}"

    /**
     * task-list-screen's own copy of the timer-running snapshot. Replaces the
     * former global BubbleEventBus flags: this capability publishes changes
     * and also tracks the ones call-autoswitch publishes, so both stay in
     * sync without either reaching into the other's state.
     */
    internal val timerState = LatestValue(TimerRunningState())
        .trackedOn(bus, Topics.TIMER_RUNNING_CHANGED, subscriberId)

    /** Convenience accessor for delegates that need an Application context. */
    internal val app: Application = application

    // ── Repository + DB-backed LiveData ───────────────────────────────────────
    // [repository] is constructor-injected above; the DB-backed LiveData streams
    // are bound in init{} once the superclass + injected fields are ready.
    val allTasks:       LiveData<List<Task>>
    val activeTasks:    LiveData<List<Task>>
    val completedTasks: LiveData<List<Task>>

    /** Every non-completed task INCLUDING sleeping ones — only the Sleep tab and wake pass read this. */
    val activeTasksIncludingSleeping: LiveData<List<Task>>

    /**
     * Which content the third tab shows (Completed / Sleep). View-only, same as
     * [scheduleClassFilter]: changing it never changes any task.
     */
    private val _completedTabMode = MutableLiveData(CompletedTabMode.COMPLETED)
    val         completedTabMode: LiveData<CompletedTabMode> = _completedTabMode
    fun setCompletedTabMode(mode: CompletedTabMode) { _completedTabMode.value = mode }

    /** Groups available for parent selection in AddTaskActivity. */
    val activeGroups: LiveData<List<Task>>

    // ── Shared mutable state (internal so delegates can post to them) ─────────

    /**
     * Sole owner of "which task is currently dispatched" — see [CurrentTaskOwner]'s
     * KDoc. Every delegate switches tasks through this, never through a raw
     * LiveData write; changes are announced via [com.eevdf.kernel.eventbus.Topics.CURRENT_TASK_CHANGED].
     */
    internal val currentTaskOwner = CurrentTaskOwner(bus, viewModelScope, CAPABILITY_ID)
    val           currentTask: LiveData<Task?> = currentTaskOwner.current
    /** Which placement of [currentTask] is dispatched — see [TaskInstanceRef]'s KDoc. */
    val           currentInstanceRef: LiveData<TaskInstanceRef?> = currentTaskOwner.instanceRef

    /**
     * Which scheduler-class tab the Schedule screen is narrowed to (view-only
     * — see [ScheduleClassFilter]'s KDoc). Defaults to ALL (today's behavior,
     * unchanged).
     */
    private val _scheduleClassFilter = MutableLiveData(ScheduleClassFilter.SCHEDULE)
    val         scheduleClassFilter: LiveData<ScheduleClassFilter> = _scheduleClassFilter
    fun setScheduleClassFilter(filter: ScheduleClassFilter) { _scheduleClassFilter.value = filter }

    /**
     * Which identity kind the Queue tab is narrowed to (view-only — see
     * identity-queue-filter.kt). Null = no filter, today's Queue unchanged. Not saved.
     */
    private val _queueKindFilter = MutableLiveData<IdentityKind?>(null)
    val         queueKindFilter: LiveData<IdentityKind?> = _queueKindFilter

    /** Picks [kind]; picking the kind that is already selected clears the filter (there is no "All" row). */
    fun toggleQueueKindFilter(kind: IdentityKind) {
        _queueKindFilter.value = if (_queueKindFilter.value == kind) null else kind
    }

    internal val _timerSeconds         = MutableLiveData<Long>()
    val           timerSeconds: LiveData<Long> = _timerSeconds

    internal val _timerRunning         = MutableLiveData<Boolean>(false)
    val           timerRunning: LiveData<Boolean> = _timerRunning

    internal val _scheduleOrder        = MutableLiveData<List<Task>>(emptyList())
    val           scheduleOrder: LiveData<List<Task>> = _scheduleOrder

    internal val _stats                = MutableLiveData<SchedulerStats>()
    val           stats: LiveData<SchedulerStats> = _stats

    internal val _toastMessage         = MutableLiveData<String?>(null)
    val           toastMessage: LiveData<String?> = _toastMessage

    internal val _alarmTaskName        = MutableLiveData<String?>(null)
    val           alarmTaskName: LiveData<String?> = _alarmTaskName

    internal val _alarmElapsedSeconds  = MutableLiveData<Long>(0L)
    val           alarmElapsedSeconds: LiveData<Long> = _alarmElapsedSeconds

    /**
     * The task id the call-autoswitch bubble overlay currently shows, or
     * null if it isn't up. Backed by `Topics.OVERLAY_SHOWN` — see
     * [subscribeToOverlayShown]. Exposed so the task list can, e.g., badge
     * or highlight that row while the bubble is visible; nothing currently
     * observes it, this is the real data plumbing for that.
     */
    internal val _overlayShownTaskId   = MutableLiveData<String?>(null)
    val           overlayShownTaskId: LiveData<String?> = _overlayShownTaskId

    // ── Multi-user sync (bus-only — see the MULTI-USER SYNC section below) ───
    private val _syncState = MutableLiveData<SyncStatus>(bus.getLast(Topics.SYNC_STATUS_CHANGED) ?: SyncStatus())

    /** Sync state for the toolbar dot observer in MainActivity. */
    val syncState: LiveData<SyncStatus> = _syncState

    // ── Auto mode state ───────────────────────────────────────────────────────

    /** Mirrors MainActivity's active tab so onTimerFinished can auto-advance correctly. */
    var activeTab: Int = 0

    /** Set by onTimerFinished when auto mode queues the next task; consumed by MainActivity. */
    // pendingAutoStart removed: it existed only to support Auto mode's old
    // automatic-advance-on-timer-completion behavior, which no longer exists.

    /**
     * Holds the reset-state task while the expire card is visible.
     * Consumed in [stopAlarmSound] to reopen the timer card with the default timer.
     */
    internal var taskToRestoreAfterExpire: Task? = null

    // ── Links (symlinks/hardlinks) ────────────────────────────────────────────

    /** Every symlink in the app. Spliced into the tree by [ListBuilderDelegate]. */
    val allTaskLinks: LiveData<List<com.eevdf.capabilities.taskstorage.TaskLink>> = repository.allTaskLinks

    /** Every hardlink placement in the app. Spliced into the tree by [ListBuilderDelegate]. */
    val allTaskMemberships: LiveData<List<com.eevdf.capabilities.taskstorage.TaskMembership>> = repository.allTaskMemberships

    /** Every hardlink ACL row — which direct children each placement hides. Read by [ListBuilderDelegate]. */
    val allMembershipAcl: LiveData<List<com.eevdf.capabilities.taskstorage.MembershipAcl>> = repository.allMembershipAcl

    /**
     * Non-null while the currently selected/running task ([currentTaskOwner]) was
     * seated via a hardlink placement rather than its real, primary parent.
     * Read by [TimerLifecycleDelegate] so a completed/paused session's runtime
     * is credited to that ONE placement (see [TaskRepository.creditMembershipRun])
     * instead of the task's own primary fields. Cleared on every ordinary
     * [setCurrentTask] so a ordinary tap never inherits a stale membership
     * context from a previous selection.
     */
    internal var activeRunMembershipId: String? = null

    /**
     * The placement (hardlink/symlink, or real) [taskToRestoreAfterExpire]
     * was actually being viewed through at the moment it expired — captured
     * so [AlarmOverrunDelegate.stopAlarmSound] can re-seat it through the
     * SAME door instead of silently reverting to the real placement (see
     * [TaskInstanceRef]'s KDoc for why a bare [Task] alone can't carry this).
     */
    internal var taskToRestoreAfterExpireRef: TaskInstanceRef? = null

    /** Creates a symlink: [hostGroupId] will show [targetTaskId] as a live pointer. */
    fun createSymlink(targetTaskId: String, hostGroupId: String) =
        viewModelScope.launch { repository.createSymlink(targetTaskId, hostGroupId) }

    fun deleteSymlink(linkId: String) =
        viewModelScope.launch { repository.deleteSymlink(linkId) }

    /** Creates a hardlink: an extra real placement of [taskId] inside [hostGroupId]. */
    fun createHardlink(taskId: String, hostGroupId: String) =
        viewModelScope.launch { repository.createHardlink(taskId, hostGroupId) }

    fun deleteHardlink(membershipId: String) =
        viewModelScope.launch { repository.deleteHardlink(membershipId) }

    /**
     * Selects [task] as if the user tapped it inside a specific hardlink
     * placement ([membershipId]) rather than at its real, primary location.
     * Everything about the running task is identical — same timer, same
     * config — only where the resulting runtime gets credited differs.
     */
    fun setCurrentTaskAsMembership(task: Task, membershipId: String) {
        timerLifecycle.setCurrentTask(task, TaskInstanceRef(task.id, membershipId = membershipId))
    }

    /**
     * Selects [task] as if the user tapped it through a specific symlink
     * ([symlinkId]) rather than at its real, primary location. Unlike a
     * hardlink, a symlink never changes WHERE runtime is credited (there's
     * only one real placement to credit) — this exists so ancestor-chain
     * lookups (quota-exhaustion display, navigation) correctly resolve
     * through the symlink's host, not the task's own real parent.
     */
    fun setCurrentTaskAsSymlink(task: Task, symlinkId: String) {
        timerLifecycle.setCurrentTask(task, TaskInstanceRef(task.id, symlinkId = symlinkId))
    }

    // ── Timer engine ──────────────────────────────────────────────────────────

    internal val timerEngine = TimerEngine(bus, clock)

    // Named observer references — removed in onCleared() to prevent accumulation.
    private var tickObserver:           Observer<Long> = Observer {}
    private var expiredObserver:        Observer<Task> = Observer {}
    private var expiredSessionObserver: Observer<RunSession> = Observer {}
    /** Hardlink ACL changed: if the selected task just got hidden through its door, fall back to its real placement. */
    private val aclReseatObserver: Observer<Any?> = Observer { reseatIfDoorHidesCurrent() }

    // ── Overrun counter ───────────────────────────────────────────────────────

    internal var overrunTimer: CountDownTimer? = null

    // ── Domain delegates ──────────────────────────────────────────────────────

    internal val settings    = ListTogglesDelegate(prefs)
    internal val groupExpand = GroupExpandDelegate(prefs, this)
    internal val lastRun     = QueueLastRunDelegate(prefs)
    internal val interrupt   = InterruptDelegate(this)
    internal val callSwitch  = CallSwitchDelegate(this)
    internal val notice      = NoticeStateMachine(this)
    internal val scheduler   = SchedulerDelegate(this)
    // ── Drill-down navigation (Links feature: symlink-aware "up") ───────────
    //
    // In-memory only, one DrillState per tab. NEVER wired into flatActiveTasks
    // or flatScheduleOrder themselves — see DrillState's doc comment for why.
    // The style toggle and drill functions live here (not ListBuilderDelegate)
    // because they're navigation/selection state, matching where every other
    // "which task/group am I on" concern (currentTask, groupExpand) already lives.
    //
    // MUST be declared before the init block below — listBuilder.setup() runs
    // from it and immediately does addSource(vm.queueDrillState)/
    // addSource(vm.scheduleDrillState). Kotlin initializes properties in
    // textual declaration order, so if these were declared after init{},
    // they'd still be null (uninitialized) at the moment setup() reads them —
    // MediatorLiveData.addSource throws NullPointerException("source cannot
    // be null") in that case, which is exactly the crash this fixes.
    internal val _queueDrillState    = MutableLiveData(DrillState())
    internal val _scheduleDrillState = MutableLiveData(DrillState())
    val queueDrillState:    LiveData<DrillState> = _queueDrillState
    val scheduleDrillState: LiveData<DrillState> = _scheduleDrillState

    internal val listBuilder = ListBuilderDelegate(this)
    internal val crud        = TaskCrudDelegate(this)
    internal val sleep       = SleepDelegate(this)
    internal val alarmOverrun = AlarmOverrunDelegate(this)
    internal val bubbleTap   = BubbleTapDelegate(this)
    internal val startupRecovery = StartupRecoveryDelegate(this)
    private val syncReconcile    = SyncReconcileDelegate(this)
    internal val timerLifecycle = TimerLifecycleDelegate(this)

    // ── Flat task lists (built by listBuilder) ────────────────────────────────

    var flatActiveTasks:   MediatorLiveData<List<TaskDisplayItem>> = MediatorLiveData()
    var flatScheduleOrder: MediatorLiveData<List<TaskDisplayItem>> = MediatorLiveData()

    // ── Derived button-state LiveData ─────────────────────────────────────────
    //
    // Each MediatorLiveData combines ALL inputs that affect a button into ONE
    // settled value — no race window between separate LiveData reads.

    /**
     * THE single source of truth for the whole (merged) timer card.
     *
     * After merging cardAlarmBanner into cardTimer there is exactly one card and
     * exactly one state object describing it. The derivation combines every input
     * that can affect the card into one atomic value:
     *
     *   _alarmTaskName  → alarm ringing?      (was a separate, un-wired LiveData)
     *   notice.noticePhase → notice phase
     *   _timerRunning   → countdown running?
     *   currentTask     → is anything selected?
     *
     * Derivation priority (highest first):
     *   1. alarm ringing  → Expired(name, elapsed)   [red banner + Stop]
     *   2. no task         → Hidden                   [card removed from layout]
     *   3. notice Delay/Wait → Cancel
     *   4. notice Execute  → Pause
     *   5. notice Expired (transient, pre-alarm) → Unavailable
     *   6. running         → Pause
     *   7. otherwise       → Start
     *
     * Bug 2 fix: _alarmTaskName / _alarmElapsedSeconds are now addSource()'d, so
     * the alarm can never be visible while this value simultaneously reports an
     * actionable Start/Pause. The alarm branch sits ABOVE the task==null branch
     * because during expiry currentTask is momentarily nulled while the alarm is
     * up — without this ordering the card would flash Hidden between the two.
     */
    val timerCardAction: MediatorLiveData<TimerCardAction> =
        MediatorLiveData<TimerCardAction>().apply {
            fun derive() {
                val alarmName = _alarmTaskName.value
                val phase     = notice.noticePhase.value ?: NoticePhase.Idle
                val running   = _timerRunning.value       ?: false
                val task      = currentTaskOwner.current.value
                value = when {
                    alarmName != null            -> TimerCardAction.Expired(
                                                        taskName       = alarmName,
                                                        elapsedSeconds = _alarmElapsedSeconds.value ?: 0L
                                                    )
                    task == null                 -> TimerCardAction.Hidden
                    phase is NoticePhase.Delay   -> TimerCardAction.Cancel
                    phase is NoticePhase.Wait    -> TimerCardAction.Cancel
                    phase is NoticePhase.Execute -> TimerCardAction.Pause
                    phase is NoticePhase.Expired -> TimerCardAction.Unavailable
                    running                      -> TimerCardAction.Pause
                    else                         -> TimerCardAction.Start
                }
            }
            addSource(notice.noticePhase)     { derive() }
            addSource(_timerRunning)          { derive() }
            addSource(currentTaskOwner.current) { derive() }
            // Bug 2 fix: alarm state is now part of the same atomic derivation.
            addSource(_alarmTaskName)         { derive() }
            addSource(_alarmElapsedSeconds)   { derive() }
        }

    /** INT button state — slot label + whether a task is assigned. */
    val intButtonState: MediatorLiveData<com.eevdf.capabilities.countdowntimer.IntButtonState>
        get() = interrupt.intButtonState

    /** Next / Auto button label. */
    val nextButtonState: MediatorLiveData<NextButtonState> =
        MediatorLiveData<NextButtonState>().apply {
            fun derive() {
                value = if (settings.nextButtonShowsAuto.value == true) NextButtonState.Auto
                        else NextButtonState.Next
            }
            addSource(settings.nextButtonShowsAuto) { derive() }
        }

    // ── init ──────────────────────────────────────────────────────────────────

    /** Every row of the wake table — the Wake mode reads each armed task's due time and phase from it. */
    val wakes: LiveData<List<TaskWake>> = wakeDao.observeAll()

    private val _wakeArmedIds = MutableLiveData<Set<String>>(emptySet())
    /** Tasks whose wake is armed or waiting for an answer: their wake icon blinks. */
    val wakeArmedIds: LiveData<Set<String>> = _wakeArmedIds


    private companion object {
        const val CAPABILITY_ID = "task-list-screen"
    }

    init {
        allTasks       = repository.allTasks
        activeTasks    = repository.activeTasks
        completedTasks = repository.completedTasks
        activeTasksIncludingSleeping = repository.activeTasksIncludingSleeping
        activeGroups   = repository.activeGroups
        // Registered after the LiveData vals are assigned, so a bus event
        // delivered during construction can never observe them uninitialised.
        subscribeToBackupRequests()
        subscribeToTaskSaved()
        subscribeToOverlayShown()
        subscribeToSync()

        // ── Wire TimerEngine outputs via named observers ───────────────────────
        tickObserver = Observer { remainingSecs: Long ->
            _timerSeconds.postValue(remainingSecs)
            // Same task, refreshed field — not a dispatch change, so this never
            // publishes CURRENT_TASK_CHANGED (see CurrentTaskOwner). Preserve
            // the already-selected placement explicitly: without this, every
            // single tick (once a second, for as long as any timer runs)
            // silently reset the placement back to real — this was very
            // likely the dominant real-world cause of "hardlink selection
            // reverts to the real task."
            currentTaskOwner.current.value?.let { t ->
                currentTaskOwner.setAsync(t.copy(remainingSeconds = remainingSecs), currentInstanceRef.value)
            }
        }
        // Session is now captured synchronously by the engine and read here via
        // consumeExpiredSession(), so crediting no longer depends on the delivery
        // order of expiredSession vs expiredTask (the old null-session race).
        expiredSessionObserver = Observer { /* no-op: session read from engine */ }
        expiredObserver = Observer { expired: Task ->
            val session = timerEngine.consumeExpiredSession()
            _timerRunning.postValue(false)
            // Same task, now-expired field — preserve the placement it was
            // actually running as. Without this, expiring reset the
            // selection to real right at the moment accounting matters most.
            currentTaskOwner.set(expired, currentInstanceRef.value)
            onTimerFinished(session = session)
        }
        timerEngine.tickSeconds.observeForever(tickObserver)
        timerEngine.expiredSession.observeForever(expiredSessionObserver)
        timerEngine.expiredTask.observeForever(expiredObserver)

        // Hardlink ACL: no selection may stay seated on a door that hides it.
        currentTaskOwner.refGuard = { visibleRefOrReal(it) }
        allMembershipAcl.observeForever(aclReseatObserver)
        allTaskMemberships.observeForever(aclReseatObserver)

        // ── Startup / app-kill recovery ────────────────────────────────────────
        // See StartupRecoveryDelegate for the actual 3-step decision logic.
        viewModelScope.launch { startupRecovery.recover() }

        // ── Build flat lists (must come after repository + delegates are ready) ─
        listBuilder.setup()
        flatActiveTasks   = listBuilder.flatActiveTasks
        flatScheduleOrder = listBuilder.flatScheduleOrder
    }

    // =========================================================================
    // CRUD facade
    // =========================================================================

    fun addTask(task: Task)                      = crud.addTask(task)
    fun updateTask(task: Task)                    = crud.updateTask(task)
    fun deleteTask(task: Task)                    = crud.deleteTask(task)
    fun revertTask(task: Task)                    = crud.revertTask(task)
    fun markCompleted(task: Task)                 = crud.markCompleted(task)
    /** Moon button: sleep for the task's saved sleep time, or wake it now if it is already asleep. */
    fun toggleSleep(task: Task)                   = sleep.toggleSleep(task)

    // ── Scheduled wake (task-wake) — the icon on a card; the rest happens over the bus ──

    /** The wake icon was tapped. task-wake opens its prompt. */
    fun requestWakeEdit(taskId: String)  { viewModelScope.launch { bus.publish(Topics.WAKE_EDIT_REQUESTED, taskId, CAPABILITY_ID) } }

    /** The wake icon was held. task-wake shows the wake's state. */
    fun requestWakeState(taskId: String) { viewModelScope.launch { bus.publish(Topics.WAKE_STATE_REQUESTED, taskId, CAPABILITY_ID) } }

    /**
     * Fed by [WakeLinks], which owns the subscription (see its KDoc for why that is NOT done here: a
     * subscription made by the ViewModel under the screen's id is removed the first time the screen
     * stops). The LiveData lives here so it survives a rotation.
     */
    internal fun setWakeArmedIds(ids: Set<String>) { _wakeArmedIds.postValue(ids) }
    /** Foreground tick / resume: wake anything whose sleep time has passed. */
    fun wakeExpiredSleepers()                     = sleep.tick()
    fun clearCompleted()                          = crud.clearCompleted()
    fun clearToast()                               = crud.clearToast()
    fun toggleGroupExpanded(group: Task)          = crud.toggleGroupExpanded(group)
    suspend fun getTaskById(id: String): Task?    = crud.getTaskById(id)

    // ── Identity (kind:id) ────────────────────────────────────────────────────

    /** The ID the next task of [kind] would get (smallest free in that kind's pool); null = pool full. */
    suspend fun nextIdentityId(kind: IdentityKind, excludeTaskId: String?): Int? =
        repository.nextIdentityId(kind, excludeTaskId)

    /**
     * Moves [taskId] into [kind]'s ID pool (a fresh smallest-free number there; a no-op when it is already that kind).
     *
     * Runs in a scope of its OWN, deliberately not [viewModelScope]: the Add / Edit screen's view model is cleared the
     * moment the screen closes, and the screen closes right after Save. This used to run AFTER the (slow) task update
     * inside the screen's view model, so for a task or group whose update took longer than the screen's closing
     * animation — a group with many children, a big tree — the screen was destroyed first, the work was cancelled and
     * the kind silently never changed, while small tasks finished in time. (Same trap, same remedy as the wake-profile
     * publish in the save handler.)
     *
     * Safe to start BEFORE or alongside the task update, in any order: `TaskDao.update` keeps the stored identity, so a
     * full-row write can never undo this and this never undoes a full-row write.
     */
    fun changeIdentityKind(taskId: String, kind: IdentityKind) {
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                repository.changeIdentityKind(taskId, kind)
            } catch (e: IdentityPoolFullException) {
                // Practically unreachable (a 4,194,204-number pool); the screen already blocks Save when it is full.
                android.util.Log.w("EEVDF-Identity", "no free ID left for ${kind.key}; task $taskId keeps its identity")
            }
        }
    }

    suspend fun getLoadFactor(taskId: String): TaskLoadFactor? = crud.getLoadFactor(taskId)
    fun saveLoadFactor(entry: TaskLoadFactor)     = crud.saveLoadFactor(entry)

    // =========================================================================
    // Timer lifecycle facade
    // =========================================================================

    fun startTimer() = timerLifecycle.startTimer()

    /** Called by the ViewModel directly and by [NoticeStateMachine.startExecutePhase]. */
    internal fun startActualTimer(task: Task, remaining: Long, alarmSecs: Long = remaining) =
        timerLifecycle.startActualTimer(task, remaining, alarmSecs)

    fun pauseTimer() = timerLifecycle.pauseTimer()

    /**
     * Hold-to-close action (Start/Pause long-press on the timer card). See
     * [TimerLifecycleDelegate.pauseAndDeselect] for the full behavior.
     */
    fun pauseAndDeselect() = timerLifecycle.pauseAndDeselect()

    fun resetTimer() = timerLifecycle.resetTimer()

    /** Resets the timer slice of any task back to its default timeSliceSeconds. */
    fun resetSlice(task: Task) = timerLifecycle.resetSlice(task)

    fun skipTask() = timerLifecycle.skipTask()

    fun setCurrentTask(task: Task, ref: TaskInstanceRef? = null) = timerLifecycle.setCurrentTask(task, ref)

    /**
     * Persists the manual card-hidden flag so a hand-closed card stays closed
     * across app reopen / reboot. Called by MainActivity's key1-hold handler and
     * by [setCurrentTask] (which always reopens the card).
     */
    fun setCardManuallyHidden(hidden: Boolean) = timerLifecycle.setCardManuallyHidden(hidden)

    /** Restored on startup by MainActivity to decide whether to show the card. */
    fun getCardManuallyHidden(): Boolean = timerLifecycle.getCardManuallyHidden()

    /**
     * Re-seats the persisted last-selected task onto the card on startup. See
     * [TimerLifecycleDelegate.restorePersistedSelection] for the full behavior.
     */
    fun restorePersistedSelection() = timerLifecycle.restorePersistedSelection()

    /**
     * Clears the timer card's persisted selection. Call from GENUINE deselection
     * paths (delete, skip, complete, hold-to-deselect) — NOT from the expiry path,
     * where requirement #3 mandates the card stay seated on the just-expired task.
     */
    internal fun clearPersistedSelection() = settings.saveSelectedTaskId(null)

    fun cancelNotice() = timerLifecycle.cancelNotice()

    internal fun stopTimer(completed: Boolean) = timerLifecycle.stopTimer(completed)

    /**
     * Called when the countdown reaches zero. See
     * [TimerLifecycleDelegate.onTimerFinished] for the full expiry/auto-mode/
     * notification-task branching.
     */
    internal fun onTimerFinished(
        taskOverride: Task?       = null,
        session:      RunSession? = null
    ) = timerLifecycle.onTimerFinished(taskOverride, session)

    // =========================================================================
    // Alarm / overrun counter facade
    // =========================================================================

    internal fun startInAppOverrunCounter(_taskName: String, initialElapsedSeconds: Long = 0L) =
        alarmOverrun.startInAppOverrunCounter(_taskName, initialElapsedSeconds)

    fun stopAlarmSound() = alarmOverrun.stopAlarmSound()

    fun isAlarmActive(): Boolean = alarmOverrun.isAlarmActive()

    fun restartAfterExpire(fallbackName: String? = null) = alarmOverrun.restartAfterExpire(fallbackName)

    // =========================================================================
    // Vruntime helper
    // =========================================================================

    internal fun applyVruntimeUpdate(session: RunSession) = timerLifecycle.applyVruntimeUpdate(session)

    // =========================================================================
    // Scheduler facade
    // =========================================================================

    fun refreshSchedule()                           = scheduler.refreshSchedule()
    fun scheduleNext()                              = scheduler.scheduleNext()
    fun nextSibling(onQueueTab: Boolean = false)    = scheduler.nextSibling(onQueueTab)
    fun jumpToFirst(onQueueTab: Boolean)            = scheduler.jumpToFirst(onQueueTab)
    fun pauseAndDismiss()                           = scheduler.pauseAndDismiss()

    // =========================================================================
    // Settings facade
    // =========================================================================

    // ── LiveData passthrough ──────────────────────────────────────────────────
    val groupsEnabled:       LiveData<Boolean> get() = settings.groupsEnabled
    val queueListStyle:      LiveData<TaskListStyle> get() = settings.queueListStyle
    val scheduleListStyle:   LiveData<TaskListStyle> get() = settings.scheduleListStyle

    val allowEditEnabled:    LiveData<Boolean> get() = settings.allowEditEnabled
    val globalRotateEnabled: LiveData<Boolean> get() = settings.globalRotateEnabled
    val autoScrollEnabled:   LiveData<Boolean> get() = settings.autoScrollEnabled

    // ── Toggle methods ────────────────────────────────────────────────────────
    fun toggleGroupsEnabled()  = settings.toggleGroupsEnabled()

    // ── Drill-down navigation (Links feature: symlink-aware "up") toggles ───
    // (state itself — _queueDrillState/_scheduleDrillState/queueDrillState/
    // scheduleDrillState — is declared earlier, before listBuilder, since
    // listBuilder.setup() needs it already initialized; see that declaration's
    // comment for why.)

    fun toggleQueueListStyle() {
        settings.toggleQueueListStyle()
        if (settings.queueListStyle.value == TaskListStyle.FLAT_OUTLINE) _queueDrillState.value = DrillState()
    }
    fun toggleScheduleListStyle() {
        settings.toggleScheduleListStyle()
        if (settings.scheduleListStyle.value == TaskListStyle.FLAT_OUTLINE) _scheduleDrillState.value = DrillState()
    }

    /** Pushes a new drill frame — [arrivedVia] SYMLINK when following a symlink into [groupId].
     *  [groupId] null represents root (a symlink to a root-level leaf task).
     *  [highlightTaskId] marks one row in the new frame for a jump-highlight
     *  (a symlink-to-leaf-task jump highlighting that task among its real
     *  siblings) — leave null for a symlink-to-group jump or a real drill-in. */
    /** Pushes a new drill frame — [arrivedVia] SYMLINK when following a symlink into [groupId],
     *  HARDLINK when entering a hardlink placement directly. [groupId] null represents root
     *  (a symlink to a root-level leaf task). [doorMembershipId] is the door every leaf run
     *  from this frame (or any frame nested below it) should be credited through — pass the
     *  entered hardlink's own membership id for a HARDLINK frame, or the CURRENT inherited
     *  door (DrillState.currentDoorMembershipId) when drilling into a plain real subgroup
     *  that's already inside an open door, so it keeps propagating downward unchanged. */
    fun drillInto(
        onQueueTab: Boolean, groupId: String?, arrivedVia: ArrivedVia,
        highlightTaskId: String? = null, doorMembershipId: String? = null,
    ) {
        val live = if (onQueueTab) _queueDrillState else _scheduleDrillState
        val current = live.value ?: DrillState()
        live.value = current.copy(stack = current.stack + DrillFrame(groupId, arrivedVia, highlightTaskId, doorMembershipId))
    }

    /** Pops one frame. For a SYMLINK frame this returns to the symlink's HOST group, not the real parent. */
    fun drillBack(onQueueTab: Boolean): Boolean {
        val live = if (onQueueTab) _queueDrillState else _scheduleDrillState
        val current = live.value ?: DrillState()
        if (current.stack.isEmpty()) return false
        live.value = current.copy(stack = current.stack.dropLast(1))
        return true
    }
    fun toggleAllowEdit()      = settings.toggleAllowEdit()
    fun toggleGlobalRotate()   = settings.toggleGlobalRotate()
    fun toggleAutoScroll()     = settings.toggleAutoScroll()

    /** Hold gesture on the Next/Auto button — flips which label is armed. */
    fun toggleNextButtonMode() = settings.toggleNextButtonMode()

    /**
     * "Auto" tap. See [SchedulerDelegate.triggerAutoJump] for the actual
     * group-locked selection — this is a one-shot manual jump, never
     * triggered automatically by anything.
     */
    fun triggerAutoJump(onQueueTab: Boolean = false) = scheduler.triggerAutoJump(onQueueTab)

    fun saveTab(tab: Int)   = settings.saveTab(tab)
    fun getSavedTab(): Int  = settings.getSavedTab()

    // =========================================================================
    // Group expand facade
    // =========================================================================

    fun getQueueExpanded(taskId: String):    Boolean = groupExpand.getQueueExpanded(taskId)
    fun getScheduleExpanded(taskId: String): Boolean = groupExpand.getScheduleExpanded(taskId)

    fun toggleQueueGroupExpanded(group: Task)    = groupExpand.toggleQueueGroupExpanded(group)
    fun toggleScheduleGroupExpanded(group: Task) = groupExpand.toggleScheduleGroupExpanded(group)
    fun deepToggleQueueGroupExpanded(group: Task)    = groupExpand.deepToggleQueueGroupExpanded(group)
    fun deepToggleScheduleGroupExpanded(group: Task) = groupExpand.deepToggleScheduleGroupExpanded(group)
    fun toggleAllQueueGroupsExpanded()    = groupExpand.toggleAllQueueGroupsExpanded()
    fun toggleAllScheduleGroupsExpanded() = groupExpand.toggleAllScheduleGroupsExpanded()

    /**
     * Called on the `overlay.bubble-tapped` topic when the user taps the hover
     * bubble during a call. See [BubbleTapDelegate.handleBubbleTap] for the
     * full case breakdown.
     */
    fun handleBubbleTap() = bubbleTap.handleBubbleTap()

    /** @deprecated Use [handleBubbleTap] — kept to avoid compile errors during migration. */
    @Deprecated("Replaced by handleBubbleTap", ReplaceWith("handleBubbleTap()"))
    fun toggleCallTaskTimer() = handleBubbleTap()

    /**
     * Overflow-menu hold: collapses all groups when any leaf is visible, expands
     * all when all groups are already collapsed.  Groups that are ancestors of
     * any interrupt task are excluded so the interrupt slot is never disrupted.
     *
     * @param onQueueTab       true = Queue tab, false = Schedule tab
     * @param hasVisibleLeaves true when the flat list has at least one visible
     *                         non-group, non-interrupt, non-completed leaf task
     */
    fun toggleAllGroupsGlobal(onQueueTab: Boolean, hasVisibleLeaves: Boolean) {
        val excludeIds = collectInterruptAncestorIds()
        if (onQueueTab) groupExpand.toggleAllQueueGroupsGlobal(hasVisibleLeaves, excludeIds)
        else            groupExpand.toggleAllScheduleGroupsGlobal(hasVisibleLeaves, excludeIds)
    }

    /**
     * Walks up the parent chain of every interrupt task and collects all
     * ancestor group IDs.  These groups are excluded from the global toggle so
     * the interrupt task's visibility is never accidentally changed.
     */
    internal fun collectInterruptAncestorIds(): Set<String> {
        val allTasks = activeTasks.value ?: return emptySet()
        val result   = mutableSetOf<String>()
        allTasks.filter { it.isInterrupt }.forEach { interruptTask ->
            var parentId: String? = interruptTask.parentId
            while (parentId != null) {
                result.add(parentId)
                parentId = allTasks.find { it.id == parentId }?.parentId
            }
        }
        return result
    }

    // =========================================================================
    // Interrupt facade
    // =========================================================================

    val activeInterruptSlot: LiveData<String>  get() = interrupt.activeInterruptSlot
    val interruptTask:       LiveData<Task?>   get() = interrupt.interruptTask
    val interruptTaskB:      LiveData<Task?>   get() = interrupt.interruptTaskB

    fun toggleInterruptSlot()              = interrupt.toggleInterruptSlot()
    fun assignInterruptTask(task: Task)    = interrupt.assignInterruptTask(task)
    fun assignInterruptTaskB(task: Task)   = interrupt.assignInterruptTaskB(task)
    fun clearInterruptTask()               = interrupt.clearInterruptTask()
    fun clearInterruptTaskB()              = interrupt.clearInterruptTaskB()
    fun jumpToInterrupt()                  = interrupt.jumpToInterrupt()
    fun jumpToInterruptA()                 = interrupt.jumpToInterruptA()
    fun jumpToInterruptB()                 = interrupt.jumpToInterruptB()

    // =========================================================================
    // Call switch facade
    // =========================================================================

    fun handleCallStarted(callTaskId: String) = callSwitch.handleCallStarted(callTaskId)
    fun handleCallEnded()                     = callSwitch.handleCallEnded()

    /**
     * Reconciles ViewModel in-memory state with the DB after [CallSwitchService]
     * may have written changes while MainActivity was dead or backgrounded.
     *
     * Called from MainActivity.onResume() so the UI always reflects the true
     * DB state after the user opens (or returns to) the app.
     *
     * What it does:
     *   1. Reads the currently running task from DB.
     *   2. If it differs from what currentTask holds, updates the LiveData so
     *      the timer card shows the correct task and time.
     *   3. Publishes timer.running-changed so the bubble dot colour is
     *      correct immediately — no waiting for the next POLL_MS tick.
     *
     * This is intentionally lightweight — it does NOT restart the CountDownTimer
     * engine (that is already handled by the tick-observer in init{}).  It only
     * corrects the *displayed* task identity and remaining seconds so the user
     * sees the right card when they open the app mid-call or after a call.
     */
    fun syncFromDb() {
        viewModelScope.launch {
            val runningTask = repository.getRunningTask() ?: return@launch

            val currentId = currentTaskOwner.current.value?.id
            if (runningTask.id != currentId) {
                // CallSwitchService switched tasks while the Activity was dead.
                // Update LiveData on the main thread so the timer card refreshes.
                // Same reasoning as StartupRecoveryDelegate: a bare DB query has
                // no placement info of its own — fall back to whatever was
                // persisted for this same task, if anything, rather than
                // silently defaulting to real.
                val savedRef = settings.getSavedSelectedInstanceRef()?.takeIf { it.taskId == runningTask.id }
                currentTaskOwner.setAsync(runningTask, savedRef)
                _timerSeconds.postValue(runningTask.remainingSeconds)
                _timerRunning.postValue(runningTask.isRunning)
            }
        }
    }

    val noticePhase:             LiveData<NoticePhase> get() = notice.noticePhase
    val delayRunning:            LiveData<Boolean>     get() = notice.delayRunning
    val delaySecondsRemaining:   LiveData<Long>        get() = notice.delaySecondsRemaining
    val waitRunning:             LiveData<Boolean>     get() = notice.waitRunning
    val waitSecondsRemaining:    LiveData<Long>        get() = notice.waitSecondsRemaining

    // =========================================================================
    // Lifecycle
    // =========================================================================

    override fun onCleared() {
        super.onCleared()
        // Remove named observers to prevent accumulation across ViewModel recreation.
        // Do NOT call stopAlarmSound() here — that would cancel the AlarmManager entry,
        // which must survive ViewModel death so the alarm fires at expiry.
        timerEngine.tickSeconds.removeObserver(tickObserver)
        timerEngine.expiredSession.removeObserver(expiredSessionObserver)
        timerEngine.expiredTask.removeObserver(expiredObserver)
        allMembershipAcl.removeObserver(aclReseatObserver)
        allTaskMemberships.removeObserver(aclReseatObserver)
        timerEngine.clear()
        overrunTimer?.cancel()
        notice.cancelTimers()
        listBuilder.stop()
        bus.unsubscribeAll(subscriberId)
    }

    // =========================================================================
    // DB export
    // =========================================================================

    /**
     * Prepares the database for a **non-destructive export copy**.
     *
     * Flushes the WAL into the main `.db` file (TRUNCATE checkpoint) so the file
     * copied by the export path is self-contained, but keeps Room OPEN. This is
     * deliberate under Hilt: the Room instance is `@Singleton` and cached inside
     * the Hilt graph, so closing it here would leave Hilt handing out a closed
     * handle (the old `getDatabase()` auto-reinit no longer covers the cached
     * reference). Export never replaces the file, so there is no need to close.
     */
    /**
     * task-list-screen's half of a backup export/import.
     *
     * The old `prepareForDbExport()`/`prepareForDbImport()` methods that lived
     * here did three things owned by three different capabilities, and were
     * called directly by DataBackupActivity — the cross-capability violation
     * named in the redesign spec §4. The database half (checkpointWal /
     * checkpointAndClose) now lives in task-storage's
     * BackupCheckpointHandler; what remains below is only what this screen
     * genuinely owns: stopping its own timer and clearing its own selection.
     *
     * Registered in init{} rather than called directly, so backup-restore no
     * longer holds a reference to this ViewModel at all.
     *
     * FALLBACK (per this capability's manifest): if task-list-screen is not
     * attached, there is no in-memory timer or selection to clear, and the
     * backup still proceeds correctly — task-storage's checkpoint is the part
     * that actually protects data integrity.
     */
    private fun subscribeToBackupRequests() {
        val clearForBackup: suspend (Unit) -> Unit = {
            pauseTimer()
            currentTaskOwner.setAsync(null)
        }
        bus.subscribe(Topics.BACKUP_EXPORT_REQUESTED, subscriberId) { clearForBackup(it) }
        // v6.38.0: no import-side subscription. A restore no longer needs the
        // timer stopped and the selection cleared before it runs — it merges
        // rows into the live database and this screen reconciles afterwards
        // through Topics.SYNC_REMOTE_APPLIED (see subscribeToSync).
    }

    /**
     * Keeps the EEVDF stats/schedule fresh even when a save didn't go through
     * this ViewModel's own CRUD facade — group-picker and links-screen both
     * write to `TaskRepository` directly (see their manifests), and
     * backup-restore's restore path does too. `allTasks`/`activeTasks`/etc.
     * are Room's own LiveData, so the flat lists always reflect the DB either
     * way; what doesn't self-update from those is [refreshSchedule]'s derived
     * `SchedulerStats`, which is only recomputed where this ViewModel's own
     * mutation sites explicitly call it. Subscribing to `task.saved` closes
     * that gap for every save, regardless of which capability made it.
     */
    private fun subscribeToTaskSaved() {
        bus.subscribe(Topics.TASK_SAVED, subscriberId) {
            refreshSchedule()
            // INT-A / INT-B may have been assigned on the Edit screen — a DIFFERENT view model whose
            // assignment this one never hears about. Re-read both from the database so the INT button and
            // everything reading interruptTask / interruptTaskB follow it (they were only loaded at start-up).
            viewModelScope.launch {
                interrupt.postInterruptTask(repository.getInterruptTask())
                interrupt.postInterruptTaskB(repository.getInterruptTaskB())
            }
        }
    }

    /**
     * Keeps [_overlayShownTaskId] in sync with the call-autoswitch bubble's
     * real visibility. `Topics.OVERLAY_SHOWN` only fires on the show
     * transition (see `BubbleWindowController.show`'s early-return
     * guard), so there's no separate "hidden" event to subscribe to — this
     * clears the value on `PHONE_CALL_STATE_CHANGED` ENDED instead, since
     * the bubble is always torn down when the call ends
     * (`OverlayCommandHandler` ends the call state on `overlay.call-ended-requested`).
     * Deliberately a second, ViewModel-scoped subscription to
     * `PHONE_CALL_STATE_CHANGED` alongside `ObserverDelegate`'s
     * Activity-scoped one for the actual call-switch logic — the two are
     * independent concerns and multiple subscriptions under the same
     * capability id are already normal here (see [subscribeToBackupRequests]).
     */
    private fun subscribeToOverlayShown() {
        bus.subscribe(Topics.OVERLAY_SHOWN, subscriberId) { taskId ->
            _overlayShownTaskId.postValue(taskId)
        }
        bus.subscribe(Topics.PHONE_CALL_STATE_CHANGED, subscriberId) { type ->
            if (type == CallState.ENDED) {
                _overlayShownTaskId.postValue(null)
            }
        }
    }

    // =========================================================================
    // MULTI-USER SYNC
    // =========================================================================
    //
    // v6.38.0: this ViewModel no longer imports multi-device-sync at all (the
    // direct MultiUserSyncManager/SyncState dependency flagged since v6.10.8
    // is gone). Everything below is bus-only:
    //
    //   sync.status-changed (retained)  → the toolbar dot
    //   sync.remote-applied             → re-read the timer in place
    //   sync.now-requested              ← the toolbar icon tap
    //
    // There is no "restartNeeded" any more. A received sync used to replace
    // the database file, so the app killed and relaunched itself; now rows
    // change underneath the running app and [SyncReconcileDelegate] brings
    // the in-memory timer back in line.

    // (_syncState / syncState / syncReconcile are declared with the other
    // fields above init{} — Kotlin initialises properties in source order,
    // and init{} is where the subscriptions that use them are registered.)

    /**
     * Subscribed under [subscriberId], NOT [CAPABILITY_ID]: MainActivity calls
     * `bus.unsubscribeAll(CAPABILITY_ID)` in onStop, which also removes
     * every ViewModel subscription made under that id — and this ViewModel
     * outlives the Activity across a stop and a rotation. Losing this subscription
     * would mean a timer stopped by another user keeps counting here.
     * Removed in [onCleared].
     */
    private fun subscribeToSync() {
        bus.subscribe(Topics.SYNC_STATUS_CHANGED, subscriberId) { status ->
            _syncState.postValue(status)
        }
        bus.subscribe(Topics.SYNC_REMOTE_APPLIED, subscriberId) { event ->
            // Returns at once: the bus allows a handler 5 seconds, and the
            // reconcile waits briefly and reads the database.
            viewModelScope.launch { syncReconcile.onRemoteApplied(event) }
        }
    }

    /** The toolbar sync icon: ask for a full sync now. */
    fun requestSyncNow() {
        viewModelScope.launch { bus.publish(Topics.SYNC_NOW_REQUESTED, Unit, CAPABILITY_ID) }
    }
}
