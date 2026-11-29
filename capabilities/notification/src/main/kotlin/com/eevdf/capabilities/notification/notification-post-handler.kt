package com.eevdf.capabilities.notification

import android.app.NotificationManager
import android.content.Context
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.Topics

/**
 * The post half of this capability's bus wiring, next to
 * [NotificationCancelHandler]: subscribe to a request topic, do the one real
 * action, publish that it happened. Posting the same id again updates the
 * existing notification in place.
 */
class NotificationPostHandler(
    private val appContext: Context,
    private val bus: EventBus,
) {
    init {
        bus.subscribe(Topics.NOTIFICATION_POST_REQUESTED, CAPABILITY_ID) { content ->
            val notification = NotificationContentBuilder.build(appContext, content)
            val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            // Without the notification permission this is simply not shown; it never throws.
            nm.notify(content.id, notification)
            bus.publish(Topics.NOTIFICATION_POSTED, content.id, CAPABILITY_ID)
        }
    }

    private companion object {
        const val CAPABILITY_ID = "notification"
    }
}
