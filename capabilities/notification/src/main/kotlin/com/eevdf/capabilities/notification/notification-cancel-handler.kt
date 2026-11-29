package com.eevdf.capabilities.notification

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.Topics

/**
 * This capability's ONLY bus wiring — mirrors `sound`'s `SoundCueHandler`/
 * `vibration`'s `VibrationCueHandler` exactly: subscribe to a request topic,
 * do the one real action, publish that it happened. This is what gives
 * `notification` the same event-log visibility `sound`/`vibration` already
 * had — every cancel now shows up as a `notification.cancel-requested` /
 * `notification.cancelled` pair, not silently.
 *
 * Its post-side sibling is [NotificationPostHandler].
 */
class NotificationCancelHandler(
    private val appContext: Context,
    private val bus: EventBus,
) {
    init {
        bus.subscribe(Topics.NOTIFICATION_CANCEL_REQUESTED, CAPABILITY_ID) { notificationId ->
            NotificationManagerCompat.from(appContext).cancel(notificationId)
            bus.publish(Topics.NOTIFICATION_CANCELLED, notificationId, CAPABILITY_ID)
        }
    }

    private companion object {
        const val CAPABILITY_ID = "notification"
    }
}
