package com.eevdf.kernel.eventbus

import com.eevdf.kernel.crashguard.runIsolated
import com.eevdf.kernel.supervisor.HealthMonitor
import com.eevdf.kernel.supervisor.Supervisor
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * The part of a capability that has to exist from the first moment of the process, because it answers messages (7.90.0). A capability gives
 * its own to the app with `@Provides @IntoSet`, in its `<name>-bindings.kt`; the app makes all of them at its start and knows none by name.
 *
 * Making one may only register what it answers and hears. It must not send anything or start any work, so the order does not matter: work
 * begins with the first message, for example `screen.changed`.
 */
interface CapabilityStart

/**
 * What every capability's own `manifest.kt` implements, declaring its side of
 * the contract with the bus (rule 4).
 */
interface CapabilityManifest {
    /** Stable id used for health tracking, e.g. "alarm-ringer". */
    val capabilityId: String

    /**
     * One short word for the bus log (7.77.4): a message of this capability is titled `shortName.thing.action`, for example `sync.wake.check`.
     * Required, and different from every other, for a capability that serves an address (guard check 15). Addresses keep [capabilityId].
     */
    val shortName: String get() = ""

    /** Topics this capability may publish. */
    val publishes: Set<Topic<*>>

    /** Topics this capability subscribes to. */
    val subscribes: Set<Topic<*>>

    /** Request topics this capability sends with `bus.request` (7.29.0). Empty unless it asks something. */
    val asks: Set<RequestTopic<*, *>> get() = emptySet()

    /** Request topics this capability answers with `bus.respondTo` (7.29.0). Empty unless it answers something. */
    val answers: Set<RequestTopic<*, *>> get() = emptySet()

    /** Addresses this capability sends to over the packet network (7.32.0); the sender must declare each one. */
    val calls: Set<com.eevdf.kernel.network.Address> get() = emptySet()

    /**
     * The same addresses by the folder (switch) that sends them: a packet leaves its folder's switch only if the folder lists the
     * address here, and the capability's router only if it is also in [calls] (7.33.0). Keys are the folder's switch names.
     */
    val switchCalls: Map<String, Set<com.eevdf.kernel.network.Address>> get() = emptyMap()

    /** Group addresses (`Address("group", domain, name)`) this capability's endpoints belong to; it receives each group send there (7.35.0). */
    val joins: Set<com.eevdf.kernel.network.Address> get() = emptySet()

    /** Multicast addresses this capability may send to (7.65.0); anything else it sends is refused as Not allowed. The publisher is declared by its owner. */
    val multicastPublishes: Set<com.eevdf.kernel.network.Multicast> get() = emptySet()

    /** Multicast addresses this capability's endpoints may join (7.65.0); a join for anything else fails at start-up. */
    val multicastSubscribes: Set<com.eevdf.kernel.network.Multicast> get() = emptySet()

    /**
     * Places of this capability where any other one can plug in without a change here (7.90.0): name to what a plug there does, for example
     * `"settings.menu" to "an entry of the overflow menu in Settings"`. The capability reads them with [com.eevdf.kernel.network.SlotBoard].
     */
    val slots: Map<String, String> get() = emptyMap()

    /**
     * For a slot whose plugs must answer commands (7.91.0): the slot's name to those commands, for example `"sync.connection" to setOf("radio.read")`.
     * Who plugs in serves them under its own id and says so with [com.eevdf.kernel.network.Plug.answers]; the build checks it.
     */
    val slotCalls: Map<String, Set<String>> get() = emptyMap()

    /** What this capability plugs into the slots of others (7.90.0). */
    val plugs: List<com.eevdf.kernel.network.Plug> get() = emptyList()

    /** Served addresses that must always be tried, even while the supervisor has quarantined the service (the alarm path, 7.35.0). */
    val critical: Set<com.eevdf.kernel.network.Address> get() = emptySet()

    /**
     * What this capability may use on the packet network (7.44.0): how urgent its packets are, how many it handles at once, how many
     * may wait and how long one handler may run. The defaults suit most capabilities, so a manifest sets it only to be stricter or looser.
     */
    val profile: com.eevdf.kernel.network.ResourceProfile get() = com.eevdf.kernel.network.ResourceProfile()

    /** Addresses this capability registers as endpoints on the packet network; it may serve only what it declares. */
    val serves: Set<com.eevdf.kernel.network.Address> get() = emptySet()

