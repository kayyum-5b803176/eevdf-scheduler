package com.eevdf.capabilities.runhistory

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Multicast
import com.eevdf.kernel.network.Multicasts

object RunHistoryManifest : CapabilityManifest {
    override val capabilityId = "run-history"
    override val publishes: Set<Topic<*>> = emptySet()
    override val shortName = "history"
    override val subscribes: Set<Topic<*>> = emptySet()
    override val serves: Set<Address> = setOf(
        Address("run-history", "task.changed"),   // hears that tasks were saved (7.78.6)
    )
    override val multicastSubscribes: Set<Multicast> = setOf(Multicasts.TASK_CHANGED)

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // A missed task.changed message means that one run isn't logged to
        // history — stats-screens shows an incomplete picture until the
        // next successful save, but nothing else in the app depends on
        // run-history synchronously, so there's no cascading failure.
    }
}
