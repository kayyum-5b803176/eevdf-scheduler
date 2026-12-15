package com.eevdf.capabilities.taskwake

import android.content.Intent
import com.eevdf.kernel.eventbus.Topics
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields

/**
 * What the `alert/` folder answers on the packet network (7.51.0): the notices of a wake and the two dialogs. The other folders say what
 * they want with flat [Fields] (see [AlertCalls]); the notification's content and the Intent are built here, so none of them knows
 * either. None of these takes the [WakeState] lock, so a caller holding it can send them safely. Registered through [serveAlert].
 */
internal class AlertEndpoints(private val s: WakeState) {

    fun serve() {
        // {task, name, at}: the silent "Missed wake" notice.
        s.net.serve(AlertCalls.POST_MISSED, "alert-endpoints.kt", EndpointHandler<Fields, Unit> { f ->
            post(WakeNotificationContent.missed(f.string("task"), f.string("name"), f.long("at")))
        })
        // {task, title, text}: a plain notice about a wake.
        s.net.serve(AlertCalls.POST_NOTICE, "alert-endpoints.kt", EndpointHandler<Fields, Unit> { f ->
            post(WakeNotificationContent.notice(f.string("task"), f.string("title"), f.string("text")))
        })
        // {task}: takes a wake's notification away. Safe if there is none.
        s.net.serve(AlertCalls.CANCEL_NOTICE, "alert-endpoints.kt", EndpointHandler<Fields, Unit> { f ->
            s.bus.publish(Topics.NOTIFICATION_CANCEL_REQUESTED, WakeNotificationContent.idOf(f.string("task")), WakeIds.CAPABILITY_ID)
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

    private suspend fun post(content: com.eevdf.kernel.eventbus.NotificationContent) {
        s.bus.publish(Topics.NOTIFICATION_POST_REQUESTED, content, WakeIds.CAPABILITY_ID)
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
