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
import com.eevdf.kernel.eventbus.TimerStateSnapshot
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

/** The code of the `class-end/` folder (7.43.0): a deadline budget spent or a realtime window closed while that task runs. Reached only through [ClassEndSwitch]. */
internal class ClassEnds(private val s: WakeState) : ClassEndSwitch {
    // The shared state lives in WakeState; these read and write it, so the code below is unchanged from the single class.
    private var current by s::current
    private var foreground by s::foreground
    /** This folder's way onto the network: what it asks of `class-wake/` goes as a packet (7.52.0). */
    private val port = s.net.port(Node("task-wake", "class-end", "class-ends.kt"))
    private var runState by s::runState
    private var runKnown by s::runKnown
    private val lock get() = s.lock
    private val classStore get() = s.classStore
    private val endPending get() = s.endPending
    private val appContext get() = s.appContext
    private val bus get() = s.bus
    private val repository get() = s.repository
    private val dao get() = s.dao
    private val scope get() = s.scope
    private val classWake get() = s.classWake
    private val alert get() = s.alert

    internal fun endAlertsOn(): Boolean =
        WakePrefs.isClassEndAlertEnabled(appContext, ClassWakeRules.DL) || WakePrefs.isClassEndAlertEnabled(appContext, ClassWakeRules.RT)

    /** What is running now and since when, asked of the timer's owner (answered from memory). An unanswered question keeps what was known. */
    override suspend fun refreshRunState() {
        val answer = try {
            withTimeoutOrNull(WakeIds.CURRENT_WAIT_MS) { port.call<Unit, TimerStateSnapshot>(Address("task-list-screen", "read"), Unit, WakeIds.CURRENT_WAIT_MS).orNull() }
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
        Log.d(WakeIds.TAG_END, "run state: running=${runState.running} task=${runState.taskId} start=${runState.startMs}")
    }

    /** The timer started, paused or moved: plan the next end again and take back a card whose task no longer runs. */
    override fun onRunStateMaybeChanged() {
        scope.launch {
            refreshRunState()
            port.tellClassWake(ClassWakeCalls.REPLAN)
            s.evaluate()
        }
    }

    /**
     * Stores the ends of the current run that are still ahead (plus any already due and not yet announced) and returns the
     * earliest one still ahead, or null. Called from [replan].
     */
    internal suspend fun planEnds(now: Long): Long? {
        if (!runKnown) refreshRunState()
        val rs = runState
        val tasks = repository.getActiveTasksSync()
        val ends = if (!rs.running) emptyList() else ClassEndRules.endsFor(
            tasks, rs.taskId, rs.startMs, now,
            dlEnabled = WakePrefs.isClassEndAlertEnabled(appContext, ClassWakeRules.DL),
            rtEnabled = WakePrefs.isClassEndAlertEnabled(appContext, ClassWakeRules.RT),
            deadlineOf = s::deadlineOf,
        ).filter { it.atMs > now }
        Log.d(WakeIds.TAG_END, "plan: running=${rs.running} ends=${ends.map { it.kind.name + '@' + (it.atMs - now) + "ms" }}")
        return lock.withLock {
            val due = classStore.armedEnds().filter { it.atEpochMs <= now && !WakeRules.isMissed(it.atEpochMs, now) }   // not announced yet
            // A budget whose box does not answer now: the end that was planned for it stays.
            val unknown = if (!rs.running) emptySet() else tasks.filter { s.deadlineUnknown(it, now) }.mapTo(HashSet()) { it.id }
            val kept = classStore.armedEnds().filter { it.atEpochMs > now && it.kind == ClassEndRules.Kind.DL_BUDGET_SPENT && it.taskId in unknown }
            classStore.saveArmedEnds(due + kept + ends.map { PendingClassEnd(it.taskId, it.kind, it.atMs) })
            (kept.map { it.atEpochMs } + ends.map { it.atMs }).minOrNull()
        }
    }

    /**
     * Announces the planned ends that have come due on `scheduler.class-task-closed` (the mirror of `class-task-woke`). Nothing is
     * taken out of the store here: an end leaves "planned" only when [onClassClosed] has made it pending, so an announcement that is
     * lost (the process dies, the handler fails) is made again by the next alarm, plan or return to the app — and one that is made
     * twice is harmless, an episode being kept once. Ends long past (the phone was off) are dropped: nothing to pause any more.
     * True when something was announced.
     */
    override suspend fun announceEnds(): Boolean {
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
            Log.d(WakeIds.TAG_END, "announce: ${p.episode}")
            bus.publish(Topics.CLASS_TASK_CLOSED, ClassClose(p.taskId, ClassCloseCause.valueOf(p.kind.name), p.atEpochMs), WakeIds.CAPABILITY_ID)
        }
        return toAnnounce.isNotEmpty()
    }

