package com.eevdf.kernel.network

/**
 * Where a packet goes: a service (a capability's id, the router), a switch inside it (a folder of the capability) and an endpoint
 * (one named thing that service does). Names, never file paths or class names, so a sender depends on a name and not on a file.
 */
data class Address(val service: String, val switch: String, val endpoint: String) {
    override fun toString() = "$service/$switch/$endpoint"
}

/**
 * A sender: the file (a [name]) inside a folder's switch inside a capability's router. A packet leaves the node through its
 * switch, then its router, then the core. The names are the sender's own and are declared in its manifest (`switchCalls`).
 */
data class Node(val service: String, val switch: String, val name: String) {
    override fun toString() = "$service/$switch/$name"
}

/** What a [Port.call] got back. Every way a call can end is a distinct value, so a caller never has to guess from a null. */
sealed interface Reply<out T> {
    /** The endpoint answered with [value]. */
    data class Ok<out T>(val value: T) : Reply<T>

    /** Nothing is registered at the address; [at] is the hop that found out (for example `core` or `switch:task-storage/call-switch`). */
    data class NoRoute(val at: String) : Reply<Nothing>

    /** A hop refused the packet: [by] is the switch or router whose rule it broke (the manifest does not declare the address). */
    data class Denied(val by: String) : Reply<Nothing>

    /** The destination router found its service quarantined by the supervisor; [at] names that router. */
    data class Unavailable(val at: String) : Reply<Nothing>

    /** The endpoint did not answer within the call's timeout. */
    data object TimedOut : Reply<Nothing>

    /** The endpoint threw; [reason] is its message. */
    data class Failed(val reason: String) : Reply<Nothing>

    /** The answer, or null for every other ending. */
    fun orNull(): T? = (this as? Ok<T>)?.value
}

/** What a service runs when a packet reaches one of its endpoints. */
fun interface EndpointHandler<Req, Res> {
    suspend fun handle(request: Req): Res
}
