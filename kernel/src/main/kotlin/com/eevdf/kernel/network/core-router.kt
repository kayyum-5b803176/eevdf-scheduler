package com.eevdf.kernel.network

import com.eevdf.kernel.crashguard.runIsolated
import com.eevdf.kernel.eventbus.BusLog
import com.eevdf.kernel.eventbus.MemberResult
import com.eevdf.kernel.eventbus.MulticastInfo
import com.eevdf.kernel.eventbus.PacketHop
import com.eevdf.kernel.eventbus.PacketInfo
import com.eevdf.kernel.eventbus.PacketResult
import com.eevdf.kernel.supervisor.Supervisor
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** How long a call waits for its endpoint unless the caller sets another time. */
const val DEFAULT_CALL_TIMEOUT_MILLIS = 5_000L

/** The service name every group address carries: `Address("group", domain, name)`. */
const val GROUP_SERVICE = "group"

/**
 * The packet network (7.32.0, hops made real in 7.33.0). A packet goes through five hops, each a real step with its own rule and
 * its own counters:
 *
 *   sender → its folder's switch file (if it is in a sub-folder) → its capability's manifest.kt → CORE → destination manifest.kt → destination switch file (if any) → endpoint file
 *
 *  1. the sender's switch lets it out only if the folder declares the address (`switchCalls`);
 *  2. the sender's router lets it out only if the capability declares it (`calls`);
 *  3. the core finds the destination service's router (none: `NoRoute` at `core`);
 *  4. the destination router checks the service is healthy (the supervisor: `Unavailable`);
 *  5. the destination switch finds the endpoint (`Unrecognized` when it does not know the request), takes one of the service's slots (7.44.0: a full lane answers `Busy`) and
 *     runs it under the bus's isolation (`Failed`, `TimedOut`).
 *
 * A packet between two folders of ONE capability (7.40.0) never leaves it: it goes sender switch → destination switch → endpoint, with
 * no router, no core and no quarantine check, so work that must not depend on the rest of the app (an alarm ringing) stays local.
 * The sender's switch still applies its `switchCalls` rule; the trace says `local` in the log.
 *
 * A hop that stops the packet says so in the reply (`Denied(by)`, `NoRoute(at)`, `Unavailable(at)`). Every packet has an id and a
 * [Trace]: each hop notes "entered" and "passed", so a packet that never came back (a timeout) is found at the last hop it entered.
 * The reply carries the trace and the log shows it. A node sends through its [Port]; `call` waits for the reply (sync, per-call timeout), `post` does not (async).
 * It runs next to the old [com.eevdf.kernel.eventbus.EventBus] and shares its log.
 */
