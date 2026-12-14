package com.eevdf.kernel.network

import com.eevdf.kernel.eventbus.CapabilityManifest

/**
 * Who may send what, hop by hop, and who may serve what. Built once from the manifests, which are written at development; nothing
 * in the running app changes them. [OPEN] allows everything, for tests and for a bus that was given no manifests.
 *
 *  - the sender's switch lets a packet out only if its folder lists the address in `switchCalls`;
 *  - the sender's router lets it out only if the capability lists the address in `calls`;
 *  - a service may register only what it lists in `serves`.
 */
class AccessRules private constructor(
    private val enforcing: Boolean,
    private val switchCalls: Map<String, Map<String, Set<Address>>>,
    private val calls: Map<String, Set<Address>>,
    private val serves: Map<String, Set<Address>>,
) {
    /** May [node]'s switch let a packet for [to] out? */
    fun mayLeaveSwitch(node: Node, to: Address): Boolean =
        !enforcing || switchCalls[node.service]?.get(node.switch)?.contains(to) == true

    /** May the router of [service] let a packet for [to] out? */
    fun mayLeaveRouter(service: String, to: Address): Boolean = !enforcing || calls[service]?.contains(to) == true

    /** May the service named in [address] register it? */
    fun mayServe(address: Address): Boolean = !enforcing || serves[address.service]?.contains(address) == true

    companion object {
        val OPEN = AccessRules(false, emptyMap(), emptyMap(), emptyMap())

        fun fromManifests(manifests: List<CapabilityManifest>): AccessRules = AccessRules(
            enforcing = true,
            switchCalls = manifests.associate { it.capabilityId to it.switchCalls },
            calls = manifests.associate { it.capabilityId to it.calls },
            serves = manifests.associate { it.capabilityId to it.serves },
        )
    }
}
