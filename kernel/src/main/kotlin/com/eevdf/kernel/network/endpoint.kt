package com.eevdf.kernel.network

/**
 * Where a packet goes (7.39.0): a service (a capability's folder, its router, whose file is `manifest.kt`), an optional switch (a real
 * sub-folder of that capability, whose file is `<switch>-switch.kt`) and an endpoint (one named thing that service does). The two-part
 * form is for a destination in the capability's own top folder, which has no switch. The sender writes only this address; the hops in
 * between are the network's job, and a stopped packet is reported by the real files it reached.
 */
data class Address(val service: String, val switch: String, val endpoint: String) {
    constructor(service: String, endpoint: String) : this(service, "", endpoint)

    override fun toString() = if (switch.isEmpty()) "$service/$endpoint" else "$service/$switch/$endpoint"
}

/**
 * A sender (7.39.0): the source file ([name], for example `alarm-sync.kt`) of a capability. A file in a real sub-folder names that
 * folder as its [switch] and its packets leave by that folder's switch file first; a file in the capability's top folder has none and
 * leaves straight by the capability's router. Either way the file only says where it is; where the packet goes is the address.
 */
data class Node(val service: String, val switch: String, val name: String) {
    constructor(service: String, name: String) : this(service, "", name)

    override fun toString() = if (switch.isEmpty()) "$service/$name" else "$service/$switch/$name"
}

/** Where a packet stands at one hop. [ENTERED] on the last hop means it went in and never came out: lost there. */
enum class HopState { ENTERED, PASSED, STOPPED, FAILED }

/** One hop a packet reached. */
class Hop(val name: String, @Volatile var state: HopState = HopState.ENTERED, val isEndpoint: Boolean = false)

/**
 * Every hop one packet reached, in order, with how it left each (7.34.0). Each hop notes "entered" when the packet arrives and
 * "passed" when it hands it on; a hop that refuses it is [HopState.STOPPED], an endpoint that throws is [HopState.FAILED], and a hop
 * the packet entered but never left is where it was lost ([lostAt]) — for example an endpoint that never answered.
 */
class Trace(val packetId: Long) {
    private val steps = java.util.concurrent.CopyOnWriteArrayList<Hop>()
    val hops: List<Hop> get() = steps

    /** The packet arrives at [name]; the hop before it, if it was still holding the packet, has handed it on. */
    internal fun enter(name: String, endpoint: Boolean = false) {
        steps.lastOrNull()?.takeIf { it.state == HopState.ENTERED }?.state = HopState.PASSED
        steps.add(Hop(name, isEndpoint = endpoint))
    }

    /** A copy of the hops so far, for one receiver of a group send: they share the sender's first hops and then go their own ways. */
    internal fun fork(): Trace = Trace(packetId).also { copy -> steps.forEach { copy.steps.add(Hop(it.name, it.state, it.isEndpoint)) } }

    internal fun passed() = mark(HopState.PASSED)
    internal fun stopped() = mark(HopState.STOPPED)
    internal fun failed() = mark(HopState.FAILED)

    private fun mark(state: HopState) { steps.lastOrNull()?.state = state }

    /** The hop the packet entered and never left, or null when every hop either passed it on or ended it on purpose. */
    val lostAt: String? get() = steps.lastOrNull()?.takeIf { it.state == HopState.ENTERED }?.name

    /** The hop that refused or failed the packet, or null. */
    val stoppedAt: Hop? get() = steps.lastOrNull()?.takeIf { it.state == HopState.STOPPED || it.state == HopState.FAILED }

    /** Text for the event log: one line per hop, `✓` passed, `✗` stopped or failed, `●` lost. */
    fun render(): String {
        if (steps.isNotEmpty() && steps.all { it.state == HopState.PASSED }) return "packet #$packetId  all ${steps.size} hops passed"
        return "packet #$packetId\n" + steps.joinToString("\n") { hop ->
            when (hop.state) {
                HopState.PASSED -> "  ✓ ${hop.name}"
                HopState.STOPPED -> "  ✗ ${hop.name}  STOPPED"
                HopState.FAILED -> "  ✗ ${hop.name}  FAILED"
                HopState.ENTERED -> "  ● ${hop.name}  LOST"
            }
        }
    }