    /**
     * `scheduler.class-task-closed`: a class task's window closed / its budget was spent. Makes the end pending (kept once per
     * episode, saved before anything else so a restart brings it back), takes it out of "planned", asks the timer's owner what
     * runs now, and looks at what is pending — the card goes up only if something of that class task is still running.
     */
    override suspend fun onClassClosed(ev: ClassClose) {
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
        Log.d(WakeIds.TAG_END, "closed: ${p.episode}")
        refreshRunState()
        s.evaluate()
    }

    private fun saveEndsLocked() = classStore.savePendingEnds(endPending.values)

    /**
     * Settles the ends that can no longer be answered (the class task is gone, its alert is off, nothing of it runs) and puts the
     * card of the earliest one up. True when an end's card is up afterwards.
     */
    override suspend fun evaluateEndLocked(): Boolean {
        if (endPending.isEmpty()) return false
        if (!runKnown) return alert.slot()?.kind == WakeCard.CLASS_END                  // not told yet what runs: judge nothing (a restored card stays as it was)
        val visible = repository.getActiveTasksSync().associateBy { it.id }
        val rs = runState
        val running = if (rs.running) rs.taskId?.let { visible[it] } else null

        for (p in endPending.values.toList()) {
            val t = visible[p.taskId]
            val dead = t == null ||
                !WakePrefs.isClassEndAlertEnabled(appContext, t.schedulerClass) ||
                classStore.isDismissed(p.episode) ||
                running == null || !s.isInside(running, t.id, visible)
            if (dead) {
                if (alert.holds(WakeCard.CLASS_END, p.episode)) port.stopAlert()
                classStore.dismiss(p.episode, System.currentTimeMillis())    // moot: not announced again, even by a late duplicate
                settleEndLocked(p.episode)
            }
        }

        val pick = endPending.values.minByOrNull { it.atEpochMs } ?: return false
        val task = visible[pick.taskId] ?: return false
        val runningTask = running ?: return false
        Log.d(WakeIds.TAG_END, "present: ${pick.episode}")
        presentEnd(pick, task, runningTask)
        return true
    }

    /** Puts the end's card up and alerts once. Safe to call again: it refreshes the text and never re-alerts. */
    private suspend fun presentEnd(p: PendingClassEnd, task: Task, running: Task) {
        // A class wake's card that is up gives the place up; that wake keeps waiting and comes back after this card.
        port.tellClassWake(ClassWakeCalls.YIELD)
        val fresh = !p.shown

        val card = CardSpec(
            id = WakeIds.WAKE_CARD_ID, kind = CardKind.WAKE, priority = CardPriority.WAKE,
            title = "${ClassEndRules.titleText(p.kind)}: ${task.name}",
            subtitle = ClassEndRules.subtitleText(p.kind, task.name, running.name, running.id == task.id),
            buttons = listOf(
                CardButton(WakeIds.BUTTON_DISMISS, "Dismiss", closeOnPress = true),
                CardButton(WakeIds.BUTTON_PRIMARY, "Yield", tint = CardTint.YELLOW, closeOnPress = true),
            ),
            ignoresUserHide = true,
        )
        // The slot is alert's: when another card still holds it this end stays pending and comes up when the slot frees.
        if (!port.showCard(WakeCard.CLASS_END, p.episode, card)) return
        endPending[p.episode] = p.copy(shown = true)
        saveEndsLocked()
        if (fresh || foreground) {
            port.ringWake(p.episode, task.id, task.name, card.title, card.subtitle, dao.get(task.id)?.profile ?: TaskWake.PROFILE_ALARM, pause = true)
        }
    }

    /**
     * Pause on an end's card: pause the running task — only if it still belongs to the class task that ended — and settle.
     * Whether it belongs was just asked of the timer's owner, so a task the person switched to meanwhile is left running.
     */
    override suspend fun pauseEnd(episode: String): Unit = lock.withLock {
        port.stopAlert()
        val p = endPending[episode]
        val rs = runState
        if (p != null && rs.running && rs.taskId != null) {
            val visible = repository.getActiveTasksSync().associateBy { it.id }
            val running = visible[rs.taskId]
            val classTask = visible[p.taskId]
            if (running != null && classTask != null && s.isInside(running, classTask.id, visible)) {
                port.post(Address("task-list-screen", "pause"), Unit)
            }
        }
        classStore.dismiss(episode, System.currentTimeMillis())       // answered: not asked again for this episode
        settleEndLocked(episode)
        s.evaluateLocked()
    }

    /** Dismiss on an end's card: nothing else happens. */
    override suspend fun dismissEnd(episode: String): Unit = lock.withLock {
        port.stopAlert()
        classStore.dismiss(episode, System.currentTimeMillis())
        settleEndLocked(episode)
        s.evaluateLocked()
    }

    /** The end is over (answered, gone or moot): forget it and take its card down. Call under [lock]. */
    private suspend fun settleEndLocked(episode: String) {
        endPending.remove(episode)
        saveEndsLocked()
        port.hideCard(WakeCard.CLASS_END, episode)
    }

}
