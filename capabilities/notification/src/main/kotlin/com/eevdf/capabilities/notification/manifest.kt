package com.eevdf.capabilities.notification

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Priority
import com.eevdf.kernel.network.ResourceProfile

/**
 * The ONLY capability that touches the platform notification API. Everything else asks over the bus with plain data: `notification.post`
 * shows one or replaces it, `notification.cancel` takes it away, `notification.read` tells whether it is there. The answer says that it was done (bus v2 since 7.94.0).
 *
 * Purely mechanical: knows nothing about alarms, tasks, sound/vibration, or
 * any suppress/exclude-app decision — that logic lives with whichever
 * capability needs to make it (see alarm-ringer's `AlarmNotificationPolicy`).
 * It turns [NotificationContent] into a platform notification (channel, icon,
 * PendingIntent) in [NotificationContentBuilder] and posts it.
 *
 * One notification it never shows: the one a foreground service holds. Android takes that only from the service itself, so `foreground-service`
 * asks for the finished one with `notification.create` (7.94.2) and shows it. Whoever shows a notification takes it away.
 *
 * Still unused, left in place until a separate clean-up:
 * [BannerNotificationBuilder] and [FullScreenNotificationBuilder] (the old
 * `Notification`-typed builders) — nothing calls them.
 */
object NotificationManifest : CapabilityManifest {
    override val capabilityId = "notification"
    override val shortName = "notification"
    override val publishes: Set<Topic<*>> = emptySet()
    override val subscribes: Set<Topic<*>> = emptySet()

    override val serves: Set<Address> = setOf(
        Address("notification", "create"),   // makes a finished notification and gives it back, for the foreground service to show
        Address("notification", "post"),     // shows a notification, or replaces the one with the same id
        Address("notification", "cancel"),   // takes the notification with this id away, or all of them
        Address("notification", "read"),     // tells whether this notification is showing, and whether the phone allows it
    )
    // A wake rings with its notice or not at all, and this is the way when Android refuses the service: never queued, tried even after failures.
    override val critical: Set<Address> = serves
    override val profile = ResourceProfile(priority = Priority.CRITICAL)

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // If unavailable: a requested post never appears (the requester's own
        // work is unaffected) and a requested cancel never happens, so a stale
        // notification could linger until the user dismisses it manually.
        // A claim on the foreground service is refused, because there is no notification for it.
    }
}
