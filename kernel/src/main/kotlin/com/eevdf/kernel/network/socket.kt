package com.eevdf.kernel.network

import com.eevdf.kernel.crashguard.CrashIsolation
import com.eevdf.kernel.eventbus.BusLog
import com.eevdf.kernel.eventbus.PacketInfo
import com.eevdf.kernel.eventbus.PacketResult
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.LongAdder

/**
 * The second kind of connection (7.98.0), for an answer that is needed at once, such as the numbers of a row while it is drawn. A packet is
 * checked and written down at every hop, every time. A socket is checked once, when it is connected; after that a question goes straight to
 * the box that answers, and is still counted, sampled and, when it fails, written to the log.
 *
 * A box declares the socket in its `*-plug.kt` file, the only file of it that others may use. [ifBroken] is what the asker gets when the box is
 * missing, closed or fails: it must say "not known" and never look like a real answer.
 *
 * Only for quick math on what the question brings: no database, no waiting. An endless loop in the box would hold the asker, as any call does.
 */
class Socket<Q : Any, A : Any>(val address: Address, val ifBroken: A)

/** [CLOSED]: it failed [Sockets.CLOSE_AFTER] times in a row and gets no questions for a while. */
enum class SocketState { READY, MISSING, CLOSED }

/** What one asker did on one socket. [failed] counts every question that got `ifBroken`. */
class LineStats(
    val fromService: String, val fromFile: String, val asked: Long, val failed: Long, val slowestMicros: Double,
    val question: String, val answer: String, val problem: String, val seen: List<SeenQuestion>,
)

/** One question while the socket was watched. */
class SeenQuestion(val atMs: Long, val question: String, val answer: String)

class SocketStats(val address: String, val service: String, val folder: String, val state: SocketState, val watched: Boolean, val lines: List<LineStats>)

/** An asker's end of a socket. Get it once with [Port.connect] and keep it. */
class Line<Q : Any, A : Any> internal constructor(
    private val from: Node, private val socket: Socket<Q, A>, private val outlet: Outlet, private val refusedBy: String?, private val log: BusLog,
) {
    private val asked = LongAdder()
    private val failed = LongAdder()
    private var turn = 0                              // only spreads the samples; a lost count does not matter
    private val rowAt = AtomicLong(0)
    @Volatile private var slowest = 0L
    @Volatile private var lastQuestion: Any? = null
    @Volatile private var lastAnswer: Any? = null
    @Volatile private var problem = ""
    @Volatile private var problemAt = 0L
    private val seen = ArrayDeque<SeenQuestion>()

    /** The answer, or the socket's `ifBroken`. Never throws and never waits. */
    fun ask(question: Q): A {
        asked.increment()
        val inside = outlet.inside
        if (refusedBy != null) return broken(question, PacketResult.DENIED, "not allowed by $refusedBy", null)
        if (inside == null) return broken(question, PacketResult.NO_ROUTE, "nothing answers there", null)
        if (outlet.isResting()) return broken(question, PacketResult.UNAVAILABLE, "closed after ${Sockets.CLOSE_AFTER} failures in a row: ${outlet.why}", null)
        val timed = outlet.watched || (turn++ and Sockets.SAMPLE) == 0
        val began = if (timed) System.nanoTime() else 0L
        val answer = try {
            @Suppress("UNCHECKED_CAST")
            inside(question) as A
        } catch (e: Throwable) {
            if (e is VirtualMachineError || e is LinkageError || e is ThreadDeath) throw e
            outlet.failed(e)
            return broken(question, PacketResult.FAILED, outlet.why, e)
        }
        outlet.worked()
        if (timed) sample(question, answer, System.nanoTime() - began)
        return answer
    }

    private fun sample(question: Q, answer: A, took: Long) {
        if (took > slowest) slowest = took
        lastQuestion = question
        lastAnswer = answer
        val now = System.currentTimeMillis()
        if (outlet.watched) synchronized(seen) {
            if (seen.size >= Sockets.SEEN) seen.removeFirst()
            seen.addLast(SeenQuestion(now, "$question", "$answer"))
        }
        val last = rowAt.get()
        if (now - last >= Sockets.ROW_MILLIS && rowAt.compareAndSet(last, now)) row(PacketResult.OK, "$question", "$answer", asked.sum())
    }

    private fun broken(question: Q, result: PacketResult, why: String, error: Throwable?): A {
        failed.increment()
        val now = System.currentTimeMillis()
        // The first one of each kind at once, then one a second: a list that asks 300 times would bury the log.
        if (why != problem || now - problemAt >= Sockets.ROW_MILLIS) {
            problem = why
            problemAt = now
            row(result, "$question", why, failed.sum())
            if (error != null) CrashIsolation.report(outlet.address.service, error)
        }
        return socket.ifBroken
    }

    private fun row(result: PacketResult, question: String, reply: String, count: Long) {
        val to = outlet.address
        log.recordSocket("net:$to", from.service, "→ $question  [from $from, socket]\n← $reply", PacketInfo(
            packetId = 0, address = "$to", endpoint = to.endpoint, toFolder = to.switch, fromService = from.service, toService = to.service, fromNode = "$from",
            local = from.service == to.service, result = result, elapsedMillis = 0, request = question, reply = reply, hops = emptyList(),
            problemHop = if (result == PacketResult.OK) null else refusedBy ?: outlet.place, socketCount = count,
        ))
    }

    internal fun stats() = LineStats(
        from.service, from.name, asked.sum(), failed.sum(), slowest / 1_000.0, lastQuestion?.toString().orEmpty(), lastAnswer?.toString().orEmpty(), problem,
        synchronized(seen) { seen.toList() },
    )

    internal fun forget() = synchronized(seen) { seen.clear() }
}

