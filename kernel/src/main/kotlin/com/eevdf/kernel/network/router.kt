package com.eevdf.kernel.network

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/** How many packets a service handles at once unless its manifest says otherwise. */
const val DEFAULT_MAX_CONCURRENT = 16

/** How many packets may wait for a free slot unless its manifest says otherwise. */
const val DEFAULT_QUEUE = 32

/**
 * How urgent a service's packets are when it is busy (7.44.0). [CRITICAL] packets are never queued or refused; [NORMAL] ones wait in a
 * bounded queue and get `Busy` when it is full; [BULK] ones have a quarter of that queue and are served after the normal ones, so
 * they are shed first.
 */
enum class Priority { CRITICAL, NORMAL, BULK }

/**
 * What one capability may use on the packet network (7.44.0), declared in its manifest so one slow or flooding node cannot stall the
 * others: [maxConcurrent] packets handled at once, [queue] packets waiting for a slot, and [budgetMillis] the longest one handler may
 * run (0 = only the caller's own timeout). The limits apply to packets from other capabilities; a packet inside one capability is
 * never held back by its own limit.
 */
data class ResourceProfile(
    val priority: Priority = Priority.NORMAL,
    val maxConcurrent: Int = DEFAULT_MAX_CONCURRENT,
    val queue: Int = DEFAULT_QUEUE,
    val budgetMillis: Long = 0,
) {
    init {
        require(maxConcurrent >= 1) { "maxConcurrent must be at least 1" }
        require(queue >= 0) { "queue cannot be negative" }
        require(budgetMillis >= 0) { "budgetMillis cannot be negative" }
    }
}

/**
 * What one endpoint has seen: packets that reached it, how many it threw on ([failed]), how many it never answered ([lost]) and how
 * many did not fit its fields ([malformed], the sender's mistake).
 */
data class RouteStats(val address: String, val received: Long, val failed: Long, val lost: Long = 0, val malformed: Long = 0, val folder: String = "")

/**
 * What one hop has seen: packets that arrived at it and how many it stopped (refused or could not route). A router also reports how
 * many packets wait for a free slot now ([queued]) and how many it has refused as `Busy` ([busy]), a part of [dropped].
 */
data class LevelStats(val name: String, val received: Long, val dropped: Long, val queued: Int = 0, val busy: Long = 0)

/** The counters every hop (switch, router, core) keeps. */
internal class Counters(val name: String) {
    val received = AtomicLong()
    val dropped = AtomicLong()

    /** A packet arrives here. */
    fun arrive() { received.incrementAndGet() }

    /** This hop stops the packet; returns [name] so the caller can say who stopped it. */
    fun drop(): String { dropped.incrementAndGet(); return name }

    fun stats() = LevelStats(name, received.get(), dropped.get())
}

/** An endpoint a service has registered, with its own counters. */
internal class Served(val handler: EndpointHandler<Any?, Any?>, val file: String = "", val repeats: Repeats = Repeats(), val repeat: Repeat = Repeat.NEVER) {
    val received = AtomicLong()
    val failed = AtomicLong()
    val lost = AtomicLong()
    val malformed = AtomicLong()
}

/**
 * A folder's switch inside a service: its endpoints by name. Its hop is named by its real file, `<service>/<folder>/<folder>-switch.kt`.
 * The capability's top folder has the switch named "": no hop of its own, its endpoints are reached straight through the router.
 */
internal class Switch(service: String, val name: String) {
    val counters = Counters("$service/$name/$name-switch.kt")
    val endpoints = ConcurrentHashMap<String, Served>()
}

/**
 * The slots of one service (7.44.0): at most [ResourceProfile.maxConcurrent] packets run, the next ones wait in a normal lane and a
 * smaller bulk lane (normal first), and a packet that finds its lane full, or waits its whole time, is refused. Nothing here runs a
 * handler or blames the service: a refused packet never reached the endpoint.
 */
internal class Gate(private val profile: ResourceProfile) {
    private class Waiter { val slot = CompletableDeferred<Unit>() }

    private val lock = Any()
    private var running = 0
    private val normal = ArrayDeque<Waiter>()
    private val bulk = ArrayDeque<Waiter>()
    val refused = AtomicLong()

    val runningNow: Int get() = synchronized(lock) { running }
    val queuedNow: Int get() = synchronized(lock) { normal.size + bulk.size }

