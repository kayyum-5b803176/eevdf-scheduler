package com.eevdf.capabilities.taskwake

import com.eevdf.capabilities.taskscheduling.RealtimeAnswer
import com.eevdf.capabilities.taskscheduling.RealtimePlug
import com.eevdf.capabilities.taskscheduling.RealtimeState
import com.eevdf.capabilities.taskscheduling.DeadlineAnswer
import com.eevdf.capabilities.taskscheduling.DeadlinePlug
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

/** What is running and since when, as last told by the timer's owner (`timer.state-requested`). */
internal data class RunState(val taskId: String? = null, val running: Boolean = false, val startMs: Long = 0L)

/** Names and numbers the parts of this capability share. */
internal object WakeIds {
    const val CAPABILITY_ID = "task-wake"
    const val WAKE_CARD_ID = "wake"
    const val ALERT_OWNER = "task-wake-alert"          // its claim on foreground-service while an alert is up with the app closed
    const val CURRENT_WAIT_MS = 4_000L                 // under the bus's 5 s limit
    const val SHOULD_RING_TIMEOUT_MS = 1_000L
    val SHOULD_RING = Address("multi-device-sync", "alarm", "wake.check")
    val EXCLUDED_APP_IN_FRONT = Address("alarm-ringer", "excluded-app.check")
    val USER_IN_FRONT = Address("app-foreground", "user.check")
    val CLAIM_START = Address("foreground-service", "claim.start")
    val CLAIM_STOP = Address("foreground-service", "claim.stop")
    val NOTIFICATION_POST = Address("notification", "post")
    val NOTIFICATION_CANCEL = Address("notification", "cancel")
    val NOTIFICATION_READ = Address("notification", "read")
    const val EXCLUDED_APP_TIMEOUT_MS = 1_000L
    const val USER_FOREGROUND_TIMEOUT_MS = 1_000L
    const val REPLAN_DEBOUNCE_MS = 1_500L
    const val TAG_END = "ClassEnd"
    const val EVALUATE_BUDGET_MS = 3_000L              // onRestore's evaluation; the whole handler must end inside the bus's 5 s
    const val BUTTON_DISMISS = "dismiss"
    const val BUTTON_PRIMARY = "primary"
}

/**
 * The state every part of task-wake shares (7.43.0), and the few operations that look at all of it. One [lock] guards it: bus
 * handlers, receivers and the host activity can call in concurrently. The four folders (`scheduled/`, `class-wake/`, `class-end/`,
 * `alert/`) each hold one part and reach the others only through their switch files, which this object keeps in [scheduled],
 * [classWake], [classEnd] and [alert] (set once by the coordinator before anything subscribes).
 */
