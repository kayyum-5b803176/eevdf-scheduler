package com.eevdf.kernel.network

import com.eevdf.kernel.eventbus.CapabilityManifest
import java.io.InputStream
import java.io.OutputStream

/**
 * Who may send what, hop by hop, and who may serve what. Built once from the manifests, which are written at development; nothing
 * in the running app changes them. [OPEN] allows everything, for tests and for a bus that was given no manifests.
 *
 *  - the sender's switch lets a packet out only if its folder lists the address in `switchCalls`;
 *  - the sender's router lets it out only if the capability lists the address in `calls`;
 *  - a service may register only what it lists in `serves`, and join only the groups it lists in `joins`;
 *  - a group send is an ordinary send to a group address (`Address("group", …)`), so the sender lists that address in `calls` and `switchCalls`;
 *  - an address in any manifest's `critical` is tried even while its service is quarantined;
 *  - whoever offers a slot may send what is plugged into it, from any of its folders ([SlotBoard.opened], 7.90.0);
 *  - a manifest's `profile` says how many packets its service handles at once and how many may wait (7.44.0).
 */
class AccessRules private constructor(
    private val enforcing: Boolean,
    private val switchCalls: Map<String, Map<String, Set<Address>>>,
    private val calls: Map<String, Set<Address>>,
    private val opened: Map<String, Set<Address>>,
    private val serves: Map<String, Set<Address>>,
    private val joins: Map<String, Set<Address>>,
    private val publishes: Map<String, Set<Multicast>>,
    private val subscribes: Map<String, Set<Multicast>>,
    private val critical: Set<Address>,
    private val profiles: Map<String, ResourceProfile>,
) {
    /** May [node]'s switch let a packet for [to] out? */
    fun mayLeaveSwitch(node: Node, to: Address): Boolean =
        !enforcing || switchCalls[node.service]?.get(node.switch)?.contains(to) == true || opened[node.service]?.contains(to) == true

    /** May the router of [service] let a packet for [to] out? */
    fun mayLeaveRouter(service: String, to: Address): Boolean = !enforcing || calls[service]?.contains(to) == true || opened[service]?.contains(to) == true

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
        val OPEN = AccessRules(false, emptyMap(), emptyMap(), emptyMap(), emptyMap(), emptyMap(), emptyMap(), emptyMap(), emptySet(), emptyMap())

        fun fromManifests(manifests: List<CapabilityManifest>): AccessRules = AccessRules(
            enforcing = true,
            switchCalls = manifests.associate { it.capabilityId to it.switchCalls },
            calls = manifests.associate { it.capabilityId to it.calls },
            // A plug brings the permission for its messages: the owner of the slot may send them, without naming them itself.
            opened = SlotBoard(manifests).let { board -> manifests.associate { it.capabilityId to board.opened(it) } },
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
 * What one capability puts into a [CapabilityManifest.slots] of another (7.90.0): what the person sees, and what happens then. One of
 *  - [call], a message with no fields whose answer may hold `error` with a text for the person;
 *  - [opens], the class name of a page;
 *  - [answers], its own id, for a slot that asks for commands ([CapabilityManifest.slotCalls]): it answers every one of them.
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
    val answers: String? = null,
) {
    init { require(listOfNotNull(call, opens, answers).size == 1) { "The plug '$label' in $slot needs one of call, opens and answers." } }
}

/** Finds what is plugged in where. Built from the manifests, so it never changes while the app runs. */
class SlotBoard(private val manifests: List<CapabilityManifest>) {
    /** Everything plugged into [slot], by the name of the capability it comes from. */
    fun plugs(slot: String): List<Plug> = manifests.sortedBy { it.capabilityId }.flatMap { m -> m.plugs.filter { it.slot == slot } }

    /** The messages that [owner] may send because of what is plugged into its slots. */
    fun opened(owner: CapabilityManifest): Set<Address> = owner.slots.keys.flatMap { slot ->
        plugs(slot).flatMap { plug -> listOfNotNull(plug.call) + (plug.answers?.let { id -> owner.slotCalls[slot].orEmpty().map { Address(id, it) } }.orEmpty()) }
    }.toSet()
}

/** The bytes of one open connection. [close] may be called from any thread and ends it on both sides. */
class Connection(val input: InputStream, val output: OutputStream, private val onClose: () -> Unit) {
    fun close() = onClose()
}

/**
 * Handed to the app by every capability that serves `connection.start` (7.91.0), because a stream is the one thing that no message can carry.
 * [open] gives connection number `id`, once: the caller owns it from then on and closes it. Null when it is gone.
 */
interface ConnectionSource {
    /** The capability's id. */
    val owner: String
    fun open(id: Long): Connection?
}
