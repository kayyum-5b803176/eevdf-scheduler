package com.eevdf.capabilities.taskwake

import com.eevdf.capabilities.taskscheduling.RealtimeState
import com.eevdf.capabilities.taskscheduling.DeadlineState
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

/** The code of the `class-wake/` folder (7.43.0): a deadline / realtime task that became runnable by itself, and the one class alarm. Reached only through [ClassWakeSwitch]. */
internal class ClassWakes(private val s: WakeState) : ClassWakeSwitch {
    // The shared state lives in WakeState; these read and write it, so the code below is unchanged from the single class.
    private var current by s::current
    private var foreground by s::foreground
    private var replanJob by s::replanJob
    private val lock get() = s.lock
    private val classStore get() = s.classStore
    private val classPending get() = s.classPending
    private val appContext get() = s.appContext
    private val bus get() = s.bus
    private val repository get() = s.repository
    private val dao get() = s.dao
    private val scope get() = s.scope
    private val scheduled get() = s.scheduled
    private val classEnd get() = s.classEnd
    private val alert get() = s.alert
    /** This folder's way onto the network: what it asks of `alert/` goes as packets (7.51.0). */
    private val port = s.net.port(Node("task-wake", "class-wake", "class-wakes.kt"))

    /** A deadline / realtime task became runnable (published by task-storage, or by [onClassTransition]). */
    override suspend fun onClassWoke(ev: ClassWake) {
        s.refreshCurrentIfUnknown()
        lock.withLock {
            val p = PendingClassWake(ev.taskId, ev.cause, ev.atEpochMs)
            if (classPending.containsKey(p.episode) || classStore.isDismissed(p.episode)) return@withLock
            classPending[p.episode] = p
            saveClassPendingLocked()
            s.evaluateLocked()
        }
    }

    /**
     * The class-wake alarm fired for [targetMs]. Sleepers that are due are woken by the repository (which
     * announces the deadline / realtime tasks it made runnable); a realtime window that opened or a deadline
     * period that began is announced here. Then the next alarm is planned.
     */
    override suspend fun onClassTransition(targetMs: Long) {
        val now = System.currentTimeMillis()
        val all = repository.getNotCompletedTasksSync()
        val due = ClassWakePlanner.due(all, sleepView(all), targetMs, now, nextRtOpen = s::nextRtOpen, deadlineOf = s::deadlineOf)
        if (due.any { it.cause == ClassWakeCause.SLEEP_EXPIRED }) repository.wakeExpired(now)
        for (t in due) {
            if (t.cause == ClassWakeCause.SLEEP_EXPIRED) continue       // announced by the repository, once it has woken them
            bus.publish(Topics.CLASS_TASK_WOKE, ClassWake(t.taskId, t.cause, t.atMs), WakeIds.CAPABILITY_ID)
        }
        // The alarm may also be a class END coming due (a window closing / a budget spent while it runs): announce it.
        port.tellAnnounceEnds()
        // The alarm may also be a waiting wake's realtime window closing (see replan): look at what is pending again, so a
        // wake whose window is over is withdrawn — its card, its alert — instead of waiting to be answered for nothing.
        s.evaluate()
        replan()
    }

    /**
     * At a start (boot, a restarted process): when the class-wake alarm that was armed is already past, it never fired —
     * the phone was off, the app was force-stopped — so what came due since is handled now, through the same path as a
     * late alarm; each such wake is long past, so it arrives as a "missed wake" notice and not as an alarm (see
     * [presentClass]). Otherwise the alarm is simply planned again. A wake that was announced before is not announced twice.
     */
    override suspend fun catchUpOrReplan() {
        val missed = ClassWakeRules.missedAlarmTarget(classStore.armedAt(), System.currentTimeMillis())
        if (missed != null) onClassTransition(missed) else replan()
    }

    private suspend fun sleepView(all: List<Task>): SleepView {
        val classTasks = all.filter { ClassWakeRules.isClassWakeClass(it.schedulerClass) }.mapTo(HashSet()) { it.id }
        return repository.withPlaces { placed, links -> SleepView(placed.heldBySleep(all, links).orEmpty(), placed.groupsHolding(all, links, classTasks)) }
    }