/** The answering end of one socket, with everybody who is connected to it. */
internal class Outlet(val address: Address) {
    @Volatile var inside: ((Any) -> Any)? = null
    @Volatile var file = ""
    @Volatile var watched = false
    @Volatile var why = ""
    private val inARow = AtomicInteger()
    @Volatile private var closedAt = 0L
    val lines = ConcurrentHashMap<Node, Line<*, *>>()

    /** The real file that answers; its folder's switch before it is there. */
    val place: String get() = file.ifEmpty { "${address.switch}-switch.kt" }.let { if (address.switch.isEmpty()) "${address.service}/$it" else "${address.service}/${address.switch}/$it" }

    /** Closed, and its rest is not over. After the rest one question tries again. */
    fun isResting() = closedAt != 0L && System.nanoTime() - closedAt < Sockets.REST_NANOS

    fun failed(e: Throwable) {
        val at = e.stackTrace.firstOrNull()?.let { " (${it.fileName}:${it.lineNumber})" }.orEmpty()
        why = (e.message ?: e::class.java.simpleName) + at
        if (inARow.incrementAndGet() >= Sockets.CLOSE_AFTER) closedAt = System.nanoTime().let { if (it == 0L) 1L else it }
    }

    fun worked() {
        if (inARow.get() != 0) { inARow.set(0); closedAt = 0L }
    }

    fun stats() = SocketStats(
        "$address", address.service, address.switch,
        if (inside == null) SocketState.MISSING else if (closedAt != 0L) SocketState.CLOSED else SocketState.READY, watched,
        lines.values.map { it.stats() }.sortedByDescending { it.asked },
    )
}

/** All sockets of the app. A box and its askers may come in any order. */
internal class Sockets(private val log: BusLog, private val rules: AccessRules) {
    private val outlets = ConcurrentHashMap<Address, Outlet>()

    private fun outlet(address: Address) = outlets.getOrPut(address) { Outlet(address) }

    @Suppress("UNCHECKED_CAST")
    fun <Q : Any, A : Any> answer(socket: Socket<Q, A>, file: String, inside: (Q) -> A) {
        val address = socket.address
        check(rules.mayServe(address)) { "$address is not declared in the manifest of '${address.service}' (serves)." }
        val outlet = outlet(address)
        synchronized(outlet) {
            check(outlet.inside == null) { "$address already has a box that answers; a socket has exactly one." }
            outlet.file = file
            outlet.inside = inside as (Any) -> Any
        }
    }

    /** The rules are looked up here and not again: they are set at development and never change while the app runs. */
    @Suppress("UNCHECKED_CAST")
    fun <Q : Any, A : Any> connect(from: Node, socket: Socket<Q, A>): Line<Q, A> {
        val to = socket.address
        val refusedBy = when {
            from.switch.isNotEmpty() && !rules.mayLeaveSwitch(from, to) -> "${from.service}/${from.switch}/${from.switch}-switch.kt"
            from.service != to.service && !rules.mayLeaveRouter(from.service, to) -> "${from.service}/manifest.kt"
            else -> null
        }
        val outlet = outlet(to)
        return outlet.lines.getOrPut(from) { Line(from, socket, outlet, refusedBy, log) } as Line<Q, A>
    }

    fun stats() = outlets.values.map { it.stats() }.sortedBy { it.address }

    /** While watched, every question and answer is kept, the last [SEEN] of each asker. Ends with the app. */
    fun watch(address: String, on: Boolean) {
        val outlet = outlets.values.firstOrNull { "${it.address}" == address } ?: return
        if (on) outlet.lines.values.forEach { it.forget() }
        outlet.watched = on
    }

    companion object {
        const val CLOSE_AFTER = 5
        const val REST_NANOS = 30_000_000_000L
        const val ROW_MILLIS = 1_000L
        const val SAMPLE = 63                 // one question of 64 is timed and kept
        const val SEEN = 100
    }
}
