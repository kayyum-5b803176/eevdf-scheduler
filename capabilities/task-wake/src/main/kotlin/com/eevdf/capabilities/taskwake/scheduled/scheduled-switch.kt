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
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Port
import com.eevdf.kernel.network.Reply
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
 * The switch of the `scheduled/` folder (7.43.0): scheduled (alarm / timer) wakes — arming, due, accept, dismiss and the return stack. It is the ONLY file of its folder that another folder, or the coordinator, may use; every call from outside passes through it. The functions named `...Locked` must be called with the lock of [WakeState] held; the others take it themselves.
 */
internal interface ScheduledSwitch {
    /** What the prompt needs: the task's name and its wake row. */
    suspend fun promptData(taskId: String): WakeCoordinator.PromptData?

    /** Arms a wake: the row, and the AlarmManager entry. */
    suspend fun arm(taskId: String, mode: String, targetEpochMs: Long)

    /** Disarms a wake (keeps the row and its profile). */
    suspend fun disarm(taskId: String)

    /** The lines of the state popup. */
    suspend fun stateData(taskId: String): WakeCoordinator.StateData?

    /** Preempt / Select on a scheduled wake's card. */
    suspend fun accept(taskId: String)

    /** Dismiss on a scheduled wake's card. */
    suspend fun dismiss(taskId: String)

    /** The profile chosen on the edit screen. */
    suspend fun setProfile(taskId: String, profile: String)

    /** What is current changed: a wake's return, then the evaluation. */
    suspend fun onCurrentChanged(next: CurrentTaskState)

    /** The scheduled wakes; true when one of them has the card up or just put it up. Call under the lock. */
    suspend fun evaluateScheduledLocked(): Boolean

    /**
     * Makes this device follow the wake table: sets the phone's alarm for every wake still ahead, and takes away the alarm, card and ring
     * of one that was answered or cancelled on another device (7.78.0). Takes the lock; safe to call at any time.
     */
    suspend fun followTable()

    /** Publishes which tasks have an armed wake. */
    suspend fun publishArmed()

    /** On a restore: puts still-future wakes back and posts a notice for a long-missed one. Returns (re-armed, missed). */
    suspend fun restoreScheduled(req: RestoreRequest): Pair<Int, Int>
}

/** Builds this folder's part. Called once, by the coordinator, so no other file names the class behind the switch. */
internal fun createScheduledWakes(s: WakeState): ScheduledSwitch = ScheduledWakes(s).also { ScheduledEndpoints(s, it).serve() }

/** What the other folders send to `scheduled/` (7.55.0), as packets; this switch file is the only place that names them. */
internal object ScheduledCalls {
    val SELECT_PREEMPTING = Address("task-wake", "scheduled", "task.select")    // {task}
    const val TIMEOUT_MS = 10_000L
}

/** Remembers the current task and asks task-list-screen to select [taskId]; a failure is logged and the sender goes on. */
internal suspend fun Port.tellSelectPreempting(taskId: String) {
    val reply = call<Fields, Unit>(ScheduledCalls.SELECT_PREEMPTING, Fields.of("task" to taskId), ScheduledCalls.TIMEOUT_MS)
    if (reply !is Reply.Ok<*>) Log.w("TaskWakeScheduled", "${ScheduledCalls.SELECT_PREEMPTING} did not get through: $reply")
}
