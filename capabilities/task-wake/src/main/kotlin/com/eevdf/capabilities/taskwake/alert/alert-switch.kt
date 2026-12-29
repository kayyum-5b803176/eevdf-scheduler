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
import com.eevdf.kernel.network.toFields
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
    /** Which card holds the slot, or null when it is empty; read only. */
    fun slot(): WakeSlot?

    /** Does the card ([kind], [id]) hold the slot? */
    fun holds(kind: WakeCard, id: String): Boolean = slot() == WakeSlot(kind, id)

    /** The card that is up, or null; read only (the alert screen draws it). */
    fun current(): CardSpec?
}

/** Which folder's card holds the one card slot of the wake card (7.53.0). */
internal enum class WakeCard { SCHEDULED, CLASS_WAKE, CLASS_END }

/** The card that holds the slot: whose it is and which wake or end it is for. */
internal data class WakeSlot(val kind: WakeCard, val id: String)

/** Builds this folder's part and registers what it answers on the packet network (7.51.0, 7.54.0). Called once, by the coordinator. */
internal fun createAlertWakes(s: WakeState): AlertSwitch = AlertWakes(s).also { AlertEndpoints(s, it).serve() }

/** What a `card.show` packet carries (7.54.0): whose card it is and the card itself, the same [CardSpec] the app already uses on `card.show`. */
internal class ShowCard(val kind: WakeCard, val id: String, val card: CardSpec) {
    /** What the Traffic row shows as the request. */
    override fun toString() = "$kind $id: ${card.title}"
}

/**
 * What the other folders send to `alert/` (7.51.0), as packets with flat fields; the folder's switch file is the only place that names
 * them. A send that does not get through is logged and does not stop the caller: the notice is lost, nothing else.
 */
internal object AlertCalls {
    val POST_MISSED = Address("task-wake", "alert", "missed.show")        // {task, name, at}
    val POST_NOTICE = Address("task-wake", "alert", "notice.show")        // {task, title, text}
    val CANCEL_NOTICE = Address("task-wake", "alert", "notice.hide")    // {task}
    val OPEN_PROMPT = Address("task-wake", "alert", "prompt.show")        // {task}
    val OPEN_STATE = Address("task-wake", "alert", "state.show")          // {task}

    // 7.54.0: the card slot and the ring, which the other folders used to call directly.
    val SHOW_CARD = Address("task-wake", "alert", "card.show")            // ShowCard → true when shown (false: another card holds the place)
    val HIDE_CARD = Address("task-wake", "alert", "card.hide")            // {kind, id}
    val RING_WAKE = Address("task-wake", "alert", "ring.start")            // {key, task, name, title, text, profile, pause}
    val STOP = Address("task-wake", "alert", "ring.stop")                      // {}

    /** A ring asks three questions of other capabilities (one second each) and claims the foreground service; this leaves room for them. */
    const val RING_TIMEOUT_MS = 10_000L
}

/** Sends [to] with [fields] and waits for its answer; a failure is written to the log (the bus log shows the packet) and nothing else stops. */
internal suspend fun Port.tellAlert(to: Address, vararg fields: Pair<String, Any>) = tellAlertWithin(to, AlertCalls.RING_TIMEOUT_MS, *fields)

/** [tellAlert] with its own time limit. */
internal suspend fun Port.tellAlertWithin(to: Address, millis: Long, vararg fields: Pair<String, Any>) {
    val reply = call<Fields, Unit>(to, Fields.of(*fields), millis)
    if (reply !is Reply.Ok<*>) Log.w("TaskWakeAlert", "$to did not get through: $reply")
}

/** Shows [content]; a failure is written to the log. The bus log shows the packet. */
internal suspend fun Port.postNotice(content: NotificationContent) {
    val reply = call<Fields, Unit>(WakeIds.NOTIFICATION_POST, content.toFields())
    if (reply !is Reply.Ok<*>) Log.w("TaskWakeAlert", "notice ${content.id} did not get through: $reply")
}

/** Puts the card up; true when it is shown (or refreshed), false when another card holds the place or the packet did not get through. */
internal suspend fun Port.showCard(kind: WakeCard, id: String, card: CardSpec): Boolean {
    val reply = call<ShowCard, Boolean>(AlertCalls.SHOW_CARD, ShowCard(kind, id, card))
    if (reply !is Reply.Ok<*>) Log.w("TaskWakeAlert", "${AlertCalls.SHOW_CARD} did not get through: $reply")
    return reply.orNull() == true
}

/** Takes the card down; nothing happens when another card, or none, holds the slot. */
internal suspend fun Port.hideCard(kind: WakeCard, id: String) = tellAlert(AlertCalls.HIDE_CARD, "kind" to kind.name, "id" to id)

/** Stops the ringing profile and the background alert, if any. */
internal suspend fun Port.stopAlert() = tellAlert(AlertCalls.STOP)

/** Alerts once per [key]: the profile rings, and with the app closed the whole wake-the-device alert. */
internal suspend fun Port.ringWake(key: String, taskId: String, taskName: String, title: String, text: String, profile: String, pause: Boolean = false) =
    tellAlert(
        AlertCalls.RING_WAKE, "key" to key, "task" to taskId, "name" to taskName, "title" to title, "text" to text, "profile" to profile, "pause" to pause,
    )
