package com.eevdf.capabilities.notification

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.eventbus.Topics

/**
 * The ONLY capability that touches the platform notification API. Everything
 * else asks over the bus, with plain data, and hears the result back:
 *
 *   notification.post-requested   (NotificationContent)  → notification.posted (id)
 *   notification.cancel-requested (id)                   → notification.cancelled (id)
 *
 * Purely mechanical: knows nothing about alarms, tasks, sound/vibration, or
 * any suppress/exclude-app decision — that logic lives with whichever
 * capability needs to make it (see alarm-ringer's `AlarmNotificationPolicy`).
 * It turns [NotificationContent] into a platform notification (channel, icon,
 * PendingIntent) in [NotificationContentBuilder] and posts it.
 *
 * One seam cannot be a bus message: a foreground service must hand
 * `startForeground()` a real `Notification` object, in-process. The
 * `foreground-service` capability declares an interface for it
 * (`ForegroundNotificationFactory`) and the composition layer answers it with
 * [NotificationContentBuilder.build] — build only, never post; the platform
 * call stays in the one service that Android requires to make it. Neither
 * capability imports the other.
 *
 * Still unused, left in place until a separate clean-up:
 * [BannerNotificationBuilder] and [FullScreenNotificationBuilder] (the old
 * `Notification`-typed builders) — nothing calls them.
 */
object NotificationManifest : CapabilityManifest {
    override val capabilityId = "notification"
    override val publishes: Set<Topic<*>> = setOf(
        Topics.NOTIFICATION_CANCELLED,
        Topics.NOTIFICATION_POSTED,
    )
    override val subscribes: Set<Topic<*>> = setOf(
        Topics.NOTIFICATION_CANCEL_REQUESTED,
        Topics.NOTIFICATION_POST_REQUESTED,
    )

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // If unavailable: a requested post never appears (the requester's own
        // work is unaffected) and a requested cancel never happens, so a stale
        // notification could linger until the user dismisses it manually.
        // A notification that a foreground service holds is built through the
        // composition layer's factory, not over the bus, so it does not depend on this.
    }
}
