package com.eevdf.capabilities.tasklistscreen

import com.eevdf.capabilities.taskstorage.logic.SortHelper
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.MediatorLiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.eevdf.capabilities.taskstorage.DoorAcl
import com.eevdf.capabilities.taskstorage.MembershipAcl
import com.eevdf.capabilities.taskstorage.SemaphoreRules
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.taskstorage.IdentityKind
import com.eevdf.capabilities.taskstorage.TaskDisplayItem
import com.eevdf.capabilities.taskstorage.TaskLink
import com.eevdf.capabilities.taskstorage.TaskMembership
import com.eevdf.capabilities.settingsstorage.contract.HoistLevel
import com.eevdf.capabilities.settingsstorage.contract.HoistPrefs
import com.eevdf.capabilities.taskstorage.scheduling.EEVDFScheduler
import com.eevdf.capabilities.taskstorage.scheduling.HoistRanker
import com.eevdf.capabilities.taskstorage.scheduling.MEMBERSHIP_SYNTHETIC_PREFIX
import com.eevdf.capabilities.taskstorage.scheduling.RtScheduler
import com.eevdf.kernel.eventbus.Topics
import kotlinx.coroutines.launch

/**
 * Builds and maintains the two flat [TaskDisplayItem] lists observed by the UI:
 *  - [flatActiveTasks]   — Queue tab (static number sort)
 *  - [flatScheduleOrder] — Schedule tab (live EEVDF / VDL sort)
 *
 * Each list is a [MediatorLiveData] that rebuilds automatically when any of its
 * source inputs change (task list, groups-enabled flag, or expand trigger).
 * Both lists use the expand state from [GroupExpandDelegate] independently.
 *
 * Adding a new display list (e.g. a Completed tab with different grouping):
 *  1. Add a new MediatorLiveData + private buildXxxList() method here.
 *  2. Wire up its sources in [setup].
 *  No other class needs to change.
 */
internal class ListBuilderDelegate(private val vm: TaskViewModel) {

    /**
     * Defense-in-depth against a cycle in the parent graph. Hardlinks give a
     * task multiple real parents, so the tree-building recursion below is no
     * longer walking a provably-acyclic structure by construction — cycle
     * creation is prevented at the source (see LinksActivity.wouldCreateCycle),
     * but this cap means a cycle that somehow got into the data anyway (a
     * future bug, manual DB edit, restored backup, …) makes the list stop
     * growing instead of crashing the app with a StackOverflowError.
     */
    private val MAX_TREE_DEPTH = 64

    lateinit var flatActiveTasks:   MediatorLiveData<List<TaskDisplayItem>>
    lateinit var flatScheduleOrder: MediatorLiveData<List<TaskDisplayItem>>

    /**
     * What each tab's RecyclerView actually renders. [flatActiveTasks]/
     * [flatScheduleOrder] above remain the full, always-complete multi-depth
     * tree — every scheduling/rotation function in [SchedulerDelegate] depends
     * on that, and must keep working identically regardless of display style
     * (see [DrillState] doc comment). These two are a purely presentational
     * projection: FLAT_OUTLINE mode just passes the full list straight through;
     * DRILL_DOWN mode substitutes a single level's rows for whichever group the
     * tab is currently drilled into (see [buildQueueDrillLevel]/[buildScheduleDrillLevel]).
     */
    lateinit var queueDisplayList:    MediatorLiveData<List<TaskDisplayItem>>
    lateinit var scheduleDisplayList: MediatorLiveData<List<TaskDisplayItem>>
    /** Per-class counts for the Schedule tab's popup-menu badge — see [classCounts]. */
    lateinit var scheduleClassCounts: MediatorLiveData<Map<ScheduleClassFilter, Int>>

    /**
     * Third tab: finished tasks, or the sleeping ones when its mode is SLEEP, the waiting ones
     * for WAIT, the tasks with an armed wake for WAKE.
     * Always flat; the Sleep view shows a sleeping group's contents beneath it.
     */
    lateinit var completedTabDisplayList: MediatorLiveData<List<TaskDisplayItem>>

    // ── Hoist level (Settings → core → system config) ─────────────────────────
    //
    // SIBLING: a DL/RT task only hoists inside its own group (a group's bucket is its OWN class).
    // ROOT   : the hoist propagates through every ancestor — see [HoistRanker]. Read once per rebuild
    // via [hoistLevelNow]; [_hoistLevel] exists so a change in Settings rebuilds the Schedule tab at once.

