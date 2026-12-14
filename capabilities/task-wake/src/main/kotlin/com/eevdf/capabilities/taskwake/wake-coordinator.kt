package com.eevdf.capabilities.taskwake

import com.eevdf.kernel.eventbus.ForegroundClaimResult
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.util.Log
import com.eevdf.capabilities.settingsstorage.contract.ForegroundUserPrefs
import com.eevdf.capabilities.settingsstorage.contract.NotificationPrefs
import com.eevdf.capabilities.settingsstorage.contract.WakePrefs
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.taskstorage.TaskRepository
import com.eevdf.capabilities.taskstorage.TaskTimerState
import com.eevdf.capabilities.taskstorage.timerState
import com.eevdf.capabilities.taskstorage.TaskWake
import com.eevdf.capabilities.taskstorage.TaskWakeDao
import com.eevdf.capabilities.taskstorage.WakeReturn
import com.eevdf.capabilities.taskstorage.scheduling.RtScheduler
import com.eevdf.kernel.eventbus.CardAction
import com.eevdf.kernel.eventbus.CardButton
import com.eevdf.kernel.eventbus.CardKind
import com.eevdf.kernel.eventbus.CardPriority
import com.eevdf.kernel.eventbus.CardSpec
import com.eevdf.kernel.eventbus.CardTint
import com.eevdf.kernel.eventbus.ClassClose
import com.eevdf.kernel.eventbus.ClassCloseCause
import com.eevdf.kernel.eventbus.ClassWake
import com.eevdf.kernel.eventbus.ClassWakeCause
import com.eevdf.kernel.eventbus.CurrentTaskState
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.eventbus.ForegroundServiceRequest
import com.eevdf.kernel.eventbus.ForegroundServiceType
import com.eevdf.kernel.eventbus.NotificationContent
import com.eevdf.kernel.eventbus.RestoreRequest
import com.eevdf.kernel.eventbus.TaskSelectRequest
import com.eevdf.kernel.eventbus.Topics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The brain of the scheduled wake — and this capability's ONLY bus wiring.
 *
 * It talks to the rest of the app exclusively through topics (see the KDoc of each in
 * `Topics`): it LISTENS to which task is current and whether the app is on screen, to the
 * wake icon being tapped or held, to the preempt card's buttons, and to the edit screen's
 * profile choice; it ANSWERS the profile query; and it ASKS for things by publishing —
 * "show this card", "select this task", "ring this profile", "these tasks have an armed wake".
 * Nothing in task-list-screen, the edit screen, sound or vibration calls it, and it calls
 * none of them.
 *
 * What a wake does, end to end:
 *
 *   arm      — a row in `task_wake` (+ an AlarmManager entry, [WakeScheduler]).
 *   due      — the alarm fires (or the app is opened / the running task changes): the wake
 *              compares its task with the CURRENT task's class and priority.
 *                 nothing current, or the wake may preempt it → the preempt card is shown, in the
 *                       timer card's place (published as `card.show`, like an expired alarm)
 *                 the current task has a higher class or priority → keep waiting, look again
 *                                                                when the current task changes
 *                 the wake task is already current          → cleared, nothing to ask
 *   answer   — the card's buttons arrive as `card.action`. Preempt: the current task is
 *              remembered (return stack) and the wake task is SELECTED — never started; the
 *              person starts it. Select (nothing was current): just selects. Dismiss: cleared.
 *   return   — when the wake task ends (it stops being current and nothing replaced it) the
 *              remembered task is selected again, paused, through the same placement — what
 *              INT-A's "back" does. If the person picks another task meanwhile, the pending
 *              return is dropped: they took control.
 *
 * A wake is one-shot and device-local (see [TaskWake], `SyncSchema`).
 *
 * All state changes run under one [lock]: bus handlers, receivers and the host activity can
 * call in concurrently.
 */
