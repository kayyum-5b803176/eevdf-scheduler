package com.eevdf.capabilities.timelinescreen

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.network.Address

object TimelineScreenManifest : CapabilityManifest {
    override val capabilityId = "timeline-screen"
    override val publishes: Set<Topic<*>> = emptySet()
    override val subscribes: Set<Topic<*>> = emptySet()
    override val calls: Set<Address> = setOf(Address("task-storage", "timeline.read"))

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // No-op: a read-only page, opened from the main menu. Nothing depends on it.
    }
}