    companion object {
        /** The trace of a reply that was never sent through the network (none). */
        val NONE = Trace(-1)
    }
}

/**
 * What a [Port.call] got back. Every way a call can end is a distinct value, so a caller never has to guess from a null, and every
 * reply carries the [trace] of the hops the packet went through (empty only for a reply built by hand).
 */
sealed class Reply<out T> {
    /** The hops this packet reached and where it ended; set by the network, never part of the reply's equality. */
    var trace: Trace = Trace.NONE
        internal set

    /** The endpoint answered with [value]. */
    data class Ok<out T>(val value: T) : Reply<T>()

    /** Nothing is registered at the address; [at] is the hop that found out (for example `core` or `switch:task-storage/call-switch`). */
    data class NoRoute(val at: String) : Reply<Nothing>()

    /** A hop refused the packet: [by] is the switch or router whose rule it broke (the manifest does not declare the address). */
    data class Denied(val by: String) : Reply<Nothing>()

    /** The destination router found its service quarantined by the supervisor; [at] names that router. */
    data class Unavailable(val at: String) : Reply<Nothing>()

    /** The endpoint did not answer within [afterMillis]; the trace's [Trace.lostAt] says where the packet was last seen. */
    data class TimedOut(val afterMillis: Long) : Reply<Nothing>()

    /** The endpoint threw; [reason] is its message. */
    data class Failed(val reason: String) : Reply<Nothing>()

    /**
     * The destination service is at its limit (7.44.0): its [ResourceProfile] allows only so many packets at once and so many
     * waiting, and this one did not fit (or waited its whole time). [at] names the router that refused it. The endpoint never saw
     * the packet and the service is not blamed (no quarantine), so the sender can retry later, skip, or use its cached value.
     */
    data class Busy(val at: String) : Reply<Nothing>()

    /** The answer, or null for every other ending. */
    fun orNull(): T? = (this as? Ok<T>)?.value
}

/** What a service runs when a packet reaches one of its endpoints. */
fun interface EndpointHandler<Req, Res> {
    suspend fun handle(request: Req): Res
}

/**
 * What [Port.post] hands back at once (7.35.0): the packet's live [trace] and, when the sender wants it, the final reply. The sender
 * can look at [accepted] (the core took it) and [delivered] (it reached the endpoint) without waiting, or [await] the ending.
 */
class Receipt<Res> internal constructor(val trace: Trace, private val result: kotlinx.coroutines.Deferred<Reply<Res>>) {
    /** The packet got out of the sender: it reached the core, or (inside one capability) the endpoint. */
    val accepted: Boolean get() = trace.hops.any { it.name == "core" || it.isEndpoint }

    /** The packet reached the endpoint (it was handed to the service's code). */
    val delivered: Boolean get() = trace.hops.any { it.isEndpoint }

    /** The packet has ended, one way or another. */
    val done: Boolean get() = result.isCompleted

    /** Waits for the ending and returns it, with its trace. */
    suspend fun await(): Reply<Res> = result.await()
}

/** What one member of a group did with a group send: [reply] is `Ok` when it handled it, otherwise how and where it did not (see its trace). */
class Delivery(val member: Address, val reply: Reply<Unit>)

/**
 * The result of one group send ([Port.broadcast]): every member's own [Delivery], so one failed receiver can never hide behind the
 * ones that worked. [refused] is set when the sender's own switch or router stopped the packet, so nobody was tried.
 */
class Broadcast(val group: Address, val packetId: Long, val refused: Reply<Nothing>?, val deliveries: List<Delivery>) {
    /** Members that handled it. */
    val handled: List<Delivery> get() = deliveries.filter { it.reply is Reply.Ok }

    /** Members that did not: refused, no route, unavailable, failed, or lost (see each reply's trace). */
    val missed: List<Delivery> get() = deliveries.filter { it.reply !is Reply.Ok }

    /** Every member handled it, and the sender was not refused. (A group with no members trivially counts.) */
    val allHandled: Boolean get() = refused == null && missed.isEmpty()
}
