package com.eevdf.capabilities.taskwake

import android.content.Intent
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Node

/**
 * What the `alert/` folder answers on the packet network (7.51.0): the notices of a wake and the two dialogs. The other folders say what
 * they want with flat [Fields] (see [AlertCalls]); the notification's content and the Intent are built here, so none of them knows
 * either. None of these takes the [WakeState] lock, so a caller holding it can send them safely. The card slot and the ring (7.54.0) are
 * here too: the other folders ask for them with a packet instead of calling `alert-wakes.kt`. Registered by [createAlertWakes].
 */
internal class AlertEndpoints(private val s: WakeState, private val alert: AlertWakes) {

    private val port = s.net.port(Node("task-wake", "alert", "alert-endpoints.kt"))

    fun serve() {
        // ShowCard: puts the card up when the slot is free, or refreshes it for its own holder; answers false when another card holds it.
        s.net.serve(AlertCalls.SHOW_CARD, "alert-endpoints.kt", EndpointHandler<ShowCard, Boolean> { r ->
            alert.showCardLocked(r.kind, r.id, r.card)
        })
        // {kind, id}: takes that card down; nothing when another card, or none, holds the slot.
        s.net.serve(AlertCalls.HIDE_CARD, "alert-endpoints.kt", EndpointHandler<Fields, Unit> { f ->
            alert.hideCardLocked(WakeCard.valueOf(f.string("kind")), f.string("id"))
        })
        // {key, task, name, title, text, profile, pause}: alerts once per key.
        s.net.serve(AlertCalls.RING_WAKE, "alert-endpoints.kt", EndpointHandler<Fields, Unit> { f ->
            alert.alertLocked(f.string("key"), f.string("task"), f.string("name"), f.string("title"), f.string("text"), f.string("profile"), f.boolean("pause"))
        })
        // {}: stops the ringing profile and the background alert, if any.
        s.net.serve(AlertCalls.STOP, "alert-endpoints.kt", EndpointHandler<Fields, Unit> { _ ->
            alert.stopAlertLocked()
        })
        // {task, name, at}: the silent "Missed wake" notice.
        s.net.serve(AlertCalls.POST_MISSED, "alert-endpoints.kt", EndpointHandler<Fields, Unit> { f ->
            port.postNotice(WakeNotificationContent.missed(f.string("task"), f.string("name"), f.long("at")))
        })
        // {task, title, text}: a plain notice about a wake.
        s.net.serve(AlertCalls.POST_NOTICE, "alert-endpoints.kt", EndpointHandler<Fields, Unit> { f ->
            port.postNotice(WakeNotificationContent.notice(f.string("task"), f.string("title"), f.string("text")))
        })
        // {task}: takes a wake's notification away. Safe if there is none.
        s.net.serve(AlertCalls.CANCEL_NOTICE, "alert-endpoints.kt", EndpointHandler<Fields, Unit> { f ->
            port.tellAlert(WakeIds.NOTIFICATION_CANCEL, "id" to WakeNotificationContent.idOf(f.string("task")))
        })
        // {task}: opens the screen that sets a wake.
        s.net.serve(AlertCalls.OPEN_PROMPT, "alert-endpoints.kt", EndpointHandler<Fields, Unit> { f ->
            startHost(WakeHostActivity.MODE_PROMPT, f.string("task"))
        })
        // {task}: opens the screen that shows a wake's state.
        s.net.serve(AlertCalls.OPEN_STATE, "alert-endpoints.kt", EndpointHandler<Fields, Unit> { f ->
            startHost(WakeHostActivity.MODE_STATE, f.string("task"))
        })
    }

    private fun startHost(mode: String, taskId: String) {
        s.appContext.startActivity(
            Intent(s.appContext, WakeHostActivity::class.java).apply {
                putExtra(WakeHostActivity.EXTRA_MODE, mode)
                putExtra(WakeHostActivity.EXTRA_TASK_ID, taskId)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    }
}