    /** Sets (or removes) the one AlarmManager entry for the soonest class transition. */
    override suspend fun replan() {
        val wakeOn = WakePrefs.isClassWakeEnabled(appContext, ClassWakeRules.DL) || WakePrefs.isClassWakeEnabled(appContext, ClassWakeRules.RT)
        val endOn = port.askEndAlertsOn()
        if (!wakeOn && !endOn) {
            lock.withLock { classStore.saveArmedEnds(emptyList()) }
            ClassWakeScheduler.cancel(appContext)
            return
        }
        val now = System.currentTimeMillis()
        val all = repository.getNotCompletedTasksSync()
        val unknown = all.filter { s.classUnknown(it, now) }
        if (unknown.isNotEmpty()) Log.w("TaskWake", "deadline or window not known, the alarm that is set stays: ${unknown.map { it.name }}")
        // The tasks with a wake still waiting for an answer: their realtime window closing is worth an alarm too.
        val waiting = lock.withLock { classPending.values.mapTo(HashSet()) { it.taskId } }
        val wakeAt = if (wakeOn) ClassWakePlanner.nextAlarmAt(all, sleepView(all), now, nextRtOpen = s::nextRtOpen, closeWatch = waiting, nextRtClose = s::nextRtClose, deadlineOf = s::deadlineOf) else null
        val endAt: Long? = if (endOn) port.askPlanEnds(now) else {
            lock.withLock { classStore.saveArmedEnds(emptyList()) }
            null
        }
        val at = ClassWakePlanner.alarmAt(listOfNotNull(wakeAt, endAt).minOrNull(), classStore.armedAt(), now, allKnown = unknown.isEmpty())
        if (at != null) ClassWakeScheduler.schedule(appContext, at) else if (unknown.isEmpty()) ClassWakeScheduler.cancel(appContext)
        // An end that came due a moment ago may be in the store with its alarm not delivered yet — and the line above has just
        // cancelled that alarm, because nothing is ahead any more. Announce what is due here, so the card never depends on the alarm
        // beating the next plan (plans come every second while a timer runs).
        if (endOn) port.tellAnnounceEnds()
    }

    /** Tasks change in bursts (every save publishes `task.saved`): plan once, a moment after the last one. */
    override fun requestReplan() {
        replanJob?.cancel()
        replanJob = scope.launch {
            delay(WakeIds.REPLAN_DEBOUNCE_MS)
            replan()
        }
    }

    override suspend fun evaluateClassLocked() {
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
                (entityOf(t, now).effectiveClass != t.schedulerClass && !s.classUnknown(t, now))     // not known: it keeps waiting
            val alreadyCurrent = t != null && cur != null && s.isInside(cur, t.id, visible)    // the current task is the woken task, or inside the woken group
            if (dead || alreadyCurrent) {
                if (alert.holds(WakeCard.CLASS_WAKE, p.episode)) port.stopAlert()
                settleClassLocked(p.episode)
            }
        }

        // 2. The strongest waiting wake that outranks the current task (or any, when nothing is current).
        val candidates = classPending.values
            .mapNotNull { p -> visible[p.taskId]?.let { Triple(p, it, entityOf(it, now)) } }
            .sortedWith { a, b -> ClassWakeRules.compare(a.third, b.third).takeIf { it != 0 } ?: a.first.atEpochMs.compareTo(b.first.atEpochMs) }
        val pick = candidates.firstOrNull { curEntity == null || ClassWakeRules.canPreempt(it.third, curEntity) }

