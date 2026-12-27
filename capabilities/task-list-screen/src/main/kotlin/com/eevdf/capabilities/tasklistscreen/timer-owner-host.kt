package com.eevdf.capabilities.tasklistscreen

import android.app.Application
import android.content.SharedPreferences
import android.os.Looper
import androidx.lifecycle.Observer
import com.eevdf.capabilities.countdowntimer.TimerCardAction
import com.eevdf.capabilities.tasklistscreen.leaflocator.LocateResult
import com.eevdf.capabilities.settingsstorage.contract.AppPreferences
import com.eevdf.capabilities.taskstorage.TaskRepository
import com.eevdf.capabilities.taskstorage.TaskWakeDao
import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.contracts.AlarmRingingQuery
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Multicasts
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.network.toSyncRemoteApplied
import com.eevdf.kernel.network.toAlarmRingingEvent
import com.eevdf.kernel.network.toSyncStatus
import com.eevdf.kernel.eventbus.TaskSelectRequest
import com.eevdf.kernel.eventbus.TimerRunningState
import com.eevdf.kernel.eventbus.TimerStateSnapshot
import com.eevdf.kernel.eventbus.Topics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The timer's ONE owner, kept alive for the whole life of the process, and the thing that answers every request other
 * capabilities send it over the event bus — with or without a screen.
 *
 * WHY (6.68.0). The timer — the countdown, the current task, run-time credit, the alarm, expiry and the Stop card — lives in
 * [TaskViewModel]. It used to exist only while a screen did, so a capability that wanted a task switched or started while
 * no screen was open had nobody to ask; the phone-call switch worked around that by writing the database itself, behind the
 * timer's back, and a task it started then expired with nobody counting ("sound, no Stop button"). Now there is one owner:
 * it is created once, the first time anything needs it (a screen, a request), kept for the process, and the screen only
 * ATTACHES to it. Nothing about the owner changes for the other capabilities: they send requests and read events, and never
 * learn where it lives (a separate controller can replace this class later without touching any of them).
 *
 * WHAT IT ANSWERS — registered when the process starts ([start]), so no request can arrive before its answerer exists:
 *  - `scheduler.task-select-requested`  → select a task (by id, by INT slot, or none); never starts a timer.
 *  - `timer.start-requested`            → what the Start button does.
 *  - `timer.pause-requested`            → what the Pause button does.
 *  - `timer.state-requested` (question) → what is current, and is its timer running.
 *
 * PUBLISHES `timer.running-changed` whenever the timer starts or stops, for the whole process (the screen used to publish it,
 * so it went quiet whenever no screen was open).
 *
 * HOLDING REQUESTS. A request that arrives while the process is still waking up waits (a few seconds at most) for start-up
 * recovery to finish — it re-adopts a task that was running when the process died — so the request is applied to the
 * recovered state, not to an empty one. Past that wait it proceeds anyway: a handler must never hold the bus longer than
 * the kernel allows.
 */
