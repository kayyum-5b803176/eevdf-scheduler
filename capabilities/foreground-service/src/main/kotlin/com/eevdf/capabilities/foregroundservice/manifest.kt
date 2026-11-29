package com.eevdf.capabilities.foregroundservice

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.eventbus.Topics

/**
 * Owns the Android foreground service and every startForeground()/stopForeground()
 * call, so features never write their own service for "stay alive". A feature
 * publishes a claim ([Topics.FOREGROUND_SERVICE_START_REQUESTED]) with plain-data
 * notification content and hears the outcome back (started / refused / stopped).
 *
 * A claim can also name a worker service to start once it is showing
 * (`ServiceLaunch`): the process becomes foreground first, so work that has to begin from the
 * background (a call arriving) is never subject to Android's background-start rules.
 *
 * Knows nothing about what any feature does while it is kept alive: no wake
 * locks, no alarms, no calls, no sync. Platform notification work is asked of
 * `notification`: the finished `Notification` for the service's own slot is
 * built by a direct call (it cannot cross the bus), every other claim's
 * notification and every cancel goes over the bus.
 */
object ForegroundServiceManifest : CapabilityManifest {
    override val capabilityId = "foreground-service"

    override val publishes: Set<Topic<*>> = setOf(
        Topics.FOREGROUND_SERVICE_STARTED,
        Topics.FOREGROUND_SERVICE_STOPPED,
        Topics.FOREGROUND_SERVICE_REFUSED,
        Topics.NOTIFICATION_POST_REQUESTED,
        Topics.NOTIFICATION_CANCEL_REQUESTED,
    )

    override val subscribes: Set<Topic<*>> = setOf(
        Topics.FOREGROUND_SERVICE_START_REQUESTED,
        Topics.FOREGROUND_SERVICE_STOP_REQUESTED,
    )

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // If unavailable, a start request is never answered: the feature simply
        // runs without background keep-alive (it works while the app is open,
        // exactly as before it asked), and a stop request leaves the service
        // running until the process ends.
    }
}
