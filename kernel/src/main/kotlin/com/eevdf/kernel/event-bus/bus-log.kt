package com.eevdf.kernel.eventbus

import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.clock.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

/**
 * One recorded [EventBus.publish] or [EventBus.request]/[EventBus.respondTo]
 * call.
 *
 * [payload] is [Any.toString] of the actual payload, not the typed value —
 * this is a diagnostic record for a human to read (the bus-log screen),
 * not something re-dispatched or type-checked later, so a plain string is
 * both simplest and safest (no risk of holding a reference to, say, a large
 * or capability-owned object past its useful lifetime).
 *
 * [publisherId] is who caused this record to exist — the capability that
 * called [EventBus.publish], or (for a request/response pair) the requester
 * for the outbound record and the responder for the inbound one. Mandatory:
 * an event with no attributable source defeats the entire point of this log
 * — "who called this" is exactly what [publisherId] answers.
 */
data class BusRecord(
    /** Monotonically increasing, unique within one process run — stable RecyclerView item id. */
    val id: Long,
    val topicName: String,
    val publisherId: String,
    val payload: String,
    val timestampMs: Long,
    /** Set (7.47.0) on the row of a packet-network send: what it was and how it ended, as data, so a screen needs no text parsing. */
    val packet: PacketInfo? = null,
    /** Set (7.65.0) on the row of a multicast send: one row for the packet and what each member did with its copy. */
    val multicast: MulticastInfo? = null,
)

/** How one packet ended (7.47.0): one value per kind of reply the network can give. */
enum class PacketResult { OK, BUSY, NO_ANSWER, UNRECOGNIZED, MALFORMED, NO_ROUTE, DENIED, UNAVAILABLE, FAILED, INCOMPATIBLE }

/**
 * One hop a packet reached and how it left it: [state] is `ENTERED`, `PASSED`, `STOPPED` or `FAILED`; [kind] is `NODE`, `SWITCH`,
 * `ROUTER` or `CORE`; [atMicros] is how long after sending the packet arrived and [heldMicros] how long this hop held it before handing it on or
 * ending it (7.49.0), both in microseconds, -1 when not known.
 */
data class PacketHop(val name: String, val state: String, val kind: String = "", val atMicros: Long = -1, val heldMicros: Long = -1)

/**
 * One packet-network send as data (7.47.0), recorded with its log row: where it went, whether it stayed inside one capability, how
 * it ended, how long it took, what was sent and answered (as text) and every hop it reached. [problemHop] is the hop that stopped it,
 * failed it, or last held it when it never answered; null when it went through.
 */
data class PacketInfo(
    val packetId: Long,
    /** The address as a name, for example `alarm-ringer.saved-timer.plan`; the folder it is served in is [toFolder]. */
    val address: String,
    /** The last part of the address: what was asked. */
    val endpoint: String,
    val fromService: String,
    val toService: String,
    /** The sending file as the network names it, for example `alarm-ringer/alarm-command-handler.kt`. */
    val fromNode: String,
    /** True when the packet stayed inside one capability (no router, no core). */
    val local: Boolean,
    val result: PacketResult,
    val elapsedMillis: Long,
    val request: String,
    /** The network's note on how it ended: the answer, or why it did not get through. */
    val reply: String,
    val hops: List<PacketHop>,
    val problemHop: String?,
    /** The header (7.57.0): the bus version the packet was written in, the hops it was allowed and the time the sender allowed. 0 = not recorded. */
    val busVersion: Int = 0,
    val hopsAllowed: Int = 0,
    val deadlineMillis: Long = 0,
    /** The layout number of the payload (7.58.0), and how many bytes the packet would weigh if it left the process (0 = not a flat payload). */
    val schema: Int = 0,
    val encodedBytes: Int = 0,
    /** The idempotency key the call carried (7.62.0), and the packet whose answer this one repeated (0 = it ran for real). */
    val key: String = "",
    val repeatOf: Long = 0,
    /** Which try this packet was (7.64.0) and how many the call allowed; 1 of 1 for a call that does not retry. */
    val attempt: Int = 1,
    val attempts: Int = 1,
    /** For [PacketResult.INCOMPATIBLE]: the versions the receiving side speaks. */
    val peerSpeaks: List<Int> = emptyList(),
    /** The folder of the receiving capability, for the route (7.93.0); empty for its top folder. */
    val toFolder: String = "",
    /** Not a packet but questions through a socket (7.98.0): how many of this kind so far. 0 for a packet. */
    val socketCount: Long = 0,
)