@Singleton
class TimerOwnerHost @Inject constructor(
    private val application: Application,
    @AppPreferences private val prefs: SharedPreferences,
    private val repository: TaskRepository,
    private val alarmQuery: AlarmRingingQuery,
    private val bus: EventBus,
    private val clock: Clock,
    private val wakeDao: TaskWakeDao,
    private val net: CoreRouter,
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val port = net.port(Node("task-list-screen", "timer-owner-host.kt"))
    @Volatile private var owner: TaskViewModel? = null

    /** Keeps the derived LiveData the owner reads synchronously computed while no screen observes them. */
    private val noopPool = Observer<List<com.eevdf.capabilities.taskstorage.Task>> { }

    /** What was last announced: running or not, and which task is current. Main thread only. */
    private var announcedRunning: Boolean? = null
    private var announcedTaskId: String? = null

    /**
     * Announces `timer.running-changed` only when the answer to "is a timer running, and on which task" really changed.
     *
     * The card action is re-emitted every second while a timer runs (the countdown refreshes the current task's remaining
     * time), so announcing on every emission filled the bus log and made task-wake re-plan and re-ask once a second. The
     * task id is part of the comparison on purpose: task-wake also uses this topic to learn that the timer moved to another
     * task while it kept running, which has to be announced even though `running` did not change.
     */
    private fun announceIfChanged(vm: TaskViewModel, action: TimerCardAction) {
        val running = action is TimerCardAction.Pause || action is TimerCardAction.Cancel
        val taskId = vm.currentTask.value?.id
        if (running == announcedRunning && taskId == announcedTaskId) return
        announcedRunning = running
        announcedTaskId = taskId
        scope.launch {
            bus.publish(
                Topics.TIMER_RUNNING_CHANGED,
                TimerRunningState(anyTimerRunning = running, callTaskRunning = false, timerRunning = running),
                CAPABILITY_ID,
            )
            // Bus v2 (7.68.0): the same announcement as a multicast. A hint only; a listener that misses one asks `timer.read`.
            port.multicast(Multicasts.TIMER_RUNNING_CHANGED, Fields.of("running" to running, "task" to (taskId ?: "")))
        }
    }

    /**
     * The owner. Created on first use, on the main thread (its LiveData and countdown belong there). A screen reads this in
     * `onCreate`; the bus handlers below read it after switching to the main thread.
     */
    val viewModel: TaskViewModel
        get() {
            owner?.let { return it }
            if (Looper.myLooper() != Looper.getMainLooper()) {
                return runBlocking(Dispatchers.Main.immediate) { viewModel }
            }
            return create().also { owner = it }
        }

    private fun create(): TaskViewModel {
        val created = TaskViewModel(application, prefs, repository, alarmQuery, bus, clock, wakeDao, net)
        // MediatorLiveData only computes while observed; the screen does this when it is there, so the owner does it itself.
        created.timerCardAction.observeForever { action -> announceIfChanged(created, action) }
        created.activeTasks.observeForever(noopPool)
        return created
    }

    /** Registers the answers. Called once from `ApplicationEntry.onCreate`, before any receiver or service can publish. */
    fun start() {
        bus.subscribe(Topics.TASK_SELECT_REQUESTED, SUBSCRIBER_ID) { request ->
            onOwner { vm -> select(vm, request) }
        }
        bus.subscribe(Topics.TIMER_START_REQUESTED, SUBSCRIBER_ID) { _ ->
            onOwner { vm -> vm.startTimer() }
        }
        bus.subscribe(Topics.TIMER_PAUSE_REQUESTED, SUBSCRIBER_ID) { _ ->
            onOwner { vm -> vm.pauseTimer() }
        }
        bus.respondTo(Topics.TIMER_STATE_REQUESTED, SUBSCRIBER_ID) { _ ->
            onOwner { vm -> snapshot(vm) }
        }
        // Bus v2 (7.68.0, requests 7.69.0): the same answers as unicasts. The bus v1 ones above stay for callers not moved yet.
        net.serve(Address("task-list-screen", "timer.select"), "timer-owner-host.kt", EndpointHandler<TaskSelectRequest, Unit> { request ->
            onOwner { vm -> select(vm, request) }
        })
        net.serve(Address("task-list-screen", "timer.start"), "timer-owner-host.kt", EndpointHandler<Unit, Unit> { _ ->
            onOwner { vm -> vm.startTimer(); Unit }
        })
        net.serve(Address("task-list-screen", "timer.pause"), "timer-owner-host.kt", EndpointHandler<Unit, Unit> { _ ->
            onOwner { vm -> vm.pauseTimer(); Unit }
        })
        // 7.70.2: a backup asks this after its pause. With no owner yet nothing was paused, so there is nothing to wait for.
        net.serve(Address("task-list-screen", "backup.wait"), "timer-owner-host.kt", EndpointHandler<Unit, Unit> { _ ->
            withContext(Dispatchers.Main) { owner?.awaitBackupWrites() }
            Unit
        })
        net.serve(Address("task-list-screen", "timer.read"), "timer-owner-host.kt", EndpointHandler<Unit, TimerStateSnapshot> { _ ->
            onOwner { vm -> snapshot(vm) }
        })
        // Tasks were saved (7.78.6). With no owner yet there is nothing to refresh: it reads everything when it is made.
        val taskChanged = Address("task-list-screen", "task.changed")
        net.serve(taskChanged, "timer-owner-host.kt", EndpointHandler<Fields, Unit> { _ -> owner?.onTasksSaved(); Unit })
        net.subscribe(Multicasts.TASK_CHANGED, taskChanged)
        // The sync (7.80.2). With no owner yet there is nothing to tell: it asks for the state, and reads the database, when it is made.
        val syncStatus = Address("task-list-screen", "sync-status.changed")
        net.serve(syncStatus, "timer-owner-host.kt", EndpointHandler<Fields, Unit> { f -> owner?.onSyncStatus(f.sequence ?: 0L, f.toSyncStatus()); Unit })
        net.subscribe(Multicasts.SYNC_STATUS_CHANGED, syncStatus)
        val merged = Address("task-list-screen", "merged-data.changed")
        net.serve(merged, "timer-owner-host.kt", EndpointHandler<Fields, Unit> { f ->
            val event = f.toSyncRemoteApplied()
            // After a report that was lost, the tasks may have changed too.
            owner?.onMergedData(if (f.missedCopies > 0) event.copy(tables = event.tables + "tasks") else event)
            Unit
        })
        net.subscribe(Multicasts.MERGED_DATA_CHANGED, merged)
        // The alarm was stopped (7.80.6). Only posted to the main thread: the sender waits there, and waiting back would never end.
        val alarm = Address("task-list-screen", "alarm.changed")
        net.serve(alarm, "timer-owner-host.kt", EndpointHandler<Fields, Unit> { f ->
            if (f.toAlarmRingingEvent() == null) scope.launch(Dispatchers.Main) { owner?.let { if (it.screenStarted) it.stopAlarmSound() } }
            Unit
        })
        net.subscribe(Multicasts.ALARM_CHANGED, alarm)
    }

    // ── answering ─────────────────────────────────────────────────────────────

    /** Runs [block] on the main thread against the owner, once start-up recovery has finished (or the wait ran out). */
    private suspend fun <T> onOwner(block: suspend (TaskViewModel) -> T): T = withContext(Dispatchers.Main) {
        val vm = viewModel
        withTimeoutOrNull(READY_WAIT_MS) { vm.recoveryDone.await() }
        block(vm)
    }

    /**
     * `scheduler.task-select-requested`: does exactly what tapping a task's row does ([TaskViewModel.setCurrentTask]) — the
     * running timer is paused with its time saved, the notice state is reset, a hand-closed card is reopened, the selection
     * is remembered. It never STARTS a timer. A task that is gone, finished, asleep or queued behind a semaphore is ignored:
     * a hidden task must not become current. `none` closes the card (pause, then deselect).
     */
    private suspend fun select(vm: TaskViewModel, request: TaskSelectRequest) {
        if (request.none) {
            vm.pauseAndDeselect()
            request.message?.let { vm._toastMessage.value = it.replace(TASK_PLACEHOLDER, "") }
            return
        }
        // Locate: the task may be a GROUP (a leaf is chosen inside it) or a leaf inside a closed group — it is made visible
        // on the tab in use, selected, and the groups are put back when the selection ends (see LocateSessionDelegate).
        val locateId = request.taskId
        if (request.locate && locateId != null) {
            val result = vm.leafSession.begin(locateId)
            // NoLeaf: "can't find leaf" was shown and the groups are back as they were. NoTab: no card can be answered there.
            if (result is LocateResult.Selected) request.message?.let { vm._toastMessage.value = it.replace(TASK_PLACEHOLDER, result.task.name) }
            return
        }
        val awake = vm.repository.getActiveTasksSync()
        val task = when {
            request.interruptSlot != null ->
                awake.firstOrNull { it.isInterrupt && it.interruptSlot == request.interruptSlot && !it.isCompleted }
            request.taskId != null -> awake.firstOrNull { it.id == request.taskId }
            else -> null
        } ?: return
        vm.setCurrentTask(task, TaskInstanceRef(task.id, request.symlinkId, request.membershipId))
        request.message?.let { vm._toastMessage.value = it.replace(TASK_PLACEHOLDER, task.name) }
    }

    /** `timer.state-requested`: answered from memory. */
    private fun snapshot(vm: TaskViewModel): TimerStateSnapshot {
        val task = vm.currentTask.value
        val ref = vm.currentInstanceRef.value
        val action = vm.timerCardAction.value
        val running = action is TimerCardAction.Pause || action is TimerCardAction.Cancel
        return TimerStateSnapshot(
            taskId = task?.id,
            taskName = task?.name,
            symlinkId = task?.let { ref?.symlinkId },
            membershipId = task?.let { ref?.membershipId },
            running = running,
            interruptSlot = task?.takeIf { it.isInterrupt }?.interruptSlot,
            runStartEpochMs = if (running) vm.timerEngine.runStartEpochMs else 0L,
        )
    }

    private companion object {
        const val CAPABILITY_ID = "task-list-screen"

        /** Its own id: NOT the screen's CAPABILITY_ID, which MainActivity.onStop() wipes. */
        const val SUBSCRIBER_ID = "task-list-screen.owner"

        /** How long a request waits for start-up recovery. Under the bus's 5 s hang limit, so a slow start never counts as a hang. */
        const val READY_WAIT_MS = 3_000L

        const val TASK_PLACEHOLDER = "{task}"
    }
}