    /**
     * Called (by the caller, or by the bus on a dead-letter) when this
     * capability is unavailable and something depended on it. Must not
     * throw and must not block.
     */
    fun fallbackWhenUnavailable(topic: Topic<*>)
}

/** A subscriber's callback for one topic. */
fun interface Handler<T> {
    suspend fun handle(payload: T)
}

/**
 * A [RequestTopic]'s single answerer's callback — takes the request, returns
 * the answer. Unlike [Handler], this has a return value: [EventBus.request]
 * exists specifically because some questions (see kernel/contracts'
 * `AlarmRingingQuery`-class exceptions) need a real answer back, not just a
 * fire-and-forget announcement.
 */
fun interface RequestHandler<Req, Res> {
    suspend fun handle(request: Req): Res
}

/**
 * A named request/response channel — the bus's second kind of topic,
 * distinct from [Topic]. Where a [Topic] is 0-to-many (any number of
 * subscribers, no answer expected), a [RequestTopic] is exactly one-to-one:
 * exactly one capability answers it (registering a second responder is a
 * programming error, not silently allowed — see [EventBus.respondTo]), and
 * the caller gets that answer back.
 *
 * Exists so a capability that needs to ASK another capability something
 * (not just announce that something happened) still never imports it
 * directly — the same rule-3 decoupling [Topic] already gives publish/
 * subscribe, extended to cover synchronous questions.
 */
data class RequestTopic<Req, Res>(val name: String)

/**
 * One topic and the capabilities that receive it, as the bus holds them right now: a [Topic]'s subscribers (0 to many) or a
 * [RequestTopic]'s one answerer ([isRequest]). Read-only, for the bus-log screen's Map and Rules tabs.
 */
data class BusRoute(val topicName: String, val receivers: List<String>, val isRequest: Boolean)

/**
 * One topic as the capabilities' manifests declare it (7.30.0): who sends it and who receives it. For a [RequestTopic], [senders]
 * are the capabilities that ask it and [receivers] the ones that answer it. Read-only, for the bus-log screen's Rules tab.
 */
data class DeclaredRoute(val topicName: String, val senders: List<String>, val receivers: List<String>, val isRequest: Boolean)

/**
 * The only channel capabilities may use to reach each other (rule 3). Every
 * dispatch is wrapped by [runIsolated] and gated by [Supervisor]
 * availability, so one capability's failure or hang can never propagate to
 * another, and an unavailable capability is simply skipped rather than
 * blocking the publish.
 */
class EventBus(private val supervisor: Supervisor, private val busLog: BusLog = BusLog()) {

    private data class Subscription<T>(val capabilityId: String, val handler: Handler<T>)
    private data class Responder<Req, Res>(val capabilityId: String, val handler: RequestHandler<Req, Res>)

    private val subscriptions = mutableMapOf<Topic<*>, MutableList<Subscription<*>>>()
    private val responders = mutableMapOf<RequestTopic<*, *>, Responder<*, *>>()

    /**
     * Backing store for [Topic.retained] topics: the most recent payload
     * published on each retained topic's name, keyed by [Topic.name] rather
     * than by the [Topic] instance itself so [getLast] works even when called
     * with a distinct [Topic] value carrying the same name (data class
     * equality already covers this, but keying by name matches how
     * [Topics] are actually declared — one canonical `val` per name — and
     * keeps this map trivially inspectable from tests without needing the
     * exact object reference).
     */
    private val lastValue = mutableMapOf<String, Any?>()

    /**
     * Read-only diagnostic feed of every [publish]/[request]/[respondTo]
     * call, newest first — see [BusLog]. Not itself a bus channel;
     * introspection only, for the bus-log screen.
     */
    val log: StateFlow<List<BusRecord>> get() = busLog.events

    /** Wipes the bus log — see [BusLog.clear]. */
    fun clearLog() = busLog.clear()

    /**
     * Every topic that has a receiver right now and who receives it, sorted by topic name. A read-only view of the bus's own routing
     * table for the bus-log screen; not a channel (rule 3), and it changes nothing.
     */
    fun routes(): List<BusRoute> = snapshot {
        val subscribed = subscriptions.entries.map { (topic, subs) ->
            BusRoute(topic.name, subs.map { it.capabilityId }.distinct().sorted(), isRequest = false)
        }
        val answered = responders.entries.map { (topic, responder) ->
            BusRoute(topic.name, listOf(responder.capabilityId), isRequest = true)
        }
        (subscribed + answered).sortedBy { it.topicName }
    }

