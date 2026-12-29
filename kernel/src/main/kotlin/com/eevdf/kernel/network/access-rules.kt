package com.eevdf.kernel.network

import com.eevdf.kernel.eventbus.CapabilityManifest

/**
 * Who may send what, hop by hop, and who may serve what. Built once from the manifests, which are written at development; nothing
 * in the running app changes them. [OPEN] allows everything, for tests and for a bus that was given no manifests.
 *
 *  - the sender's switch lets a packet out only if its folder lists the address in `switchCalls`;
 *  - the sender's router lets it out only if the capability lists the address in `calls`;
 *  - a service may register only what it lists in `serves`, and join only the groups it lists in `joins`;
 *  - a group send is an ordinary send to a group address (`Address("group", …)`), so the sender lists that address in `calls` and `switchCalls`;
 *  - an address in any manifest's `critical` is tried even while its service is quarantined;
 *  - whoever offers a slot may send what is plugged into it ([Plug.call], 7.90.0);
 *  - a manifest's `profile` says how many packets its service handles at once and how many may wait (7.44.0).
 */
class AccessRules private constructor(
    private val enforcing: Boolean,
    private val switchCalls: Map<String, Map<String, Set<Address>>>,
    private val calls: Map<String, Set<Address>>,
    private val serves: Map<String, Set<Address>>,
    private val joins: Map<String, Set<Address>>,
    private val publishes: Map<String, Set<Multicast>>,
    private val subscribes: Map<String, Set<Multicast>>,
    private val critical: Set<Address>,
    private val profiles: Map<String, ResourceProfile>,
) {
    /** May [node]'s switch let a packet for [to] out? */
    fun mayLeaveSwitch(node: Node, to: Address): Boolean =
        !enforcing || switchCalls[node.service]?.get(node.switch)?.contains(to) == true

    /** May the router of [service] let a packet for [to] out? */
    fun mayLeaveRouter(service: String, to: Address): Boolean = !enforcing || calls[service]?.contains(to) == true

    /** May the service named in [address] register it? */
    fun mayServe(address: Address): Boolean = !enforcing || serves[address.service]?.contains(address) == true

    /** May [service] join the group address [group]? */
    fun mayJoin(service: String, group: Address): Boolean = !enforcing || joins[service]?.contains(group) == true

    /** May [service] send to the multicast address [group] (7.65.0)? Only its declared publisher may. */
    fun mayPublish(service: String, group: Multicast): Boolean = !enforcing || publishes[service]?.contains(group) == true

    /** May [service] join the multicast address [group] (7.65.0)? */
    fun maySubscribe(service: String, group: Multicast): Boolean = !enforcing || subscribes[service]?.contains(group) == true

    /** What [service] may use under load (7.44.0); the defaults when its manifest says nothing. */
    fun profile(service: String): ResourceProfile = profiles[service] ?: ResourceProfile()

    /** Is [address] one that is tried even while its service is quarantined? */
    fun isCritical(address: Address): Boolean = address in critical

    companion object {
        val OPEN = AccessRules(false, emptyMap(), emptyMap(), emptyMap(), emptyMap(), emptyMap(), emptyMap(), emptySet(), emptyMap())

        fun fromManifests(manifests: List<CapabilityManifest>): AccessRules = AccessRules(
            enforcing = true,
            switchCalls = manifests.associate { it.capabilityId to it.switchCalls },
            // A plug that sends a message brings the permission for it: the owner of the slot may send it, without naming it itself.
            calls = SlotBoard(manifests).let { board -> manifests.associate { m -> m.capabilityId to m.calls + m.slots.keys.flatMap { board.plugs(it) }.mapNotNull { it.call } } },
            serves = manifests.associate { it.capabilityId to it.serves },
            joins = manifests.associate { it.capabilityId to it.joins },
            publishes = manifests.associate { it.capabilityId to it.multicastPublishes },
            subscribes = manifests.associate { it.capabilityId to it.multicastSubscribes },
            critical = manifests.flatMap { it.critical }.toSet(),
            profiles = manifests.associate { it.capabilityId to it.profile },
        )
    }
}

/**
 * What one capability puts into a [CapabilityManifest.slots] of another (7.90.0): what the person sees, and what happens then. Either [call],
 * a message with no fields whose answer may hold `error` with a text for the person, or [opens], the class name of a page.
 */
class Plug(
    val slot: String,
    val label: String,
    /** A second line, where the slot shows one; for a button or a menu entry with a [call], what to say while it runs. */
    val detail: String = "",
    /** A drawable of the capability itself, where the slot shows one; 0 for none. */
    val icon: Int = 0,
    val call: Address? = null,
    val opens: String? = null,
) {
    init { require((call == null) != (opens == null)) { "The plug '$label' in $slot needs either call or opens." } }
}

/** Finds what is plugged in where. Built from the manifests, so it never changes while the app runs. */
class SlotBoard(private val manifests: List<CapabilityManifest>) {
    /** Everything plugged into [slot], by the name of the capability it comes from. */
    fun plugs(slot: String): List<Plug> = manifests.sortedBy { it.capabilityId }.flatMap { m -> m.plugs.filter { it.slot == slot } }
}
