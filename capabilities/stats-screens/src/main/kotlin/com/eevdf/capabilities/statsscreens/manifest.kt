package com.eevdf.capabilities.statsscreens

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.eventbus.Topics
import com.eevdf.kernel.network.Address

object StatsScreensManifest : CapabilityManifest {
    override val capabilityId = "stats-screens"
    override val publishes: Set<Topic<*>> = emptySet()
    override val subscribes: Set<Topic<*>> = emptySet()
    override val calls: Set<Address> = setOf(
        Address("task-scheduling", "quota", "quota.read"),   // a socket: the card of quotas that are over or nearly
        Address("task-scheduling", "load", "load.read"),   // a socket: the load charts
    )

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // No-op: a read-only view over run-history and task-storage, reached
        // by Intent. Nothing depends on it, and it holds no state of its own.
    }
}
