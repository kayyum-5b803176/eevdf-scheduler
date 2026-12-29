package com.eevdf.capabilities.foregroundservice

import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Multicast
import com.eevdf.kernel.network.Multicasts
import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.eventbus.Topics

/**
 * Owns the Android foreground service and every startForeground()/stopForeground()
 * call, so features never write their own service for "stay alive". A feature
 * sends a claim (the `foreground.claim.start` endpoint) with plain-data
 * notification content and hears the outcome back (started / refused / stopped).
 *
 * A claim can also name a worker service to start once it is showing
 * (`ServiceLaunch`): the process becomes foreground first, so work that has to begin from the
 * background (a call arriving) is never subject to Android's background-start rules.
 *
 * Knows nothing about what any feature does while it is kept alive: no wake
 * locks, no alarms, no calls, no sync. It imports no other capability.
 * How a notification looks is the job of `notification`: it makes the finished one of each claim (`notification.create`, asked before the service
 * starts, so the service never waits), and it shows and cancels those of all claims but one. That one Android takes only from the service itself.
 */
object ForegroundServiceManifest : CapabilityManifest {
    override val capabilityId = "foreground-service"
    override val shortName = "foreground"

    override val publishes: Set<Topic<*>> = setOf(
        Topics.FOREGROUND_SERVICE_STARTED,
        Topics.FOREGROUND_SERVICE_STOPPED,
    )

    override val subscribes: Set<Topic<*>> = emptySet()
    // Claims are packet-network endpoints since 7.38.0, and critical: the alarm's expiry rides on them.
    override val serves: Set<Address> = setOf(
        Address("foreground-service", "claim.start"),   // keeps the app alive with this notification; the answer says whether Android allowed it
        Address("foreground-service", "claim.stop"),   // no longer needed
    )
    override val calls: Set<Address> = setOf(
        Address("notification", "create"),   // the finished notification of a claim
        Address("notification", "post"),     // the notifications of all claims but the one Android shows for the service itself
        Address("notification", "cancel"),
    )
    override val critical: Set<Address> = serves
    override val multicastPublishes: Set<Multicast> = setOf(Multicasts.SERVICE_CLAIM_CHANGED)   // Android refused one (7.80.4)

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // If unavailable, a start request is never answered: the feature simply
        // runs without background keep-alive (it works while the app is open,
        // exactly as before it asked), and a stop request leaves the service
        // running until the process ends.
    }
}
