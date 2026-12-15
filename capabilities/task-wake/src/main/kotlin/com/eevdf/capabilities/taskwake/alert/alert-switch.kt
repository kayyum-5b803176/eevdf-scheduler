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
 * The switch of the `alert/` folder (7.43.0): the wake card, the alert (ring, notification, wake lock) and the screens. It is the ONLY file of its folder that another folder, or the coordinator, may use; every call from outside passes through it. The functions named `...Locked` must be called with the lock of [WakeState] held; the others take it themselves.
 */
internal interface AlertSwitch {
    /** Publishes [card] as the one wake card. */
    suspend fun showCardLocked(card: CardSpec)

    /** Alerts once per [key]: the profile rings, and with the app closed the whole wake-the-device alert. Call under the lock. */
    suspend fun alertLocked(key: String, taskId: String, taskName: String, title: String, text: String, profile: String, pause: Boolean = false)

    /** Takes the wake card down. */
    suspend fun hideCardLocked()

    /** Stops the ringing profile and the background alert, if any. */
    suspend fun stopAlertLocked()

    /** The silent "Missed wake" notice. */
    suspend fun postMissed(taskId: String, taskName: String, targetEpochMs: Long)

    /** A plain notice about a wake. */
    suspend fun postNotice(taskId: String, title: String, text: String)

    /** Takes a wake's notification away. */
    suspend fun cancelNotification(taskId: String)

    /** Opens the screen that sets a wake. */
    fun startPromptHost(taskId: String)

    /** Opens the screen that shows a wake's state. */
    fun startStateHost(taskId: String)
}

/** Builds this folder's part. Called once, by the coordinator, so no other file names the class behind the switch. */
internal fun createAlertWakes(s: WakeState): AlertSwitch = AlertWakes(s)
