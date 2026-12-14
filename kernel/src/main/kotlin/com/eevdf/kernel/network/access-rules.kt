package com.eevdf.kernel.network

import com.eevdf.kernel.eventbus.CapabilityManifest

/**
 * Who may call what, and who may serve what. Built once from the manifests (`calls` and `serves`), which are written at
 * development; nothing in the running app changes them. [OPEN] allows everything, for tests and for a bus that was given no manifests.
 */
class AccessRules private constructor(
    private val enforcing: Boolean,
    private val calls: Map<String, Set<Address>>,
    private val serves: Map<String, Set<Address>>,
) {
    /** May the service [from] send to [to]? A sender with no manifest may not. */
    fun mayCall(from: String, to: Address): Boolean = !enforcing || calls[from]?.contains(to) == true

    /** May the service named in [address] register it? */
    fun mayServe(address: Address): Boolean = !enforcing || serves[address.service]?.contains(address) == true

    companion object {
        val OPEN = AccessRules(false, emptyMap(), emptyMap())

        fun fromManifests(manifests: List<CapabilityManifest>): AccessRules = AccessRules(
            enforcing = true,
            calls = manifests.associate { it.capabilityId to it.calls },
            serves = manifests.associate { it.capabilityId to it.serves },
        )
    }
}