        // 3. A card that is up for another wake (the current task changed under it) is taken back; that wake keeps waiting.
        val up = shownEpisode()
        val upUnknown = classPending[up]?.let { visible[it.taskId] }?.let { s.classUnknown(it, now) } == true
        if (up != null && pick?.first?.episode != up && !(pick == null && upUnknown)) giveUpCardLocked()
        if (pick != null) presentClass(pick.first, pick.second, pick.third, cur, curEntity)
    }

    /** What class a task is acting as right now, with its priority and absolute deadline. */
    private fun entityOf(t: Task, now: Long): ClassWakeRules.Entity {
        val deadline = s.deadlineOf(t, now)
        val effective = ClassWakeRules.effectiveClass(t.schedulerClass, deadline.state == DeadlineState.ACTIVE, s.realtimeOf(t, now).state == RealtimeState.OPEN)
        return ClassWakeRules.Entity(
            effectiveClass = effective,
            rtPriority = t.rtPriority,
            dlDeadlineMs = if (effective == ClassWakeRules.DL) deadline.deadlineAt else Long.MAX_VALUE,
        )
    }

    /** Puts the card of a class wake up and alerts once. Safe to call again: it refreshes the text and never re-alerts. */
    private suspend fun presentClass(
        p: PendingClassWake, task: Task, ent: ClassWakeRules.Entity, cur: Task?, curEnt: ClassWakeRules.Entity?,
    ) {
        val fresh = !p.shown

        val why = ClassWakeRules.causeText(p.cause)
        val subtitle = if (cur != null && curEnt != null)
            "$why · wants to preempt \"${cur.name}\" · ${ClassWakeRules.classLabel(ent.effectiveClass, ent.rtPriority)} over ${ClassWakeRules.classLabel(curEnt.effectiveClass, curEnt.rtPriority)}"
        else
            "$why · nothing is current"
        val card = CardSpec(
            id = WakeIds.WAKE_CARD_ID, kind = CardKind.WAKE, priority = CardPriority.WAKE,
            title = "${if (ent.effectiveClass == ClassWakeRules.DL) "Deadline" else "Realtime"}: ${task.name}",
            subtitle = subtitle,
            buttons = listOf(
                CardButton(WakeIds.BUTTON_DISMISS, "Dismiss", closeOnPress = true),
                CardButton(WakeIds.BUTTON_PRIMARY, if (cur != null) "Preempt" else "Select", closeOnPress = true),
            ),
            ignoresUserHide = true,
        )
        // The slot is alert's: when another card holds it this wake keeps waiting and comes up when the slot frees.
        if (!port.showCard(WakeCard.CLASS_WAKE, p.episode, card)) return
        classPending[p.episode] = p.copy(shown = true)
        saveClassPendingLocked()
        // A wake that is long past with the app closed (the phone was off, the alarm came late) is a notice, not an alarm,
        // exactly as for a scheduled wake; the card waits in the app, which rings the profile when it is opened.
        // Otherwise a card brought back after a restart only rings if the app is on screen; a fresh one always alerts.
        val missed = !foreground && WakeRules.isMissed(p.atEpochMs, System.currentTimeMillis())
        if (missed) {
            if (fresh) port.tellAlert(AlertCalls.POST_MISSED, "task" to task.id, "name" to task.name, "at" to p.atEpochMs)
        } else if (fresh || foreground) {
            port.ringWake(p.episode, task.id, task.name, card.title, card.subtitle, dao.get(task.id)?.profile ?: TaskWake.PROFILE_ALARM)
        }
    }

    /** Preempt / Select on a class wake's card: remember the current task, select the woken one — never start it. */
    override suspend fun acceptClass(episode: String): Unit = lock.withLock {
        port.stopAlert()
        val rootId = classPending[episode]?.taskId
        val task = rootId?.let { repository.getTaskById(it) }
        // Still the class it woke as? A realtime window that closed (an alarm that fired late, a press just after) or a
        // spent deadline budget means there is nothing to preempt for: the card simply closes.
        val stillValid = task != null && !task.isCompleted &&
            entityOf(task, System.currentTimeMillis()).effectiveClass == task.schedulerClass
        if (task != null && stillValid) port.tellSelectPreempting(task.id)
        classStore.dismiss(episode, System.currentTimeMillis())    // answered: remembered like a dismissal, so a catch-up cannot ask it again
        settleClassLocked(episode)
        // A wake of something INSIDE the woken group was answered with it: not asked again.
        if (rootId != null) {
            val byId = repository.getActiveTasksSync().associateBy { it.id }
            classPending.values.toList()
                .filter { p -> byId[p.taskId]?.let { s.isInside(it, rootId, byId) } == true }
                .forEach { settleClassLocked(it.episode) }
        }
    }

    /** Dismiss on a class wake's card: not asked again for this episode; the next waiting wake may come up. */
    override suspend fun dismissClass(episode: String): Unit = lock.withLock {
        port.stopAlert()
        classStore.dismiss(episode, System.currentTimeMillis())
        settleClassLocked(episode)
        s.evaluateLocked()
    }

    /** The wake is over (answered, gone or invalid): forget it and take its card down. Call under [lock]. */
    private suspend fun settleClassLocked(episode: String) {
        val taskId = classPending.remove(episode)?.taskId
        saveClassPendingLocked()
        if (taskId != null) port.tellAlert(AlertCalls.CANCEL_NOTICE, "task" to taskId)       // the "missed wake" notice, if one was posted, is answered too
        port.hideCard(WakeCard.CLASS_WAKE, episode)
    }

    /**
     * The class wake whose card is up takes it down and keeps waiting: it comes back after whatever took the place (a class end's card,
     * 7.52.0: sent as `class-wake/yield`). Nothing to do when no class card is up. Call under [lock]; it does not take the lock itself.
     */
    internal suspend fun giveUpCardLocked() {
        val up = shownEpisode() ?: return
        classPending[up]?.let { classPending[up] = it.copy(shown = false); saveClassPendingLocked() }
        port.stopAlert()
        port.hideCard(WakeCard.CLASS_WAKE, up)
    }

    /** The class wake whose card holds the slot, or null (7.53.0: the slot is `alert/`'s). */
    private fun shownEpisode(): String? = alert.slot()?.takeIf { it.kind == WakeCard.CLASS_WAKE }?.id

    private fun saveClassPendingLocked() {
        classStore.savePending(classPending.values)
        requestReplan()                          // the set of waiting wakes decides which closing alarm is worth setting
    }

    /**
     * A wake setting changed: a class that was switched off or on changes which alarm is worth setting and
     * which card should stand, and the rule setting changes how the next decision is made. Rare, so no debounce.
     */
    override fun onWakeSettingsChanged() {
        scope.launch {
            replan()
            s.evaluate()
        }
    }

}