    /** The supervisor's live health of every capability it has seen, for the bus-log screen's Map tab. */
    fun health(): Map<String, HealthMonitor.Status> = supervisor.status()

    @Volatile private var manifests: List<CapabilityManifest> = emptyList()

    /** Hands the bus every capability's manifest, once at start-up (by composition). Only read back by [declared]; routing never uses it. */
    fun declare(all: List<CapabilityManifest>) { manifests = all }

    /** Every capability's [CapabilityManifest.shortName] by its id, for the bus log's titles; one without a short name is left out. */
    fun shortNames(): Map<String, String> = manifests.filter { it.shortName.isNotEmpty() }.associate { it.capabilityId to it.shortName }

    /**
     * Every topic the manifests mention with its declared senders and receivers, sorted by topic name. What the code is *allowed* to
     * do, as against [routes] (who receives right now) and [log] (what was sent). Read-only, for the bus-log screen's Rules tab.
     */
    fun declared(): List<DeclaredRoute> {
        val all = manifests
        val events = HashMap<String, Pair<MutableSet<String>, MutableSet<String>>>()
        val requests = HashMap<String, Pair<MutableSet<String>, MutableSet<String>>>()
        fun pair(map: HashMap<String, Pair<MutableSet<String>, MutableSet<String>>>, name: String) =
            map.getOrPut(name) { mutableSetOf<String>() to mutableSetOf() }
        for (m in all) {
            for (t in m.publishes) pair(events, t.name).first.add(m.capabilityId)
            for (t in m.subscribes) pair(events, t.name).second.add(m.capabilityId)
            for (t in m.asks) pair(requests, t.name).first.add(m.capabilityId)
            for (t in m.answers) pair(requests, t.name).second.add(m.capabilityId)
        }
        val board = com.eevdf.kernel.network.SlotBoard(all.toList())
        // The packet network's addresses (7.32.0), named "net:<address>" as in the log: callers are senders, serving services receivers.
        for (m in all) {
            for (a in m.calls + board.opened(m)) pair(requests, "net:$a").first.add(m.capabilityId)
            for (a in m.serves) pair(requests, "net:$a").second.add(m.capabilityId)
        }
        val rows = events.map { (n, p) -> DeclaredRoute(n, p.first.sorted(), p.second.sorted(), isRequest = false) } +
            requests.map { (n, p) -> DeclaredRoute(n, p.first.sorted(), p.second.sorted(), isRequest = true) }
        return rows.sortedBy { it.topicName }
    }

    /** The routing maps are filled at start-up and by screens; a diagnostic read retries if it meets a registration in progress. */
    private fun <R> snapshot(read: () -> R): R {
        repeat(SNAPSHOT_TRIES) {
            try { return read() } catch (e: ConcurrentModificationException) { /* try again */ }
        }
        return read()
    }

    /** Registers [handler] under [capabilityId] for [topic]. */
    fun <T> subscribe(topic: Topic<T>, capabilityId: String, handler: Handler<T>) {
        @Suppress("UNCHECKED_CAST")
        val list = subscriptions.getOrPut(topic) { mutableListOf() } as MutableList<Subscription<T>>
        list.add(Subscription(capabilityId, handler))
    }

    /**
     * Registers [handler] under [capabilityId] as the ONE answerer of
     * [topic]. Registering a second responder for the same [RequestTopic] is
     * a programming error — a question has exactly one authoritative
     * answerer, unlike [subscribe]'s 0-to-many fan-out — and fails loudly at
     * registration time (during app startup's eager handler construction)
     * rather than silently picking one at request time.
     */
    fun <Req, Res> respondTo(topic: RequestTopic<Req, Res>, capabilityId: String, handler: RequestHandler<Req, Res>) {
        val existing = responders[topic]
        check(existing == null) {
            "RequestTopic '${topic.name}' already has a responder (${existing?.capabilityId}); " +
                "a request topic has exactly one answerer, unlike a Topic's subscribers."
        }
        responders[topic] = Responder(capabilityId, handler)
    }

