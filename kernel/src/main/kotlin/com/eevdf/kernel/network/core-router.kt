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
 * The packet network (7.32.0, hops made real in 7.33.0). A packet goes through five hops, each a real step with its own rule and
 * its own counters:
 *
 *   node → sender's switch → sender's router → CORE → destination router → destination switch → endpoint
 *
 *  1. the sender's switch lets it out only if the folder declares the address (`switchCalls`);
 *  2. the sender's router lets it out only if the capability declares it (`calls`);
 *  3. the core finds the destination service's router (none: `NoRoute` at `core`);
 *  4. the destination router checks the service is healthy (the supervisor: `Unavailable`);
 *  5. the destination switch finds the endpoint (`NoRoute`) and runs it under the bus's isolation (`Failed`, `TimedOut`).
 *
 * A hop that stops the packet says so in the reply (`Denied(by)`, `NoRoute(at)`, `Unavailable(at)`), and the log shows the hops it
 * passed. A node sends through its [Port]; `call` waits for the reply (sync, per-call timeout), `post` does not (async).
 * It runs next to the old [com.eevdf.kernel.eventbus.EventBus] and shares its log.
 */
class CoreRouter(
    private val supervisor: Supervisor,
    private val eventLog: BusEventLog,
    private val rules: AccessRules = AccessRules.OPEN,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val defaultTimeoutMillis: Long = DEFAULT_CALL_TIMEOUT_MILLIS,
) {
    private val routers = ConcurrentHashMap<String, Router>()
    private val core = Counters("core")

    private fun router(service: String) = routers.getOrPut(service) { Router(service) }

    /** The sending end for [node]: everything it sends leaves through its switch and its router. */
    fun port(node: Node): Port = Port(this, node)

    /**
     * Registers [handler] as the one thing at [address]. A second handler for the same address, or an address the service's manifest
     * does not declare in `serves`, fails at once (at start-up), never later at call time.
     */
    fun <Req, Res> serve(address: Address, handler: EndpointHandler<Req, Res>) {
        check(rules.mayServe(address)) { "$address is not declared in the manifest of '${address.service}' (serves)." }
        val switch = router(address.service).switch(address.switch)
        @Suppress("UNCHECKED_CAST")
        val previous = switch.endpoints.putIfAbsent(address.endpoint, Served(handler as EndpointHandler<Any?, Any?>))
        check(previous == null) { "$address already has a handler; an endpoint has exactly one." }
    }

    internal suspend fun <Req, Res> send(from: Node, to: Address, request: Req, timeoutMillis: Long): Reply<Res> {
        val topic = "net:$to"
        eventLog.record(topic, from.service, "→ $request  [from ${from.switch}/${from.name}]")
        val path = mutableListOf<String>()

        fun ended(reply: Reply<Res>, note: String): Reply<Res> {
            eventLog.record(topic, to.service, "← $note  [${path.joinToString(" > ")}]")
            return reply
        }

        // 1. the sender's switch
        val outSwitch = router(from.service).switch(from.switch)
        outSwitch.counters.arrive(); path += outSwitch.counters.name
        if (!rules.mayLeaveSwitch(from, to)) {
            val by = outSwitch.counters.drop()
            return ended(Reply.Denied(by), "(denied by $by: the folder does not declare $to in switchCalls)")
        }
        // 2. the sender's router
        val outRouter = router(from.service)
        outRouter.counters.arrive(); path += outRouter.counters.name
        if (!rules.mayLeaveRouter(from.service, to)) {
            val by = outRouter.counters.drop()
            return ended(Reply.Denied(by), "(denied by $by: '${from.service}' does not declare $to in calls)")
        }
        // 3. the core
        core.arrive(); path += core.name
        val inRouter = routers[to.service]
        if (inRouter == null || inRouter.switches.values.none { it.endpoints.isNotEmpty() }) {
            val at = core.drop()
            return ended(Reply.NoRoute(at), "(no route: nothing serves '${to.service}')")
        }
        // 4. the destination router
        inRouter.counters.arrive(); path += inRouter.counters.name
        if (!supervisor.isAvailable(to.service)) {
            val at = inRouter.counters.drop()
            return ended(Reply.Unavailable(at), "(unavailable: '${to.service}' is quarantined)")
        }
        // 5. the destination switch
        val inSwitch = inRouter.switches[to.switch]
        if (inSwitch == null) {
            val at = inRouter.counters.drop()
            return ended(Reply.NoRoute(at), "(no route: '${to.service}' has no switch '${to.switch}')")
        }
        inSwitch.counters.arrive(); path += inSwitch.counters.name
        val served = inSwitch.endpoints[to.endpoint]
        if (served == null) {
            val at = inSwitch.counters.drop()
            return ended(Reply.NoRoute(at), "(no route: no endpoint '${to.endpoint}')")
        }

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
            val why = failure.message ?: failure::class.java.simpleName
            ended(Reply.Failed(why), "(failed: $why)")
        } else {
            ended(Reply.TimedOut, "(timed out after $timeoutMillis ms)")
        }
    }

    internal fun <Req> sendAsync(from: Node, to: Address, request: Req) {
        scope.launch { send<Req, Any?>(from, to, request, defaultTimeoutMillis) }
    }

    internal val defaultTimeout get() = defaultTimeoutMillis

    /** Every registered endpoint with its counters, sorted by address. Read-only, for the event-log screen. */
    fun stats(): List<RouteStats> = routers.values.flatMap { it.stats() }.sortedBy { it.address }

    /** Every registered address, sorted. */
    fun addresses(): List<String> = stats().map { it.address }

    /** Every hop's counters: the core, then each router with its switches. Read-only, so a screen can show the traffic at any one hop. */
    fun levels(): List<LevelStats> = listOf(core.stats()) + routers.values.sortedBy { it.service }.flatMap { it.levels() }
}

/** A node's way onto the network. Everything sent through it leaves by the node's switch and router. */
class Port internal constructor(private val net: CoreRouter, val node: Node) {

    /**
     * Sends [request] to [to] and waits for the reply, at most [timeoutMillis]. The caller states the type of the answer; an endpoint
     * that answers with another type fails at the caller's first use of it, so keep one address to one type.
     */
    suspend fun <Req, Res> call(to: Address, request: Req, timeoutMillis: Long = net.defaultTimeout): Reply<Res> =
        net.send(node, to, request, timeoutMillis)

    /** Sends [request] to [to] and does not wait. How it ended is in the log, not returned. */
    fun <Req> post(to: Address, request: Req) = net.sendAsync(node, to, request)
}
