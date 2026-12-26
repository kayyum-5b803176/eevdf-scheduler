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
 * The switch of the `class-wake/` folder (7.43.0): a deadline / realtime task that became runnable by itself, and the one class alarm. It is the ONLY file of its folder that another folder, or the coordinator, may use; every call from outside passes through it. The functions named `...Locked` must be called with the lock of [WakeState] held; the others take it themselves.
 */
internal interface ClassWakeSwitch {
    /** A deadline / realtime task became runnable. */
    suspend fun onClassWoke(ev: ClassWake)

    /** The class-wake alarm fired for [targetMs]. */
    suspend fun onClassTransition(targetMs: Long)

    /** At a start: handles what came due while nothing ran, or plans the alarm again. */
    suspend fun catchUpOrReplan()

    /** Sets (or removes) the one AlarmManager entry for the soonest class transition. */
    suspend fun replan()

    /** Plans once, a moment after the last change. */
    fun requestReplan()

    /** The class wakes; call under the lock. */
    suspend fun evaluateClassLocked()

    /** Preempt / Select on a class wake's card. */
    suspend fun acceptClass(episode: String)

    /** Dismiss on a class wake's card. */
    suspend fun dismissClass(episode: String)

    /** A wake setting changed. */
    fun onWakeSettingsChanged()
}

/** Builds this folder's part. Called once, by the coordinator, so no other file names the class behind the switch. */
internal fun createClassWakes(s: WakeState): ClassWakeSwitch = ClassWakes(s).also { ClassWakeEndpoints(s, it).serve() }

/**
 * What the other folders send to `class-wake/` (7.52.0), as packets; this switch file is the only place that names them. It takes no
 * fields. A send that does not get through is logged and the sender goes on.
 */
internal object ClassWakeCalls {
    /** The class wake whose card is up gives the place up (a class end's card is taking it) and keeps waiting. */
    val YIELD = Address("task-wake", "class-wake", "class-card.hide")

    /** 7.55.0: plans the next class alarm again; sent by `class-end/` when what is running changes. */
    val REPLAN = Address("task-wake", "class-wake", "class-alarm.plan")
    const val TIMEOUT_MS = 10_000L
}

/** Sends [to] and waits for its answer; a failure is written to the log (the bus log shows the packet) and nothing else stops. */
internal suspend fun Port.tellClassWake(to: Address) {
    val reply = call<Fields, Unit>(to, Fields.EMPTY, ClassWakeCalls.TIMEOUT_MS)
    if (reply !is Reply.Ok<*>) Log.w("TaskWakeClassWake", "$to did not get through: $reply")
}