    /**
     * Returns the most recent payload published on [topic], or null if
     * nothing has been published yet — or if [topic] isn't [Topic.retained]
     * (retention is opt-in per topic; a non-retained topic always reads back
     * null here regardless of publish history, so callers don't silently
     * depend on retention no one declared).
     */
    fun <T> getLast(topic: Topic<T>): T? {
        if (!topic.retained) return null
        @Suppress("UNCHECKED_CAST")
        return lastValue[topic.name] as T?
    }

    /**
     * Removes every subscription owned by [capabilityId] (e.g. on detach).
     *
     * An id is a unit of FATE: everything registered under it is removed together here, and — through
     * [Supervisor] — quarantined together when a handler under it fails or hangs. So never register
     * something that must outlive a screen under an id the screen tears down. A subscriber whose life
     * differs from its capability's (a ViewModel that outlives an Activity's stop, a second ViewModel
     * instance, a per-screen listener) takes an id of its own, unique to it, and removes only that.
     * (task-list-screen learned this the hard way: its ViewModel's wake subscriptions shared the
     * Activity's id, so the first time the screen stopped, switching apps or locking the phone, they
     * silently disappeared until the process restarted.)
     */
    fun unsubscribeAll(capabilityId: String) {
        subscriptions.values.forEach { list -> list.removeAll { it.capabilityId == capabilityId } }
    }

    /**
     * Fans [payload] out to every subscriber of [topic]. Each subscriber is
     * dispatched independently and in isolation: a subscriber that throws or
     * hangs is caught by [runIsolated] and marked unavailable by
     * [supervisor] for future dispatches — it never blocks or breaks
     * delivery to any other subscriber, nor to the publisher.
     *
     * [publisherId] is mandatory: an event with no attributable source
     * defeats the entire point of the bus-log screen — "who called this"
     * has to be answerable for every single record, not most of them.
     */
    suspend fun <T> publish(topic: Topic<T>, payload: T, publisherId: String) = coroutineScope {
        // Recorded unconditionally — including topics with zero live
        // subscribers — so the bus-log screen reflects everything
        // actually published, not just what something happened to be
        // listening for. toString() rather than the typed payload: this is
        // a diagnostic record for a human to read, not a re-dispatch.
        // Unit payloads (pure signal topics like backup.export-requested)
        // record as an empty string rather than the unhelpful "kotlin.Unit".
        busLog.record(topic.name, publisherId, if (payload == Unit) "" else payload.toString())
        if (topic.retained) lastValue[topic.name] = payload
        @Suppress("UNCHECKED_CAST")
        val subs = subscriptions[topic] as? List<Subscription<T>> ?: return@coroutineScope
        for (sub in subs) {
            if (!supervisor.isAvailable(sub.capabilityId)) continue
            launch {
                runIsolated(sub.capabilityId, supervisor) {
                    sub.handler.handle(payload)
                }
            }
        }
    }

    /**
     * Asks [topic]'s registered responder [payload], and returns its answer
     * — or null if there is no registered responder, or its capability is
     * currently unavailable, or it hung past [runIsolated]'s bounded
     * timeout. That timeout is a real, new protection: a direct function
     * call (what this replaces) has no such bound — a hang there hangs the
     * caller too.
     *
     * Both the outgoing request and the returned answer are recorded into
     * the bus log as separate entries under the same topic name, one
     * attributed to [requesterId] and one to the responder's own capability
     * id — so a full request/response round trip is visible after the fact,
     * not just the fact that a topic named "…requested" fired.
     */
    suspend fun <Req, Res> request(topic: RequestTopic<Req, Res>, payload: Req, requesterId: String): Res? {
        busLog.record(topic.name, requesterId, "→ $payload")

        @Suppress("UNCHECKED_CAST")
        val responder = responders[topic] as? Responder<Req, Res> ?: run {
            busLog.record(topic.name, requesterId, "← (no responder registered)")
            return null
        }
        if (!supervisor.isAvailable(responder.capabilityId)) {
            busLog.record(topic.name, responder.capabilityId, "← (unavailable)")
            return null
        }

        var result: Res? = null
        var answered = false
        runIsolated(responder.capabilityId, supervisor) {
            result = responder.handler.handle(payload)
            answered = true
        }
        // A null answer is ambiguous to the caller: "nothing to say" and "the answerer crashed or hung" both read as null. The log
        // tells them apart, so a failed request is findable in the Traffic tab (7.31.0).
        busLog.record(topic.name, responder.capabilityId, if (answered) "← $result" else "← (failed or timed out)")
        return result
    }
}

private const val SNAPSHOT_TRIES = 3