class CoreRouter(
    private val supervisor: Supervisor,
    private val busLog: BusLog,
    private val rules: AccessRules = AccessRules.OPEN,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val defaultTimeoutMillis: Long = DEFAULT_CALL_TIMEOUT_MILLIS,
    /** The bus versions this side speaks (7.57.0). A packet from another capability written in any other version is answered [Reply.Incompatible]. */
    private val speaks: Set<Int> = setOf(BUS_VERSION),
    /** The most hops a packet may travel (7.63.0); a route that needs more is refused before it is sent. */
    private val hopsAllowed: Int = DEFAULT_HOPS_ALLOWED,
) {
    private val routers = ConcurrentHashMap<String, Router>()
    private val core = Counters("core")

    private fun router(service: String) = routers.getOrPut(service) { Router(service, rules.profile(service)) }

    /** The sending end for [node]: everything it sends leaves through its switch and its router. */
    fun port(node: Node): Port = Port(this, node)

    /** As above for a sender that writes its packets in bus version [busVersion] (a peer on another version; the default is this build's). */
    internal fun port(node: Node, busVersion: Int): Port = Port(this, node, busVersion)

    /**
     * Registers [handler] as the one thing at [address]. A second handler for the same address, or an address the service's manifest
     * does not declare in `serves`, fails at once (at start-up), never later at call time.
     */
    fun <Req, Res> serve(address: Address, handler: EndpointHandler<Req, Res>) = serve(address, "", handler)

    /** As above, naming the real [file] of the capability whose code answers: a packet that stops or is lost there is reported by it. */
    fun <Req, Res> serve(address: Address, file: String, handler: EndpointHandler<Req, Res>, repeat: Repeat = Repeat.NEVER) {
        check(rules.mayServe(address)) { "$address is not declared in the manifest of '${address.service}' (serves)." }
        val switch = router(address.service).switch(address.switch)
        @Suppress("UNCHECKED_CAST")
        val previous = switch.endpoints.putIfAbsent(address.endpoint, Served(handler as EndpointHandler<Any?, Any?>, file, repeat = repeat))
        check(previous == null) { "$address already has a handler; an endpoint has exactly one." }
    }

    private val sockets = Sockets(rules)

    /** [inside], in [file] of its box, answers [socket] from now on (7.98.0). As with [serve], the manifest must declare it, and a second one fails at once. */
    fun <Q : Any, A : Any> answer(socket: Socket<Q, A>, file: String, inside: (Q) -> A) {
        sockets.answer(socket, file, inside)
        router(socket.address.service).switch(socket.address.switch)   // the box is there, also while nobody asks it
    }

    internal fun <Q : Any, A : Any> connect(from: Node, socket: Socket<Q, A>): Line<Q, A> = sockets.connect(from, socket)

    /**
     * What went through sockets, hop by hop (7.98.19). A question takes the same way as a packet: the asker's switch and router, the core, the
     * box's router and switch, the node. The way is fixed when the connection is made, so the hops need not count while a list is drawn: the
     * connection counts once, and here that number is added to every hop on its way. So each hop shows one number for all that passed it.
     */
    private fun throughSockets(): Map<String, LongArray> {
        val at = HashMap<String, LongArray>()
        sockets.lines { line, to ->
            val from = line.from
            val local = from.service == to.service
            val way = ArrayList<String>()
            if (from.switch.isNotEmpty()) way += "${from.service}/${from.switch}/${from.switch}-switch.kt"
            if (!local) { way += "${from.service}/manifest.kt"; way += "core"; way += "${to.service}/manifest.kt" }
            if (to.switch.isNotEmpty() && !(local && from.switch == to.switch)) way += "${to.service}/${to.switch}/${to.switch}-switch.kt"
            val stop = line.refusedBy ?: way.lastOrNull()
            for (hop in way) {
                val n = at.getOrPut(hop) { LongArray(2) }
                n[0] += line.askedNow
                if (hop == stop) { n[1] += line.stoppedNow; break }
            }
        }
        return at
    }

    /** Every socket with everybody who asks it, for the Map screen. */
    fun sockets(): List<SocketStats> = sockets.stats()

    /** Keeps every question and answer of the socket at [address], or stops doing so. */
    fun watch(address: String, on: Boolean) = sockets.watch(address, on)

    private val nextPacket = AtomicLong(0)

    private class Box(val value: Any?)

    /** How one hop group ended: the reply and the note for the log. */
    private class Outcome<out Res>(val reply: Reply<Res>, val note: String, val repeatOf: Long = 0)

    /** Members of each group address, and the last value of a retained group. */
    private val groups = ConcurrentHashMap<String, CopyOnWriteArrayList<Address>>()
    private val retained = ConcurrentHashMap<String, Box>()

    /** The endpoint's real file: `service/file.kt` in the top folder, `service/folder/file.kt` in a sub-folder; the address when no file is named. */
    private fun endpointHop(to: Address, served: Served): String = when {
        served.file.isEmpty() -> "${Node(to.service, to.switch, to.endpoint)}"   // a hop is a place
        to.switch.isEmpty() -> "${to.service}/${served.file}"
        else -> "${to.service}/${to.switch}/${served.file}"
    }

    private fun newTrace() = Trace(nextPacket.incrementAndGet())

    /** How many hops the packet from [from] to [to] travels: the sender's folder switch, router, core, the destination's router and folder switch, and the endpoint. */
    private fun routeHops(from: Node, to: Address): Int {
        val outSwitch = if (from.switch.isEmpty()) 0 else 1
        val inSwitch = if (to.switch.isEmpty()) 0 else 1
        return if (from.service == to.service) outSwitch + (if (inSwitch == 1 && from.switch != to.switch) 1 else 0) + 1
        else outSwitch + 3 + inSwitch + 1
    }

    private fun resultOf(reply: Reply<*>): PacketResult = when (reply) {
        is Reply.Ok<*> -> PacketResult.OK
        is Reply.Busy -> PacketResult.BUSY
        is Reply.TimedOut -> PacketResult.NO_ANSWER
        is Reply.Unrecognized -> PacketResult.UNRECOGNIZED
        is Reply.Malformed -> PacketResult.MALFORMED
        is Reply.NoRoute -> PacketResult.NO_ROUTE
        is Reply.Denied -> PacketResult.DENIED
        is Reply.Unavailable -> PacketResult.UNAVAILABLE
        is Reply.Failed -> PacketResult.FAILED
        is Reply.Incompatible -> PacketResult.INCOMPATIBLE
    }

    private fun arrive(trace: Trace, hop: Counters) { hop.arrive(); trace.enter(hop.name) }

    private fun stop(trace: Trace, hop: Counters): String { trace.stopped(); return hop.drop() }

    /**
     * Hops 1 and 2: the packet leaves the sender's switch and router, each checking its own rule. Returns null when it got out, or the
     * refusal (the hop that stopped it, and the log note).
     */
    private fun egress(from: Node, to: Address, trace: Trace): Outcome<Nothing>? {
        if (from.switch.isNotEmpty()) {
            val outSwitch = router(from.service).switch(from.switch)
            arrive(trace, outSwitch.counters)
            if (!rules.mayLeaveSwitch(from, to)) {
                val by = stop(trace, outSwitch.counters)
                return Outcome(Reply.Denied(by), "(denied by $by: the folder does not declare $to in switchCalls)")
            }
        }
        val outRouter = router(from.service)
        arrive(trace, outRouter.counters)
        if (!rules.mayLeaveRouter(from.service, to)) {
            val by = stop(trace, outRouter.counters)
            return Outcome(Reply.Denied(by), "(denied by $by: '${from.service}' does not declare $to in calls)")
        }
        return null
    }

    /**
     * The rest of the way, for a packet that has left the sender. [last] is the hop that still holds it: the core for a packet from
     * another service (then the destination router checks it is healthy, unless the address is critical, and its switch finds the
     * endpoint), or the sender's own folder switch for a packet inside one capability (7.40.0: no router, no core, no quarantine
     * check; null when the sender is in the top folder, so the first hop is the destination's switch or its endpoint).
     */
    private suspend fun <Req, Res> deliver(trace: Trace, to: Address, request: Req, timeoutMillis: Long, last: Counters?, repeatKey: String? = null): Outcome<Res> {
        val local = last !== core
        val inRouter = if (local) router(to.service) else routers[to.service]
        var at: Counters? = last
        fun stopHere(): String {
            val hop = at ?: inRouter!!.counters.also { arrive(trace, it) }
            return stop(trace, hop)
        }
        if (inRouter == null || inRouter.switches.values.none { it.endpoints.isNotEmpty() }) {
            return Outcome(Reply.NoRoute(stopHere()), "(no route: nothing serves '${to.service}')")
        }
        if (!local) {
            arrive(trace, inRouter.counters)
            at = inRouter.counters
            val critical = rules.isCritical(to)
            if (!critical && !supervisor.isAvailable(to.service)) {
                return Outcome(Reply.Unavailable(stopHere()), "(unavailable: '${to.service}' is quarantined)")
            }
        }
        val inSwitch = inRouter.switches[to.switch]
        if (inSwitch == null) {
            return Outcome(Reply.NoRoute(stopHere()), "(no route: '${to.service}' has no switch '${to.switch}')")
        }
        // A destination in the capability's top folder has no switch file: its endpoints are reached straight through the router.
        // A packet that stays inside one folder is already at that folder's switch.
        if (to.switch.isNotEmpty() && inSwitch.counters !== last) {
            arrive(trace, inSwitch.counters)
            at = inSwitch.counters
        }
        val served = inSwitch.endpoints[to.endpoint]
        if (served == null) {
            // The service and the folder are there but nothing answers this request (7.45.0): dropped, and the log says what it does answer.
            val knows = inSwitch.endpoints.keys.sorted().joinToString(", ").ifEmpty { "nothing" }
            return Outcome(Reply.Unrecognized(stopHere()), "(unrecognized: '${to.service}' does not know '${to.endpoint}'; it answers: $knows)")
        }

        // A call that carries a key this endpoint has already answered is answered again from memory (7.62.0): no slot, no handler.
        var claim: Repeats.Claim? = null
        if (repeatKey != null) {
            var taken = served.repeats.claim(repeatKey, trace.packetId)
            if (!taken.first) {
                val earlier = withTimeoutOrNull(timeoutMillis) { taken.entry.result.await() }
                if (earlier != null) {
                    trace.passed()
                    @Suppress("UNCHECKED_CAST")
                    return Outcome(Reply.Ok(earlier.value as Res), "${earlier.note}  (repeat: answered from memory, the handler did not run again)", repeatOf = taken.entry.packetId)
                }
                // The first call failed or did not end in time: this one runs for real (and is the one a later repeat waits for, if the key is free).
                taken = served.repeats.claim(repeatKey, trace.packetId)
            }
            claim = taken
        }

        // Admission (7.44.0): a packet from another capability takes one of the service's slots, waiting in its bounded lane when all are
        // busy, and is refused with Busy when the lane is full. The endpoint never sees a refused packet and the service is not blamed.
        // A packet inside one capability (local) is never held back by its own limit, and a critical one is never queued or refused.
        val priority = if (rules.isCritical(to)) Priority.CRITICAL else inRouter.profile.priority
        var limit = timeoutMillis
        if (!local) {
            val began = System.nanoTime()
            if (!inRouter.gate.enter(priority, timeoutMillis)) {
                val gate = inRouter.gate
                val note = "(busy: '${to.service}' is at its limit: ${gate.runningNow} running, ${gate.queuedNow} waiting)"
                return Outcome(Reply.Busy(stopHere()), note)
            }
            val waited = (System.nanoTime() - began) / 1_000_000
            limit = (timeoutMillis - waited).coerceAtLeast(1)
        }
        val outcome = try {
            try {
                run<Req, Res>(trace, to, request, served, inRouter.profile.budgetMillis.takeIf { !local && it > 0 }, limit, timeoutMillis)
            } finally {
                if (!local) inRouter.gate.leave(priority)
            }
        } catch (e: Throwable) {
            // Cancelled or crashed: nothing worked, so a repeat must run for real and not wait for this one.
            if (claim != null && claim.first) served.repeats.finish(repeatKey!!, claim.entry, null)
            throw e
        }
        if (claim != null && claim.first) {
            val ok = (outcome.reply as? Reply.Ok<*>)?.value
            served.repeats.finish(repeatKey!!, claim.entry, if (outcome.reply is Reply.Ok<*>) Repeats.Entry.Answer(ok, outcome.note) else null)
        }
        return outcome
    }

    /** Hands the packet to the endpoint's code under the bus's isolation, for at most [limit] ms (and the service's [budget], when set). */
    private suspend fun <Req, Res> run(
        trace: Trace, to: Address, request: Req, served: Served, budget: Long?, limit: Long, asked: Long,
    ): Outcome<Res> {
        val allowed = if (budget != null && budget < limit) budget else limit
        val reported = if (budget != null && budget < asked) budget else asked
        // The packet is handed to the service's own code. If it never answers, this hop is where it was lost.
        trace.enter(endpointHop(to, served), endpoint = true)
        served.received.incrementAndGet()
        var answer: Any? = null
        var answered = false
        var thrown: Throwable? = null
        var malformed: MalformedPacket? = null
        runIsolated(to.service, supervisor, allowed) {
            try {
                answer = served.handler.handle(request)
                answered = true
            } catch (e: MalformedPacket) {
                // The sender's fields did not fit: not an exception of the endpoint, so the supervisor is not told of a failure.
                malformed = e
            } catch (e: Throwable) {
                // A timeout cancels the block; that is not a failure of the endpoint, so only a real exception is kept.
                if (e !is CancellationException) thrown = e
                throw e
            }
        }
        if (answered) {
            trace.passed()
            // Fields the receiver never read are named in the log: what the sender sent that this service ignores.
            val ignored = (request as? Fields)?.unread().orEmpty()
            val note = if (ignored.isEmpty()) "$answer" else "$answer  (ignored fields: ${ignored.sorted().joinToString(", ")})"
            @Suppress("UNCHECKED_CAST")
            return Outcome(Reply.Ok(answer as Res), note)
        }
        malformed?.let { bad ->
            served.malformed.incrementAndGet()
            trace.failed()
            return Outcome(Reply.Malformed(bad.field, bad.message.orEmpty()), "(malformed: ${bad.message})")
        }
        val failure = thrown
        return if (failure != null) {
            served.failed.incrementAndGet()
            trace.failed()
            val why = failure.message ?: failure::class.java.simpleName
            Outcome(Reply.Failed(why), "(failed: $why)")
        } else {
            served.lost.incrementAndGet()
            Outcome(Reply.TimedOut(reported), "(timed out after $reported ms)")
        }
    }

    internal suspend fun <Req, Res> send(
        from: Node, to: Address, request: Req, timeoutMillis: Long, trace: Trace = newTrace(), busVersion: Int = BUS_VERSION, key: String? = null, attempt: Int = 1, attempts: Int = 1,
    ): Reply<Res> {
        val header = PacketHeader(version = busVersion, packetId = trace.packetId, hopsAllowed = hopsAllowed, deadlineMillis = timeoutMillis, schema = (request as? Fields)?.schema ?: 1, key = key.orEmpty())
        val topic = "net:$to"
        val local = from.service == to.service
        val began = System.nanoTime()

        // One log row per packet, written when it ends (7.47.0): the text for Copy, and the packet as data for the screen.
        fun finish(outcome: Outcome<Res>): Reply<Res> {
            outcome.reply.trace = trace
            val sent = "→ $request  [from $from, packet #${trace.packetId}${if (local) ", local" else ""}]"
            val info = PacketInfo(
                packetId = trace.packetId,
                address = "$to",
                endpoint = to.endpoint,
                toFolder = to.switch,
                fromService = from.service,
                toService = to.service,
                fromNode = "$from",
                local = local,
                result = resultOf(outcome.reply),
                elapsedMillis = (System.nanoTime() - began) / 1_000_000,
                request = "$request",
                reply = outcome.note,
                hops = trace.hops.map { PacketHop(it.name, it.state.name, it.kind, it.atMicros, if (it.leftMicros >= 0) it.leftMicros - it.atMicros else -1) },
                problemHop = trace.stoppedAt?.name ?: trace.lostAt,
                busVersion = header.version,
                hopsAllowed = header.hopsAllowed,
                deadlineMillis = header.deadlineMillis,
                schema = header.schema,
                encodedBytes = (request as? Fields)?.let { runCatching { PayloadCodec.encode(header, it).size }.getOrDefault(0) } ?: 0,
                peerSpeaks = (outcome.reply as? Reply.Incompatible)?.speaks.orEmpty(),
                key = header.key,
                repeatOf = outcome.repeatOf,
                attempt = attempt,
                attempts = attempts,
            )
            busLog.recordPacket(topic, from.service, "$sent\n← ${outcome.note}\n${trace.render()}", info)
            return outcome.reply
        }

        // The packet's own limits are checked before it leaves (7.63.0): a route longer than its hops allowed, and no time at all.
        val needed = routeHops(from, to)
        if (needed > header.hopsAllowed) {
            val why = "hop limit: the route needs $needed hops and the packet allows ${header.hopsAllowed}"
            return finish(Outcome(Reply.Failed(why), "(failed: $why)"))
        }
        if (timeoutMillis <= 0) return finish(Outcome(Reply.TimedOut(0), "(timed out: no time allowed)"))

        if (local) {
            // Inside one capability the packet goes switch to switch and never leaves it: no router, no core, no quarantine check.
            val outSwitch = if (from.switch.isEmpty()) null else router(from.service).switch(from.switch).counters
            if (outSwitch != null) {
                arrive(trace, outSwitch)
                if (!rules.mayLeaveSwitch(from, to)) {
                    val by = stop(trace, outSwitch)
                    return finish(Outcome(Reply.Denied(by), "(denied by $by: the folder does not declare $to in switchCalls)"))
                }
            }
            return finish(deliver(trace, to, request, timeoutMillis, outSwitch, header.key.ifEmpty { null }?.let { "$from|$it" }))
        }
        egress(from, to, trace)?.let { return finish(it) }
        arrive(trace, core)
        // The core reads the header first (7.57.0): a packet in a bus version this side does not speak goes no further.
        if (header.version !in speaks) {
            val by = stop(trace, core)
            val list = speaks.sorted()
            return finish(Outcome(Reply.Incompatible(list), "(incompatible bus: the packet is v${header.version}; $by speaks ${list.joinToString(", ") { "v$it" }})"))
        }
        return finish(deliver(trace, to, request, timeoutMillis, core, header.key.ifEmpty { null }?.let { "$from|$it" }))
    }

    /**
     * [send], and again when the call asked for [retry], the reply is one a retry can help (the service was busy or quarantined, or it
     * did not answer in time) and the endpoint allows it (7.64.0): [Repeat.SAFE] always, [Repeat.ONCE] only with a [key], never otherwise.
     * Each attempt is its own packet with its own row. [timeoutMillis] is for each attempt.
     */
    internal suspend fun <Req, Res> sendRetrying(
        from: Node, to: Address, request: Req, timeoutMillis: Long, busVersion: Int, key: String?, retry: Retry?,
    ): Reply<Res> {
        val attempts = 1 + (retry?.times ?: 0)
        var reply = send<Req, Res>(from, to, request, timeoutMillis, newTrace(), busVersion, key, 1, attempts)
        if (retry == null) return reply
        var attempt = 1
        while (attempt < attempts && canHelp(reply) && allows(to, key)) {
            delay(retry.delayMillis * attempt)
            attempt++
            reply = send(from, to, request, timeoutMillis, newTrace(), busVersion, key, attempt, attempts)
        }
        return reply
    }

    /** A retry can help only when the endpoint may not have seen the packet, or did not finish with it. */
    private fun canHelp(reply: Reply<*>) = reply is Reply.Busy || reply is Reply.Unavailable || reply is Reply.TimedOut

    private fun allows(to: Address, key: String?): Boolean =
        when (routers[to.service]?.switches?.get(to.switch)?.endpoints?.get(to.endpoint)?.repeat) {
            Repeat.SAFE -> true
            Repeat.ONCE -> key != null
            else -> false
        }

    internal fun <Req> sendAsync(from: Node, to: Address, request: Req, busVersion: Int = BUS_VERSION): Receipt<Any?> {
        val trace = newTrace()
        return Receipt(trace, scope.async { send<Req, Any?>(from, to, request, defaultTimeoutMillis, trace, busVersion) })
    }

    /**
     * One group send: the packet leaves the sender's switch and router as a send to the group address, the core fans it out to every
     * member, and each member's delivery has its own trace and ending. A retained send also keeps [payload] as the group's last value.
     */
    internal suspend fun <Req> broadcastFrom(from: Node, group: Address, payload: Req, retain: Boolean, timeoutMillis: Long): Broadcast {
        val topic = "net:$group"
        val head = newTrace()
        val members = groups[group.toString()]?.toList().orEmpty()
        busLog.record(topic, from.service, "→ $payload  [from $from, packet #${head.packetId}, ${members.size} members]")

        egress(from, group, head)?.let { refusal ->
            refusal.reply.trace = head
            busLog.record(topic, group.service, "← ${refusal.note}\n${head.render()}")
            return Broadcast(group, head.packetId, refusal.reply, emptyList())
        }
        arrive(head, core)
        if (retain) retained[group.toString()] = Box(payload)

        val deliveries = coroutineScope {
            members.map { member ->
                async {
                    val trace = head.fork()
                    val outcome = deliver<Req, Unit>(trace, member, payload, timeoutMillis, core)
                    outcome.reply.trace = trace
                    busLog.record(topic, member.service, "← [to $member] ${outcome.note}\n${trace.render()}")
                    Delivery(member, outcome.reply)
                }
            }.awaitAll()
        }
        val handled = deliveries.count { it.reply is Reply.Ok }
        busLog.record(topic, group.service, "← handled by $handled of ${members.size}  [packet #${head.packetId}]")
        return Broadcast(group, head.packetId, null, deliveries)
    }

    /**
     * Makes the endpoint [member] (already served) a member of the group address [group]. The service's manifest must list the group in
     * `joins`. When the group is retained and has a last value, the new member receives it at once.
     */
    fun join(group: Address, member: Address) {
        check(group.service == GROUP_SERVICE) { "$group is not a group address (its service must be '$GROUP_SERVICE')." }
        check(rules.mayJoin(member.service, group)) { "'${member.service}' does not declare $group in joins." }
        check(routers[member.service]?.switches?.get(member.switch)?.endpoints?.containsKey(member.endpoint) == true) {
            "$member is not served, so it cannot join $group."
        }
        groups.getOrPut(group.toString()) { CopyOnWriteArrayList() }.add(member)
        retained[group.toString()]?.let { last ->
            scope.launch {
                val trace = newTrace()
                arrive(trace, core)
                val outcome = deliver<Any?, Unit>(trace, member, last.value, defaultTimeoutMillis, core)
                outcome.reply.trace = trace
                busLog.record("net:$group", member.service, "← [retained value to $member] ${outcome.note}\n${trace.render()}")
            }
        }
    }

    private val multicastGroups = MulticastGroups()

    /**
     * Makes the endpoint [member] (already served) a member of [group] (7.65.0). The member's service must list [group] in its manifest's
     * `multicastSubscribes`. Joining twice is the same as once. Members join and leave while the app runs. Returns false when the group
     * already has [MulticastRules.MAX_MEMBERS] members: the newcomer is told no and the group goes on as it was (7.66.0).
     */
    fun subscribe(group: Multicast, member: Address): Boolean {
        check(rules.maySubscribe(member.service, group)) { "'${member.service}' does not declare $group in multicastSubscribes." }
        check(routers[member.service]?.switches?.get(member.switch)?.endpoints?.containsKey(member.endpoint) == true) {
            "$member is not served, so it cannot join $group."
        }
        return multicastGroups.join(group, member)
    }

    /** Takes [member] out of [group]; nothing happens if it was not in it. */
    fun unsubscribe(group: Multicast, member: Address) = multicastGroups.leave(group, member)

    /** Takes every endpoint of [service] out of every multicast, for a capability that stops. */
    fun unsubscribeAll(service: String) = multicastGroups.leaveAll(service)

    /** Who is in [group] now, suspended members included. */
    fun membersOf(group: Multicast): List<Address> = multicastGroups.members(group).map { it.address }

    /** Who in [group] is skipped now because its last copies failed (7.66.0); they return when they report. */
    fun suspendedIn(group: Multicast): List<Address> = multicastGroups.members(group).filter { it.suspended }.map { it.address }

    /** [member] reports it is still there (7.66.0): its lease is renewed and a suspension ends. */
    fun report(group: Multicast, member: Address) = multicastGroups.report(group, member)

    /** One round of membership (7.66.0): members that did not report since the last round miss it, and a third miss in a row drops them. */
    fun membershipRound() = multicastGroups.round()

    /** Runs [membershipRound] every [periodMillis] until [scope] ends. Not started by the core itself; whoever owns members starts it. */
    fun startMembershipRounds(periodMillis: Long = MulticastRules.ROUND_MILLIS) {
        scope.launch { while (true) { delay(periodMillis); membershipRound() } }
    }

    /**
     * One multicast send (7.65.0). The packet leaves the sender's switch and router (which must list [group] in `multicastPublishes`),
     * reaches the core, and the core makes one copy per member. Each copy runs on its own, so a member that is slow, quarantined, busy or
     * throws loses only its own copy; the sender is not held and nothing is thrown at it. The one log row is written when the last copy ends.
     */
    internal fun <Req> multicastFrom(from: Node, group: Multicast, payload: Req, timeoutMillis: Long): MulticastReceipt {
        val head = newTrace()
        var sequence = 0L
        val topic = "net:$group"
        val began = System.nanoTime()
        fun elapsedMillis() = (System.nanoTime() - began) / 1_000_000
        // Weighed when the row is written, so it never holds the sender.
        fun bytes() = (payload as? Fields)?.let { runCatching { PayloadCodec.encode(PacketHeader(BUS_VERSION, head.packetId, deadlineMillis = timeoutMillis, schema = it.schema), it).size }.getOrDefault(0) } ?: 0
        fun record(refused: PacketResult?, note: String, results: List<MemberResult>) {
            val info = MulticastInfo(head.packetId, "$group", group.name, from.service, "$from", "$payload", elapsedMillis(), refused, results, sequence, bytes())
            busLog.recordMulticast(topic, from.service, "→ $payload  [from $from, packet #${head.packetId}, multicast]\n← $note", info)
        }

        if (from.switch.isNotEmpty()) arrive(head, router(from.service).switch(from.switch).counters)
        val outRouter = router(from.service)
        arrive(head, outRouter.counters)
        if (!rules.mayPublish(from.service, group)) {
            val by = stop(head, outRouter.counters)
            val refused = Reply.Denied(by).also { it.trace = head }
            record(PacketResult.DENIED, "(denied by $by: '${from.service}' does not declare $group in multicastPublishes)", emptyList())
            return MulticastReceipt(head.packetId, 0, refused, 0L, kotlinx.coroutines.CompletableDeferred(emptyList()))
        }
        arrive(head, core)
        if (!multicastGroups.enter(group)) {
            val refused = Reply.Busy("core").also { it.trace = head }
            record(PacketResult.BUSY, "(busy: ${MulticastRules.MAX_SENDS_IN_FLIGHT} sends to $group are still being delivered)", emptyList())
            return MulticastReceipt(head.packetId, 0, refused, 0L, kotlinx.coroutines.CompletableDeferred(emptyList()))
        }

        sequence = multicastGroups.nextSequence(from.service, group)
        val seats = multicastGroups.members(group)
        val members = seats.map { it.address }
        val copies = seats.map { seat ->
            val member = seat.address
            scope.async {
                val trace = head.fork()
                if (seat.suspended) {
                    val reply = Reply.Unavailable("core").also { it.trace = trace }
                    return@async MemberDelivery(member, reply, 0L) to MemberResult(
                        "$member", member.service, PacketResult.UNAVAILABLE, 0L, "(suspended: its last ${MulticastRules.SUSPEND_AFTER} copies failed)", null,
                    )
                }
                val missed = multicastGroups.missedBefore(seat, from.service, sequence)
                @Suppress("UNCHECKED_CAST")
                val copy = if (payload is Fields) payload.withMulticast(sequence, missed, from.service) as Req else payload
                val outcome = try {
                    deliver<Req, Unit>(trace, member, copy, timeoutMillis, core)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Outcome(Reply.Failed(e.message ?: e::class.java.simpleName), "(failed: ${e.message ?: e::class.java.simpleName})")
                }
                outcome.reply.trace = trace
                multicastGroups.ended(seat, outcome.reply is Reply.Ok)
                if (outcome.reply is Reply.Ok) multicastGroups.received(seat, from.service, sequence)
                MemberDelivery(member, outcome.reply, trace.hops.lastOrNull()?.atMicros ?: 0L) to MemberResult(
                    "$member", member.service, resultOf(outcome.reply), trace.hops.lastOrNull()?.atMicros ?: 0L, outcome.note,
                    trace.stoppedAt?.name ?: trace.lostAt, missed,
                )
            }
        }
        val done = scope.async {
            val ended = try { copies.awaitAll() } finally { multicastGroups.exit(group) }
            val missed = ended.count { it.first.reply !is Reply.Ok }
            record(null, if (members.isEmpty()) "no members" else "delivered to ${members.size - missed} of ${members.size}", ended.map { it.second })
            ended.map { it.first }
        }
        return MulticastReceipt(head.packetId, members.size, null, sequence, done)
    }

    /** The last value sent to [group] with `retain = true`, or null. */
    fun lastValue(group: Address): Any? = retained[group.toString()]?.value

    internal val defaultTimeout get() = defaultTimeoutMillis

    /** Every registered endpoint with its counters, sorted by address. Read-only, for the bus-log screen. */
    fun stats(): List<RouteStats> = (routers.values.flatMap { it.stats() } + sockets.nodes()).sortedBy { it.address }

    /** Every registered address, sorted. */
    fun addresses(): List<String> = stats().map { it.address }

    /** What a capability's manifest allows it on the network (priority, slots, waiting room), for the Map screen. */
    fun profileOf(service: String): ResourceProfile = rules.profile(service)

    /** Every hop's counters: the core, then each router with its switches. Read-only, so a screen can show the traffic at any one hop. */
    fun levels(): List<LevelStats> {
        val more = throughSockets()
        for (hop in more.keys) if (hop != "core") hop.split('/').let { router(it[0]).also { r -> if (it.size == 3) r.switch(it[1]) } }   // an asker that sends no packet
        return (listOf(core.stats()) + routers.values.sortedBy { it.service }.flatMap { it.levels() }).map { level ->
            more[level.name]?.let { level.copy(received = level.received + it[0], dropped = level.dropped + it[1]) } ?: level
        }
    }
}