    /** Takes a slot, waiting at most [waitMillis] for one; false means refused (the caller must not run, nor call [leave]). */
    suspend fun enter(priority: Priority, waitMillis: Long): Boolean {
        if (priority == Priority.CRITICAL) return true
        val waiter = synchronized(lock) {
            if (running < profile.maxConcurrent && normal.isEmpty() && bulk.isEmpty()) { running++; return true }
            val lane = if (priority == Priority.BULK) bulk else normal
            val room = if (priority == Priority.BULK) maxOf(1, profile.queue / 4) else profile.queue
            if (lane.size >= room || waitMillis <= 0) { refused.incrementAndGet(); return false }
            Waiter().also { lane.addLast(it) }
        }
        try {
            if (withTimeoutOrNull(waitMillis) { waiter.slot.await() } != null) return true
        } catch (e: CancellationException) {
            // Cancelled while waiting: leave the queue, or give back a slot that was handed over at the same moment.
            if (!stopWaiting(waiter)) leave(Priority.NORMAL)
            throw e
        }
        if (stopWaiting(waiter)) { refused.incrementAndGet(); return false }
        return true // the slot was handed over just as the time ran out
    }

    /** Gives the slot back and hands it to the next waiter: normal before bulk. */
    fun leave(priority: Priority) {
        if (priority == Priority.CRITICAL) return
        val next = ArrayList<Waiter>()
        synchronized(lock) {
            running--
            while (running < profile.maxConcurrent) {
                val waiter = normal.removeFirstOrNull() ?: bulk.removeFirstOrNull() ?: break
                running++
                next.add(waiter)
            }
        }
        next.forEach { it.slot.complete(Unit) }
    }

    /** True when [waiter] was still waiting and now is not; false when it had already been given a slot. */
    private fun stopWaiting(waiter: Waiter): Boolean = synchronized(lock) { normal.remove(waiter) || bulk.remove(waiter) }
}

/** A capability's router: its switches by name. A packet leaves a service and enters another through its router. */
internal class Router(val service: String, val profile: ResourceProfile = ResourceProfile()) {
    val counters = Counters("$service/manifest.kt")
    val gate = Gate(profile)
    val switches = ConcurrentHashMap<String, Switch>()

    /** The switch called [name], made on first use (a sender's folder gets a switch even when it serves nothing). */
    fun switch(name: String): Switch = switches.getOrPut(name) { Switch(service, name) }

    fun stats(): List<RouteStats> = switches.values.flatMap { sw ->
        sw.endpoints.map { (name, served) -> RouteStats(Address(service, sw.name, name).toString(), served.received.get(), served.failed.get(), served.lost.get(), served.malformed.get(), sw.name) }
    }

    fun levels(): List<LevelStats> = listOf(counters.stats().copy(queued = gate.queuedNow, busy = gate.refused.get())) + switches.values.filter { it.name.isNotEmpty() }.map { it.counters.stats() }
}

/**
 * What one endpoint remembers of the calls that carried an idempotency key (7.62.0): the last [capacity] answers, each kept [windowMillis].
 * A call with a key it has already answered is answered again from here and the handler does not run a second time. Only an answer
 * that worked is kept, so a retry after a failure or a timeout runs for real; a repeat that arrives while the first is still running
 * waits for it. Nothing here runs a handler. [now] is in nanoseconds and is injectable for tests.
 */
internal class Repeats(
    private val capacity: Int = REPEAT_CAPACITY,
    private val windowMillis: Long = REPEAT_WINDOW_MILLIS,
    private val now: () -> Long = System::nanoTime,
) {
    /** One call with a key: whose packet it was, and, once it ends, what it answered (null when it did not work). */
    class Entry(val packetId: Long, val at: Long) {
        class Answer(val value: Any?, val note: String)
        val result = kotlinx.coroutines.CompletableDeferred<Answer?>()
    }

    /** [entry] is this call's (the first) or the earlier one's (a repeat). */
    class Claim(val entry: Entry, val first: Boolean)

    private val lock = Any()
    private val entries = object : LinkedHashMap<String, Entry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>) = size > capacity
    }

    /** Takes [key] for packet [packetId]: the first call with it, or a repeat of a call still in the window and not known to have failed. */
    fun claim(key: String, packetId: Long): Claim = synchronized(lock) {
        val old = entries[key]
        val stale = old != null && (now() - old.at) / 1_000_000 > windowMillis
        if (old == null || stale) Claim(Entry(packetId, now()).also { entries[key] = it }, first = true) else Claim(old, first = false)
    }

    /** The first call ended: keep its answer when it worked, forget the key when it did not. */
    fun finish(key: String, entry: Entry, answer: Entry.Answer?) {
        if (answer == null) synchronized(lock) { if (entries[key] === entry) entries.remove(key) }
        entry.result.complete(answer)
    }
}

const val REPEAT_CAPACITY = 256
const val REPEAT_WINDOW_MILLIS = 60_000L