    private val appContext get() = vm.getApplication<android.app.Application>()
    private val _hoistLevel = MutableLiveData<HoistLevel>()
    private val hoistPrefListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        _hoistLevel.value = HoistPrefs.getLevel(appContext)
    }

    private fun hoistLevelNow(): HoistLevel = _hoistLevel.value ?: HoistPrefs.getLevel(appContext)

    /** Rows the Schedule tab shows at all: an exhausted DL / closed RT LEAF is not listed, groups always are. */
    private fun isScheduleEligible(c: Task, nowMs: Long): Boolean =
        c.isDlBudgetActive(nowMs) || RtScheduler.isRtWindowActive(c, nowMs) ||
            c.isGroup || c.schedulerClass == "fair_sched_class"

    /** Root-level ordering of one level: eligible children, best [HoistRanker.Rank] (DL, then RT, then EEVDF) first. */
    private fun orderByHoistRank(children: List<Task>, door: String?, ranker: HoistRanker, nowMs: Long): List<Task> =
        children.filter { isScheduleEligible(it, nowMs) }.sortedBy { ranker.rank(it, door) }

    // ── DL period-expiry auto-resort ──────────────────────────────────────────
    //
    // Problem: isDlBudgetActive is a pure computed property (reads wall-clock).
    // When a DL period expires the task silently becomes active again, but no DB
    // row changes — so flatScheduleOrder's Room/settings/expand sources never
    // fire and the task stays wherever EEVDF left it instead of hoisting to #1.
    //
    // Fix: after every buildScheduleList() we look at all DL-configured active
    // tasks and schedule a one-shot Handler callback for the exact millisecond
    // the soonest period expires.  The callback bumps _dlResortTick, which is
    // wired as a fourth source on flatScheduleOrder.  That triggers a rebuild
    // which re-evaluates isDlBudgetActive with the current time — the task now
    // sorts to rank #1.  The handler re-arms after each rebuild as long as DL
    // tasks remain.  This is the same pattern MainActivity already uses for the
    // quota bar tick, just one-shot instead of periodic.

    private val _dlResortTick = MutableLiveData<Unit>()

    private val dlResortHandler  = Handler(Looper.getMainLooper())
    private val dlResortRunnable = Runnable {
        _dlResortTick.value = Unit   // nudges flatScheduleOrder to rebuild
    }

    /**
     * Cancels any pending resort callback and schedules a new one to fire at
     * the soonest DL period-expiry among [tasks].
     *
     * Tasks with dlPeriodRemainingSeconds == 0 are already active (period just
     * elapsed or never started) — they don't need a future callback.  We only
     * arm the handler when at least one task has a future expiry (> 0 s).
     *
     * +100 ms padding ensures the wall-clock has clearly crossed the boundary
     * before we re-evaluate isDlBudgetActive.
     */
    private fun rescheduleDlResort(tasks: List<Task>) {
        dlResortHandler.removeCallbacks(dlResortRunnable)
        val nowMs = vm.clock.nowEpochMillis()
        val soonestMs = tasks
            .filter { it.isDlConfigured && !it.isCompleted }
            .mapNotNull { task ->
                val remaining = task.dlPeriodRemainingSeconds(nowMs)
                if (remaining > 0L) remaining * 1_000L else null
            }
            .minOrNull() ?: return   // no future expiry — nothing to schedule
        dlResortHandler.postDelayed(dlResortRunnable, soonestMs + 100L)
    }

    // ── RT window auto-resort ─────────────────────────────────────────────────
    //
    // Same one-shot Handler pattern as DL resort.  RtScheduler.nextResortMs()
    // returns the ms until the next activation or deactivation across all RT
    // tasks.  When the callback fires, _rtResortTick bumps and flatScheduleOrder
    // rebuilds, re-evaluating isRtWindowActive for each task.

    private val _rtResortTick = MutableLiveData<Unit>()

    /**
     * Ids of RT-configured tasks that were window-active as of the most
     * recent [rescheduleRtResort] call — captured so the callback below can
     * tell WHICH of them just deactivated, not just that "something" did.
     */
    private var rtActiveTaskIdsAtSchedule: List<String> = emptyList()

    private val rtResortHandler  = Handler(Looper.getMainLooper())
    private val rtResortRunnable = Runnable {
        // Topics.REALTIME_WINDOW_EXPIRED (rule 3): this callback fires at the
        // exact millisecond RtScheduler computed as the next activation OR
        // deactivation boundary among the tasks captured at schedule time —
        // the one well-defined, non-polled instant a window transition
        // actually happens, rather than something inferred by comparing
        // snapshots across unrelated recompute passes. Only tasks that were
        // active then and are NOT active now count as "just expired"; a
        // fire caused by a different task's ACTIVATION is correctly not
        // reported here.
        val justExpired = rtActiveTaskIdsAtSchedule.filter { taskId ->
            val task = vm.activeTasks.value?.find { it.id == taskId } ?: return@filter false
            !RtScheduler.isRtWindowActive(task, vm.clock.nowEpochMillis())
        }
        if (justExpired.isNotEmpty()) {
            vm.viewModelScope.launch {
                justExpired.forEach { taskId -> vm.bus.publish(Topics.REALTIME_WINDOW_EXPIRED, taskId, "task-list-screen") }
            }
        }
        _rtResortTick.value = Unit
    }

    private fun rescheduleRtResort(tasks: List<Task>) {
        rtResortHandler.removeCallbacks(rtResortRunnable)
        val nowMs = vm.clock.nowEpochMillis()
        rtActiveTaskIdsAtSchedule = tasks
            .filter { it.isRtConfigured && !it.isCompleted && RtScheduler.isRtWindowActive(it, nowMs) }
            .map { it.id }
        val nextMs = RtScheduler.nextResortMs(tasks, nowMs)
        if (nextMs < Long.MAX_VALUE) {
            rtResortHandler.postDelayed(rtResortRunnable, nextMs + 100L)
        }
    }

    /** Called from [TaskViewModel.onCleared] to prevent callbacks after VM death. */
    fun stop() {
        dlResortHandler.removeCallbacks(dlResortRunnable)
        rtResortHandler.removeCallbacks(rtResortRunnable)
        HoistPrefs.unregisterChangeListener(appContext, hoistPrefListener)
    }

    /**
     * Called once from [TaskViewModel.init] after the repository LiveData and
     * delegate instances are ready.  Initialising here (rather than eagerly) avoids
     * accessing uninitialized delegates during property initialisation order.
     */
    fun setup() {
        _hoistLevel.value = HoistPrefs.getLevel(appContext)
        HoistPrefs.registerChangeListener(appContext, hoistPrefListener)

        flatActiveTasks = MediatorLiveData<List<TaskDisplayItem>>().apply {
            fun rebuild() {
                val tasks       = vm.activeTasks.value        ?: emptyList()
                val enabled     = vm.settings.groupsEnabled.value ?: false
                val links       = vm.allTaskLinks.value        ?: emptyList()
                val memberships = vm.allTaskMemberships.value  ?: emptyList()
                val acl         = vm.allMembershipAcl.value    ?: emptyList()
                value = buildQueueList(tasks, enabled, links, memberships, acl)
            }
            addSource(vm.activeTasks)                        { rebuild() }
            addSource(vm.settings.groupsEnabled)             { rebuild() }
            addSource(vm.groupExpand.queueExpandTrigger)     { rebuild() }
            addSource(vm.allTaskLinks)                       { rebuild() }
            addSource(vm.allTaskMemberships)                 { rebuild() }
            // Hardlink ACL: flipping a "visible" switch must refresh the list at once.
            addSource(vm.allMembershipAcl)                   { rebuild() }
        }

        flatScheduleOrder = MediatorLiveData<List<TaskDisplayItem>>().apply {
            fun rebuild() {
                val tasks       = vm.activeTasks.value        ?: emptyList()
                val enabled     = vm.settings.groupsEnabled.value ?: false
                val links       = vm.allTaskLinks.value        ?: emptyList()
                val memberships = vm.allTaskMemberships.value  ?: emptyList()
                val acl         = vm.allMembershipAcl.value    ?: emptyList()
                value = buildScheduleList(tasks, enabled, links, memberships, acl)
                // Re-arm the one-shot handler for the next period expiry so the
                // list auto-resorts when the next DL budget replenishes.
                rescheduleDlResort(tasks)
                // Re-arm the one-shot handler for the next RT window change.
                rescheduleRtResort(tasks)
            }
            addSource(vm.activeTasks)                        { rebuild() }
            addSource(vm.settings.groupsEnabled)             { rebuild() }
            addSource(vm.groupExpand.scheduleExpandTrigger)  { rebuild() }
            // Fourth source: fires when a DL period expires (wall-clock trigger).
            addSource(_dlResortTick)                         { rebuild() }
            // Fifth source: fires when an RT window opens or closes (wall-clock trigger).
            addSource(_rtResortTick)                         { rebuild() }
            addSource(vm.allTaskLinks)                       { rebuild() }
            addSource(vm.allTaskMemberships)                 { rebuild() }
            addSource(vm.allMembershipAcl)                   { rebuild() }
            // Hoist level changed in Settings: re-order at once.
            addSource(_hoistLevel)                           { rebuild() }
        }

        queueDisplayList = MediatorLiveData<List<TaskDisplayItem>>().apply {
            fun rebuild() {
                val kindFilter = vm.queueKindFilter.value
                value = withWaitingCounts(when {
                    // An identity kind is picked on the Queue tab: its matches plus the chain of
                    // groups above them, as a normal expandable outline whichever list style is
                    // set (see identity-queue-filter.kt).
                    kindFilter != null -> buildQueueList(
                        vm.activeTasks.value ?: emptyList(), vm.settings.groupsEnabled.value ?: false,
                        vm.allTaskLinks.value ?: emptyList(), vm.allTaskMemberships.value ?: emptyList(),
                        vm.allMembershipAcl.value ?: emptyList(), kindFilter)
                    vm.settings.queueListStyle.value == TaskListStyle.DRILL_DOWN -> {
                        val tasks       = vm.activeTasks.value       ?: emptyList()
                        val links       = vm.allTaskLinks.value       ?: emptyList()
                        val memberships = vm.allTaskMemberships.value ?: emptyList()
                        val acl         = vm.allMembershipAcl.value   ?: emptyList()
                        val drill       = vm.queueDrillState.value
                        buildQueueDrillLevel(drill?.currentFrameId, tasks, links, memberships, drill?.currentHighlightTaskId, drill?.currentDoorMembershipId, acl)
                    }
                    else -> flatActiveTasks.value ?: emptyList()
                })
            }
            addSource(vm.queueKindFilter) { rebuild() }
            // `W: n` must refresh when a hidden (waiting) task appears or leaves,
            // which changes nothing in the visible list itself.
            addSource(vm.activeTasksIncludingSleeping) { rebuild() }
            addSource(flatActiveTasks)          { rebuild() }
            addSource(vm.settings.queueListStyle) { rebuild() }
            addSource(vm.queueDrillState)         { rebuild() }
            // The drill branch reads the ACL directly (not through flatActiveTasks).
            addSource(vm.allMembershipAcl)        { rebuild() }
        }

        scheduleDisplayList = MediatorLiveData<List<TaskDisplayItem>>().apply {
            fun rebuild() {
                val filter = vm.scheduleClassFilter.value ?: ScheduleClassFilter.SCHEDULE
                value = withWaitingCounts(when {
                    vm.settings.scheduleListStyle.value == TaskListStyle.DRILL_DOWN -> {
                        val tasks       = vm.activeTasks.value       ?: emptyList()
                        val links       = vm.allTaskLinks.value       ?: emptyList()
                        val memberships = vm.allTaskMemberships.value ?: emptyList()
                        val acl         = vm.allMembershipAcl.value   ?: emptyList()
                        val drill       = vm.scheduleDrillState.value
                        buildScheduleDrillLevel(drill?.currentFrameId, tasks, links, memberships, drill?.currentHighlightTaskId, drill?.currentDoorMembershipId, acl)
                    }
                    filter != ScheduleClassFilter.SCHEDULE ->
                        buildFilteredScheduleList(vm.activeTasks.value ?: emptyList(), filter, vm.allTaskLinks.value ?: emptyList(), vm.allTaskMemberships.value ?: emptyList(), vm.allMembershipAcl.value ?: emptyList())
                    else -> flatScheduleOrder.value ?: emptyList()
                })
            }
            addSource(vm.activeTasksIncludingSleeping) { rebuild() }   // `W: n` — see queueDisplayList
            addSource(flatScheduleOrder)             { rebuild() }
            addSource(vm.settings.scheduleListStyle) { rebuild() }
            addSource(vm.scheduleDrillState)         { rebuild() }
            addSource(vm.scheduleClassFilter)        { rebuild() }
            // Explicit — the class-filtered branch reads vm.allTaskLinks.value
            // directly rather than through flatScheduleOrder's value, so a
            // link added/removed/retargeted needs its own direct trigger here
            // too, same reasoning as the expand-state trigger below.
            addSource(vm.allTaskLinks)               { rebuild() }
            addSource(vm.allTaskMemberships)         { rebuild() }
            // The drill and class-filtered branches read the ACL directly too.
            addSource(vm.allMembershipAcl)           { rebuild() }
            // Explicit, not just relying on flatScheduleOrder's own rebuild to
            // "poke" this — the class-filtered branch reads scheduleExpandState
            // directly rather than through flatScheduleOrder's value, so it
            // needs its own direct trigger to stay correct if that indirect
            // coupling ever changes (fixes issue 2: collapse not working).
            addSource(vm.groupExpand.scheduleExpandTrigger) { rebuild() }
            // The drill and class-filtered branches order by the hoist level directly.
            addSource(_hoistLevel)                          { rebuild() }
        }

        completedTabDisplayList = MediatorLiveData<List<TaskDisplayItem>>().apply {
            fun rebuild() {
                value = when (vm.completedTabMode.value ?: CompletedTabMode.COMPLETED) {
                    CompletedTabMode.COMPLETED ->
                        (vm.completedTasks.value ?: emptyList()).map { TaskDisplayItem(it, 0) }
                    CompletedTabMode.SLEEP ->
                        vm.sleep.buildSleepList(vm.activeTasksIncludingSleeping.value ?: emptyList())
                    CompletedTabMode.WAIT ->
                        buildWaitList(vm.activeTasksIncludingSleeping.value ?: emptyList())
                    CompletedTabMode.WAKE ->
                        buildWakeList(vm.activeTasksIncludingSleeping.value ?: emptyList(), vm.wakes.value ?: emptyList())
                }
            }
            addSource(vm.completedTasks)               { rebuild() }
            addSource(vm.activeTasksIncludingSleeping) { rebuild() }
            addSource(vm.completedTabMode)             { rebuild() }
            addSource(vm.wakes)                        { rebuild() }   // a wake set, cleared, fired or answered
        }

        scheduleClassCounts = MediatorLiveData<Map<ScheduleClassFilter, Int>>().apply {
            fun rebuild() { value = classCounts(vm.activeTasks.value ?: emptyList(), vm.clock.nowEpochMillis()) }
            addSource(vm.activeTasks) { rebuild() }
            // flatScheduleOrder already re-fires at the exact wall-clock
            // moment a DL budget replenishes or an RT window opens/closes
            // (_dlResortTick / _rtResortTick above) — reusing that as this
            // badge's own "tick" instead of polling on a separate timer, so
            // the count updates live as tasks enter/leave their active window.
            addSource(flatScheduleOrder) { rebuild() }
        }
    }

    // ── Schedule-class filter (Queue-tab style tabs, keyed by scheduler class) ──
    //
    // A task's own schedulerClass never changes based on nesting (fundamental
    // #2 — see current-task-owner.kt / TaskRepository.selectNextCgroup for the
    // real scheduling decision, which this filter has zero effect on). This is
    // a pure VIEW narrowing: which pre-existing tree do we show.
    //
    // Ownership rule:
    //   - A GROUP with its own non-FAIR class (DEADLINE/RT) owns its ENTIRE
    //     subtree for tab purposes — every descendant at any depth, regardless
    //     of its own individual class, appears only in that one tab.
    //   - A plain FAIR-owned group never claims descendants this way. Each
    //     matching descendant (found at any depth) is shown under only its
    //     own IMMEDIATE parent as one level of context — intermediate FAIR
    //     ancestors above that are not reproduced, keeping the filtered view
    //     flat rather than a full breadcrumb.

    /** Per-class counts of tasks currently ACTIVE right now — not just
     * existing. A Deadline task whose budget is already exhausted this
     * period, or an RT task outside its window, doesn't count until it's
     * actually live again. Fair has no such "window" concept, so every
     * incomplete Fair-class task counts.
     */
    internal fun classCounts(tasks: List<Task>, nowMs: Long): Map<ScheduleClassFilter, Int> {
        val active = tasks.filter { !it.isCompleted }
        val counts = ScheduleClassFilter.values().associateWith { 0 }.toMutableMap()
        active.forEach { t ->
            val cls = t.ownScheduleClass()
            val isActiveNow = when (cls) {
                ScheduleClassFilter.DEADLINE -> t.isDlBudgetActive(nowMs)
                ScheduleClassFilter.REALTIME -> RtScheduler.isRtWindowActive(t, nowMs)
                else                         -> true
            }
            if (isActiveNow) counts[cls] = (counts[cls] ?: 0) + 1
        }
        return counts
    }

    /**
     * Builds the class-filtered Schedule tab as a REAL sub-tree of the actual
     * hierarchy — not a flattened "one level of context" view. A branch is
     * kept whenever it leads to something relevant; every branch that leads
     * nowhere is pruned entirely (`htop`-style tree-filter: full real
     * ancestor chain to root, not truncated).
     *
     * Two link kinds both participate, using the SAME mechanisms the default
     * Schedule tab already relies on:
     *
     *   - Symlinks ([TaskLink]) are a pure pointer: a row carrying a live
     *     snapshot of its REAL target's fields. Membership is decided by the
     *     target's class resolved at the target's own real position in the
     *     tree — a symlink's hosting location never changes that.
     *
     *   - Hardlinks ([TaskMembership]) are a genuine second PLACEMENT of the
     *     same real group — not a pointer. Each placement is evaluated
     *     INDEPENDENTLY along its own path: if a hardlink is hosted inside a
     *     DL/RT-owned group, that placement inherits that ownership (and
     *     shows its whole real subtree) even though the SAME group's other
     *     placement(s) elsewhere may not. This mirrors how the app already
     *     tracks per-placement vruntime/deadline via [membershipDisplayItem]
     *     — a hardlink has always been "the same entity, independently
     *     accounted per placement," and class-tab membership follows suit.
     *
     * Broken symlinks (target deleted) have no resolvable class and are
     * excluded from every filtered tab (they still show on the default
     * "Schedule" tab, unaffected by this).
     */
    internal fun buildFilteredScheduleList(
        tasks: List<Task>, filter: ScheduleClassFilter,
        links: List<TaskLink> = emptyList(), memberships: List<TaskMembership> = emptyList(),
        aclRows: List<MembershipAcl> = emptyList(),
    ): List<TaskDisplayItem> {
        val active       = tasks.filter { !it.isCompleted }
        val tasksById    = active.associateBy { it.id }
        val byHostGroup  = links.groupBy { it.hostGroupId }
        val membershipsById = memberships.associateBy { it.id }
        val nowMs        = vm.clock.nowEpochMillis()

        // effectiveTasks = every real task, PLUS one synthetic entry per
        // hardlink placement (id prefixed with MEMBERSHIP_SYNTHETIC_PREFIX,
        // parentId = wherever that placement is hosted) — same mechanism
        // buildQueueList/buildScheduleList already use.
        val effectiveTasks = EEVDFScheduler.withMemberships(active, memberships)
        val byParentEff     = effectiveTasks.groupBy { it.parentId }

        // Hardlink ACL — see DoorAcl's KDoc. Every place below that lists a
        // group's children (isRelevant / urgencyRank / render / renderOwnedSubtree
        // / renderLinksAt) goes through [childrenOf] / [linksOf], so a child
        // hidden through the active door is neither shown, nor ranked, nor does
        // it make its ancestors "relevant" to the filter.
        val acl = DoorAcl(memberships, aclRows)

        fun realIdOf(entry: Task): String =
            if (entry.id.startsWith(MEMBERSHIP_SYNTHETIC_PREFIX))
                membershipsById[entry.id.removePrefix(MEMBERSHIP_SYNTHETIC_PREFIX)]?.taskId ?: entry.id
            else entry.id

        // The door in effect for [entry]'s children: its own membership if it IS a
        // hardlink placement (a fresh door), otherwise whatever door it inherited.
        fun doorOf(entry: Task, inheritedDoor: String?): String? =
            if (entry.id.startsWith(MEMBERSHIP_SYNTHETIC_PREFIX))
                entry.id.removePrefix(MEMBERSHIP_SYNTHETIC_PREFIX) else inheritedDoor

        fun childrenOf(realTask: Task, doorHere: String?): List<Task> =
            acl.visibleChildren(byParentEff[realTask.id].orEmpty(), doorHere, realTask.id)

        fun linksOf(groupId: String, doorHere: String?): List<TaskLink> =
            acl.visibleLinks(byHostGroup[groupId].orEmpty(), doorHere, groupId)

        // Symlink-target classification: computed ONCE over the REAL tree
        // only (a symlink's target has exactly one real position — unlike a
        // hardlink, hosting location never changes which class it inherits).
        val symlinkTargetClass = mutableMapOf<String, ScheduleClassFilter>()
        run {
            val byParentReal = active.groupBy { it.parentId }
            fun resolve(node: Task, inheritedOwner: ScheduleClassFilter?) {
                val resolved = inheritedOwner ?: node.ownScheduleClass()
                symlinkTargetClass[node.id] = resolved
                val childOwner = when {
                    inheritedOwner != null                                 -> inheritedOwner
                    node.isGroup && resolved != ScheduleClassFilter.FAIR   -> resolved
                    else                                                    -> null
                }
                byParentReal[node.id].orEmpty().forEach { resolve(it, childOwner) }
            }
            byParentReal[null].orEmpty().forEach { resolve(it, null) }
        }

        // True when `entry` (a real task OR a hardlink placement) — or
        // anything relevant beneath it along THIS specific path — belongs on
        // `filter`'s tab. `inheritedOwner` is the class inherited from an
        // owning ancestor ALONG THIS PATH ONLY, so the same real group can
        // be relevant via one placement and not via another.
        fun isRelevant(entry: Task, inheritedOwner: ScheduleClassFilter?, inheritedDoor: String?): Boolean {
            val realTask = tasksById[realIdOf(entry)] ?: return false
            val ownClass = inheritedOwner ?: realTask.ownScheduleClass()
            if (ownClass == filter) return true
            if (inheritedOwner != null) return false   // owned by a DIFFERENT class along this path — whole subtree belongs to that tab only
            if (!realTask.isGroup) return false
            if (realTask.ownScheduleClass() != ScheduleClassFilter.FAIR) return false // this node owns a class of its own, just not this one
            val doorHere = doorOf(entry, inheritedDoor)
            if (linksOf(realTask.id, doorHere).any { symlinkTargetClass[it.targetTaskId] == filter }) return true
            return childrenOf(realTask, doorHere).any { isRelevant(it, null, doorHere) }
        }

        // Sibling ORDER on a class-filtered tab. At hoist level SIBLING this is
        // same-level sorting only — it never touches which parent shows or where
        // it ranks against ITS OWN siblings. At hoist level ROOT [ordered] puts
        // entries holding something active ahead at every level. At any group, its direct children are ordered by the most
        // urgent `filter`-matching thing reachable anywhere beneath each
        // child — recomputed live, recursively, at every depth
        // independently. Lower = more urgent = sorts first: DL uses
        // remaining budget seconds (soonest deadline first); RT uses
        // nearest window transition — time left before it closes if
        // currently active, time left until it opens if not — not raw
        // priority; Fair its own virtual deadline.
        fun urgencyRank(entry: Task, inheritedDoor: String?): Double {
            val realTask = tasksById[realIdOf(entry)] ?: return Double.MAX_VALUE
            fun ownRank(t: Task): Double? {
                if (t.ownScheduleClass() != filter) return null
                return when (filter) {
                    ScheduleClassFilter.DEADLINE -> t.dlPeriodRemainingSeconds(nowMs).toDouble()
                    ScheduleClassFilter.REALTIME ->
                        // Nearest in time, not priority: whichever RT task is
                        // closest to its next window transition sorts first —
                        // time-left-before-window-closes if it's active right
                        // now, time-left-until-it-opens if it isn't yet.
                        if (RtScheduler.isRtWindowActive(t, nowMs))
                            RtScheduler.nextDeactivationMs(t, nowMs).toDouble()
                        else
                            RtScheduler.nextActivationMs(t, nowMs).toDouble()
                    else                          -> t.virtualDeadline
                }
            }
            val candidates = mutableListOf<Double>()
            ownRank(realTask)?.let { candidates.add(it) }
            if (realTask.isGroup) {
                val doorHere = doorOf(entry, inheritedDoor)
                childrenOf(realTask, doorHere).forEach { candidates.add(urgencyRank(it, doorHere)) }
                linksOf(realTask.id, doorHere)
                    .filter { symlinkTargetClass[it.targetTaskId] == filter }
                    .mapNotNull { tasksById[it.targetTaskId] }
                    .forEach { target -> ownRank(target)?.let { candidates.add(it) } }
            }
            return candidates.minOrNull() ?: Double.MAX_VALUE
        }

        // Hoist level ROOT: at every level, entries holding something ACTIVE of this class (a DL budget
        // running / an RT window open, own or anywhere beneath — symlinks never count) sort ahead of those
        // that only hold an inactive one, then by [urgencyRank] as before. SIBLING keeps urgencyRank alone.
        // This is what carries the hoist up through every ancestor on a class tab.
        val hoistRoot = hoistLevelNow() == HoistLevel.ROOT

        fun ownActive(t: Task): Boolean = t.ownScheduleClass() == filter && when (filter) {
            ScheduleClassFilter.DEADLINE -> t.isDlBudgetActive(nowMs)
            ScheduleClassFilter.REALTIME -> RtScheduler.isRtWindowActive(t, nowMs)
            else                         -> true
        }

        fun hasActive(entry: Task, inheritedDoor: String?, depth: Int = 0): Boolean {
            val realTask = tasksById[realIdOf(entry)] ?: return false
            if (ownActive(realTask)) return true
            if (!realTask.isGroup || depth > MAX_TREE_DEPTH) return false
            val doorHere = doorOf(entry, inheritedDoor)
            return childrenOf(realTask, doorHere).any { hasActive(it, doorHere, depth + 1) }
        }

        // One level's children in display order; keys computed once per child, not per comparison.
        fun ordered(entries: List<Task>, door: String?): List<Task> =
            entries.map { Triple(it, if (hoistRoot && !hasActive(it, door)) 1 else 0, urgencyRank(it, door)) }
                .sortedWith(compareBy({ it.second }, { it.third }))
                .map { it.first }

        // Relative-lag numbers per (level, door) — rows here are built one at a time, so cache the level.
        val rlCache = HashMap<Pair<String?, String?>, Map<String, Int>>()
        fun rlRanksAt(parentId: String?, door: String?): Map<String, Int> =
            rlCache.getOrPut(parentId to door) {
                EEVDFScheduler.relativeLagRanks(acl.visibleChildren(byParentEff[parentId].orEmpty(), door, parentId))
            }

        fun itemFor(entry: Task, realTask: Task, depth: Int, contextOnly: Boolean, inheritedDoor: String?): TaskDisplayItem {
            val membership = if (entry.id.startsWith(MEMBERSHIP_SYNTHETIC_PREFIX))
                membershipsById[entry.id.removePrefix(MEMBERSHIP_SYNTHETIC_PREFIX)] else null
            val base = if (membership != null) {
                val (vrt, vdl) = membershipDisplayVrtVdl(realTask, membership)
                // Children hidden through THIS placement don't count toward its row.
                val (descGroups, descTasks) = countDescendants(
                    realTask.id, active, acl.hiddenRealIds(membership.id, active))
                membershipDisplayItem(membership, realTask, depth, "",
                    cpuShare = 0.0, descGroups = descGroups, descTasks = descTasks, nowMs = nowMs,
                ).copy(displayVruntime = vrt, displayVirtualDeadline = vdl)
            } else {
                // entryMembershipId — NOT this row's own membership (it has
                // none, membership == null here), but the door INHERITED from
                // an ancestor hardlink placement above it, if any. Without
                // this, a leaf merely nested inside a hardlinked group's
                // subtree has no way to say which door it was reached
                // through — it silently falls back to the real placement.
                // This was a real, separate bug from the current-task race
                // fixed earlier: this builder simply never threaded the door
                // down at all, on any path.
                TaskDisplayItem(
                    realTask, depth,
                    isLinkedElsewhere = isLinkedElsewhere(realTask.id, links, memberships),
                    entryMembershipId = inheritedDoor,
                )
            }
            return base.copy(
                // RL needs the REAL sibling pool at this row's level, not the class-filtered view.
                relativeLag = if (entry.isGroup) rlRanksAt(entry.parentId, inheritedDoor)[entry.id] else null,
                isDlActive = realTask.ownScheduleClass() == ScheduleClassFilter.DEADLINE,
                isRtActive = realTask.ownScheduleClass() == ScheduleClassFilter.REALTIME,
                isExpanded = if (realTask.isGroup) (vm.groupExpand.scheduleExpandState[realTask.id] ?: true) else true,
                // Context-only = kept purely as ancestor path, not itself a
                // match — used by SchedulerDelegate's "Next" to skip it.
                isFilterContextOnly = contextOnly,
            )
        }

        val result = mutableListOf<TaskDisplayItem>()

        fun renderLinksAt(hostGroupId: String, depth: Int, doorHere: String?) {
            linksOf(hostGroupId, doorHere)
                .filter { symlinkTargetClass[it.targetTaskId] == filter }
                .forEach { link ->
                    result.add(linkDisplayItem(link, tasksById[link.targetTaskId], depth, "").copy(
                        childTotalRuntime = link.totalRunTime,
                    ))
                }
        }

        // Everything below an owning match renders unconditionally, any
        // depth, regardless of individual descendant class — the established
        // "owned subtree belongs wholly to one tab" rule.
        fun renderOwnedSubtree(entry: Task, depth: Int, inheritedDoor: String?) {
            val realTask = tasksById[realIdOf(entry)] ?: return
            result.add(itemFor(entry, realTask, depth, contextOnly = false, inheritedDoor))
            if (!realTask.isGroup) return
            if (!(vm.groupExpand.scheduleExpandState[realTask.id] ?: true)) return
            // If THIS entry is itself a hardlink placement, its own membership
            // becomes the new door for everything beneath it; otherwise the
            // door already in effect (if any) just passes straight through —
            // an ordinary real group never starts or ends a door on its own.
            val doorHere = doorOf(entry, inheritedDoor)
            ordered(childrenOf(realTask, doorHere), doorHere).forEach { renderOwnedSubtree(it, depth + 1, doorHere) }
            renderLinksAt(realTask.id, depth + 1, doorHere)
        }

        // Collapse controls ONLY whether a group's children (real, hardlink,
        // or symlink) are drawn beneath it — the row itself always appears
        // if [isRelevant] said yes for this exact path, regardless of
        // collapse state.
        fun render(entry: Task, depth: Int, inheritedOwner: ScheduleClassFilter?, inheritedDoor: String?) {
            val realTask = tasksById[realIdOf(entry)] ?: return
            val ownClass = inheritedOwner ?: realTask.ownScheduleClass()
            val isMatch = ownClass == filter
            // FAIR never "owns" a subtree the way DL/RT do — it's the
            // neutral default every plain group already has, not a real
            // ownership claim. Only DL/RT trigger "show everything inside,
            // unconditionally" — a Fair-class group still recurses through
            // normal relevance filtering, same as any other plain container
            // (fixes DL/RT tasks leaking into the Fair tab via an ordinary
            // Fair-class group that merely happens to match the filter).
            val isOwner = isMatch && filter != ScheduleClassFilter.FAIR
            result.add(itemFor(entry, realTask, depth, contextOnly = !isMatch, inheritedDoor))
            if (!realTask.isGroup) return
            if (!(vm.groupExpand.scheduleExpandState[realTask.id] ?: true)) return

            val doorHere = doorOf(entry, inheritedDoor)

            if (isOwner) {
                ordered(childrenOf(realTask, doorHere), doorHere).forEach { renderOwnedSubtree(it, depth + 1, doorHere) }
                renderLinksAt(realTask.id, depth + 1, doorHere)
            } else {
                ordered(childrenOf(realTask, doorHere).filter { isRelevant(it, null, doorHere) }, doorHere)
                    .forEach { render(it, depth + 1, null, doorHere) }
                renderLinksAt(realTask.id, depth + 1, doorHere)
            }
        }

        ordered(byParentEff[null].orEmpty().filter { isRelevant(it, null, null) }, null)
            .forEach { render(it, 0, null, null) }
        return result
    }



    /**
     * Builds a symlink's display row. Always shows the TARGET's live data
     * (name, running state) — a symlink carries none of its own. Carries zero
     * weight (cpuShare = 0, never fed into EEVDFScheduler) and is marked via
     * [TaskDisplayItem.symlinkId] so the adapter renders it as a jump-to-real-
     * location pointer instead of a runnable row.
     *
     * [target] is null when the real task/group this symlink pointed at has
     * been deleted — see [TaskLink] doc comment: the pointer survives as a
     * broken link rather than being cascade-deleted. A synthetic placeholder
     * [Task] is built purely for display (never persisted, never has a real
     * id anything else looks up) and the row is marked [TaskDisplayItem.isBrokenLink].
     */
    private fun linkDisplayItem(link: TaskLink, target: Task?, depth: Int, number: String): TaskDisplayItem =
        TaskDisplayItem(
            task         = target ?: Task(
                id = "broken-link-placeholder:${link.id}", name = "Broken link",
                priority = 0, timeSliceSeconds = 0L, parentId = link.hostGroupId,
            ),
            depth        = depth,
            queueNumber  = number,
            symlinkId    = link.id,
            cpuShare     = 0.0,
            isBrokenLink = target == null,
        )

    /**
     * Builds a hardlink's display row. [task] must be pre-substituted with
     * THIS placement's own scheduling fields (see call sites below) — its
     * name/config stay genuinely shared, but totalRunTime/runCount/vruntime/
     * eligibleTime/virtualDeadline/lag must reflect [membership], not the
     * real task's primary fields, or the row silently shows the primary
     * location's numbers forever regardless of what's run from here.
     */
    private fun membershipDisplayItem(
        membership: TaskMembership, task: Task, depth: Int, number: String,
        cpuShare: Double, descGroups: Int, descTasks: Int, nowMs: Long,
    ): TaskDisplayItem =
        TaskDisplayItem(
            task               = task,
            depth              = depth,
            queueNumber        = number,
            membershipId       = membership.id,
            cpuShare           = cpuShare,
            childGroupCount    = descGroups,
            childTaskCount     = descTasks,
            effectiveQuotaExceeded = task.isQuotaExceeded(nowMs),
            effectiveQuotaWarning  = task.isQuotaWarning(nowMs),
        )

    /**
     * Computes what a MEMBERSHIP (hardlink) row's vrt/vdl should DISPLAY —
     * derived from [membership]'s own vruntime plus the (shared, correct
     * either way) timeSliceSeconds/weight — WITHOUT touching [realTask]
     * itself. Returned as a plain pair, never a modified `Task` copy: see
     * [TaskDisplayItem.displayVruntime]'s doc comment for exactly why a
     * mutated `Task` object must never be built for this purpose again.
     */
    private fun membershipDisplayVrtVdl(realTask: Task, membership: TaskMembership): Pair<Double, Double> {
        val eligibleTime    = membership.vruntime
        val virtualDeadline = eligibleTime + realTask.timeSliceSeconds.toDouble() / realTask.weight
        return eligibleTime to virtualDeadline
    }

    /**
     * True when [taskId] is targeted by at least one symlink, or is the real
     * task of at least one hardlink placement, anywhere in the app. Drives
     * the "R" square badge on an ordinary (non-link) row — see
     * [TaskDisplayItem.isLinkedElsewhere].
     */
    private fun isLinkedElsewhere(taskId: String, links: List<TaskLink>, memberships: List<TaskMembership>): Boolean =
        links.any { it.targetTaskId == taskId } || memberships.any { it.taskId == taskId }

    // ── List builders ─────────────────────────────────────────────────────────

    /**
     * Queue tab: tasks sorted by the first number in their name (static order).
     * Groups are shown when [groupsEnabled] is true; only leaf tasks otherwise.
     *
     * [kindFilter] (the Queue tab's identity filter, see identity-queue-filter.kt): when set, a row is a
     * MATCH only if the task's OWN kind is [kindFilter] — strict, nothing else qualifies — and the chain of
     * groups ABOVE every match, up to the root, is kept as context (rows flagged
     * [TaskDisplayItem.isFilterContextOnly]) so a match is never orphaned: the same way the Schedule tab's
     * class filter keeps the path to the root. Every match is always shown: the groups above it are open here
     * whatever their collapsed state in the normal Queue, so no match is hidden under a collapsed group.
     * Everything else is left out BEFORE numbering, so numbers have no gaps. Hardlink / symlink placements
     * are not listed (each task shows once, at its real place). Counts, shares and quota stay the real ones.
     */
    private fun buildQueueList(
        tasks: List<Task>, groupsEnabled: Boolean,
        links: List<TaskLink> = emptyList(), memberships: List<TaskMembership> = emptyList(),
        aclRows: List<MembershipAcl> = emptyList(),
        kindFilter: IdentityKind? = null,
    ): List<TaskDisplayItem> {
        // Sampled ONCE for this list rebuild — every row's quota pill in this
        // pass reads the same instant (kernel rule 1).
        val nowMs = vm.clock.nowEpochMillis()
        val shares = EEVDFScheduler.computeShares(tasks, groupsEnabled)
        // Identity filter: the matches, and every group on the way up from a match to the root.
        val matchIds = if (kindFilter == null) emptySet<String>()
            else tasks.filter { it.ownIdentityKind() == kindFilter }.mapTo(HashSet()) { it.id }
        val keepIds = HashSet<String>()
        if (kindFilter != null) {
            val byId = tasks.associateBy { it.id }
            for (id in matchIds) {
                var cur: Task? = byId[id]
                // add() is false once a row (and so all its ancestors) is already in: stops early, and on a cycle.
                while (cur != null && keepIds.add(cur.id)) cur = cur.parentId?.let { byId[it] }
            }
        }
        if (!groupsEnabled) {
            return tasks
                .filter { !it.isGroup && (kindFilter == null || it.id in matchIds) }   // no groups shown, so no ancestors either
                .sortedWith(SortHelper.taskNameComparator)
                .mapIndexed { index, it ->
                    val (descGroups, descTasks) = countDescendants(it.id, tasks)
                    TaskDisplayItem(it, 0,
                        childGroupCount        = descGroups,
                        childTaskCount         = descTasks,
                        cpuShare               = shares[it.id] ?: 0.0,
                        effectiveQuotaExceeded = it.isQuotaExceeded(nowMs),
                        effectiveQuotaWarning  = it.isQuotaWarning(nowMs),
                        queueNumber            = "${index + 1}",
                        isLinkedElsewhere      = isLinkedElsewhere(it.id, links, memberships))
                }
        }
        val effectiveTasks = EEVDFScheduler.withMemberships(tasks, memberships)
        val effectiveShares = EEVDFScheduler.computeShares(effectiveTasks, groupsEnabled)
        val membershipsById = memberships.associateBy { it.id }
        val tasksById = tasks.associateBy { it.id }
        // Hardlink ACL: one view per rebuild (also caches the per-door shares).
        val acl = DoorAcl(memberships, aclRows)

        val result = mutableListOf<TaskDisplayItem>()
        fun addLevel(parentId: String?, depth: Int, parentNumber: String,
                     parentQuotaExceeded: Boolean, parentQuotaWarning: Boolean,
                     inheritedDoor: String?) {
            if (depth > MAX_TREE_DEPTH) return
            // Children hidden through the door in effect here are dropped BEFORE
            // numbering and sorting, so numbers have no gaps and a hidden child
            // is invisible to its siblings.
            val visibleSiblings = acl.visibleChildren(
                effectiveTasks.filter { it.parentId == parentId }.sortedWith(SortHelper.taskNameComparator),
                inheritedDoor, parentId)
            // Identity filter: only the matches and the groups leading to them (never a hardlink placement).
            val children = if (kindFilter == null) visibleSiblings
                else visibleSiblings.filter { !it.id.startsWith(MEMBERSHIP_SYNTHETIC_PREFIX) && it.id in keepIds }
            // Doors with hidden children get their own share pool; every other
            // level uses the global shares unchanged.
            val levelShares = acl.sharesFor(inheritedDoor, parentId, effectiveTasks, effectiveShares)
            // Relative-lag numbers for the GROUPS of this level (visible siblings only), once per level.
            val rlRanks = EEVDFScheduler.relativeLagRanks(visibleSiblings)   // truthful ranks among ALL visible siblings, filtered or not
            val counter = IntArray(1)
            children.forEach { entry ->
                val isMembership = entry.id.startsWith(MEMBERSHIP_SYNTHETIC_PREFIX)
                val membership   = if (isMembership) membershipsById[entry.id.removePrefix(MEMBERSHIP_SYNTHETIC_PREFIX)] else null
                // For a membership row, recurse/rollup using the REAL task's real
                // id — its actual children live under that id, not the synthetic one.
                val realTask = if (membership != null) tasksById[membership.taskId] ?: entry else entry
                // Children hidden through THIS placement leave its row's counts and
                // runtime rollup (empty for a plain row / when nothing is hidden).
                val hiddenKids     = acl.hiddenRealIds(membership?.id ?: inheritedDoor, tasks)
                val dc             = tasks.filter { it.parentId == realTask.id && it.id !in hiddenKids }
                val quotaExceeded  = parentQuotaExceeded || realTask.isQuotaExceeded(nowMs)
                val quotaWarning   = !quotaExceeded && (parentQuotaWarning || realTask.isQuotaWarning(nowMs))
                counter[0]++
                val number = if (parentNumber.isEmpty()) "${counter[0]}" else "$parentNumber.${counter[0]}"
                val (descGroups, descTasks) = countDescendants(realTask.id, tasks, hiddenKids)
                // A membership row is itself a fresh door for everything real
                // rendered beneath it; a plain row just passes its own
                // inherited door straight through to its children unchanged.
                val childDoor = membership?.id ?: inheritedDoor

                if (membership != null) {
                    val (vrt, vdl) = membershipDisplayVrtVdl(realTask, membership)
                    result.add(membershipDisplayItem(
                        membership, realTask, depth, number,
                        cpuShare = levelShares[entry.id] ?: 0.0,
                        descGroups = descGroups, descTasks = descTasks, nowMs = nowMs,
                    ).copy(
                        childTotalRuntime      = dc.sumOf { it.totalRunTime } + realTask.totalRunTime,
                        effectiveQuotaExceeded = quotaExceeded,
                        effectiveQuotaWarning  = quotaWarning,
                        isExpanded             = if (realTask.isGroup) (vm.groupExpand.queueExpandState[realTask.id] ?: true) else true,
                        displayVruntime        = vrt,
                        displayVirtualDeadline = vdl,
                        relativeLag            = rlRanks[entry.id],
                    ))
                } else {
                    result.add(TaskDisplayItem(realTask, depth,
                        childGroupCount        = descGroups,
                        childTaskCount         = descTasks,
                        childTotalRuntime      = dc.sumOf { it.totalRunTime },
                        cpuShare               = levelShares[realTask.id] ?: 0.0,
                        effectiveQuotaExceeded = quotaExceeded,
                        effectiveQuotaWarning  = quotaWarning,
                        queueNumber            = number,
                        entryMembershipId      = inheritedDoor,
                        isLinkedElsewhere      = isLinkedElsewhere(realTask.id, links, memberships),
                        isExpanded             = if (realTask.isGroup) (kindFilter != null || (vm.groupExpand.queueExpandState[realTask.id] ?: true)) else true,
                        relativeLag            = rlRanks[entry.id],
                        // Kept only as the way up to a match, not a match itself (Next skips these rows).
                        isFilterContextOnly    = kindFilter != null && realTask.id !in matchIds))
                }
                // Filtered: always descend — a match under a collapsed group must still show.
                if (realTask.isGroup && (kindFilter != null || (vm.groupExpand.queueExpandState[realTask.id] ?: true)))
                    addLevel(realTask.id, depth + 1, number, quotaExceeded, quotaWarning, childDoor)
            }

            // Symlinks hosted at this level: display-only, zero weight, appended
            // after the real/hardlinked children so they never disturb numbering
            // parity with how many "real" siblings exist.
            if (kindFilter == null) acl.visibleLinks(links.filter { it.hostGroupId == parentId }, inheritedDoor, parentId).forEach { link ->
                val target = tasksById[link.targetTaskId]  // null = broken link, rendered not skipped
                counter[0]++
                val number = if (parentNumber.isEmpty()) "${counter[0]}" else "$parentNumber.${counter[0]}"
                result.add(linkDisplayItem(link, target, depth, number).copy(
                    childTotalRuntime = link.totalRunTime,
                ))
            }
        }
        addLevel(null, 0, "", false, false, null)
        return result
    }

    /**
     * Schedule tab: tasks sorted within each level by scheduler class then urgency.
     *
     * A group's bucket is decided ENTIRELY by its own class — never by what's
     * nested inside it (fundamental #2: a fair parent never needs to know
     * whether its child is DL/RT/fair to rank itself among its own siblings):
     *
     *   group-b (DL)                ← promoted at root by its OWN class only
     *     1.1 b1 (CFS)              ← children sort by EEVDF among themselves
     *     1.2 b2 (CFS)
     *
     *   group-c (CFS, has a DL child)   ← NOT promoted — c's own class is fair,
     *     1.1 c-dl-task (DL)             so it competes with its real siblings
     *     1.2 c1 (CFS)                   purely as a fair-class entity; the DL
     *                                     child inside only affects ITS OWN
     *                                     level's ordering, never leaks upward.
     *
     * Ordering rules at every level (root, group, nested group):
     *   1. DL-bucket: entity's OWN class is DL and its OWN budget is currently active.
     *      Sorted by EDF urgency — most urgent first.
     *   2. RT-bucket: entity's OWN class is RT and its OWN window is currently open.
     *      Sorted by descending RT priority.
     *   3. Fair-bucket: everything else not in buckets 1 or 2 (fair-class leaves,
     *      groups, and any DL/RT entity whose budget/window isn't active right now).
     *      Sorted by EEVDF virtual deadline.
     *
     * A group's class does not cascade into its children, and a child's class
     * never cascades up into its parent either. Children inside a DL group
     * still sort among themselves by their own classes via recursion. No
     * entity ever leaves its group for display.
     *
     * That is hoist level SIBLING. At hoist level ROOT (the default, Settings →
     * core → system config) a child's class DOES cascade up: a group is ranked
     * by the most urgent DL/RT state in it or beneath it ([HoistRanker]), so
     * every ancestor of an active DL/RT task is hoisted at its own level too.
     * Rows hoisted only because of something inside them carry
     * [TaskDisplayItem.isDlHoistedByDescendant] / [TaskDisplayItem.isRtHoistedByDescendant].
     */
    private fun buildScheduleList(
        tasks: List<Task>, groupsEnabled: Boolean,
        links: List<TaskLink> = emptyList(), memberships: List<TaskMembership> = emptyList(),
        aclRows: List<MembershipAcl> = emptyList(),
    ): List<TaskDisplayItem> {
        val shares = EEVDFScheduler.computeShares(tasks, groupsEnabled)
        // Captured once so all partitions and sorts use the same instant.
        val nowMs = vm.clock.nowEpochMillis()

        if (!groupsEnabled) {
            val leaves   = tasks.filter { !it.isGroup }
            val dlActive = leaves.filter { it.isDlBudgetActive(nowMs) }
                .sortedBy { it.dlPeriodRemainingSeconds(nowMs) }
            val dlIds    = dlActive.mapTo(HashSet()) { it.id }
            val rtActive = leaves.filter { it.id !in dlIds && RtScheduler.isRtWindowActive(it, nowMs) }
                .sortedByDescending { it.rtPriority }
            val rtIds    = rtActive.mapTo(HashSet()) { it.id }
            val fairActive = leaves.filter {
                it.id !in dlIds && it.id !in rtIds && it.schedulerClass == "fair_sched_class"
            }.sortedBy { it.virtualDeadline }
            val ordered  = dlActive + rtActive + fairActive
            return ordered.mapIndexed { index, it ->
                val (descGroups, descTasks) = countDescendants(it.id, tasks)
                TaskDisplayItem(it, 0,
                    childGroupCount        = descGroups,
                    childTaskCount         = descTasks,
                    cpuShare               = shares[it.id] ?: 0.0,
                    effectiveQuotaExceeded = it.isQuotaExceeded(nowMs),
                    effectiveQuotaWarning  = it.isQuotaWarning(nowMs),
                    queueNumber            = "${index + 1}",
                    isDlActive             = it.isDlBudgetActive(nowMs),
                    isRtActive             = RtScheduler.isRtWindowActive(it, nowMs))
            }
        }

        // ── Groups-enabled: descendant-aware per-level class partitioning ─────
        val result = mutableListOf<TaskDisplayItem>()

        // Links feature: hardlinks compete as real bucket participants (see
        // EEVDFScheduler.withMemberships); symlinks never do and are appended
        // separately per level below. Scope note: DL/RT descendant-hoisting
        // (dlUrgency, hasActiveDlDescendant, etc. below) still only walks real
        // `tasks` — a hardlinked/symlinked DL descendant does not yet promote
        // an ancestor group through those helpers. Acceptable v1 limitation.
        val effectiveTasks   = EEVDFScheduler.withMemberships(tasks, memberships)
        val effectiveShares  = EEVDFScheduler.computeShares(effectiveTasks, groupsEnabled)
        val membershipsById  = memberships.associateBy { it.id }
        val tasksById        = tasks.associateBy { it.id }
        // Hardlink ACL: one view per rebuild (also caches the per-door shares).
        val acl              = DoorAcl(memberships, aclRows)

        // DL urgency for sorting within the DL bucket. Only ever called on a
        // node that's already in the DL bucket (own budget currently active),
        // so this is always the node's own remaining budget — never a
        // descendant's, since a group's own class decides its own bucket,
        // full stop (fundamental #2: a fair parent never needs to know
        // whether its child is DL/RT/fair to rank itself among siblings).
        fun dlUrgency(task: Task): Long = task.dlPeriodRemainingSeconds(nowMs)

        // Hoist level ROOT: one ranker per rebuild (memoised bottom-up), null at SIBLING.
        val ranker = if (hoistLevelNow() == HoistLevel.ROOT)
            HoistRanker(effectiveTasks, memberships, acl, nowMs) else null

        // Shared with buildScheduleDrillLevel below — one level's worth of
        // children, DL → RT → EEVDF tier-sorted. Factored out so drill-down
        // mode shows exactly the same per-level ordering the flat outline does,
        // rather than a second, drift-prone copy of this partitioning.
        //
        // Bucket membership is decided ENTIRELY by each child's OWN class —
        // never by what's nested inside it. A plain (fair-class) group
        // containing a DL/RT descendant does NOT get hoisted into the DL/RT
        // bucket here; it competes against its actual siblings purely on its
        // own class, same as any leaf would. Only a group whose OWN class is
        // DL/RT (and whose own budget/window is currently active) belongs to
        // that bucket.
        fun orderChildren(children: List<Task>, door: String?): List<Task> {
            if (ranker != null) return orderByHoistRank(children, door, ranker, nowMs)
            val dlActive = children.filter { it.isDlBudgetActive(nowMs) }
                .sortedBy { dlUrgency(it) }
            val dlIds = dlActive.mapTo(HashSet()) { it.id }

            val rtActive = children.filter { it.id !in dlIds && RtScheduler.isRtWindowActive(it, nowMs) }
                .sortedByDescending { it.rtPriority }
            val rtIds = rtActive.mapTo(HashSet()) { it.id }

            val fairActive = children.filter { child ->
                child.id !in dlIds && child.id !in rtIds &&
                    (child.isGroup || child.schedulerClass == "fair_sched_class")
            }.sortedBy { it.virtualDeadline }

            return dlActive + rtActive + fairActive
        }

        fun addLevel(
            parentId: String?,
            depth: Int,
            parentNumber: String,
            parentQuotaExceeded: Boolean,
            parentQuotaWarning: Boolean,
            counter: IntArray,
            inheritedDoor: String?,
        ) {
            if (depth > MAX_TREE_DEPTH) return
            // Hidden children are dropped BEFORE bucketing/ordering/numbering: a
            // hidden DL/RT child must not claim a bucket slot or a rank among the
            // siblings that remain.
            val children = acl.visibleChildren(effectiveTasks.filter { it.parentId == parentId }, inheritedDoor, parentId)
            val levelShares = acl.sharesFor(inheritedDoor, parentId, effectiveTasks, effectiveShares)
            // Relative-lag numbers for the GROUPS of this level (visible siblings only), once per level.
            val rlRanks = EEVDFScheduler.relativeLagRanks(children)
            val ordered = orderChildren(children, inheritedDoor)

            ordered.forEach { entry ->
                val isMembership = entry.id.startsWith(MEMBERSHIP_SYNTHETIC_PREFIX)
                val membership   = if (isMembership) membershipsById[entry.id.removePrefix(MEMBERSHIP_SYNTHETIC_PREFIX)] else null
                // Membership rows recurse/rollup via the REAL task id — its
                // actual children live there, not under the synthetic id.
                val task            = if (membership != null) tasksById[membership.taskId] ?: entry else entry
                // Children hidden through THIS placement leave its row's counts and
                // runtime rollup (empty for a plain row / when nothing is hidden).
                val hiddenKids      = acl.hiddenRealIds(membership?.id ?: inheritedDoor, tasks)
                val dc              = tasks.filter { it.parentId == task.id && it.id !in hiddenKids }
                val quotaExceeded   = parentQuotaExceeded || task.isQuotaExceeded(nowMs)
                val quotaWarning    = !quotaExceeded && (parentQuotaWarning || task.isQuotaWarning(nowMs))
                val isTaskDlActive  = task.isDlBudgetActive(nowMs)
                val isTaskRtActive  = RtScheduler.isRtWindowActive(task, nowMs)
                counter[0]++
                val number = if (parentNumber.isEmpty()) "${counter[0]}" else "$parentNumber.${counter[0]}"
                val (descGroups, descTasks) = countDescendants(task.id, tasks, hiddenKids)
                // A membership row is itself a fresh door for everything real
                // rendered beneath it; a plain row passes its inherited door
                // straight through to its children unchanged.
                val childDoor = membership?.id ?: inheritedDoor
                val baseItem = if (membership != null) {
                    val (vrt, vdl) = membershipDisplayVrtVdl(task, membership)
                    membershipDisplayItem(
                        membership, task, depth, number,
                        cpuShare = levelShares[entry.id] ?: 0.0,
                        descGroups = descGroups, descTasks = descTasks, nowMs = nowMs,
                    ).copy(
                        childTotalRuntime = dc.sumOf { it.totalRunTime } + task.totalRunTime,
                        displayVruntime = vrt,
                        displayVirtualDeadline = vdl,
                    )
                } else {
                    TaskDisplayItem(task, depth,
                        childGroupCount   = descGroups,
                        childTaskCount    = descTasks,
                        childTotalRuntime = dc.sumOf { it.totalRunTime },
                        cpuShare          = levelShares[task.id] ?: 0.0,
                        entryMembershipId = inheritedDoor,
                        isLinkedElsewhere = isLinkedElsewhere(task.id, links, memberships))
                }
                result.add(baseItem.copy(
                    effectiveQuotaExceeded = quotaExceeded,
                    effectiveQuotaWarning  = quotaWarning,
                    queueNumber            = number,
                    isDlActive             = isTaskDlActive,
                    // Own class only — never a descendant's (fundamental #2).
                    isDlGroupHoisted       = task.isGroup && isTaskDlActive,
                    isRtActive             = isTaskRtActive,
                    isRtGroupHoisted       = task.isGroup && isTaskRtActive,
                    // Hoist level ROOT only: hoisted because of something INSIDE, not its own class.
                    isDlHoistedByDescendant = ranker != null && task.isGroup && !isTaskDlActive &&
                        ranker.rank(entry, inheritedDoor).tier == HoistRanker.TIER_DL,
                    isRtHoistedByDescendant = ranker != null && task.isGroup && !isTaskRtActive &&
                        ranker.rank(entry, inheritedDoor).tier == HoistRanker.TIER_RT,
                    isExpanded             = if (task.isGroup) (vm.groupExpand.scheduleExpandState[task.id] ?: true) else true,
                    relativeLag            = rlRanks[entry.id]))
                // Recurse into children with the same per-level rules applied
                // independently — the parent group's class does not cascade down.
                if (task.isGroup && (vm.groupExpand.scheduleExpandState[task.id] ?: true))
                    addLevel(task.id, depth + 1, number, quotaExceeded, quotaWarning, IntArray(1), childDoor)
            }

            // Symlinks hosted at this level: display-only, zero weight, never
            // part of the DL/RT/fair bucket ordering above.
            acl.visibleLinks(links.filter { it.hostGroupId == parentId }, inheritedDoor, parentId).forEach { link ->
                val target = tasksById[link.targetTaskId]  // null = broken link, rendered not skipped
                counter[0]++
                val number = if (parentNumber.isEmpty()) "${counter[0]}" else "$parentNumber.${counter[0]}"
                result.add(linkDisplayItem(link, target, depth, number).copy(
                    childTotalRuntime = link.totalRunTime,
                ))
            }
        }
        addLevel(null, 0, "", false, false, IntArray(1), null)
        return result
    }

    // ── Drill-down: single-level builders ─────────────────────────────────────
    //
    // Both produce exactly one screen's worth of rows (depth 0, no recursion,
    // no indentation) for whichever group [frameId] names — null meaning Home.
    // They deliberately mirror buildQueueList/buildScheduleList's per-level
    // logic (same row construction, same sort/bucket rules) but never recurse,
    // since drill-down shows one level at a time by design. They read directly
    // from vm.activeTasks — NOT from flatActiveTasks/flatScheduleOrder's own
    // value — so a drill rebuild is always computed fresh rather than trying to
    // slice a level back out of an already-flattened multi-depth list.

    private fun buildQueueDrillLevel(
        frameId: String?, tasks: List<Task>, links: List<TaskLink>, memberships: List<TaskMembership>,
        highlightTaskId: String? = null, inheritedDoor: String? = null,
        aclRows: List<MembershipAcl> = emptyList(),
    ): List<TaskDisplayItem> {
        // Sampled ONCE for this level rebuild (kernel rule 1).
        val nowMs = vm.clock.nowEpochMillis()
        val effectiveTasks  = EEVDFScheduler.withMemberships(tasks, memberships)
        val effectiveShares = EEVDFScheduler.computeShares(effectiveTasks, groupsEnabled = true)
        val membershipsById = memberships.associateBy { it.id }
        val tasksById       = tasks.associateBy { it.id }
        val acl             = DoorAcl(memberships, aclRows)
        val levelShares     = acl.sharesFor(inheritedDoor, frameId, effectiveTasks, effectiveShares)
        val result = mutableListOf<TaskDisplayItem>()
        var counter = 0

        val children = acl.visibleChildren(
            effectiveTasks.filter { it.parentId == frameId }.sortedWith(SortHelper.taskNameComparator),
            inheritedDoor, frameId,
        )
        val rlRanks = EEVDFScheduler.relativeLagRanks(children)   // relative-lag numbers for this level's groups
        children.forEach { entry ->
                val isMembership = entry.id.startsWith(MEMBERSHIP_SYNTHETIC_PREFIX)
                val membership   = if (isMembership) membershipsById[entry.id.removePrefix(MEMBERSHIP_SYNTHETIC_PREFIX)] else null
                val task         = if (membership != null) tasksById[membership.taskId] ?: entry else entry
                val hiddenKids   = acl.hiddenRealIds(membership?.id ?: inheritedDoor, tasks)
                val dc           = tasks.filter { it.parentId == task.id && it.id !in hiddenKids }
                val (descGroups, descTasks) = countDescendants(task.id, tasks, hiddenKids)
                counter++
                val number = "$counter"
                result.add(
                    if (membership != null) {
                        val (vrt, vdl) = membershipDisplayVrtVdl(task, membership)
                        membershipDisplayItem(membership, task, 0, number,
                            cpuShare = levelShares[entry.id] ?: 0.0,
                            descGroups = descGroups, descTasks = descTasks, nowMs = nowMs,
                        ).copy(
                            childTotalRuntime = dc.sumOf { it.totalRunTime } + task.totalRunTime,
                            isJumpHighlighted = task.id == highlightTaskId,
                            displayVruntime = vrt,
                            displayVirtualDeadline = vdl,
                            relativeLag = rlRanks[entry.id],
                        )
                    } else {
                        TaskDisplayItem(task, 0,
                            childGroupCount   = descGroups,
                            childTaskCount    = descTasks,
                            childTotalRuntime = dc.sumOf { it.totalRunTime },
                            cpuShare          = levelShares[task.id] ?: 0.0,
                            queueNumber       = number,
                            entryMembershipId = inheritedDoor,
                            isJumpHighlighted = task.id == highlightTaskId,
                            relativeLag       = rlRanks[entry.id],
                            isLinkedElsewhere = isLinkedElsewhere(task.id, links, memberships))
                    }
                )
            }

        acl.visibleLinks(links.filter { it.hostGroupId == frameId }, inheritedDoor, frameId).forEach { link ->
            val target = tasksById[link.targetTaskId]  // null = broken link, rendered not skipped
            counter++
            result.add(linkDisplayItem(link, target, 0, "$counter")
                .copy(childTotalRuntime = link.totalRunTime))
        }
        return result
    }

    private fun buildScheduleDrillLevel(
        frameId: String?, tasks: List<Task>, links: List<TaskLink>, memberships: List<TaskMembership>,
        highlightTaskId: String? = null, inheritedDoor: String? = null,
        aclRows: List<MembershipAcl> = emptyList(),
    ): List<TaskDisplayItem> {
        val effectiveTasks  = EEVDFScheduler.withMemberships(tasks, memberships)
        val effectiveShares = EEVDFScheduler.computeShares(effectiveTasks, groupsEnabled = true)
        val membershipsById = memberships.associateBy { it.id }
        val tasksById       = tasks.associateBy { it.id }
        val acl             = DoorAcl(memberships, aclRows)
        val levelShares     = acl.sharesFor(inheritedDoor, frameId, effectiveTasks, effectiveShares)
        // Sampled ONCE for this level rebuild (kernel rule 1).
        val nowMs           = vm.clock.nowEpochMillis()
        val result = mutableListOf<TaskDisplayItem>()
        var counter = 0

        fun dlUrgency(task: Task): Long = task.dlPeriodRemainingSeconds(nowMs)

        // Hidden children are dropped BEFORE bucketing, like buildScheduleList.
        val children = acl.visibleChildren(effectiveTasks.filter { it.parentId == frameId }, inheritedDoor, frameId)
        val rlRanks = EEVDFScheduler.relativeLagRanks(children)   // relative-lag numbers for this level's groups
        // Hoist level ROOT: same ranker and ordering as buildScheduleList's flat outline.
        val ranker = if (hoistLevelNow() == HoistLevel.ROOT)
            HoistRanker(effectiveTasks, memberships, acl, nowMs) else null
        // Bucket membership decided ENTIRELY by each child's OWN class — see
        // buildScheduleList's identical rule and its doc comment.
        val dlActive = children.filter { it.isDlBudgetActive(nowMs) }
            .sortedBy { dlUrgency(it) }
        val dlIds = dlActive.mapTo(HashSet()) { it.id }
        val rtActive = children.filter { it.id !in dlIds && RtScheduler.isRtWindowActive(it, nowMs) }
            .sortedByDescending { it.rtPriority }
        val rtIds = rtActive.mapTo(HashSet()) { it.id }
        val fairActive = children.filter { child ->
            child.id !in dlIds && child.id !in rtIds &&
                (child.isGroup || child.schedulerClass == "fair_sched_class")
        }.sortedBy { it.virtualDeadline }

        val orderedChildren = if (ranker != null) orderByHoistRank(children, inheritedDoor, ranker, nowMs)
                              else dlActive + rtActive + fairActive
        orderedChildren.forEach { entry ->
            val isMembership = entry.id.startsWith(MEMBERSHIP_SYNTHETIC_PREFIX)
            val membership   = if (isMembership) membershipsById[entry.id.removePrefix(MEMBERSHIP_SYNTHETIC_PREFIX)] else null
            val task         = if (membership != null) tasksById[membership.taskId] ?: entry else entry
            val hiddenKids   = acl.hiddenRealIds(membership?.id ?: inheritedDoor, tasks)
            val dc           = tasks.filter { it.parentId == task.id && it.id !in hiddenKids }
            val (descGroups, descTasks) = countDescendants(task.id, tasks, hiddenKids)
            counter++
            val number = "$counter"
            val baseItem = if (membership != null) {
                val (vrt, vdl) = membershipDisplayVrtVdl(task, membership)
                membershipDisplayItem(membership, task, 0, number,
                    cpuShare = levelShares[entry.id] ?: 0.0,
                    descGroups = descGroups, descTasks = descTasks, nowMs = nowMs,
                ).copy(
                    childTotalRuntime = dc.sumOf { it.totalRunTime } + task.totalRunTime,
                    displayVruntime = vrt,
                    displayVirtualDeadline = vdl,
                )
            } else {
                TaskDisplayItem(task, 0,
                    childGroupCount   = descGroups,
                    childTaskCount    = descTasks,
                    childTotalRuntime = dc.sumOf { it.totalRunTime },
                    cpuShare          = levelShares[task.id] ?: 0.0,
                    entryMembershipId = inheritedDoor,
                    isLinkedElsewhere = isLinkedElsewhere(task.id, links, memberships))
            }
            result.add(baseItem.copy(
                queueNumber      = number,
                isDlActive       = task.isDlBudgetActive(nowMs),
                isDlGroupHoisted = task.isGroup && task.isDlBudgetActive(nowMs),
                isRtActive       = RtScheduler.isRtWindowActive(task, nowMs),
                isRtGroupHoisted = task.isGroup && RtScheduler.isRtWindowActive(task, nowMs),
                isDlHoistedByDescendant = ranker != null && task.isGroup && !task.isDlBudgetActive(nowMs) &&
                    ranker.rank(entry, inheritedDoor).tier == HoistRanker.TIER_DL,
                isRtHoistedByDescendant = ranker != null && task.isGroup && !RtScheduler.isRtWindowActive(task, nowMs) &&
                    ranker.rank(entry, inheritedDoor).tier == HoistRanker.TIER_RT,
                isJumpHighlighted = task.id == highlightTaskId,
                relativeLag      = rlRanks[entry.id]))
        }

        acl.visibleLinks(links.filter { it.hostGroupId == frameId }, inheritedDoor, frameId).forEach { link ->
            val target = tasksById[link.targetTaskId]  // null = broken link, rendered not skipped
            counter++
            result.add(linkDisplayItem(link, target, 0, "$counter")
                .copy(childTotalRuntime = link.totalRunTime))
        }
        return result
    }

    /**
     * Stamps the `W: n` count (children waiting for a semaphore slot) onto every
     * group row. The rows are built from the VISIBLE task list, which by design
     * no longer contains the waiting tasks, so the count is read from the full
     * pool. A no-op (same list back) when no group has a semaphore or nobody waits.
     * Symlink rows are pointers to a group elsewhere and show nothing.
     */
    private fun withWaitingCounts(items: List<TaskDisplayItem>): List<TaskDisplayItem> {
        val counts = SemaphoreRules.waitingCounts(vm.activeTasksIncludingSleeping.value ?: return items)
        if (counts.isEmpty()) return items
        return items.map { item ->
            val n = if (item.symlinkId != null) 0 else counts[item.task.id] ?: 0
            if (n == 0) item else item.copy(waitingCount = n)
        }
    }

    /**
     * Recursively counts all descendant groups and leaf tasks under [groupId]
     * at any depth within [allTasks] (active-only; completed/deleted are absent).
     * Returns Pair(descendantGroupCount, descendantTaskCount).
     */
    private fun countDescendants(
        taskId: String, allTasks: List<Task>, excludedChildIds: Set<String> = emptySet(),
    ): Pair<Int, Int> {
        // [excludedChildIds]: tasks hidden through the active hardlink door, at any
        // depth. An excluded task is skipped, so its whole subtree goes with it.
        val children = allTasks.filter { it.parentId == taskId && it.id !in excludedChildIds }
        var groups = 0
        var leaves = 0
        for (child in children) {
            if (child.isGroup) {
                groups++
                // Recurse into real groups — their subtrees belong to this count.
                val (g, l) = countDescendants(child.id, allTasks, excludedChildIds)
                groups += g
                leaves += l
            } else {
                leaves++
                // Stop here. A formerly-group task (isGroup=false with children)
                // counts as one leaf from the parent's perspective. Its own G/T
                // is shown on its own card via countDescendants called at its level.
            }
        }
        return Pair(groups, leaves)
    }
}
