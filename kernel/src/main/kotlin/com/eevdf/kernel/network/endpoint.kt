package com.eevdf.kernel.network

/**
 * Where a packet goes: a service (a capability's id, the router), a switch inside it (a folder of the capability) and an endpoint
 * (one named thing that service does). Names, never file paths or class names, so a sender depends on a name and not on a file.
 */
data class Address(val service: String, val switch: String, val endpoint: String) {
    override fun toString() = "$service/$switch/$endpoint"
}

/** What a [CoreRouter.call] got back. Every way a call can end is a distinct value, so a caller never has to guess from a null. */
sealed interface Reply<out T> {
    /** The endpoint answered with [value]. */
    data class Ok<out T>(val value: T) : Reply<T>

    /** Nothing is registered at the address. */
    data object NoRoute : Reply<Nothing>

    /** The sender's manifest does not declare this address in `calls`. */
    data object Denied : Reply<Nothing>

    /** The service is quarantined by the supervisor right now. */
    data object Unavailable : Reply<Nothing>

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
