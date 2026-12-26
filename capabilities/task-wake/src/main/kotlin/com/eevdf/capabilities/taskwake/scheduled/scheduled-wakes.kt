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
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Multicasts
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

/** The code of the `scheduled/` folder (7.43.0): scheduled (alarm / timer) wakes — arming, due, accept, dismiss and the return stack. Reached only through [ScheduledSwitch]. */
internal class ScheduledWakes(private val s: WakeState) : ScheduledSwitch {
    // The shared state lives in WakeState; these read and write it, so the code below is unchanged from the single class.
    private var current by s::current
    private var foreground by s::foreground
    private var expectSelect by s::expectSelect
    private var currentKnown by s::currentKnown
    private val lock get() = s.lock
    private val returnPlacement get() = s.returnPlacement
    private val appContext get() = s.appContext
    private val bus get() = s.bus
    private val repository get() = s.repository
    private val dao get() = s.dao
    private val classEnd get() = s.classEnd
    private val alert get() = s.alert
    /** This folder's way onto the network: what it asks of `alert/` goes as packets (7.51.0). */
    private val port = s.net.port(Node("task-wake", "scheduled", "scheduled-wakes.kt"))

    override suspend fun promptData(taskId: String): WakeCoordinator.PromptData? {
        val task = repository.getTaskById(taskId) ?: return null
        return WakeCoordinator.PromptData(task.name, dao.get(taskId))
    }

    override suspend fun arm(taskId: String, mode: String, targetEpochMs: Long): Unit = lock.withLock {
        dao.insertIfAbsent(TaskWake(taskId))
        val row = dao.get(taskId) ?: TaskWake(taskId)
        dao.upsert(row.copy(mode = mode, targetEpochMs = targetEpochMs, phase = TaskWake.PHASE_ARMED))
        WakeScheduler.schedule(appContext, taskId, targetEpochMs)
        tellChanged(byPerson = true)
        publishArmed()
    }

    override suspend fun disarm(taskId: String): Unit = lock.withLock {
        clearLocked(taskId, byPerson = true)
    }

    /** The other devices share this wake (7.78.0): the sync hears it and sends it on. Never waits. */
    private fun tellChanged(byPerson: Boolean) { port.multicast(Multicasts.WAKE_CHANGED, Fields.of("person" to byPerson)) }

    override suspend fun stateData(taskId: String): WakeCoordinator.StateData? {
        val task = repository.getTaskById(taskId) ?: return null
        val w = dao.get(taskId)
        val profile = profileLabel(w?.profile ?: TaskWake.PROFILE_ALARM)
        if (w == null || !w.isArmed) return WakeCoordinator.StateData(task.name, listOf("No wake set", "Profile: $profile"), false)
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
        return WakeCoordinator.StateData(task.name, lines, true)
    }

    /** Preempt / Select: remember the current task, select the wake task — never start it. */
    override suspend fun accept(taskId: String): Unit = lock.withLock {
        port.stopAlert()
        val task = repository.getTaskById(taskId)
        if (task == null || task.isCompleted) { clearLocked(taskId, byPerson = true); return@withLock }
        selectPreemptingLocked(task)
        clearLocked(taskId, byPerson = true)      // one shot: disarmed (the row and its profile stay) and the card goes away
    }

    /** Remembers the current task (return stack) and asks task-list-screen to SELECT [task] — never to start it. Call under [lock]. */
    internal suspend fun selectPreemptingLocked(task: Task) {
        val taskId = task.id
        val cur = current
        if (cur.taskId != null && cur.taskId != taskId) {
            dao.pushReturn(WakeReturn(wakeTaskId = taskId, returnTaskId = cur.taskId!!, createdAt = System.currentTimeMillis()))
            returnPlacement[cur.taskId!!] = cur.symlinkId to cur.membershipId
        }
        expectSelect = taskId
        // locate: the woken task may be a GROUP (a leaf is chosen inside it) or a leaf in a closed group; task-list-screen
        // makes it visible on the tab in use and selects. "{task}" becomes the name of the task that was selected.
        port.post(
            Address("task-list-screen", "timer.select"),
            TaskSelectRequest(taskId, locate = true,
                message = if (cur.taskId != null && cur.taskId != taskId) "Preempted \"${cur.taskName}\" — start \"{task}\" when ready" else null),
        )
    }