/** What one member did with its copy of a multicast (7.65.0): [result] is how it ended, [atMicros] how long after sending its copy arrived. */
data class MemberResult(
    val address: String, val service: String, val result: PacketResult, val atMicros: Long, val note: String, val problemHop: String?,
    /** How many copies this member missed just before this one (7.67.0). */
    val missedBefore: Long = 0,
)

/**
 * One multicast send as data (7.65.0), recorded with its log row. The sender sent one packet to [address]; the core made one copy per
 * member and each copy ended its own way ([members]). [refused] is set when the sender was not allowed to send it, so nobody was tried.
 */
data class MulticastInfo(
    val packetId: Long,
    /** The multicast address, for example `timer.changed`. */
    val address: String,
    /** The last part of the address: what it is about. */
    val name: String,
    val fromService: String,
    val fromNode: String,
    val request: String,
    val elapsedMillis: Long,
    val refused: PacketResult?,
    val members: List<MemberResult>,
    /** This send's number, counted per publisher and group (7.67.0); 0 when refused before it got one. */
    val sequence: Long = 0,
    /** How many bytes the packet would weigh if it left the process (7.77.3), as [PacketInfo.encodedBytes]; 0 = not a flat payload. */
    val encodedBytes: Int = 0,
)

/**
 * Bounded, thread-safe record of the most recent events published on
 * [EventBus], newest first. Exists purely for the bus-log screen — reading
 * it is diagnostic, not a channel capabilities communicate over (that's
 * still exclusively `subscribe`/`publish` on specific [Topic]s), so this
 * stays a plain in-memory log, not itself a topic.
 *
 * One instance lives inside [EventBus] and records every [EventBus.publish]
 * call unconditionally — including topics with zero live subscribers — so
 * the log reflects everything that happened on the bus, not just what
 * something happened to be listening for.
 */
class BusLog(
    private val capacity: Int = 500,
    /**
     * Defaults to the real clock so every existing `BusLog()` call site
     * (including tests) keeps compiling unchanged; a test that cares about
     * deterministic timestamps can pass [com.eevdf.kernel.clock.FixedClock]
     * explicitly (kernel rule 1).
     */
    private val clock: Clock = SystemClock(),
) {

    private val nextId = AtomicLong(0)
    private val _events = MutableStateFlow<List<BusRecord>>(emptyList())

    /** Newest-first. A screen collects this directly for a live-updating list. */
    val events: StateFlow<List<BusRecord>> = _events.asStateFlow()

    @Synchronized
    fun record(topicName: String, publisherId: String, payload: String, nowMs: Long = clock.nowEpochMillis()) =
        add(BusRecord(nextId.getAndIncrement(), topicName, publisherId, payload, nowMs))

    /** Records a packet-network send (7.47.0): one row per packet, with [packet] as data and [payload] as the full text for Copy. */
    @Synchronized
    fun recordPacket(topicName: String, publisherId: String, payload: String, packet: PacketInfo, nowMs: Long = clock.nowEpochMillis()) =
        add(BusRecord(nextId.getAndIncrement(), topicName, publisherId, payload, nowMs, packet))

    /**
     * Records a socket (7.98.0): one row for each connection and result, the newest replaces the one before. Rows that are drawn ask hundreds
     * of times a second; a row for each would push everything else out of the log.
     */
    @Synchronized
    fun recordSocket(topicName: String, publisherId: String, payload: String, packet: PacketInfo, nowMs: Long = clock.nowEpochMillis()) {
        _events.value = _events.value.filterNot { it.packet != null && it.packet.socketCount > 0 && it.topicName == topicName && it.packet.fromNode == packet.fromNode && it.packet.result == packet.result }
        add(BusRecord(nextId.getAndIncrement(), topicName, publisherId, payload, nowMs, packet))
    }

    /** Records a multicast send (7.65.0): one row, with [multicast] as data and [payload] as the full text for Copy. */
    @Synchronized
    fun recordMulticast(topicName: String, publisherId: String, payload: String, multicast: MulticastInfo, nowMs: Long = clock.nowEpochMillis()) =
        add(BusRecord(nextId.getAndIncrement(), topicName, publisherId, payload, nowMs, multicast = multicast))

    private fun add(record: BusRecord) {
        val updated = listOf(record) + _events.value
        _events.value = if (updated.size > capacity) updated.subList(0, capacity) else updated
    }

    /**
     * Wipes every recorded event. Does not affect [Topic.retained] values
     * (a separate mechanism — see [EventBus.getLast]) and does not stop
     * future [record] calls; it only resets what's currently held. Exists
     * for the bus-log screen's "Clear log" action.
     */
    @Synchronized
    fun clear() {
        _events.value = emptyList()
    }
}
