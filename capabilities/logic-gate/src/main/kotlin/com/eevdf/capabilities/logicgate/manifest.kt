package com.eevdf.capabilities.logicgate

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.network.Address

/** Joins what many features say about one thing into one answer. It knows none of the features. */
object LogicGateManifest : CapabilityManifest {
    override val capabilityId = "logic-gate"
    override val shortName = "gate"
    override val publishes: Set<Topic<*>> = emptySet()
    override val subscribes: Set<Topic<*>> = emptySet()
    override val slots: Map<String, String> = mapOf("gate.hidden" to "a reason why tasks are hidden")
    override val serves: Set<Address> = setOf(Address("logic-gate", "hidden.read"))   // a socket: which tasks are hidden, and who says so
    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // If unavailable: all tasks are shown, and no order is stored.
    }
}
