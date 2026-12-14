package com.eevdf.kernel.network

import com.eevdf.kernel.crashguard.runIsolated
import com.eevdf.kernel.eventbus.BusEventLog
import com.eevdf.kernel.supervisor.Supervisor
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** How long a call waits for its endpoint unless the caller sets another time. */
const val DEFAULT_CALL_TIMEOUT_MILLIS = 5_000L

/**
 * The packet network's core (7.32.0): the one place a call from one service to another passes through. A sender names the
 * destination by [Address] (service, switch, endpoint); the core checks the [AccessRules], finds the service's router, then the
 * folder's switch, then the endpoint, runs it under the same isolation as the event bus (a crash or hang in the endpoint is
 * contained and reported to the [Supervisor]) and returns a [Reply] that says exactly how the call ended.
 *
 * Two ways to send, chosen by the sender: [call] waits for the reply (sync, with its own timeout); [post] does not wait (async).
 * Every packet is written to the shared event log (`net:<address>`: the request, then the ending), so the Traffic tab shows it.
 *
 * It runs next to the old [com.eevdf.kernel.eventbus.EventBus] and shares its log; a capability moves to it one route at a time.
 */
class CoreRouter(
    private val supervisor: Supervisor,
    private val eventLog: BusEventLog,
    private val rules: AccessRules = AccessRules.OPEN,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val defaultTimeoutMillis: Long = DEFAULT_CALL_TIMEOUT_MILLIS,
) {
    private val routers = ConcurrentHashMap<String, Router>()

    /**
     * Registers [handler] as the one thing at [address]. A second handler for the same address, or an address the service's manifest
     * does not declare in `serves`, fails at once (at start-up), never later at call time.
     */
    fun <Req, Res> serve(address: Address, handler: EndpointHandler<Req, Res>) {
        check(rules.mayServe(address)) { "$address is not declared in the manifest of '${address.service}' (serves)." }
        val router = routers.getOrPut(address.service) { Router(address.service) }
        val switch = router.switches.getOrPut(address.switch) { Switch(address.switch) }
        @Suppress("UNCHECKED_CAST")
        val previous = switch.endpoints.putIfAbsent(address.endpoint, Served(handler as EndpointHandler<Any?, Any?>))
        check(previous == null) { "$address already has a handler; an endpoint has exactly one." }
    }

    /**
     * Sends [request] to [to] as [from] and waits for the reply, at most [timeoutMillis]. The caller states the type of the answer;
     * an endpoint that answers with another type fails at the caller's first use of it, so keep one address to one type.
     */
    suspend fun <Req, Res> call(
        to: Address,
        request: Req,
        from: String,
        timeoutMillis: Long = defaultTimeoutMillis,
    ): Reply<Res> {
        val topic = "net:$to"
        eventLog.record(topic, from, "→ $request")

        fun ended(reply: Reply<Res>, note: String): Reply<Res> {
            eventLog.record(topic, to.service, "← $note")
            return reply
        }

        if (!rules.mayCall(from, to)) return ended(Reply.Denied, "(denied: '$from' does not declare it in calls)")
        val served = routers[to.service]?.find(to) ?: return ended(Reply.NoRoute, "(no route)")
        if (!supervisor.isAvailable(to.service)) return ended(Reply.Unavailable, "(unavailable)")

        served.received.incrementAndGet()
        var answer: Any? = null
        var answered = false
        var thrown: Throwable? = null
        runIsolated(to.service, supervisor, timeoutMillis) {
            try {
                answer = served.handler.handle(request)
                answered = true
            } catch (e: Throwable) {
                // A timeout cancels the block; that is not a failure of the endpoint, so only a real exception is kept.
                if (e !is CancellationException) thrown = e
                throw e
            }
        }
        if (answered) {
            @Suppress("UNCHECKED_CAST")
            return ended(Reply.Ok(answer as Res), "$answer")
        }
        served.failed.incrementAndGet()
        val failure = thrown
        return if (failure != null) {
            ended(Reply.Failed(failure.message ?: failure::class.java.simpleName), "(failed: ${failure.message ?: failure::class.java.simpleName})")
        } else {
            ended(Reply.TimedOut, "(timed out after $timeoutMillis ms)")
        }
    }

    /** Sends [request] to [to] as [from] and does not wait. How it ended is in the log, not returned. */
    fun <Req> post(to: Address, request: Req, from: String) {
        scope.launch { call<Req, Any?>(to, request, from) }
    }

    /** Every registered endpoint with its counters, sorted by address. Read-only, for the event-log screen. */
    fun stats(): List<RouteStats> = routers.values.flatMap { it.stats() }.sortedBy { it.address }

    /** Every registered address, sorted. */
    fun addresses(): List<String> = stats().map { it.address }
}