internal class WakeState(
    val appContext: Context,
    val bus: EventBus,
    val repository: TaskRepository,
    val dao: TaskWakeDao,
    val net: CoreRouter,
) {
    lateinit var scheduled: ScheduledSwitch
    lateinit var classWake: ClassWakeSwitch
    lateinit var classEnd: ClassEndSwitch
    lateinit var alert: AlertSwitch

    // ── The deadline box ──
    private val deadlineLine = net.port(Node("task-wake", "wake-state.kt")).connect(DeadlinePlug.READ)
    fun deadlineOf(task: Task, now: Long): DeadlineAnswer = deadlineLine.ask(task.deadlineQuestion(now))

    // ── The realtime box ──
    private val realtimeLine = net.port(Node("task-wake", "wake-state.kt")).connect(RealtimePlug.READ)
    fun realtimeOf(task: Task, now: Long): RealtimeAnswer = realtimeLine.ask(task.realtimeQuestion(now))
    fun nextRtOpen(task: Task, after: Long): Long? = ClassWakePlanner.nextRtOpenAfter(task, after, ::realtimeOf)
    fun nextRtClose(task: Task, after: Long): Long? = ClassWakePlanner.nextRtCloseAfter(task, after, ::realtimeOf)

    /**
     * Did the box not answer for this deadline or realtime task? Then nothing of it is settled and its alarm is not taken away: without this a
     * box that is missing would look like "no deadline" or "no window". The other tasks are planned as always.
     */
    fun classUnknown(task: Task, now: Long): Boolean =
        (task.isDlConfigured && deadlineOf(task, now).state == DeadlineState.UNKNOWN) || (task.isRtConfigured && realtimeOf(task, now).state == RealtimeState.UNKNOWN)

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val lock = Mutex()

    @Volatile var current: CurrentTaskState = CurrentTaskState()
    /** Is the app on the screen? As last reported; the coordinator is made before the first page opens, so it hears every change. */
    @Volatile var foreground: Boolean = false
    private var lastScreenReport = 0L

    /** `screen.changed`, by its number: one that comes after a later one is dropped. True when the app has just come on the screen. */
    @Synchronized fun screenChanged(number: Long, on: Boolean): Boolean {
        if (number <= lastScreenReport) return false
        lastScreenReport = number
        foreground = on
        return on
    }

    /** The task we asked task-list-screen to select; its CURRENT_TASK_CHANGED is ours, not the person's. */
    var expectSelect: String? = null

    // Which card is up, and what is ringing, are `alert/`'s own (7.52.0, 7.53.0): ask it, through its switch file.

    /** returnTaskId → the placement it was current through, like INT-A keeps in memory (a reboot falls back to the real one). */
    val returnPlacement = HashMap<String, Pair<String?, String?>>()

    // ── Class wakes: a deadline / realtime task that became runnable by itself ──
    val classStore = ClassWakeStore(appContext)
    val classPending = LinkedHashMap<String, PendingClassWake>()      // episode → wake; restored in init
    @Volatile var currentKnown = false                                // false until something told us what is current
    var replanJob: Job? = null

    // ── Class ENDS: a deadline budget spent / a realtime window closed while something of it runs ──
    val endPending = LinkedHashMap<String, PendingClassEnd>()          // episode → end; restored in init
    @Volatile var runState = RunState()
    @Volatile var runKnown = false                                     // false until the owner has answered once

    init {
        classStore.pending().forEach { classPending[it.episode] = it }
        classStore.pendingEnds().forEach { endPending[it.episode] = it }
    }

    internal suspend fun evaluate() {
        refreshCurrentIfUnknown()
        if (!runKnown && endPending.isNotEmpty()) classEnd.refreshRunState()
        lock.withLock { evaluateLocked() }
    }

    /**
     * One card at a time. A scheduled wake goes first, unless a class wake's or an end's card holds the place. Then a class
     * END (budget spent / window closed while it runs) — it is about the task running right now, so it takes the place from a
     * class wake's card, which comes back once the end is answered — and last the class wakes.
     */
    internal suspend fun evaluateLocked() {
        val held = alert.slot()?.kind
        if ((held == null || held == WakeCard.SCHEDULED) && scheduled.evaluateScheduledLocked()) return
        if (classEnd.evaluateEndLocked()) return
        classWake.evaluateClassLocked()
    }

    /**
     * A process an alarm started has not heard `scheduler.current-task-changed`, so it would think nothing is
     * current and let any wake preempt. Ask the timer's owner instead (it answers for the whole process, with
     * or without a screen, after recovering a task that was running); if it cannot answer, the running task in
     * the database is the best that is known.
     */
    internal suspend fun refreshCurrentIfUnknown() {
        if (currentKnown) return
        val snap = try {
            withTimeoutOrNull(WakeIds.CURRENT_WAIT_MS) { net.port(Node("task-wake", "wake-state.kt")).call<Unit, TimerStateSnapshot>(Address("task-list-screen", "read"), Unit, WakeIds.CURRENT_WAIT_MS).orNull() }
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

    /** [task] is [rootId] itself or sits below it, read from the visible tasks in [byId]. */
    internal fun isInside(task: Task, rootId: String, byId: Map<String, Task>): Boolean {
        val seen = HashSet<String>()
        var x: Task? = task
        while (x != null && seen.add(x.id)) {
            if (x.id == rootId) return true
            x = x.parentId?.let { byId[it] }
        }
        return false
    }

    /** Is [taskId] the task [rootId] itself or anything below it? A woken group stands for everything inside it. */
    internal suspend fun isWithin(taskId: String?, rootId: String): Boolean {
        var id = taskId
        val seen = HashSet<String>()
        while (id != null && seen.add(id)) {
            if (id == rootId) return true
            id = repository.getTaskById(id)?.parentId
        }
        return false
    }
}
