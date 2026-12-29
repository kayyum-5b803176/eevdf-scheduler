package com.eevdf.capabilities.notification

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Priority
import com.eevdf.kernel.network.ResourceProfile

/**
 * The ONLY capability that touches the platform notification API. Everything else asks over the bus with plain data: `notification.post`
 * shows one or replaces it, `notification.cancel` takes it away. The answer says that it was done (bus v2 since 7.94.0).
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
    override val shortName = "notification"
    override val publishes: Set<Topic<*>> = emptySet()
    override val subscribes: Set<Topic<*>> = emptySet()

    override val serves: Set<Address> = setOf(
        Address("notification", "post"),     // shows a notification, or replaces the one with the same id
        Address("notification", "cancel"),   // takes the notification with this id away
    )
    // A wake rings with its notice or not at all, and this is the way when Android refuses the service: never queued, tried even after failures.
    override val critical: Set<Address> = serves
    override val profile = ResourceProfile(priority = Priority.CRITICAL)

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // If unavailable: a requested post never appears (the requester's own
        // work is unaffected) and a requested cancel never happens, so a stale
        // notification could linger until the user dismisses it manually.
        // A notification that a foreground service holds is built through the
        // composition layer's factory, not over the bus, so it does not depend on this.
    }
}
