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
 * The switch of the `class-end/` folder (7.43.0): a deadline budget spent or a realtime window closed while that task runs. It is the ONLY file of its folder that another folder, or the coordinator, may use; every call from outside passes through it. The functions named `...Locked` must be called with the lock of [WakeState] held; the others take it themselves.
 */
internal interface ClassEndSwitch {
    /** Is any class-end alert switched on? */
    fun endAlertsOn(): Boolean

    /** What is running now, asked of the timer's owner. */
    suspend fun refreshRunState()

    /** The timer started, paused or moved: plan again and re-evaluate. */
    fun onRunStateMaybeChanged()

    /** Stores the upcoming ends of the current run and returns the earliest, or null. */
    suspend fun planEnds(now: Long): Long?

    /** Announces the planned ends that have come due; true when something was announced. */
    suspend fun announceEnds(): Boolean

    /** A class task's window closed / its budget was spent. */
    suspend fun onClassClosed(ev: ClassClose)

    /** The class ends; true when an end's card is up afterwards. Call under the lock. */
    suspend fun evaluateEndLocked(): Boolean

    /** Pause on an end's card. */
    suspend fun pauseEnd(episode: String)

    /** Dismiss on an end's card. */
    suspend fun dismissEnd(episode: String)
}

/** Builds this folder's part. Called once, by the coordinator, so no other file names the class behind the switch. */
internal fun createClassEnds(s: WakeState): ClassEndSwitch = ClassEnds(s)
