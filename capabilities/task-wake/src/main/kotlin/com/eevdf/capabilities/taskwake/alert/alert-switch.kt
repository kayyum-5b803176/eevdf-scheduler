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
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.network.Port
import com.eevdf.kernel.network.Reply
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
 * The switch of the `alert/` folder (7.43.0): the wake card, the alert (ring, notification, wake lock) and the screens. It is the ONLY file of its folder that another folder, or the coordinator, may use; every call from outside passes through it (the packets it answers are in [AlertCalls]). The functions named `...Locked` must be called with the lock of [WakeState] held; the others take it themselves.
 */
internal interface AlertSwitch {
    /**
     * Puts [card] up as the one wake card (7.53.0). The card slot is `alert/`'s: it takes the card when the slot is empty, or when the
     * same card ([kind], [id]) is already there (its text is refreshed); anything else returns false and the sender keeps its wake pending
     * until the slot frees. Call under the lock.
     */
    suspend fun showCardLocked(kind: WakeCard, id: String, card: CardSpec): Boolean

    /** Which card holds the slot, or null when it is empty; read only. */
    fun slot(): WakeSlot?

    /** Does the card ([kind], [id]) hold the slot? */
    fun holds(kind: WakeCard, id: String): Boolean = slot() == WakeSlot(kind, id)

    /** Alerts once per [key]: the profile rings, and with the app closed the whole wake-the-device alert. Call under the lock. */
    suspend fun alertLocked(key: String, taskId: String, taskName: String, title: String, text: String, profile: String, pause: Boolean = false)

    /** The card that is up, or null; read only (the alert screen draws it). */
    fun current(): CardSpec?

    /** Takes the card ([kind], [id]) down and frees the slot; nothing happens when another card, or none, holds it. */
    suspend fun hideCardLocked(kind: WakeCard, id: String)

    /** Stops the ringing profile and the background alert, if any. */
    suspend fun stopAlertLocked()
}

/** Which folder's card holds the one card slot of the wake card (7.53.0). */
internal enum class WakeCard { SCHEDULED, CLASS_WAKE, CLASS_END }

/** The card that holds the slot: whose it is and which wake or end it is for. */
internal data class WakeSlot(val kind: WakeCard, val id: String)

/** Builds this folder's part. Called once, by the coordinator, so no other file names the class behind the switch. */
internal fun createAlertWakes(s: WakeState): AlertSwitch = AlertWakes(s)

/** Registers what this folder answers on the packet network (7.51.0). Called once, by the coordinator. */
internal fun serveAlert(s: WakeState) = AlertEndpoints(s).serve()

/**
 * What the other folders send to `alert/` (7.51.0), as packets with flat fields; the folder's switch file is the only place that names
 * them. A send that does not get through is logged and does not stop the caller: the notice is lost, nothing else.
 */
internal object AlertCalls {
    val POST_MISSED = Address("task-wake", "alert", "post-missed")        // {task, name, at}
    val POST_NOTICE = Address("task-wake", "alert", "post-notice")        // {task, title, text}
    val CANCEL_NOTICE = Address("task-wake", "alert", "cancel-notice")    // {task}
    val OPEN_PROMPT = Address("task-wake", "alert", "open-prompt")        // {task}
    val OPEN_STATE = Address("task-wake", "alert", "open-state")          // {task}
}

/** Sends [to] with [fields] and waits for its answer; a failure is written to the log (the event log shows the packet) and nothing else stops. */
internal suspend fun Port.tellAlert(to: Address, vararg fields: Pair<String, Any>) {
    val reply = call<Fields, Unit>(to, Fields.of(*fields))
    if (reply !is Reply.Ok<*>) Log.w("TaskWakeAlert", "$to did not get through: $reply")
}