class WakeCoordinator(
    private val appContext: Context,
    private val bus: EventBus,
    private val repository: TaskRepository,
    private val dao: TaskWakeDao,
    net: CoreRouter,
) {
    /** This file's way to the ring-decision answers: out through `task-wake`'s `ring-decision` switch (7.37.0). */
    private val port = net.port(Node("task-wake", "ring-decision", "WakeCoordinator"))

    /** Its claim on `foreground-service` while an alert is up with the app closed: out through its `claim` switch (7.38.0). */
    private val claimPort = net.port(Node("task-wake", "claim", "WakeCoordinator"))

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Mutex()

    @Volatile private var current: CurrentTaskState = CurrentTaskState()
    @Volatile private var foreground: Boolean = false

    /** The task we asked task-list-screen to select; its CURRENT_TASK_CHANGED is ours, not the person's. */
    private var expectSelect: String? = null

    /** The wake whose card is currently published, and the one whose profile is currently ringing. */
    private var shownCard: String? = null
    private var alerting: String? = null

    /** returnTaskId → the placement it was current through, like INT-A keeps in memory (a reboot falls back to the real one). */
    private val returnPlacement = HashMap<String, Pair<String?, String?>>()

    // ── Class wakes: a deadline / realtime task that became runnable by itself ──
    private val classStore = ClassWakeStore(appContext)
    private val classPending = LinkedHashMap<String, PendingClassWake>()      // episode → wake; restored in init
    private var shownClass: String? = null                                    // the episode whose preempt card is up
    private var shownSpec: CardSpec? = null                                   // the card that is up (the alert screen shows it too)
    private var bgAlert = false                                               // an alert begun while the app was closed still holds the process
    @Volatile private var currentKnown = false                                // false until something told us what is current
    private var replanJob: Job? = null

    // ── Class ENDS: a deadline budget spent / a realtime window closed while something of it runs ──
    private val endPending = LinkedHashMap<String, PendingClassEnd>()          // episode → end; restored in init
    private var shownEnd: String? = null                                       // the episode whose Dismiss / Pause card is up

    /** What is running and since when, as last told by the timer's owner (`timer.state-requested`). */
    private data class RunState(val taskId: String? = null, val running: Boolean = false, val startMs: Long = 0L)
    @Volatile private var runState = RunState()
    @Volatile private var runKnown = false                                     // false until the owner has answered once

    /** Hears Settings ▸ core ▸ rules change (SharedPreferences keeps listeners weakly, so it is held here). */
    private val wakeSettingsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> onWakeSettingsChanged() }

    init {
        foreground = bus.getLast(Topics.APP_FOREGROUND_CHANGED) ?: false

        bus.subscribe(Topics.CURRENT_TASK_CHANGED, CAPABILITY_ID) { onCurrentChanged(it) }
        bus.subscribe(Topics.APP_FOREGROUND_CHANGED, CAPABILITY_ID) { isForeground ->
            foreground = isForeground
            if (isForeground) { rearmAll(); announceEnds(); evaluate(); replan() }
        }
        bus.subscribe(Topics.WAKE_EDIT_REQUESTED, CAPABILITY_ID)  { startHost(WakeHostActivity.MODE_PROMPT, it) }
        bus.subscribe(Topics.WAKE_STATE_REQUESTED, CAPABILITY_ID) { startHost(WakeHostActivity.MODE_STATE, it) }
        bus.subscribe(Topics.WAKE_PROFILE_SET, CAPABILITY_ID) { setProfile(it.taskId, it.profile) }
        bus.subscribe(Topics.CARD_ACTION, CAPABILITY_ID) { action -> onCardAction(action) }
        classStore.pending().forEach { classPending[it.episode] = it }
        classStore.pendingEnds().forEach { endPending[it.episode] = it }
        // The timer started, paused or moved to another task: what is running (and so which end could come) has changed.
        bus.subscribe(Topics.TIMER_RUNNING_CHANGED, CAPABILITY_ID) { onRunStateMaybeChanged() }
        WakePrefs.registerChangeListener(appContext, wakeSettingsListener)
        bus.subscribe(Topics.CLASS_TASK_WOKE, CAPABILITY_ID) { onClassWoke(it) }
        // Off the bus's thread: it asks the timer's owner what runs (up to CURRENT_WAIT_MS), and a handler must end inside the bus's 5 s.
        bus.subscribe(Topics.CLASS_TASK_CLOSED, CAPABILITY_ID) { ev -> scope.launch { onClassClosed(ev) } }
        bus.subscribe(Topics.TASK_SAVED, CAPABILITY_ID) { requestReplan() }
        bus.respondTo(Topics.WAKE_PROFILE_QUERY, CAPABILITY_ID) { taskId ->
            dao.get(taskId)?.profile ?: TaskWake.PROFILE_ALARM
        }

        // What the system forgot (a reboot, an update, a force-stop) is put back by the restore subscription below, which
        // `boot-receiver` triggers only while "Restore alarms after reboot" is on. A cold start itself no longer re-arms:
        // with that switch off, wakes are re-armed when the app is opened (the foreground subscription above).
        bus.subscribe(Topics.SYSTEM_RESTORE_REQUESTED, CAPABILITY_ID) { req -> onRestore(req) }

        scope.launch { publishArmed() }          // the wake icons need to know what is armed, whatever the switch says
    }

    // ── Entered by the OS ─────────────────────────────────────────────────────

    /** A wake's AlarmManager entry fired (the receiver is waiting for this to return). */
    suspend fun onWakeDue() = evaluate()

    /**
     * `boot-receiver` says the system may have forgotten our alarms (a boot after the first unlock, an update, or a process
     * start while "Restore alarms after reboot" is on). Idempotent: boot and process start often both arrive.
     *
     *  • Still-future wakes are put back into AlarmManager.
     *  • A wake more than 2 minutes late ([RestoreRequest.isMissed]) gets a silent "Missed wake" notice — never sound, vibration
     *    or a lock-screen page — unless the app is on screen (the card is the announcement then). It stays armed, so the
     *    preempt card shows, and rings once, when the app is opened.
     *  • A wake due but less late than that is not missed: [evaluate] rings it as a normal wake.
     *  • The class-wake alarm is planned again, and one that came due meanwhile is caught up.
     *
     * Kept well inside the bus's 5 s limit: the evaluation (which may wait for the current task) has its own 3 s budget.
     */
    private suspend fun onRestore(req: RestoreRequest) {
        var rearmed = 0
        var missed = 0
        for (w in dao.getAll()) {
            if (w.phase != TaskWake.PHASE_ARMED) continue       // a CARD wake re-shows its card on the next open
            if (w.targetEpochMs > req.nowEpochMs) {
                WakeScheduler.schedule(appContext, w.taskId, w.targetEpochMs)
                rearmed++
            } else if (req.isMissed(w.targetEpochMs)) {
                missed++
                if (!foreground) {
                    val name = repository.getTaskById(w.taskId)?.name ?: continue
                    post(WakeNotificationContent.missed(w.taskId, name, w.targetEpochMs))
                }
            }
        }
        withTimeoutOrNull(EVALUATE_BUDGET_MS) { evaluate() }   // rings a wake that is due but not missed
        catchUpOrReplan()                                      // AlarmManager forgot the class-wake alarm too — and what came due meanwhile
        bus.publish(
            Topics.SYSTEM_RESTORE_REPORTED,
            "task-wake (${req.reason}): $rearmed wake(s) re-armed, $missed missed",
            CAPABILITY_ID,
        )
    }

    // ── Entered by the host activity ──────────────────────────────────────────

    /** What the prompt needs: the task's name and its current wake row (null when none). */
    data class PromptData(val taskName: String, val wake: TaskWake?)

    suspend fun promptData(taskId: String): PromptData? {
        val task = repository.getTaskById(taskId) ?: return null
        return PromptData(task.name, dao.get(taskId))
    }

    suspend fun arm(taskId: String, mode: String, targetEpochMs: Long) = lock.withLock {
        dao.insertIfAbsent(TaskWake(taskId))
        val row = dao.get(taskId) ?: TaskWake(taskId)
        dao.upsert(row.copy(mode = mode, targetEpochMs = targetEpochMs, phase = TaskWake.PHASE_ARMED))
        WakeScheduler.schedule(appContext, taskId, targetEpochMs)
        publishArmed()
    }

    suspend fun disarm(taskId: String) = lock.withLock {
        clearLocked(taskId)
    }

    /** The lines of the state popup, and whether there is a wake to cancel. */
    data class StateData(val taskName: String, val lines: List<String>, val canCancel: Boolean)

    suspend fun stateData(taskId: String): StateData? {
        val task = repository.getTaskById(taskId) ?: return null
        val w = dao.get(taskId)
        val profile = profileLabel(w?.profile ?: TaskWake.PROFILE_ALARM)
        if (w == null || !w.isArmed) return StateData(task.name, listOf("No wake set", "Profile: $profile"), false)
        val now = System.currentTimeMillis()
        val lines = mutableListOf(
            "Mode: ${if (w.mode == TaskWake.MODE_TIMER) "Timer" else "Alarm"}",
            "Due: ${WakeRules.formatTarget(w.targetEpochMs)}",
        )
        lines += when {
            w.phase == TaskWake.PHASE_CARD -> "Waiting for your answer on the preempt card"
            w.targetEpochMs > now -> "Armed — in ${WakeRules.formatRemaining(w.targetEpochMs - now)}"
            else -> {
                val cur = current.taskId?.let { repository.getTaskById(it) }
                if (cur != null && cur.id != task.id) "Due — waiting: \"${cur.name}\" (${classLabel(cur.schedulerClass, cur.rtPriority)}) is current and is not outranked"
                else "Due now"
            }
        }
        lines += "Profile: $profile"
        return StateData(task.name, lines, true)
    }

    /** Preempt / Select: remember the current task, select the wake task — never start it. */
    suspend fun accept(taskId: String) = lock.withLock {
        stopAlertLocked()
        val task = repository.getTaskById(taskId)
        if (task == null || task.isCompleted) { clearLocked(taskId); return@withLock }
        selectPreemptingLocked(task)
        clearLocked(taskId)                       // one shot: disarmed (the row and its profile stay) and the card goes away
    }

    /** Remembers the current task (return stack) and asks task-list-screen to SELECT [task] — never to start it. Call under [lock]. */
    private suspend fun selectPreemptingLocked(task: Task) {
        val taskId = task.id
        val cur = current
        if (cur.taskId != null && cur.taskId != taskId) {
            dao.pushReturn(WakeReturn(wakeTaskId = taskId, returnTaskId = cur.taskId!!, createdAt = System.currentTimeMillis()))
            returnPlacement[cur.taskId!!] = cur.symlinkId to cur.membershipId
        }
        expectSelect = taskId
        // locate: the woken task may be a GROUP (a leaf is chosen inside it) or a leaf in a closed group; task-list-screen
        // makes it visible on the tab in use and selects. "{task}" becomes the name of the task that was selected.
        bus.publish(
            Topics.TASK_SELECT_REQUESTED,
            TaskSelectRequest(taskId, locate = true,
                message = if (cur.taskId != null && cur.taskId != taskId) "Preempted \"${cur.taskName}\" — start \"{task}\" when ready" else null),
            CAPABILITY_ID,
        )
    }

    suspend fun dismiss(taskId: String) = lock.withLock {
        stopAlertLocked()
        clearLocked(taskId)
        evaluateLocked()                          // a class wake that waited behind this card may come up now
    }

    /** A button of the card was pressed. Only the wake card's own presses matter here. */
    private suspend fun onCardAction(action: CardAction) {
        if (action.cardId != WAKE_CARD_ID) return
        answerShown(accepted = action.buttonId == BUTTON_PRIMARY)
    }

    /**
     * Answers whichever wake card is up — a class wake's or a scheduled wake's — with Preempt / Select
     * ([accepted] true) or Dismiss. Used by the card's buttons, the alert screen and the notification's button.
     */
    suspend fun answerShown(accepted: Boolean) {
        val end = shownEnd
        if (end != null) {
            if (accepted) { refreshRunState(); pauseEnd(end) } else dismissEnd(end)      // Pause / Dismiss on an end card
            return
        }
        val episode = shownClass
        if (episode != null) {
            if (accepted) acceptClass(episode) else dismissClass(episode)
            return
        }
        val taskId = shownCard ?: return
        if (accepted) accept(taskId) else dismiss(taskId)
    }

    /** [answerShown] for a caller that may be gone before it finishes (an activity that closes at once). */
    fun answerShownAsync(accepted: Boolean) { scope.launch { answerShown(accepted) } }

    /** What the alert screen draws: the card that is up. */
    data class AlertData(val title: String, val subtitle: String, val pauseLabel: String? = null)

    fun alertData(): AlertData? = shownSpec?.let { AlertData(it.title, it.subtitle, if (shownEnd != null) "Yield" else null) }

    // ── Entered by the bus ────────────────────────────────────────────────────

    private suspend fun setProfile(taskId: String, profile: String) = lock.withLock {
        dao.insertIfAbsent(TaskWake(taskId, profile = profile))
        dao.setProfile(taskId, profile)
    }

    private suspend fun onCurrentChanged(next: CurrentTaskState) = lock.withLock {
        val prev = current
        current = next
        currentKnown = true
        val expected = expectSelect
        val ours = expected != null && isWithin(next.taskId, expected)    // the leaf chosen inside a woken group is ours too
        expectSelect = null                       // either consumed, or a request that never took effect
        if (!ours && prev.taskId != null && prev.taskId != next.taskId) {
            val wake = wakeReturnFor(prev.taskId!!)
            // A woken GROUP stands for everything inside it: moving to another leaf of the same group (the tab-switch
            // swap) is not the end of the wake — only leaving the group is.
            if (wake != null && !isWithin(next.taskId, wake.first)) {
                // The wake task stopped being current. Nothing took its place → it ended: go back.
                // Something else was picked → the person took control: forget the return.
                if (next.taskId == null) performReturnLocked(wake.first, wake.second) else dao.clearReturns(wake.first)
            }
        }
        evaluateLocked()                          // a wake that was waiting on the old current task may fire now
        onRunStateMaybeChanged()                  // another task is current: which end could come has changed
    }

    // ── Internals ─────────────────────────────────────────────────────────────

    /** Is [taskId] the task [rootId] itself or anything below it? A woken group stands for everything inside it. */
    private suspend fun isWithin(taskId: String?, rootId: String): Boolean {
        var id = taskId
        val seen = HashSet<String>()
        while (id != null && seen.add(id)) {
            if (id == rootId) return true
            id = repository.getTaskById(id)?.parentId
        }
        return false
    }

    /**
     * The wake whose return covers [taskId] — [taskId] itself, else the nearest group above it that was woken —
     * and its return entry; null when none does.
     */
    private suspend fun wakeReturnFor(taskId: String): Pair<String, WakeReturn>? {
        var id: String? = taskId
        val seen = HashSet<String>()
        while (id != null && seen.add(id)) {
            dao.topReturn(id)?.let { return id to it }
            id = repository.getTaskById(id)?.parentId
        }
        return null
    }

    /** [task] is [rootId] itself or sits below it, read from the visible tasks in [byId]. */
    private fun isInside(task: Task, rootId: String, byId: Map<String, Task>): Boolean {
        val seen = HashSet<String>()
        var x: Task? = task
        while (x != null && seen.add(x.id)) {
            if (x.id == rootId) return true
            x = x.parentId?.let { byId[it] }
        }
        return false
    }

    private suspend fun evaluate() {
        refreshCurrentIfUnknown()
        if (!runKnown && endPending.isNotEmpty()) refreshRunState()
        lock.withLock { evaluateLocked() }
    }

    /**
     * One card at a time. A scheduled wake goes first, unless a class wake's or an end's card holds the place. Then a class
     * END (budget spent / window closed while it runs) — it is about the task running right now, so it takes the place from a
     * class wake's card, which comes back once the end is answered — and last the class wakes.
     */
    private suspend fun evaluateLocked() {
        if (shownClass == null && shownEnd == null && evaluateScheduledLocked()) return
        if (evaluateEndLocked()) return
        evaluateClassLocked()
    }

    /** The scheduled (alarm / timer) wakes. True when one of them has the card up or just put it up. */
    private suspend fun evaluateScheduledLocked(): Boolean {
        val all = dao.getAll()
        // A card waiting for an answer (app restarted, or it was left unanswered) comes back first.
        all.firstOrNull { it.phase == TaskWake.PHASE_CARD }?.let { w ->
            val t = repository.getTaskById(w.taskId)
            if (t == null || t.isCompleted) clearLocked(w.taskId)         // its task is gone: no card to wait for
            else { present(w); return true }
        }

        val now = System.currentTimeMillis()
        for (w in all.filter { it.phase == TaskWake.PHASE_ARMED && it.targetEpochMs in 1..now }.sortedBy { it.targetEpochMs }) {
            val task = repository.getTaskById(w.taskId)
            if (task == null || task.isCompleted) { clearLocked(w.taskId); continue }       // deleted / done: nothing to wake
            if (task.isAsleep) repository.wakeNow(task.id)                                   // a wake wakes a sleeping task first
            val active = repository.getActiveTasksSync()
            if (active.none { it.id == task.id }) {                                          // queued behind a semaphore, or hidden by a group
                clearLocked(w.taskId)
                post(WakeNotificationContent.notice(w.taskId, "Wake skipped: ${task.name}", "It is waiting for a slot or hidden by its group"))
                continue
            }
            val cur = current.taskId?.let { repository.getTaskById(it) }
            val decision = WakeRules.decide(
                hasCurrent        = cur != null,
                currentIsWakeTask = cur != null && isInside(cur, task.id, active.associateBy { it.id }),
                canPreemptCurrent = cur != null && canPreemptScheduled(task, cur, now),
            )
            when (decision) {
                WakeRules.Decision.CLEAR_SELF -> clearLocked(w.taskId)
                WakeRules.Decision.BLOCKED    -> Unit                                         // keep waiting; looked at again when the current task changes
                WakeRules.Decision.SHOW_CARD  -> {
                    dao.setPhase(w.taskId, TaskWake.PHASE_CARD)                               // survives a restart
                    publishArmed()
                    present(w.copy(phase = TaskWake.PHASE_CARD))
                    return true                                                               // one card at a time
                }
            }
        }
        return false
    }

    /**
     * Puts the preempt card up (published for task-list-screen to show in the timer card's place) and
     * alerts once: the wake's profile rings, and with the app closed the alert also holds the process,
     * lights the screen and posts the full alert notification ([alertLocked]). A wake that is long past
     * ("missed") only posts a notice while the app is closed. Safe to call again: it refreshes the
     * card's text (the current task may have changed) and never re-alerts.
     */
    private suspend fun present(w: TaskWake) {
        val card = buildCard(w) ?: return
        shownCard = w.taskId
        showCardLocked(card)
        val name = repository.getTaskById(w.taskId)?.name ?: return
        if (!foreground && WakeRules.isMissed(w.targetEpochMs, System.currentTimeMillis())) {
            post(WakeNotificationContent.missed(w.taskId, name, w.targetEpochMs))     // long past: a notice, not an alarm
        } else {
            alertLocked(w.taskId, w.taskId, name, card.title, card.subtitle, w.profile)
        }
    }

    /** The text of the card for [w]: who wants to preempt whom, and whether the button says Preempt or Select. */
    private suspend fun buildCard(w: TaskWake): CardSpec? {
        val task = repository.getTaskById(w.taskId) ?: return null
        val cur = current.taskId?.takeIf { it != w.taskId }?.let { repository.getTaskById(it) }
        val missed = WakeRules.isMissed(w.targetEpochMs, System.currentTimeMillis())
        val subtitle = if (cur != null)
            "wants to preempt \"${cur.name}\" · ${classLabel(task.schedulerClass, task.rtPriority)} over ${classLabel(cur.schedulerClass, cur.rtPriority)}"
        else
            "is due · nothing is current"
        // Both buttons close the card the instant they are pressed (timer-card does that itself), so it
        // can never stay up because an answer was slow; the press still arrives as card.action.
        return CardSpec(
            id = WAKE_CARD_ID, kind = CardKind.WAKE, priority = CardPriority.WAKE,
            title = if (missed) "Missed wake: ${task.name}" else "Wake: ${task.name}",
            subtitle = subtitle,
            buttons = listOf(
                CardButton(BUTTON_DISMISS, "Dismiss", closeOnPress = true),
                CardButton(BUTTON_PRIMARY, if (cur != null) "Preempt" else "Select", closeOnPress = true),
            ),
            ignoresUserHide = true,
        )
    }

    private suspend fun hideCardLocked() {
        shownCard = null
        shownSpec = null
        bus.publish(Topics.CARD_HIDE, WAKE_CARD_ID, CAPABILITY_ID)
    }

    private suspend fun stopAlertLocked() {
        if (alerting != null) {
            alerting = null
            bus.publish(Topics.WAKE_ALERT_STOP_REQUESTED, Unit, CAPABILITY_ID)
        }
        if (bgAlert) {
            bgAlert = false
            claimPort.call<String, Unit>(CLAIM_STOP, ALERT_OWNER)
            WakeAlertWakeLock.release()
            appContext.sendBroadcast(Intent(WakeAlertActivity.ACTION_ALERT_ENDED).setPackage(appContext.packageName))
        }
    }

    private suspend fun performReturnLocked(wakeTaskId: String, entry: WakeReturn) {
        dao.deleteReturn(entry.id)
        val back = repository.getTaskById(entry.returnTaskId) ?: return
        if (back.isCompleted) return
        if (repository.getActiveTasksSync().none { it.id == back.id }) return                // asleep or queued: nothing returns, quietly
        val (symlinkId, membershipId) = returnPlacement.remove(back.id) ?: (null to null)
        expectSelect = back.id
        bus.publish(
            Topics.TASK_SELECT_REQUESTED,
            TaskSelectRequest(back.id, symlinkId = symlinkId, membershipId = membershipId,
                message = "Returned to \"${back.name}\""),
            CAPABILITY_ID,
        )
    }

    /** Disarms (keeps the row and its profile), drops the OS alarm and the notification. Call under [lock]. */
    private suspend fun clearLocked(taskId: String) {
        dao.clearWake(taskId)
        WakeScheduler.cancel(appContext, taskId)
        cancelNotification(taskId)
        if (shownCard == taskId) { stopAlertLocked(); hideCardLocked() }
        publishArmed()
    }

    private suspend fun rearmAll() {
        val now = System.currentTimeMillis()
        for (w in dao.getAll()) if (w.phase == TaskWake.PHASE_ARMED && w.targetEpochMs > now) {
            WakeScheduler.schedule(appContext, w.taskId, w.targetEpochMs)
        }
    }

    private suspend fun publishArmed() {
        val ids = dao.getAll().filter { it.isArmed }.map { it.taskId }.toSet()
        bus.publish(Topics.WAKE_ARMED_CHANGED, ids, CAPABILITY_ID)
    }

    private fun startHost(mode: String, taskId: String) {
        appContext.startActivity(
            Intent(appContext, WakeHostActivity::class.java).apply {
                putExtra(WakeHostActivity.EXTRA_MODE, mode)
                putExtra(WakeHostActivity.EXTRA_TASK_ID, taskId)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    }

    private fun profileLabel(profile: String): String = when (profile) {
        TaskWake.PROFILE_DEFAULT      -> "Default"
        TaskWake.PROFILE_NOTIFICATION -> "Notice"
        TaskWake.PROFILE_CUSTOM       -> "Custom"
        else                          -> "Alert"
    }

    private fun classLabel(schedulerClass: String, rtPriority: Int): String = when (schedulerClass) {
        "stop_sched_class" -> "stop"
        "dl_sched_class"   -> "deadline"
        "rt_sched_class"   -> "realtime p$rtPriority"
        "idle_sched_class" -> "idle"
        else               -> "fair"
    }

    /**
     * May the scheduled wake of [task] preempt [cur]? The original rule, or — when "linux preemption rule" is on in
     * Settings ▸ core ▸ rules — Linux's rule inside a class ([WakeRules.canPreemptLinux]).
     */
    private fun canPreemptScheduled(task: Task, cur: Task, now: Long): Boolean {
        val wakePriority = WakeRules.effectivePriority(task.schedulerClass, task.priority, task.rtPriority)
        val currentPriority = WakeRules.effectivePriority(cur.schedulerClass, cur.priority, cur.rtPriority)
        if (!WakePrefs.isLinuxWakeRuleEnabled(appContext)) {
            return WakeRules.canPreempt(task.schedulerClass, wakePriority, cur.schedulerClass, currentPriority)
        }
        return WakeRules.canPreemptLinux(
            task.schedulerClass, wakePriority, deadlineOf(task, now),
            cur.schedulerClass, currentPriority, deadlineOf(cur, now),
        )
    }

    /** The absolute deadline of a deadline task's current period; [Long.MAX_VALUE] for any other class. */
    private fun deadlineOf(t: Task, now: Long): Long =
        if (t.schedulerClass == ClassWakeRules.DL)
            ClassWakeRules.dlAbsoluteDeadline(t.dlPeriodStartEpoch, t.dlEffectivePeriodSeconds, t.dlDeadlineSeconds, now)
        else Long.MAX_VALUE

    /**
     * A wake setting changed: a class that was switched off or on changes which alarm is worth setting and
     * which card should stand, and the rule setting changes how the next decision is made. Rare, so no debounce.
     */
    private fun onWakeSettingsChanged() {
        scope.launch {
            replan()
            evaluate()
        }
    }

    // ── Class wakes ───────────────────────────────────────────────────────────
    //
    // A deadline / realtime task that became runnable by itself (sleep ran out, semaphore slot handed
    // over, realtime window opened, new deadline period). It is announced on `scheduler.class-task-woke`;
    // here it is decided like Linux decides a wakeup preemption ([ClassWakeRules]) and, when it may
    // preempt, raised through the same card, alert and return stack as a scheduled wake.
    //
    //   • only a task that is VISIBLE in the task list can wake (asleep, finished, queued behind a
    //     semaphore or hidden by a sleeping group is not runnable and never preempts);
    //   • a task that is throttled (deadline budget spent, realtime window closed) acts as a fair task;
    //   • the current task — running OR paused — blocks everything that does not outrank it, and a blocked
    //     wake keeps waiting and is looked at again when the current task changes;
    //   • a dismissed wake is not asked again for the same episode.

    /** A deadline / realtime task became runnable (published by task-storage, or by [onClassTransition]). */
    private suspend fun onClassWoke(ev: ClassWake) {
        refreshCurrentIfUnknown()
        lock.withLock {
            val p = PendingClassWake(ev.taskId, ev.cause, ev.atEpochMs)
            if (classPending.containsKey(p.episode) || classStore.isDismissed(p.episode)) return@withLock
            classPending[p.episode] = p
            saveClassPendingLocked()
            evaluateLocked()
        }
    }

    /**
     * The class-wake alarm fired for [targetMs]. Sleepers that are due are woken by the repository (which
     * announces the deadline / realtime tasks it made runnable); a realtime window that opened or a deadline
     * period that began is announced here. Then the next alarm is planned.
     */
    suspend fun onClassTransition(targetMs: Long) {
        val now = System.currentTimeMillis()
        val due = ClassWakePlanner.due(repository.getNotCompletedTasksSync(), targetMs, now)
        if (due.any { it.cause == ClassWakeCause.SLEEP_EXPIRED }) repository.wakeExpired(now)
        for (t in due) {
            if (t.cause == ClassWakeCause.SLEEP_EXPIRED) continue       // announced by the repository, once it has woken them
            bus.publish(Topics.CLASS_TASK_WOKE, ClassWake(t.taskId, t.cause, t.atMs), CAPABILITY_ID)
        }
        // The alarm may also be a class END coming due (a window closing / a budget spent while it runs): announce it.
        announceEnds()
        // The alarm may also be a waiting wake's realtime window closing (see replan): look at what is pending again, so a
        // wake whose window is over is withdrawn — its card, its alert — instead of waiting to be answered for nothing.
        evaluate()
        replan()
    }

    /**
     * At a start (boot, a restarted process): when the class-wake alarm that was armed is already past, it never fired —
     * the phone was off, the app was force-stopped — so what came due since is handled now, through the same path as a
     * late alarm; each such wake is long past, so it arrives as a "missed wake" notice and not as an alarm (see
     * [presentClass]). Otherwise the alarm is simply planned again. A wake that was announced before is not announced twice.
     */
    private suspend fun catchUpOrReplan() {
        val missed = ClassWakeRules.missedAlarmTarget(classStore.armedAt(), System.currentTimeMillis())
        if (missed != null) onClassTransition(missed) else replan()
    }

    /** Sets (or removes) the one AlarmManager entry for the soonest class transition. */
    suspend fun replan() {
        val wakeOn = WakePrefs.isClassWakeEnabled(appContext, ClassWakeRules.DL) || WakePrefs.isClassWakeEnabled(appContext, ClassWakeRules.RT)
        val endOn = endAlertsOn()
        if (!wakeOn && !endOn) {
            lock.withLock { classStore.saveArmedEnds(emptyList()) }
            ClassWakeScheduler.cancel(appContext)
            return
        }
        val now = System.currentTimeMillis()
        // The tasks with a wake still waiting for an answer: their realtime window closing is worth an alarm too.
        val waiting = lock.withLock { classPending.values.mapTo(HashSet()) { it.taskId } }
        val wakeAt = if (wakeOn) ClassWakePlanner.nextAlarmAt(repository.getNotCompletedTasksSync(), now, closeWatch = waiting) else null
        val endAt: Long? = if (endOn) planEnds(now) else {
            lock.withLock { classStore.saveArmedEnds(emptyList()) }
            null
        }
        val at = listOfNotNull(wakeAt, endAt).minOrNull()
        if (at == null) ClassWakeScheduler.cancel(appContext) else ClassWakeScheduler.schedule(appContext, at)
        // An end that came due a moment ago may be in the store with its alarm not delivered yet — and the line above has just
        // cancelled that alarm, because nothing is ahead any more. Announce what is due here, so the card never depends on the alarm
        // beating the next plan (plans come every second while a timer runs).
        if (endOn) announceEnds()
    }

    /** Tasks change in bursts (every save publishes `task.saved`): plan once, a moment after the last one. */
    private fun requestReplan() {
        replanJob?.cancel()
        replanJob = scope.launch {
            delay(REPLAN_DEBOUNCE_MS)
            replan()
        }
    }

    private suspend fun evaluateClassLocked() {
        if (classPending.isEmpty()) return
        val now = System.currentTimeMillis()
        val visible = repository.getActiveTasksSync().associateBy { it.id }
        val cur = current.taskId?.let { visible[it] }                     // a hidden task is not what is running
        val curEntity = cur?.let { entityOf(it, now) }

        // 1. Settle what can no longer wake: gone, hidden, finished, switched off, throttled, dismissed — or already current.
        for (p in classPending.values.toList()) {
            val t = visible[p.taskId]
            val dead = t == null ||
                !ClassWakeRules.isClassWakeClass(t.schedulerClass) ||
                !WakePrefs.isClassWakeEnabled(appContext, t.schedulerClass) ||
                classStore.isDismissed(p.episode) ||
                entityOf(t, now).effectiveClass != t.schedulerClass
            val alreadyCurrent = t != null && cur != null && isInside(cur, t.id, visible)    // the current task is the woken task, or inside the woken group
            if (dead || alreadyCurrent) {
                if (shownClass == p.episode) stopAlertLocked()
                settleClassLocked(p.episode)
            }
        }

        // 2. The strongest waiting wake that outranks the current task (or any, when nothing is current).
        val candidates = classPending.values
            .mapNotNull { p -> visible[p.taskId]?.let { Triple(p, it, entityOf(it, now)) } }
            .sortedWith { a, b -> ClassWakeRules.compare(a.third, b.third).takeIf { it != 0 } ?: a.first.atEpochMs.compareTo(b.first.atEpochMs) }
        val pick = candidates.firstOrNull { curEntity == null || ClassWakeRules.canPreempt(it.third, curEntity) }

        // 3. A card that is up for another wake (the current task changed under it) is taken back; that wake keeps waiting.
        val up = shownClass
        if (up != null && pick?.first?.episode != up) {
            classPending[up]?.let { classPending[up] = it.copy(shown = false); saveClassPendingLocked() }
            stopAlertLocked()
            shownClass = null
            hideCardLocked()
        }
        if (pick != null) presentClass(pick.first, pick.second, pick.third, cur, curEntity)
    }

    /** What class a task is acting as right now, with its priority and absolute deadline. */
    private fun entityOf(t: Task, now: Long): ClassWakeRules.Entity {
        val effective = ClassWakeRules.effectiveClass(t.schedulerClass, t.isDlBudgetActive(now), RtScheduler.isRtWindowActive(t, now))
        return ClassWakeRules.Entity(
            effectiveClass = effective,
            rtPriority = t.rtPriority,
            dlDeadlineMs = if (effective == ClassWakeRules.DL)
                ClassWakeRules.dlAbsoluteDeadline(t.dlPeriodStartEpoch, t.dlEffectivePeriodSeconds, t.dlDeadlineSeconds, now)
            else Long.MAX_VALUE,
        )
    }

    /** Puts the card of a class wake up and alerts once. Safe to call again: it refreshes the text and never re-alerts. */
    private suspend fun presentClass(
        p: PendingClassWake, task: Task, ent: ClassWakeRules.Entity, cur: Task?, curEnt: ClassWakeRules.Entity?,
    ) {
        val fresh = !p.shown
        classPending[p.episode] = p.copy(shown = true)
        saveClassPendingLocked()
        shownClass = p.episode

        val why = ClassWakeRules.causeText(p.cause)
        val subtitle = if (cur != null && curEnt != null)
            "$why · wants to preempt \"${cur.name}\" · ${ClassWakeRules.classLabel(ent.effectiveClass, ent.rtPriority)} over ${ClassWakeRules.classLabel(curEnt.effectiveClass, curEnt.rtPriority)}"
        else
            "$why · nothing is current"
        val card = CardSpec(
            id = WAKE_CARD_ID, kind = CardKind.WAKE, priority = CardPriority.WAKE,
            title = "${if (ent.effectiveClass == ClassWakeRules.DL) "Deadline" else "Realtime"}: ${task.name}",
            subtitle = subtitle,
            buttons = listOf(
                CardButton(BUTTON_DISMISS, "Dismiss", closeOnPress = true),
                CardButton(BUTTON_PRIMARY, if (cur != null) "Preempt" else "Select", closeOnPress = true),
            ),
            ignoresUserHide = true,
        )
        showCardLocked(card)
        // A wake that is long past with the app closed (the phone was off, the alarm came late) is a notice, not an alarm,
        // exactly as for a scheduled wake; the card waits in the app, which rings the profile when it is opened.
        // Otherwise a card brought back after a restart only rings if the app is on screen; a fresh one always alerts.
        val missed = !foreground && WakeRules.isMissed(p.atEpochMs, System.currentTimeMillis())
        if (missed) {
            if (fresh) post(WakeNotificationContent.missed(task.id, task.name, p.atEpochMs))
        } else if (fresh || foreground) {
            alertLocked(p.episode, task.id, task.name, card.title, card.subtitle, dao.get(task.id)?.profile ?: TaskWake.PROFILE_ALARM)
        }
    }

    /** Preempt / Select on a class wake's card: remember the current task, select the woken one — never start it. */
    private suspend fun acceptClass(episode: String) = lock.withLock {
        stopAlertLocked()
        val rootId = classPending[episode]?.taskId
        val task = rootId?.let { repository.getTaskById(it) }
        // Still the class it woke as? A realtime window that closed (an alarm that fired late, a press just after) or a
        // spent deadline budget means there is nothing to preempt for: the card simply closes.
        val stillValid = task != null && !task.isCompleted &&
            entityOf(task, System.currentTimeMillis()).effectiveClass == task.schedulerClass
        if (task != null && stillValid) selectPreemptingLocked(task)
        classStore.dismiss(episode, System.currentTimeMillis())    // answered: remembered like a dismissal, so a catch-up cannot ask it again
        settleClassLocked(episode)
        // A wake of something INSIDE the woken group was answered with it: not asked again.
        if (rootId != null) {
            val byId = repository.getActiveTasksSync().associateBy { it.id }
            classPending.values.toList()
                .filter { p -> byId[p.taskId]?.let { isInside(it, rootId, byId) } == true }
                .forEach { settleClassLocked(it.episode) }
        }
    }

    /** Dismiss on a class wake's card: not asked again for this episode; the next waiting wake may come up. */
    private suspend fun dismissClass(episode: String) = lock.withLock {
        stopAlertLocked()
        classStore.dismiss(episode, System.currentTimeMillis())
        settleClassLocked(episode)
        evaluateLocked()
    }

    /** The wake is over (answered, gone or invalid): forget it and take its card down. Call under [lock]. */
    private suspend fun settleClassLocked(episode: String) {
        val taskId = classPending.remove(episode)?.taskId
        saveClassPendingLocked()
        if (taskId != null) cancelNotification(taskId)       // the "missed wake" notice, if one was posted, is answered too
        if (shownClass == episode) {
            shownClass = null
            hideCardLocked()
        }
    }

    private fun saveClassPendingLocked() {
        classStore.savePending(classPending.values)
        requestReplan()                          // the set of waiting wakes decides which closing alarm is worth setting
    }

    // ── Class ENDS ────────────────────────────────────────────────────────────
    //
    // A deadline task whose runtime budget is used up, or a realtime task whose window closes, while that task — or a task
    // inside it, at any depth — is RUNNING. The card has Dismiss (does nothing) and Pause (pauses the running task, which by
    // construction belongs to that class task). It never appears when nothing of that task runs: an end is only ever planned
    // from what is running ([ClassEndRules.endsFor]) and the card is withdrawn as soon as nothing of it runs any more.
    //
    //   plan     — [planEnds] stores the upcoming ends of the current run and returns the earliest, so the ONE class alarm
    //              also fires for it; any change of what runs plans again.
    //   announce — when the alarm fires, the ends that are due become pending ([announceEnds]).
    //   show     — [evaluateEndLocked] puts the card up while the running task still belongs to the class task.
    //   answer   — Pause asks the timer's owner to pause (`timer.pause-requested`); Dismiss only settles the episode.

    private fun endAlertsOn(): Boolean =
        WakePrefs.isClassEndAlertEnabled(appContext, ClassWakeRules.DL) || WakePrefs.isClassEndAlertEnabled(appContext, ClassWakeRules.RT)

    /** What is running now and since when, asked of the timer's owner (answered from memory). An unanswered question keeps what was known. */
    private suspend fun refreshRunState() {
        val answer = try {
            withTimeoutOrNull(CURRENT_WAIT_MS) { bus.request(Topics.TIMER_STATE_REQUESTED, Unit, CAPABILITY_ID) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        val snap = answer ?: return
        // "Running" with no start epoch: the timer's owner said Start a moment before its engine had the run (or it restarted
        // mid-run). Treating that as "nothing runs" would plan nothing, and nothing would ever correct it — so the run's start is
        // read from the saved timer state instead, and failing that taken as now (a few ms early at worst).
        val snapTaskId: String? = snap.taskId                       // a property of another module: copied so it can be smart-cast
        var startMs = snap.runStartEpochMs
        if (snap.running && snapTaskId != null && startMs <= 0L) {
            startMs = (repository.getTaskById(snapTaskId)?.timerState as? TaskTimerState.Running)?.startTimeEpoch
                ?: System.currentTimeMillis()
        }
        runState = if (snap.running && snapTaskId != null && startMs > 0L) RunState(snapTaskId, true, startMs) else RunState()
        runKnown = true
        Log.d(TAG_END, "run state: running=${runState.running} task=${runState.taskId} start=${runState.startMs}")
    }

    /** The timer started, paused or moved: plan the next end again and take back a card whose task no longer runs. */
    private fun onRunStateMaybeChanged() {
        scope.launch {
            refreshRunState()
            replan()
            evaluate()
        }
    }

    /**
     * Stores the ends of the current run that are still ahead (plus any already due and not yet announced) and returns the
     * earliest one still ahead, or null. Called from [replan].
     */
    private suspend fun planEnds(now: Long): Long? {
        if (!runKnown) refreshRunState()
        val rs = runState
        val ends = if (!rs.running) emptyList() else ClassEndRules.endsFor(
            repository.getActiveTasksSync(), rs.taskId, rs.startMs, now,
            dlEnabled = WakePrefs.isClassEndAlertEnabled(appContext, ClassWakeRules.DL),
            rtEnabled = WakePrefs.isClassEndAlertEnabled(appContext, ClassWakeRules.RT),
        ).filter { it.atMs > now }
        Log.d(TAG_END, "plan: running=${rs.running} ends=${ends.map { it.kind.name + '@' + (it.atMs - now) + "ms" }}")
        lock.withLock {
            val due = classStore.armedEnds().filter { it.atEpochMs <= now && !WakeRules.isMissed(it.atEpochMs, now) }   // not announced yet
            classStore.saveArmedEnds(due + ends.map { PendingClassEnd(it.taskId, it.kind, it.atMs) })
        }
        return ends.minOfOrNull { it.atMs }
    }

    /**
     * Announces the planned ends that have come due on `scheduler.class-task-closed` (the mirror of `class-task-woke`). Nothing is
     * taken out of the store here: an end leaves "planned" only when [onClassClosed] has made it pending, so an announcement that is
     * lost (the process dies, the handler fails) is made again by the next alarm, plan or return to the app — and one that is made
     * twice is harmless, an episode being kept once. Ends long past (the phone was off) are dropped: nothing to pause any more.
     * True when something was announced.
     */
    private suspend fun announceEnds(): Boolean {
        val now = System.currentTimeMillis()
        val toAnnounce = lock.withLock {
            val armed = classStore.armedEnds()
            val due = armed.filter { it.atEpochMs <= now }
            if (due.isEmpty()) return@withLock emptyList<PendingClassEnd>()
            val gone = due.filter { WakeRules.isMissed(it.atEpochMs, now) || endPending.containsKey(it.episode) || classStore.isDismissed(it.episode) }
            if (gone.isNotEmpty()) classStore.saveArmedEnds(armed - gone.toSet())             // missed, or already taken in / answered
            due - gone.toSet()
        }
        for (p in toAnnounce) {
            Log.d(TAG_END, "announce: ${p.episode}")
            bus.publish(Topics.CLASS_TASK_CLOSED, ClassClose(p.taskId, ClassCloseCause.valueOf(p.kind.name), p.atEpochMs), CAPABILITY_ID)
        }
        return toAnnounce.isNotEmpty()
    }

    /**
     * `scheduler.class-task-closed`: a class task's window closed / its budget was spent. Makes the end pending (kept once per
     * episode, saved before anything else so a restart brings it back), takes it out of "planned", asks the timer's owner what
     * runs now, and looks at what is pending — the card goes up only if something of that class task is still running.
     */
    private suspend fun onClassClosed(ev: ClassClose) {
        val kind = ClassEndRules.Kind.valueOf(ev.cause.name)
        val p = PendingClassEnd(ev.taskId, kind, ev.atEpochMs)
        val now = System.currentTimeMillis()
        val relevant = lock.withLock {
            classStore.saveArmedEnds(classStore.armedEnds().filter { it.episode != p.episode })      // heard: no longer waiting to be announced
            when {
                WakeRules.isMissed(p.atEpochMs, now) || classStore.isDismissed(p.episode) -> false
                else -> { if (!endPending.containsKey(p.episode)) { endPending[p.episode] = p; saveEndsLocked() }; true }
            }
        }
        if (!relevant) return
        Log.d(TAG_END, "closed: ${p.episode}")
        refreshRunState()
        evaluate()
    }

    private fun saveEndsLocked() = classStore.savePendingEnds(endPending.values)

    /**
     * Settles the ends that can no longer be answered (the class task is gone, its alert is off, nothing of it runs) and puts the
     * card of the earliest one up. True when an end's card is up afterwards.
     */
    private suspend fun evaluateEndLocked(): Boolean {
        if (endPending.isEmpty()) return false
        if (!runKnown) return shownEnd != null                  // not told yet what runs: judge nothing (a restored card stays as it was)
        val visible = repository.getActiveTasksSync().associateBy { it.id }
        val rs = runState
        val running = if (rs.running) rs.taskId?.let { visible[it] } else null

        for (p in endPending.values.toList()) {
            val t = visible[p.taskId]
            val dead = t == null ||
                !WakePrefs.isClassEndAlertEnabled(appContext, t.schedulerClass) ||
                classStore.isDismissed(p.episode) ||
                running == null || !isInside(running, t.id, visible)
            if (dead) {
                if (shownEnd == p.episode) stopAlertLocked()
                classStore.dismiss(p.episode, System.currentTimeMillis())    // moot: not announced again, even by a late duplicate
                settleEndLocked(p.episode)
            }
        }

        val pick = endPending.values.minByOrNull { it.atEpochMs } ?: return false
        val task = visible[pick.taskId] ?: return false
        val runningTask = running ?: return false
        Log.d(TAG_END, "present: ${pick.episode}")
        presentEnd(pick, task, runningTask)
        return true
    }

    /** Puts the end's card up and alerts once. Safe to call again: it refreshes the text and never re-alerts. */
    private suspend fun presentEnd(p: PendingClassEnd, task: Task, running: Task) {
        // A class wake's card that is up gives the place up; that wake keeps waiting and comes back after this card.
        shownClass?.let { up ->
            classPending[up]?.let { classPending[up] = it.copy(shown = false); saveClassPendingLocked() }
            stopAlertLocked()
            shownClass = null
            hideCardLocked()
        }
        val fresh = !p.shown
        endPending[p.episode] = p.copy(shown = true)
        saveEndsLocked()
        shownEnd = p.episode

        val card = CardSpec(
            id = WAKE_CARD_ID, kind = CardKind.WAKE, priority = CardPriority.WAKE,
            title = "${ClassEndRules.titleText(p.kind)}: ${task.name}",
            subtitle = ClassEndRules.subtitleText(p.kind, task.name, running.name, running.id == task.id),
            buttons = listOf(
                CardButton(BUTTON_DISMISS, "Dismiss", closeOnPress = true),
                CardButton(BUTTON_PRIMARY, "Yield", tint = CardTint.YELLOW, closeOnPress = true),
            ),
            ignoresUserHide = true,
        )
        showCardLocked(card)
        if (fresh || foreground) {
            alertLocked(p.episode, task.id, task.name, card.title, card.subtitle, dao.get(task.id)?.profile ?: TaskWake.PROFILE_ALARM, pause = true)
        }
    }

    /**
     * Pause on an end's card: pause the running task — only if it still belongs to the class task that ended — and settle.
     * Whether it belongs was just asked of the timer's owner, so a task the person switched to meanwhile is left running.
     */
    private suspend fun pauseEnd(episode: String) = lock.withLock {
        stopAlertLocked()
        val p = endPending[episode]
        val rs = runState
        if (p != null && rs.running && rs.taskId != null) {
            val visible = repository.getActiveTasksSync().associateBy { it.id }
            val running = visible[rs.taskId]
            val classTask = visible[p.taskId]
            if (running != null && classTask != null && isInside(running, classTask.id, visible)) {
                bus.publish(Topics.TIMER_PAUSE_REQUESTED, Unit, CAPABILITY_ID)
            }
        }
        classStore.dismiss(episode, System.currentTimeMillis())       // answered: not asked again for this episode
        settleEndLocked(episode)
        evaluateLocked()
    }

    /** Dismiss on an end's card: nothing else happens. */
    private suspend fun dismissEnd(episode: String) = lock.withLock {
        stopAlertLocked()
        classStore.dismiss(episode, System.currentTimeMillis())
        settleEndLocked(episode)
        evaluateLocked()
    }

    /** The end is over (answered, gone or moot): forget it and take its card down. Call under [lock]. */
    private suspend fun settleEndLocked(episode: String) {
        endPending.remove(episode)
        saveEndsLocked()
        if (shownEnd == episode) {
            shownEnd = null
            hideCardLocked()
        }
    }

    // ── What is current, when nothing has said so yet ─────────────────────────

    /**
     * A process an alarm started has not heard `scheduler.current-task-changed`, so it would think nothing is
     * current and let any wake preempt. Ask the timer's owner instead (it answers for the whole process, with
     * or without a screen, after recovering a task that was running); if it cannot answer, the running task in
     * the database is the best that is known.
     */
    private suspend fun refreshCurrentIfUnknown() {
        if (currentKnown) return
        val snap = try {
            withTimeoutOrNull(CURRENT_WAIT_MS) { bus.request(Topics.TIMER_STATE_REQUESTED, Unit, CAPABILITY_ID) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        val running = if (snap == null) repository.getRunningTask() else null
        lock.withLock {
            if (currentKnown) return@withLock                        // the bus told us while we waited
            if (snap != null) {
                current = CurrentTaskState(snap.taskId, snap.taskName, snap.running, snap.symlinkId, snap.membershipId, snap.interruptSlot)
                currentKnown = true
            } else if (running != null) {
                current = CurrentTaskState(taskId = running.id, taskName = running.name, isRunning = true)
            }
        }
    }

    // ── The alert: card text, profile, and — with the app closed — the whole wake-the-device alert ──

    private suspend fun showCardLocked(card: CardSpec) {
        shownSpec = card
        bus.publish(Topics.CARD_SHOW, card, CAPABILITY_ID)
    }

    /**
     * Alerts once per [key]. The wake's profile always rings (`wake.alert-requested`, answered by sound and
     * vibration). With the app closed it also does what an expired timer does: holds the screen-on wake lock,
     * claims `foreground-service` so the process stays alive, and posts the alert notification — which takes
     * over the lock screen when the "lock screen overlay" setting is on, exactly as the timer's does.
     * With multi-device sync in Handover mode a phone that is not the one in use stays silent. So does this Android user
     * when the "Foreground user" setting is on and another user of the phone is in front.
     */
    private suspend fun alertLocked(
        key: String, taskId: String, taskName: String, title: String, text: String, profile: String, pause: Boolean = false,
    ) {
        if (alerting == key) return
        alerting = key
        // "Foreground user" setting: on, and this Android user is not the one in front → the same silent path as Handover.
        // Off → never asked. When quiet, the Handover question is skipped: the answer is already silent.
        val silent = (ForegroundUserPrefs.isEnabled(appContext) && !isUserInFront()) || shouldStaySilent(taskName)
        if (!foreground) {
            bgAlert = true
            WakeAlertWakeLock.acquire(appContext)
            // How the notification is posted: as an expired timer's — banner off for another phone or an excluded app in front,
            // full-screen page on with the Lock Screen Overlay setting (see WakeAlertPolicy).
            val style = WakeAlertPolicy.decide(silent, isExcludedAppInFront(), NotificationPrefs.isLockScreenOverlayEnabled(appContext))
            claimPort.call<ForegroundServiceRequest, ForegroundClaimResult>(
                CLAIM_START,
                ForegroundServiceRequest(
                    ownerId = ALERT_OWNER,
                    type = ForegroundServiceType.SPECIAL_USE,
                    content = WakeNotificationContent.alert(taskId, title, text, style.suppressBanner, style.attachFullScreenIntent, pause),
                ),
            )
        }
        if (!silent) bus.publish(Topics.WAKE_ALERT_REQUESTED, profile, CAPABILITY_ID)
    }

    /** alarm-ringer is asked, never imported; no answer within a second (or any failure) means no: the banner shows. */
    private suspend fun isExcludedAppInFront(): Boolean = try {
        port.call<Unit, Boolean>(EXCLUDED_APP_IN_FRONT, Unit, EXCLUDED_APP_TIMEOUT_MS).orNull() == true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    /** app-foreground is asked, never imported; no answer within a second (or any failure) means yes: the alert rings. */
    private suspend fun isUserInFront(): Boolean = try {
        port.call<Unit, Boolean>(USER_IN_FRONT, Unit, USER_FOREGROUND_TIMEOUT_MS).orNull() != false
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        true
    }

    /** Multi-device sync is asked, never imported; no answer within a second means ring as always. */
    private suspend fun shouldStaySilent(taskName: String): Boolean = try {
        port.call<String, Boolean>(SHOULD_RING, taskName, SHOULD_RING_TIMEOUT_MS).orNull() == false
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    // ── Notifications: over the bus, never the platform ───────────────────────

    private suspend fun post(content: NotificationContent) =
        bus.publish(Topics.NOTIFICATION_POST_REQUESTED, content, CAPABILITY_ID)

    private suspend fun cancelNotification(taskId: String) =
        bus.publish(Topics.NOTIFICATION_CANCEL_REQUESTED, WakeNotificationContent.idOf(taskId), CAPABILITY_ID)

    private companion object {
        const val CAPABILITY_ID = "task-wake"
        const val WAKE_CARD_ID = "wake"
        const val ALERT_OWNER = "task-wake-alert"          // its claim on foreground-service while an alert is up with the app closed
        const val CURRENT_WAIT_MS = 4_000L                 // under the bus's 5 s limit
        const val SHOULD_RING_TIMEOUT_MS = 1_000L
        val SHOULD_RING = Address("multi-device-sync", "handover", "should-ring")
        val EXCLUDED_APP_IN_FRONT = Address("alarm-ringer", "state", "excluded-app-in-front")
        val USER_IN_FRONT = Address("app-foreground", "state", "user-in-front")
        val CLAIM_START = Address("foreground-service", "claim", "start")
        val CLAIM_STOP = Address("foreground-service", "claim", "stop")
        const val EXCLUDED_APP_TIMEOUT_MS = 1_000L
        const val USER_FOREGROUND_TIMEOUT_MS = 1_000L
        const val REPLAN_DEBOUNCE_MS = 1_500L
        const val TAG_END = "ClassEnd"
        const val EVALUATE_BUDGET_MS = 3_000L              // onRestore's evaluation; the whole handler must end inside the bus's 5 s
        const val BUTTON_DISMISS = "dismiss"
        const val BUTTON_PRIMARY = "primary"
    }
}