/** A node's way onto the network. Everything sent through it leaves by the node's switch and router. */
class Port internal constructor(private val net: CoreRouter, val node: Node, private val busVersion: Int = BUS_VERSION) {

    /**
     * Sends [request] to [to] and waits for the reply, at most [timeoutMillis]. The caller states the type of the answer; an endpoint
     * that answers with another type fails at the caller's first use of it, so keep one address to one type.
     */
    suspend fun <Req, Res> call(to: Address, request: Req, timeoutMillis: Long = net.defaultTimeout, key: String? = null, retry: Retry? = null): Reply<Res> =
        net.sendRetrying(node, to, request, timeoutMillis, busVersion, key, retry)

    /** This node's end of [socket] (7.98.0). The permission is checked here, once. */
    fun <Q : Any, A : Any> connect(socket: Socket<Q, A>): Line<Q, A> = net.connect(node, socket)

    /** Sends [request] to [to] and does not wait: the [Receipt] says at once how far it has got and can be awaited for the ending. */
    fun <Req> post(to: Address, request: Req): Receipt<Any?> = net.sendAsync(node, to, request, busVersion)

    /**
     * Sends [payload] once to the multicast address [group] (7.65.0) and does not wait: the core makes one copy per member, each on its own
     * with at most [timeoutMillis]. The sender never knows who the members are and gets no reply, only a [MulticastReceipt] (how many copies,
     * and [MulticastReceipt.await] for each one's ending). A sender that is not the declared publisher is refused, never thrown at.
     */
    fun <Req> multicast(group: Multicast, payload: Req, timeoutMillis: Long = net.defaultTimeout): MulticastReceipt =
        net.multicastFrom(node, group, payload, timeoutMillis)

    /**
     * Sends [payload] to every member of the group address [group] and waits for each, at most [timeoutMillis] per member. With
     * [retained] the group keeps it as its last value for members that join later. Each member's own result is in the [Broadcast].
     */
    suspend fun <Req> broadcast(group: Address, payload: Req, retained: Boolean = false, timeoutMillis: Long = net.defaultTimeout): Broadcast =
        net.broadcastFrom(node, group, payload, retained, timeoutMillis)
}