    override suspend fun dismiss(taskId: String): Unit = lock.withLock {
        port.stopAlert()
        clearLocked(taskId, byPerson = true)
        s.evaluateLocked()                          // a class wake that waited behind this card may come up now
    }

    override suspend fun setProfile(taskId: String, profile: String): Unit = lock.withLock {
        dao.insertIfAbsent(TaskWake(taskId, profile = profile))
        dao.setProfile(taskId, profile)
        tellChanged(byPerson = true)
    }

    override suspend fun onCurrentChanged(next: CurrentTaskState): Unit = lock.withLock {
        val prev = current
        current = next
        currentKnown = true
        val expected = expectSelect
        val ours = expected != null && s.isWithin(next.taskId, expected)    // the leaf chosen inside a woken group is ours too
        expectSelect = null                       // either consumed, or a request that never took effect
        if (!ours && prev.taskId != null && prev.taskId != next.taskId) {
            val wake = wakeReturnFor(prev.taskId!!)
            // A woken GROUP stands for everything inside it: moving to another leaf of the same group (the tab-switch
            // swap) is not the end of the wake — only leaving the group is.
            if (wake != null && !s.isWithin(next.taskId, wake.first)) {
                // The wake task stopped being current. Nothing took its place → it ended: go back.
                // Something else was picked → the person took control: forget the return.
                if (next.taskId == null) performReturnLocked(wake.first, wake.second) else dao.clearReturns(wake.first)
            }
        }
        s.evaluateLocked()                          // a wake that was waiting on the old current task may fire now
        port.tellRunStateChanged()                         // another task is current: which end could come has changed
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

    /** The scheduled (alarm / timer) wakes. True when one of them has the card up or just put it up. */
    override suspend fun evaluateScheduledLocked(): Boolean {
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
            // Not here: deleted, or a shared wake whose task has not arrived yet. Clearing it would clear it on every device.
            if (task == null && now - w.targetEpochMs < WakeRules.ORPHAN_AFTER_MS) continue
            if (task == null || task.isCompleted) { clearLocked(w.taskId); continue }       // deleted / done: nothing to wake
            if (task.isAsleep) repository.wakeNow(task.id)                                   // a wake wakes a sleeping task first
            val active = repository.getActiveTasksSync()
            if (active.none { it.id == task.id }) {                                          // queued behind a semaphore, or hidden by a group
                clearLocked(w.taskId)
                port.tellAlert(AlertCalls.POST_NOTICE, "task" to w.taskId, "title" to "Wake skipped: ${task.name}", "text" to "It is waiting for a slot or hidden by its group")
                continue
            }
            val cur = current.taskId?.let { repository.getTaskById(it) }
            val decision = WakeRules.decide(
                hasCurrent        = cur != null,
                currentIsWakeTask = cur != null && s.isInside(cur, task.id, active.associateBy { it.id }),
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
        // The slot is alert's: when another card holds it this wake stays pending and comes up when the slot frees.
        if (!port.showCard(WakeCard.SCHEDULED, w.taskId, card)) return
        val name = repository.getTaskById(w.taskId)?.name ?: return
        if (!foreground && WakeRules.isMissed(w.targetEpochMs, System.currentTimeMillis())) {
            port.tellAlert(AlertCalls.POST_MISSED, "task" to w.taskId, "name" to name, "at" to w.targetEpochMs)     // long past: a notice, not an alarm
        } else {
            port.ringWake(w.taskId, w.taskId, name, card.title, card.subtitle, w.profile)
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
            id = WakeIds.WAKE_CARD_ID, kind = CardKind.WAKE, priority = CardPriority.WAKE,
            title = if (missed) "Missed wake: ${task.name}" else "Wake: ${task.name}",
            subtitle = subtitle,
            buttons = listOf(
                CardButton(WakeIds.BUTTON_DISMISS, "Dismiss", closeOnPress = true),
                CardButton(WakeIds.BUTTON_PRIMARY, if (cur != null) "Preempt" else "Select", closeOnPress = true),
            ),
            ignoresUserHide = true,
        )
    }

    private suspend fun performReturnLocked(wakeTaskId: String, entry: WakeReturn) {
        dao.deleteReturn(entry.id)
        val back = repository.getTaskById(entry.returnTaskId) ?: return
        if (back.isCompleted) return
        if (repository.getActiveTasksSync().none { it.id == back.id }) return                // asleep or queued: nothing returns, quietly
        val (symlinkId, membershipId) = returnPlacement.remove(back.id) ?: (null to null)
        expectSelect = back.id
        port.post(
            Address("task-list-screen", "timer.select"),
            TaskSelectRequest(back.id, symlinkId = symlinkId, membershipId = membershipId,
                message = "Returned to \"${back.name}\""),
        )
    }

    /** Disarms (keeps the row and its profile), drops the OS alarm and the notification. Call under [lock]. */
    private suspend fun clearLocked(taskId: String, byPerson: Boolean = false) {
        dao.clearWake(taskId)
        tellChanged(byPerson)
        closeHere(taskId)
        publishArmed()
    }

    /** Everything this device shows or plans for the wake of [taskId]: the phone's alarm, the notice, the card and its ring. Call under [lock]. */
    private suspend fun closeHere(taskId: String) {
        WakeScheduler.cancel(appContext, taskId)
        port.tellAlert(AlertCalls.CANCEL_NOTICE, "task" to taskId)
        if (alert.holds(WakeCard.SCHEDULED, taskId)) { port.stopAlert(); port.hideCard(WakeCard.SCHEDULED, taskId) }
    }

    override suspend fun followTable(): Unit = lock.withLock {
        val now = System.currentTimeMillis()
        val all = dao.getAll()
        for (w in all) when (WakeRules.follow(w.targetEpochMs, w.phase, now)) {
            WakeRules.Follow.KEEP  -> Unit
            WakeRules.Follow.ARM   -> { if (w.phase != TaskWake.PHASE_ARMED) dao.setPhase(w.taskId, TaskWake.PHASE_ARMED); WakeScheduler.schedule(appContext, w.taskId, w.targetEpochMs) }
            WakeRules.Follow.MOVE  -> { closeHere(w.taskId); dao.setPhase(w.taskId, TaskWake.PHASE_ARMED); WakeScheduler.schedule(appContext, w.taskId, w.targetEpochMs) }
            WakeRules.Follow.CLOSE -> { closeHere(w.taskId); dao.setPhase(w.taskId, TaskWake.PHASE_IDLE) }
        }
        // The card of a wake whose row is gone (a restore replaced everything).
        alert.slot()?.takeIf { it.kind == WakeCard.SCHEDULED && all.none { w -> w.taskId == it.id } }?.let { closeHere(it.id) }
        publishArmed()
    }

    override suspend fun publishArmed() {
        val ids = dao.getAll().filter { it.isArmed }.map { it.taskId }.toSet()
        bus.publish(Topics.WAKE_ARMED_CHANGED, ids, WakeIds.CAPABILITY_ID)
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

    /** On a restore: puts still-future wakes back into AlarmManager and posts a silent notice for a wake long missed. Returns (re-armed, missed). */
    override suspend fun restoreScheduled(req: RestoreRequest): Pair<Int, Int> {
        followTable()                                           // what came from another device just before the process ended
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
                    port.tellAlert(AlertCalls.POST_MISSED, "task" to w.taskId, "name" to name, "at" to w.targetEpochMs)
                }
            }
        }
        return rearmed to missed
    }

}
